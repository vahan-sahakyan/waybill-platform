package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresConfiguration.class)
class DeclarationsApplicationTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void readyOnceTheDatabaseAnswers() {
        assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatusOk();
    }
}
