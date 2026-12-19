package io.waybill.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.waybill.testtokens.TestTokens;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The gateway over real HTTP, with one fake service behind both routes. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.http.clients.read-timeout=500ms",
            "waybill.rate-limit.burst=5",
            "waybill.rate-limit.per-second=1"
        })
class GatewayTest {

    static final TestTokens TOKENS = new TestTokens();
    static final HttpServer SERVICE = service();
    static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort int port;

    @DynamicPropertySource
    static void others(DynamicPropertyRegistry registry) {
        TOKENS.properties().forEach((name, value) -> registry.add(name, () -> value));
        registry.add(
                "waybill.routes.declarations",
                () -> "http://localhost:" + SERVICE.getAddress().getPort());
        // nothing listens there
        registry.add("waybill.routes.payments", () -> "http://localhost:1");
        registry.add("waybill.routes.transit", () -> "http://localhost:1");
        registry.add("waybill.routes.notices", () -> "http://localhost:1");
    }

    /** Answers with what it got: method, path, token and body. */
    private static HttpServer service() {
        try {
            var server =
                    HttpServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext(
                    "/",
                    exchange -> {
                        var path = exchange.getRequestURI().toString();
                        if (path.endsWith("/slow")) {
                            try {
                                Thread.sleep(2000);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        var body = new String(exchange.getRequestBody().readAllBytes());
                        var answer =
                                String.join(
                                                " ",
                                                exchange.getRequestMethod(),
                                                path,
                                                exchange.getRequestHeaders()
                                                        .getFirst("Authorization"),
                                                body)
                                        .getBytes();
                        exchange.getResponseHeaders().add("ETag", "\"7\"");
                        exchange.sendResponseHeaders(
                                path.endsWith("/conflict") ? 409 : 200, answer.length);
                        exchange.getResponseBody().write(answer);
                        exchange.close();
                    });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpResponse<String> send(String method, String path, String token, String body)
            throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(request.build(), BodyHandlers.ofString());
    }

    private static String newUser() {
        return TOKENS.valid("user-" + UUID.randomUUID(), "TRADER");
    }

    @Test
    void passesARequestAndItsAnswerThrough() throws Exception {
        var token = newUser();
        var answer = send("POST", "/v1/declarations/1/lodge?a=b", token, "body");
        assertThat(answer.statusCode()).isEqualTo(200);
        assertThat(answer.body())
                .isEqualTo("POST /v1/declarations/1/lodge?a=b Bearer " + token + " body");
        assertThat(answer.headers().firstValue("ETag")).contains("\"7\"");
        assertThat(send("POST", "/v1/reviews/conflict", token, "").statusCode()).isEqualTo(409);
    }

    @Test
    void refusesBadTokens() throws Exception {
        for (var token :
                new String[] {
                    null,
                    TOKENS.expired("trader", "TRADER"),
                    TOKENS.forAnotherAudience("trader", "TRADER"),
                    TOKENS.fromAnotherIssuer("trader", "TRADER"),
                    TOKENS.forged("trader", "TRADER")
                }) {
            assertThat(send("GET", "/v1/declarations", token, "").statusCode()).isEqualTo(401);
        }
    }

    @Test
    void hidesWhatHasNoRoute() throws Exception {
        assertThat(send("GET", "/v1/duty-quotes", newUser(), "").statusCode()).isEqualTo(404);
        assertThat(send("GET", "/actuator/env", newUser(), "").statusCode()).isEqualTo(403);
    }

    @Test
    void aGreedyUserDoesNotSlowDownTheOthers() throws Exception {
        var greedy = newUser();
        List<Integer> codes = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            codes.add(send("GET", "/v1/declarations", greedy, "").statusCode());
        }
        assertThat(codes.subList(0, 5)).containsOnly(200);
        assertThat(codes).contains(429);
        assertThat(send("GET", "/v1/declarations", newUser(), "").statusCode()).isEqualTo(200);
    }

    @Test
    void saysWhetherTheRequestMayHaveArrived() throws Exception {
        assertThat(send("GET", "/v1/declarations/slow", newUser(), "").statusCode()).isEqualTo(504);
        // the bank needs no token, and payments is down
        assertThat(send("POST", "/v1/bank/payments", null, "{}").statusCode()).isEqualTo(503);
    }
}
