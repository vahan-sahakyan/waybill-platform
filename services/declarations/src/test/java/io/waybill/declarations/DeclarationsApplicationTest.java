package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

@SpringBootTest(
        properties = {
            "spring.datasource.hikari.maximum-pool-size=1",
            "spring.datasource.hikari.connection-timeout=500"
        })
@AutoConfigureMockMvc
@Import(PostgresConfiguration.class)
class DeclarationsApplicationTest {

    @Autowired MockMvcTester mvc;
    @Autowired DataSource dataSource;

    // a readiness check that needs a connection would take every busy instance out at once
    @Test
    void staysReadyWhenThePoolIsExhausted() throws SQLException {
        try (var onlyConnection = dataSource.getConnection()) {
            assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatusOk();
        }
    }
}
