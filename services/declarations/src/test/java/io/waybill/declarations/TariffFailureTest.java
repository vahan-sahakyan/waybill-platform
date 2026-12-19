package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.annotation.DirtiesContext;

/** Each test starts with a closed circuit breaker, which lives in the application context. */
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class TariffFailureTest extends ApiTest {

    /** The pool has 5 connections. If assessing held one while waiting, the read would hang. */
    @Test
    void aSlowTariffServiceDoesNotBlockAnythingElse() throws Exception {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            ids.add(underReview());
        }
        TARIFF.answersAfter(Duration.ofSeconds(30));

        try (var threads = Executors.newFixedThreadPool(20)) {
            var assessing =
                    ids.stream()
                            .map(id ->
                                    threads.submit(
                                            () -> post("officer", "/v1/reviews/" + id + "/assess")))
                            .toList();
            // more than the 5 connections: nobody holds one while waiting
            await().atMost(Duration.ofSeconds(1)).until(() -> TARIFF.calls() == 20);

            long start = System.nanoTime();
            assertThat(get("trader", "/v1/declarations/" + ids.getFirst())).hasStatusOk();
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofMillis(300));

            for (var one : assessing) {
                assertThat(one.get()).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
            }
        }
        assertThat(count("SELECT count(*) FROM declaration WHERE status = 'UNDER_REVIEW'"))
                .isEqualTo(20);
    }

    @Test
    void afterRepeatedFailuresItStopsAsking() {
        var id = underReview();
        TARIFF.answersWith(500);

        for (int i = 0; i < 12; i++) {
            assertThat(post("officer", "/v1/reviews/" + id + "/assess"))
                    .hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        }

        assertThat(TARIFF.calls()).isEqualTo(5);
    }

    @Test
    void aRefusalIsPassedOnAndDoesNotCountAsAnOutage() {
        var id = underReview();
        TARIFF.answersWith(422);

        for (int i = 0; i < 12; i++) {
            var result = post("officer", "/v1/reviews/" + id + "/assess");
            assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
            assertThat(ApiTest.<List<String>>read(result, "$.unknownGoodsCodes"))
                    .containsExactly("0901.21");
        }

        assertThat(TARIFF.calls()).isEqualTo(12);
    }

    @Test
    void aLaterTariffDoesNotChangeAnAssessedDeclaration() {
        var id = underReview();
        assertThat(post("officer", "/v1/reviews/" + id + "/assess")).hasStatusOk();

        TARIFF.publishes(2);

        var after = get("trader", "/v1/declarations/" + id);
        assertThat(ApiTest.<Integer>read(after, "$.tariffVersion")).isOne();
        assertThat(post("officer", "/v1/reviews/" + id + "/assess")).hasStatus(HttpStatus.CONFLICT);
    }
}
