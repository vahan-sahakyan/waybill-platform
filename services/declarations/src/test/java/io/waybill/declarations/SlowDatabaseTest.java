package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Every query hangs on a lock, and the pool has 5 connections. */
@TestPropertySource(
        properties = {
            "spring.datasource.hikari.connection-timeout=500",
            "spring.datasource.hikari.data-source-properties.options=-c statement_timeout=2000"
        })
class SlowDatabaseTest extends ApiTest {

    @Autowired PostgreSQLContainer postgres;

    @Test
    void refusesQuicklyAndRecovers() throws Exception {
        draft();
        try (var blocker = lockedTable()) {
            long start = System.nanoTime();
            var answers = together(15, () -> get("trader", "/v1/declarations"));
            var took = Duration.ofNanos(System.nanoTime() - start);

            assertThat(answers)
                    .allSatisfy(answer -> {
                        assertThat(answer).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(answer).headers().containsHeader("Retry-After");
                    });
            assertThat(took).isLessThan(Duration.ofSeconds(6));
            assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatusOk();
        }
        assertThat(get("trader", "/v1/declarations")).hasStatusOk();
    }

    // not from the pool, or it would be one of the five
    private Connection lockedTable() throws SQLException {
        var connection =
                DriverManager.getConnection(
                        postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        connection.setAutoCommit(false);
        try (var statement = connection.createStatement()) {
            statement.execute("LOCK TABLE declaration IN ACCESS EXCLUSIVE MODE");
        }
        return connection;
    }
}
