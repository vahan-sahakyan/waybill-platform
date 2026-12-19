package io.waybill.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.CannotCreateTransactionException;

@SpringBootTest
@Import(Containers.class)
class LodgedListenerTest {

    private static final Duration SOON = Duration.ofSeconds(30);

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired ConsumerFactory<String, String> consumers;
    @Autowired JdbcClient jdbc;
    @Autowired MeterRegistry metrics;
    @MockitoSpyBean Decisions decisions;

    private Consumer<String, String> results;

    @BeforeEach
    void listen() {
        results = consumers.createConsumer("test-" + UUID.randomUUID(), "");
        results.subscribe(List.of("risk.assessed", "declaration.lodged-dlt"));
    }

    @AfterEach
    void stop() {
        results.close();
    }

    @Test
    void theSameEventTwiceIsOneDecisionSentTwice() {
        var id = UUID.randomUUID();
        send(id, lodged(id, "20000"));
        // a changed copy must not change the decision
        send(id, lodged(id, "10"));

        var sent = receive(id, 2);

        assertThat(sent).allSatisfy(r -> assertThat(r.value()).contains("YELLOW", "HIGH_VALUE"));
        assertThat(decisionsFor(id)).isOne();
    }

    @Test
    void aBrokenMessageIsSetAsideAndTheNextOneStillWorks() {
        // same key, same partition: the broken one is in front
        var id = UUID.randomUUID();
        send(id, "{\"declarationId\": \"" + id + "\"}");
        send(id, lodged(id, "1000"));

        var sent = receive(id, 2);

        assertThat(sent.stream().map(ConsumerRecord::topic))
                .containsExactlyInAnyOrder("declaration.lodged-dlt", "risk.assessed");
        assertThat(metrics.counter("waybill.dead.letters", "topic", "declaration.lodged").count())
                .isEqualTo(1);
        assertThat(decisionsFor(id)).isOne();
    }

    // more failures than the retries of a bad message
    @Test
    void aDatabaseOutageLosesNothing() {
        var id = UUID.randomUUID();
        var down = new CannotCreateTransactionException("database is down");
        doThrow(down, down, down, down, down).doCallRealMethod().when(decisions).decide(any());
        send(id, lodged(id, "1000"));

        var sent = receive(id, 1);

        assertThat(sent.getFirst().topic()).isEqualTo("risk.assessed");
        assertThat(decisionsFor(id)).isOne();
    }

    private void send(UUID id, String event) {
        kafka.send("declaration.lodged", id.toString(), event).join();
    }

    private List<ConsumerRecord<String, String>> receive(UUID id, int count) {
        var found = new ArrayList<ConsumerRecord<String, String>>();
        Awaitility.await()
                .atMost(SOON)
                .until(() -> {
                    var batch = results.poll(Duration.ofMillis(200));
                    StreamSupport.stream(batch.spliterator(), false)
                            .filter(r -> id.toString().equals(r.key()))
                            .forEach(found::add);
                    return found.size() >= count;
                });
        return found;
    }

    private long decisionsFor(UUID id) {
        return jdbc.sql("SELECT count(*) FROM decision WHERE declaration_id = ?")
                .param(id)
                .query(Long.class)
                .single();
    }

    private static String lodged(UUID id, String value) {
        return """
        {"declarationId": "%s", "traderId": "trader", "lodgedAt": "2026-03-15T10:00:00Z", "totalValue": %s,
         "lines": [{"goodsCode": "0901.21", "origin": "BR", "quantity": 10, "customsValue": %s}]}\
        """
                .formatted(id, value, value);
    }
}
