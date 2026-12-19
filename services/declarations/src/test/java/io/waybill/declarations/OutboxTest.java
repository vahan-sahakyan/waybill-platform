package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.waybill.messaging.Outbox;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.IllegalTransactionStateException;

/** There is no Kafka here: lodging must work without it. */
class OutboxTest extends ApiTest {

    @Autowired Outbox outbox;

    @Test
    void lodgingSavesItsEventWithoutKafka() {
        var id = draft();

        assertThat(post("trader", "/v1/declarations/" + id + "/lodge")).hasStatusOk();

        var payload = jdbc.sql("SELECT payload FROM outbox").query(String.class).single();
        assertThat(payload).contains(id.toString(), "0901.21", "\"totalValue\":1000");
    }

    @Test
    void lodgingFiveTimesAtOnceSavesOneEvent() throws Exception {
        var id = draft();
        together(5, () -> post("trader", "/v1/declarations/" + id + "/lodge"));
        assertThat(count("SELECT count(*) FROM outbox")).isOne();
    }

    @Test
    void assessingSavesTheDuty() {
        var id = underReview();
        assertThat(post("officer", "/v1/reviews/" + id + "/assess")).hasStatusOk();

        var payload =
                jdbc.sql("SELECT payload FROM outbox WHERE topic = 'declaration.assessed'")
                        .query(String.class)
                        .single();
        assertThat(payload).contains(id.toString(), "\"totalDuty\":50");
    }

    @Test
    void aRefusedMoveSavesNoEvent() {
        var id = draft();
        assertThat(post("trader", "/v1/declarations/" + id + "/cancel")).hasStatusOk();
        assertThat(post("trader", "/v1/declarations/" + id + "/lodge"))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(count("SELECT count(*) FROM outbox")).isZero();
    }

    @Test
    void refusesAnEventWithoutATransaction() {
        assertThatThrownBy(() -> outbox.add("topic", "key", "event"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
