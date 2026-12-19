package io.waybill.declarations;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** A tariff service that can be told to be slow, broken or to refuse. Duty is always 50.00. */
class FakeTariff {

    private final HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();

    private volatile Duration delay = Duration.ZERO;
    private volatile int status = 200;
    private volatile long version = 1;

    FakeTariff() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext(
                "/v1/duty-quotes",
                exchange -> {
                    calls.incrementAndGet();
                    exchange.getRequestBody().readAllBytes();
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    byte[] body = body().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders()
                            .set(
                                    "Content-Type",
                                    status == 200
                                            ? "application/json"
                                            : "application/problem+json");
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                });
        server.start();
    }

    private String body() {
        return switch (status) {
            case 200 ->
                    """
                    {"tariffVersion": %d, "lines": [{"lineNo": 1, "ratePercent": 5, "dutyAmount": 50.00}]}\
                    """
                            .formatted(version);
            case 422 ->
                    """
                    {"status": 422, "detail": "No duty rate for some goods codes", "unknownGoodsCodes": ["0901.21"]}\
                    """;
            default -> "{}";
        };
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    void reset() {
        delay = Duration.ZERO;
        status = 200;
        version = 1;
        calls.set(0);
    }

    void answersAfter(Duration delay) {
        this.delay = delay;
    }

    void answersWith(int status) {
        this.status = status;
    }

    void publishes(long version) {
        this.version = version;
    }

    int calls() {
        return calls.get();
    }
}
