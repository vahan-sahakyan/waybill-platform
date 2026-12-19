package io.waybill.tariff.rateimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(
        properties = {"waybill.rate-import.enabled=true", "spring.main.web-application-type=none"})
@Testcontainers
class RateImportTest {

    private static final LocalDate NEXT_YEAR = LocalDate.now().plusYears(1);

    @Container @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine");

    @Container
    static final OracleContainer ORACLE =
            new OracleContainer("gvenzl/oracle-free:23-slim-faststart")
                    .withInitScript("old-system.sql");

    @Autowired RateImport rateImport;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;

    @Autowired
    @Qualifier("oracle")
    DataSource oracle;

    private JdbcTemplate old;

    @DynamicPropertySource
    static void oldSystem(DynamicPropertyRegistry registry) {
        registry.add("waybill.rate-import.oracle.jdbc-url", ORACLE::getJdbcUrl);
        registry.add("waybill.rate-import.oracle.username", ORACLE::getUsername);
        registry.add("waybill.rate-import.oracle.password", ORACLE::getPassword);
    }

    @BeforeEach
    void startClean() {
        old = new JdbcTemplate(oracle);
        old.execute("TRUNCATE TABLE TARIFF_RATES");
        jdbc.sql(
                        """
                        TRUNCATE tariff_rate, tariff_version, rejected_rate, batch_job_instance CASCADE
                        """)
                .update();
        jdbc.sql("ALTER TABLE tariff_rate DROP CONSTRAINT IF EXISTS broken").update();
    }

    @Test
    void bringsANewTariffOver() throws Exception {
        rows(1, 1_200, NEXT_YEAR);

        run();

        assertThat(published()).containsExactly(NEXT_YEAR);
        assertThat(count("tariff_rate")).isEqualTo(1_200);
        assertThat(
                        jdbc.sql(
                                        "SELECT rate_percent FROM tariff_rate WHERE goods_code = '0000.07'")
                                .query(java.math.BigDecimal.class)
                                .single())
                .isEqualByComparingTo("7.5");
    }

    @Test
    void whatIsInForceStaysAsItIs() throws Exception {
        rows(1, 10, LocalDate.now().minusDays(1));
        run();
        assertThat(published()).isEmpty();
    }

    @Test
    void aSecondNightHasNothingToDo() throws Exception {
        rows(1, 10, NEXT_YEAR);
        run();
        run();
        assertThat(count("batch_job_execution")).isEqualTo(1);
    }

    @Test
    void badRowsAreSetAside() throws Exception {
        rows(1, 998, NEXT_YEAR);
        row(2_001, "0000xx", "**", "5", NEXT_YEAR);
        // the same as row 7
        row(2_002, "000007", "**", "5", NEXT_YEAR);

        run();

        assertThat(published()).containsExactly(NEXT_YEAR);
        assertThat(count("tariff_rate")).isEqualTo(998);
        assertThat(rejected())
                .containsExactly(
                        "2001 goods code is not six digits", "2002 same goods and origin twice");
    }

    @Test
    void tooManyBadRowsAndNothingIsPublishedUntilTheyAreCorrected() throws Exception {
        rows(1, 90, NEXT_YEAR);
        for (int id = 91; id <= 100; id++) {
            row(id, "0000%02d".formatted(id), "**", "free", NEXT_YEAR);
        }

        assertFails();
        assertThat(published()).isEmpty();
        // all of them at once, not one per night
        assertThat(rejected()).hasSize(10);

        old.update("UPDATE TARIFF_RATES SET RATE = '5' WHERE RATE = 'free'");
        run();
        assertThat(published()).containsExactly(NEXT_YEAR);
        assertThat(count("tariff_rate")).isEqualTo(100);
        assertThat(rejected()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void goesOnWhereItStopped(boolean killed) throws Exception {
        rows(1, 1_700, NEXT_YEAR);
        // in the third chunk
        jdbc.sql("ALTER TABLE tariff_rate ADD CONSTRAINT broken CHECK (goods_code <> '0012.00')")
                .update();
        assertFails();
        assertThat(count("tariff_rate")).isEqualTo(1_000);
        assertThat(published()).isEmpty();
        if (killed) {
            // what is left behind when nobody could write down that it failed
            jdbc.sql("UPDATE batch_job_execution SET status = 'STARTED', end_time = NULL").update();
            jdbc.sql("UPDATE batch_step_execution SET status = 'STARTED', end_time = NULL")
                    .update();
        }
        jdbc.sql("ALTER TABLE tariff_rate DROP CONSTRAINT broken").update();

        run();

        assertThat(published()).containsExactly(NEXT_YEAR);
        assertThat(count("tariff_rate")).isEqualTo(1_700);
        assertThat(
                        jdbc.sql(
                                        """
                                        SELECT read_count FROM batch_step_execution
                                        WHERE step_name = 'copy' ORDER BY step_execution_id DESC LIMIT 1
                                        """)
                                .query(Long.class)
                                .single())
                .isEqualTo(700);
    }

    @Test
    void onlyOneAtATime() throws Exception {
        rows(1, 10, NEXT_YEAR);
        try (var other = dataSource.getConnection();
                var statement = other.createStatement()) {
            statement.execute("SELECT pg_advisory_lock(4201)");
            assertThatIllegalStateException()
                    .isThrownBy(this::run)
                    .withMessageContaining("Another import");
            statement.execute("SELECT pg_advisory_unlock(4201)");
        }
        assertThat(published()).isEmpty();
    }

    private void run() throws Exception {
        rateImport.run(new DefaultApplicationArguments());
    }

    private void assertFails() {
        assertThatIllegalStateException()
                .isThrownBy(this::run)
                .withMessageContaining(NEXT_YEAR.toString());
    }

    private void rows(int from, int to, LocalDate validFrom) {
        old.update(
                """
                INSERT INTO TARIFF_RATES
                SELECT LEVEL + ?, LPAD(LEVEL + ?, 6, '0'), '**', '7,5', ?
                FROM DUAL CONNECT BY LEVEL <= ?
                """,
                from - 1,
                from - 1,
                Date.valueOf(validFrom),
                to - from + 1);
    }

    private void row(long id, String code, String origin, String rate, LocalDate validFrom) {
        old.update(
                "INSERT INTO TARIFF_RATES VALUES (?, ?, ?, ?, ?)",
                id,
                code,
                origin,
                rate,
                Date.valueOf(validFrom));
    }

    private List<LocalDate> published() {
        return jdbc.sql("SELECT valid_from FROM tariff_version WHERE published_at IS NOT NULL")
                .query(LocalDate.class)
                .list();
    }

    private List<String> rejected() {
        return jdbc.sql("SELECT old_id || ' ' || reason FROM rejected_rate ORDER BY old_id")
                .query(String.class)
                .list();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
