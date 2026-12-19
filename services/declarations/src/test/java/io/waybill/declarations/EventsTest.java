package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.waybill.messaging.OutboxRelay;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.kafka.KafkaContainer;

/** The same service with a real Kafka. The test plays the risk service. */
@Import(EventsTest.Kafka.class)
@TestPropertySource(
        properties = {
            "spring.kafka.admin.auto-create=true",
            "spring.kafka.listener.auto-startup=true",
            "waybill.green-lane.every=200ms"
        })
class EventsTest extends ApiTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Kafka {

        @Bean
        @ServiceConnection
        KafkaContainer kafka() {
            return new KafkaContainer("apache/kafka:4.2.0");
        }
    }

    private static final Duration SOON = Duration.ofSeconds(30);

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired ConsumerFactory<String, String> consumers;
    @Autowired OutboxRelay relay;

    @Test
    void theRelaySendsEachEventAndEmptiesTheOutbox() {
        try (var lodged = consumer("declaration.lodged")) {
            var first = lodge();
            var second = lodge();

            relay.publish();

            assertThat(keys(lodged, 2)).contains(first.toString(), second.toString());
            assertThat(count("SELECT count(*) FROM outbox")).isZero();
        }
    }

    @Test
    void greenNeedsNoOfficer() {
        var id = lodge();
        answer(id, "GREEN", "");
        await().atMost(SOON).until(() -> status(id).equals("ASSESSED"));
        assertThat(ApiTest.<List<String>>read(view(id), "$.history[*].actor"))
                .containsExactly("trader", "trader", "system");
    }

    @Test
    void greenWaitsWhileTariffIsDown() {
        TARIFF.answersWith(500);
        var id = lodge();
        answer(id, "GREEN", "");
        await().atMost(SOON).until(() -> TARIFF.calls() > 0);
        assertThat(status(id)).isEqualTo("LODGED");

        TARIFF.reset();

        await().atMost(SOON).until(() -> status(id).equals("ASSESSED"));
    }

    @Test
    void greenWithoutADutyRateGoesToAnOfficer() {
        TARIFF.answersWith(422);
        var id = lodge();
        answer(id, "GREEN", "");
        await().atMost(SOON).until(() -> "YELLOW".equals(read(view(id), "$.lane")));
        assertThat(id(post("officer", "/v1/reviews/next"))).isEqualTo(id);
    }

    @Test
    void theSecondCopyOfAnAnswerChangesNothing() {
        var id = lodge();
        answer(id, "RED", "\"VEHICLE\"");
        answer(id, "GREEN", "");
        // sent with the same key, so it is read after both
        var marker = lodge();
        send(id, marker, "RED", "");
        await().atMost(SOON).until(() -> read(view(marker), "$.lane") != null);

        assertThat(ApiTest.<String>read(view(id), "$.lane")).isEqualTo("RED");
        assertThat(ApiTest.<List<String>>read(view(id), "$.riskReasons"))
                .containsExactly("VEHICLE");
    }

    @Test
    void payingReleasesTheGoodsOnce() {
        var id = lodge();
        answer(id, "GREEN", "");
        await().atMost(SOON).until(() -> status(id).equals("ASSESSED"));

        paid(id);
        paid(id);

        await().atMost(SOON).until(() -> status(id).equals("RELEASED"));
        assertThat(ApiTest.<List<String>>read(view(id), "$.history[*].to"))
                .containsExactly("DRAFT", "LODGED", "ASSESSED", "PAID", "RELEASED");
        assertThat(
                        count(
                                "SELECT count(*) FROM outbox WHERE topic = 'goods.released' AND key = '"
                                        + id
                                        + "'"))
                .isEqualTo(1);
    }

    private void paid(UUID id) {
        kafka.send("duty.paid", id.toString(), "{\"declarationId\": \"" + id + "\"}").join();
    }

    private UUID lodge() {
        var id = draft();
        assertThat(post("trader", "/v1/declarations/" + id + "/lodge")).hasStatusOk();
        return id;
    }

    private void answer(UUID id, String lane, String reasons) {
        send(id, id, lane, reasons);
    }

    private void send(UUID key, UUID id, String lane, String reasons) {
        kafka.send(
                        "risk.assessed",
                        key.toString(),
                        """
                        {"declarationId": "%s", "lane": "%s", "reasons": [%s]}\
                        """
                                .formatted(id, lane, reasons))
                .join();
    }

    private MvcTestResult view(UUID id) {
        return get("trader", "/v1/declarations/" + id);
    }

    private String status(UUID id) {
        return read(view(id), "$.status");
    }

    private Consumer<String, String> consumer(String topic) {
        var consumer = consumers.createConsumer("test-" + UUID.randomUUID(), "");
        consumer.subscribe(List.of(topic));
        return consumer;
    }

    private static List<String> keys(Consumer<String, String> consumer, int atLeast) {
        var keys = new ArrayList<String>();
        await().atMost(SOON)
                .until(() -> {
                    consumer.poll(Duration.ofMillis(200)).forEach(r -> keys.add(r.key()));
                    return keys.size() >= atLeast;
                });
        return keys;
    }
}
