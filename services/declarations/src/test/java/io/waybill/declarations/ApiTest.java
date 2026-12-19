package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.waybill.testtokens.TestTokens;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The whole service against a real database, with only the tariff service faked. */
@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=5")
@AutoConfigureMockMvc
@Import(PostgresConfiguration.class)
abstract class ApiTest {

    static final TestTokens TOKENS = new TestTokens();
    static final FakeTariff TARIFF = new FakeTariff();

    static final String LINE =
            """
            {"goodsCode": "0901.21", "description": "coffee", "origin": "BR", "quantity": 10, "customsValue": 1000}\
            """;

    @Autowired MockMvcTester mvc;
    @Autowired JdbcClient jdbc;

    @DynamicPropertySource
    static void others(DynamicPropertyRegistry registry) {
        registry.add("waybill.tariff.url", TARIFF::url);
        TOKENS.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void startClean() {
        TARIFF.reset();
        jdbc.sql("TRUNCATE outbox, declaration CASCADE").update();
    }

    static String token(String user) {
        return TOKENS.valid(user, user.startsWith("officer") ? "OFFICER" : "TRADER");
    }

    MvcTestResult send(String user, HttpMethod method, String uri, String body) {
        return mvc.method(method)
                .uri(uri)
                .headers(h -> h.setBearerAuth(token(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    MvcTestResult post(String user, String uri) {
        return send(user, HttpMethod.POST, uri, "");
    }

    MvcTestResult get(String user, String uri) {
        return send(user, HttpMethod.GET, uri, "");
    }

    MvcTestResult create(String user, String clientRef) {
        return send(
                user,
                HttpMethod.POST,
                "/v1/declarations",
                """
                {"clientRef": "%s", "lines": [%s]}\
                """
                        .formatted(clientRef, LINE));
    }

    MvcTestResult edit(UUID id, long version, String lines) {
        return mvc.put()
                .uri("/v1/declarations/" + id)
                .headers(h -> h.setBearerAuth(token("trader")))
                .header("If-Match", String.valueOf(version))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\": [" + lines + "]}")
                .exchange();
    }

    UUID draft() {
        return id(create("trader", UUID.randomUUID().toString()));
    }

    /** Waiting for an officer, as if the risk service had answered yellow. */
    UUID lodged() {
        var id = draft();
        assertThat(post("trader", "/v1/declarations/" + id + "/lodge")).hasStatusOk();
        jdbc.sql("UPDATE declaration SET lane = 'YELLOW', risk_reasons = '{}' WHERE id = ?")
                .param(id)
                .update();
        return id;
    }

    UUID underReview() {
        lodged();
        return id(post("officer", "/v1/reviews/next"));
    }

    static UUID id(MvcTestResult result) {
        return UUID.fromString(read(result, "$.id"));
    }

    static <T> T read(MvcTestResult result, String path) {
        try {
            return JsonPath.read(result.getResponse().getContentAsString(), path);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    long count(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    /** Starts every call at the same moment, each on its own thread. */
    static <T> List<T> together(int times, Callable<T> call) throws Exception {
        var start = new CyclicBarrier(times);
        try (var threads = Executors.newFixedThreadPool(times)) {
            List<Future<T>> running = new ArrayList<>();
            for (int i = 0; i < times; i++) {
                running.add(
                        threads.submit(() -> {
                            start.await();
                            return call.call();
                        }));
            }
            List<T> results = new ArrayList<>();
            for (var one : running) {
                results.add(one.get());
            }
            return results;
        }
    }
}
