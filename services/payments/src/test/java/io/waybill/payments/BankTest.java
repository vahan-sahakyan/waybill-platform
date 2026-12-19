package io.waybill.payments;

import static org.assertj.core.api.Assertions.assertThat;

import io.waybill.contracts.DeclarationAssessed;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresConfiguration.class)
class BankTest {

    private static final String DAY = "2026-03-15";
    private static final Instant NOON = Instant.parse(DAY + "T12:00:00Z");

    @Autowired MockMvcTester mvc;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired BankSignature signature;
    @Autowired Payments payments;

    @BeforeEach
    void startClean() {
        jdbc.sql("TRUNCATE due, bank_payment, outbox").update();
    }

    @Test
    void theSamePaymentTwiceCountsOnce() {
        var id = owed("100");
        var half = payment("ref-1", id, "50");

        assertThat(callback(half)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(callback(half)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(paidEvents()).isZero();

        assertThat(callback(payment("ref-2", id, "50"))).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(paidEvents()).isOne();
    }

    @Test
    void theBankCanBeFasterThanOurOwnEvent() {
        var id = UUID.randomUUID();
        assertThat(callback(payment("ref-1", id, "100"))).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(paidEvents()).isZero();

        payments.owe(new DeclarationAssessed(id, "trader", new BigDecimal("100")));

        assertThat(paidEvents()).isOne();
    }

    // without the lock both see an unfinished sum and nobody sends the event
    @RepeatedTest(20)
    void twoHalvesAtTheSameMomentArePaid() throws Exception {
        var id = owed("100");
        atOnce(
                List.of(
                        () -> callback(payment("ref-1", id, "50")),
                        () -> callback(payment("ref-2", id, "50"))));
        assertThat(paidEvents()).isOne();
    }

    @RepeatedTest(20)
    void thePaymentAndOurEventAtTheSameMomentArePaid() throws Exception {
        var id = UUID.randomUUID();
        atOnce(
                List.of(
                        () -> callback(payment("ref-1", id, "100")),
                        () -> {
                            payments.owe(
                                    new DeclarationAssessed(id, "trader", new BigDecimal("100")));
                            return null;
                        }));
        assertThat(paidEvents()).isOne();
    }

    @Test
    void nothingToPayIsPaidAtOnce() {
        owed("0");
        assertThat(paidEvents()).isOne();
    }

    @Test
    void oneReferenceForTwoPaymentsIsRefused() {
        var id = owed("100");
        callback(payment("ref-1", id, "50"));
        assertThat(callback(payment("ref-1", id, "100"))).hasStatus(HttpStatus.CONFLICT);
        assertThat(paidEvents()).isZero();
    }

    @Test
    void refusesWhatTheBankDidNotSign() {
        var body = bytes(payment("ref-1", owed("100"), "100"));
        var changed = bytes(payment("ref-1", UUID.randomUUID(), "100"));
        long now = Instant.now().getEpochSecond();
        long old = now - 600;

        assertThat(send("/payments", "wrong", now, body)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(send("/payments", signature.sign(now, body), now, changed))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(send("/payments", signature.sign(old, body), old, body))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(jdbc.sql("SELECT count(*) FROM bank_payment").query(Long.class).single())
                .isZero();
    }

    @Test
    void refusesABrokenBody() {
        assertThat(signed("/payments", "{".getBytes(StandardCharsets.UTF_8)))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(callback(payment("ref-1", UUID.randomUUID(), "-1")))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void theStatementFillsGapsAndReportsDifferences() {
        var lost = payment("lost", owed("100"), "100");
        var changed = payment("changed", owed("100"), "100");
        var ghost = payment("ghost", owed("100"), "100");
        var stray = payment("stray", UUID.randomUUID(), "100");
        var tooMuch = payment("too-much", owed("100"), "101");
        List.of(changed, ghost, stray, tooMuch).forEach(this::callback);

        var statement =
                List.of(lost, payment("changed", changed.declarationId(), "99"), stray, tooMuch);
        var first = statement(statement);
        var second = statement(statement);

        var expected =
                """
                {"day": "2026-03-15", "lines": 4, "recovered": ["lost"], "different": ["changed"],
                 "unknownToBank": ["ghost"], "nothingOwed": ["stray"], "overpaid": ["too-much"]}
                """;
        assertThat(first).hasStatusOk().bodyJson().isStrictlyEqualTo(expected);
        assertThat(second).hasStatusOk().bodyJson().isStrictlyEqualTo(expected);
        assertThat(paidEvents()).isEqualTo(4);
    }

    /**
     * 1,000 payments from a bank that splits them, repeats them, loses them, and sends them in any
     * order, some before we know what is owed.
     */
    @Test
    void aFaultyBankStillPaysEveryDeclarationOnce() throws Exception {
        var random = new Random(1);
        var statement = new ArrayList<BankPayment>();
        var calls = new ArrayList<Callable<Object>>();
        for (int i = 0; i < 1_000; i++) {
            var id = UUID.randomUUID();
            calls.add(() -> {
                payments.owe(new DeclarationAssessed(id, "trader", new BigDecimal("100")));
                return null;
            });
            int parts = 1 + random.nextInt(2);
            for (int part = 0; part < parts; part++) {
                var payment = payment("ref-" + i + "-" + part, id, parts == 1 ? "100" : "50");
                statement.add(payment);
                // 0 is lost, 2 and 3 are repeated
                int times = random.nextInt(4);
                for (int n = 0; n < times; n++) {
                    calls.add(() -> callback(payment));
                }
            }
        }
        Collections.shuffle(calls, random);
        atOnce(calls);
        assertThat(paidEvents()).isBetween(1L, 999L);

        assertThat(statement(statement)).hasStatusOk();

        assertThat(
                        jdbc.sql("SELECT count(*) FROM due WHERE paid_at IS NOT NULL")
                                .query(Long.class)
                                .single())
                .isEqualTo(1_000);
        assertThat(paidEvents()).isEqualTo(1_000);
        assertThat(jdbc.sql("SELECT count(DISTINCT key) FROM outbox").query(Long.class).single())
                .isEqualTo(1_000);
    }

    private UUID owed(String amount) {
        var id = UUID.randomUUID();
        payments.owe(new DeclarationAssessed(id, "trader", new BigDecimal(amount)));
        return id;
    }

    private static BankPayment payment(String ref, UUID id, String amount) {
        return new BankPayment(ref, id, new BigDecimal(amount), NOON);
    }

    private MvcTestResult callback(BankPayment payment) {
        return signed("/payments", bytes(payment));
    }

    private MvcTestResult statement(List<BankPayment> lines) {
        return signed("/statements/" + DAY, bytes(lines));
    }

    private MvcTestResult signed(String path, byte[] body) {
        long now = Instant.now().getEpochSecond();
        return send(path, signature.sign(now, body), now, body);
    }

    private MvcTestResult send(String path, String signed, long timestamp, byte[] body) {
        return mvc.post()
                .uri("/v1/bank" + path)
                .header(BankSignature.SIGNATURE, signed)
                .header(BankSignature.TIMESTAMP, timestamp)
                .contentType("application/json")
                .content(body)
                .exchange();
    }

    private byte[] bytes(Object value) {
        return json.writeValueAsBytes(value);
    }

    private long paidEvents() {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE topic = 'duty.paid'")
                .query(Long.class)
                .single();
    }

    private static void atOnce(List<Callable<Object>> calls) throws Exception {
        try (var threads = Executors.newFixedThreadPool(20)) {
            for (var result : threads.invokeAll(calls)) {
                result.get();
            }
        }
    }
}
