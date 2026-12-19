package io.waybill.messaging;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends what is in the outbox and deletes it once Kafka has confirmed. A crash in between sends the
 * batch again, so consumers must accept the same event twice.
 *
 * <p>The one place that holds a transaction during a remote call: it needs the lock until Kafka
 * answers. That is one connection per service, however many requests there are.
 */
public class OutboxRelay {

    private static final int BATCH = 100;
    private static final long LOCK = 7_061_001;

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;

    OutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka) {
        this.jdbc = jdbc;
        this.kafka = kafka;
    }

    private record Row(long id, String topic, String key, String payload) {}

    @Transactional
    @Scheduled(
            initialDelayString = "${waybill.outbox.every}",
            fixedDelayString = "${waybill.outbox.every}")
    public void publish() {
        if (!onlyInstance()) {
            return;
        }
        List<Row> rows =
                jdbc.sql("SELECT id, topic, key, payload FROM outbox ORDER BY id LIMIT ?")
                        .param(BATCH)
                        .query(Row.class)
                        .list();
        if (rows.isEmpty()) {
            return;
        }
        var sent =
                rows.stream()
                        .map(row -> kafka.send(row.topic(), row.key(), row.payload()))
                        .toArray(CompletableFuture[]::new);
        // the producer gives up after delivery.timeout.ms, so this cannot wait forever
        CompletableFuture.allOf(sent).join();

        // by id, not "up to the last id": a lower id can be committed after we read
        jdbc.sql("DELETE FROM outbox WHERE id IN (:ids)")
                .param("ids", rows.stream().map(Row::id).toList())
                .update();
    }

    // two instances sending at once would mix up the order
    private boolean onlyInstance() {
        return jdbc.sql("SELECT pg_try_advisory_xact_lock(?)")
                .param(LOCK)
                .query(Boolean.class)
                .single();
    }
}
