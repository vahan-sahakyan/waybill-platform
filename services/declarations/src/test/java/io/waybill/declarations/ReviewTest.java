package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;

class ReviewTest extends ApiTest {

    @Autowired TransactionTemplate transactions;

    private static final String REJECT = "{\"reason\": \"wrong code\"}";

    @Test
    void everyMoveIsInTheAuditTrail() {
        var id = underReview();
        assertThat(post("officer", "/v1/reviews/" + id + "/assess")).hasStatusOk();

        var after = get("trader", "/v1/declarations/" + id);
        assertThat(ApiTest.<List<String>>read(after, "$.history[*].to"))
                .containsExactly("DRAFT", "LODGED", "UNDER_REVIEW", "ASSESSED");
        assertThat(ApiTest.<List<String>>read(after, "$.history[*].actor"))
                .containsExactly("trader", "trader", "officer", "officer");
        assertThat(ApiTest.<Double>read(after, "$.totalDuty")).isEqualTo(50);
    }

    @Test
    void lodgingTwiceAtOnceMovesItOnce() throws Exception {
        var id = draft();

        var statuses =
                together(
                        5,
                        () ->
                                post("trader", "/v1/declarations/" + id + "/lodge")
                                        .getResponse()
                                        .getStatus());

        assertThat(statuses).containsOnlyOnce(200).containsOnly(200, 409);
        assertThat(count("SELECT count(*) FROM declaration_event WHERE to_status = 'LODGED'"))
                .isOne();
    }

    @Test
    void twentyOfficersNeverGetTheSameDeclaration() throws Exception {
        for (int i = 0; i < 10; i++) {
            lodged();
        }

        var results = together(20, () -> post("officer", "/v1/reviews/next"));

        var taken =
                results.stream()
                        .filter(r -> r.getResponse().getStatus() == 200)
                        .map(ApiTest::id)
                        .toList();
        assertThat(taken).hasSize(10).doesNotHaveDuplicates();
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 204)).hasSize(10);
    }

    @Test
    void aDeclarationSomebodyIsTakingIsSkippedNotWaitedFor() {
        var first = lodged();
        var second = lodged();

        var taken =
                transactions.execute(tx -> {
                    jdbc.sql("SELECT id FROM declaration WHERE id = ? FOR UPDATE")
                            .param(first)
                            .query(UUID.class)
                            .single();
                    // on another thread, or it would join this transaction
                    return CompletableFuture.supplyAsync(() -> post("officer", "/v1/reviews/next"))
                            .join();
                });

        assertThat(id(taken)).isEqualTo(second);
    }

    @Test
    void theOldestWaitsFirst() {
        var first = lodged();
        lodged();
        assertThat(id(post("officer", "/v1/reviews/next"))).isEqualTo(first);
    }

    @Test
    void onlyTheOfficerWhoTookItDecides() {
        var id = underReview();
        assertThat(post("officer2", "/v1/reviews/" + id + "/assess"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(reject("officer2", id)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(reject("officer", id)).hasStatusOk();
    }

    @Test
    void illegalMovesAreRefusedAndLeaveNoTrace() {
        var id = underReview();
        assertThat(reject("officer", id)).hasStatusOk();
        long moves = count("SELECT count(*) FROM declaration_event");

        assertThat(post("trader", "/v1/declarations/" + id + "/lodge"))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(post("trader", "/v1/declarations/" + id + "/cancel"))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(post("officer", "/v1/reviews/" + id + "/assess")).hasStatus(HttpStatus.CONFLICT);
        assertThat(count("SELECT count(*) FROM declaration_event")).isEqualTo(moves);
    }

    private org.springframework.test.web.servlet.assertj.MvcTestResult reject(
            String officer, UUID id) {
        return send(officer, HttpMethod.POST, "/v1/reviews/" + id + "/reject", REJECT);
    }
}
