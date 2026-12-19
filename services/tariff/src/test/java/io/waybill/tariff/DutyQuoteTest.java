package io.waybill.tariff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresConfiguration.class)
class DutyQuoteTest {

    @Autowired MockMvcTester mvc;
    @Autowired JdbcClient jdbc;
    @Autowired HikariDataSource pool;

    long january;
    long march;

    @BeforeEach
    void tariffs() {
        jdbc.sql("TRUNCATE tariff_rate, tariff_version").update();
        january = version("2026-01-01", true);
        rate(january, "0901.21", null, "5");
        march = version("2026-03-01", true);
        rate(march, "0901.21", null, "10");
        rate(march, "0901.21", "BR", "7.5");
        rate(march, "8471.30", null, "2.5");
    }

    @Test
    void usesTheRateForTheOrigin() {
        assertThat(quote("2026-03-15", line(1, "0901.21", "BR", "1000.00")))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo(
                        """
                        {"tariffVersion": %d, "lines": [{"lineNo": 1, "ratePercent": 7.5, "dutyAmount": 75.00}]}
                        """
                                .formatted(march));
    }

    @Test
    void fallsBackToTheRateForAnyOrigin() {
        assertThat(quote("2026-03-15", line(1, "0901.21", "ET", "1000.00")))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo(
                        """
                        {"lines": [{"lineNo": 1, "ratePercent": 10, "dutyAmount": 100.00}]}
                        """);
    }

    @ParameterizedTest
    @CsvSource({"2026-02-28, 5, 50.00", "2026-03-01, 10, 100.00"})
    void usesTheTariffInForceOnTheDate(String date, String rate, String duty) {
        assertThat(quote(date, line(1, "0901.21", "ET", "1000.00")))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo(
                        """
                        {"lines": [{"lineNo": 1, "ratePercent": %s, "dutyAmount": %s}]}
                        """
                                .formatted(rate, duty));
    }

    @Test
    void ignoresAnUnpublishedTariff() {
        var draft = version("2026-03-10", false);
        rate(draft, "0901.21", null, "99");

        assertThat(quote("2026-03-15", line(1, "0901.21", "ET", "1000.00")))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo(
                        """
                        {"tariffVersion": %d, "lines": [{"lineNo": 1, "ratePercent": 10}]}
                        """
                                .formatted(march));
    }

    // 9.80 x 2.5% is exactly 0.245
    @Test
    void roundsHalfUpPerLine() {
        assertThat(
                        quote(
                                "2026-03-15",
                                line(1, "8471.30", "CN", "9.80"),
                                line(2, "8471.30", "CN", "9.80")))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo(
                        """
                        {"lines": [{"lineNo": 1, "dutyAmount": 0.25}, {"lineNo": 2, "dutyAmount": 0.25}]}
                        """);
    }

    @Test
    void reportsEveryUnknownGoodsCode() {
        var result =
                quote(
                        "2026-03-15",
                        line(1, "0000.01", "BR", "10"),
                        line(2, "0901.21", "BR", "10"),
                        line(3, "0000.02", "BR", "10"));

        assertProblem(result, HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.unknownGoodsCodes")
                .asArray()
                .containsExactlyInAnyOrder("0000.01", "0000.02");
    }

    @Test
    void refusesADateBeforeTheFirstTariff() {
        assertProblem(
                quote("2025-12-31", line(1, "0901.21", "BR", "10")),
                HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                """
                {"date": "2026-03-15", "lines": []}\
                """,
                """
                {"lines": [{"lineNo": 1, "goodsCode": "0901.21", "origin": "BR", "customsValue": 10}]}\
                """,
                """
                {"date": "2026-03-15", "lines": [{"lineNo": 1, "origin": "BR", "customsValue": 10}]}\
                """,
                """
                {"date": "2026-03-15", "lines": [{"lineNo": 1, "goodsCode": "0901.21", "origin": "BR", "customsValue": -1}]}\
                """
            })
    void refusesAnInvalidRequest(String body) {
        assertProblem(post(body), HttpStatus.BAD_REQUEST);
    }

    @Test
    void returnsItsConnectionsToThePool() {
        int before = pool.getHikariPoolMXBean().getActiveConnections();

        assertThat(quote("2026-03-15", line(1, "0901.21", "BR", "10"))).hasStatusOk();

        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isEqualTo(before);
    }

    @Test
    void theDatabaseRefusesASecondRateForAnyOrigin() {
        assertThatThrownBy(() -> rate(march, "0901.21", null, "12"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    private void assertProblem(MvcTestResult result, HttpStatus status) {
        assertThat(result)
                .hasStatus(status)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private MvcTestResult quote(String date, String... lines) {
        return post(
                """
                {"date": "%s", "lines": [%s]}\
                """
                        .formatted(date, String.join(",", lines)));
    }

    private MvcTestResult post(String body) {
        return mvc.post()
                .uri("/v1/duty-quotes")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private static String line(int no, String goodsCode, String origin, String value) {
        return """
        {"lineNo": %d, "goodsCode": "%s", "origin": "%s", "customsValue": %s}\
        """
                .formatted(no, goodsCode, origin, value);
    }

    private long version(String validFrom, boolean published) {
        return jdbc.sql(
                        """
                        INSERT INTO tariff_version (valid_from, published_at)
                        VALUES (CAST(? AS date), CASE WHEN ? THEN now() END) RETURNING id
                        """)
                .params(validFrom, published)
                .query(Long.class)
                .single();
    }

    private void rate(long version, String goodsCode, String origin, String percent) {
        jdbc.sql(
                        """
                        INSERT INTO tariff_rate (version_id, goods_code, origin, rate_percent)
                        VALUES (:version, :code, CAST(:origin AS varchar), CAST(:percent AS numeric))
                        """)
                .param("version", version)
                .param("code", goodsCode)
                .param("origin", origin)
                .param("percent", percent)
                .update();
    }
}
