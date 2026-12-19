package io.waybill.declarations.tariff;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.waybill.declarations.declaration.Duty;
import io.waybill.declarations.declaration.Line;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Asks the tariff service for duty. Gives up after a timeout; after repeated failures it stops
 * asking for a while, so a dead tariff service costs nothing per request.
 */
@Component
public class TariffClient {

    private final RestClient http;
    private final CircuitBreaker breaker;

    TariffClient(RestClient.Builder builder, TariffProperties properties) {
        var requests =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder()
                                .version(HttpClient.Version.HTTP_1_1)
                                .connectTimeout(properties.connectTimeout())
                                .build());
        requests.setReadTimeout(properties.readTimeout());
        this.http = builder.baseUrl(properties.url().toString()).requestFactory(requests).build();
        this.breaker =
                CircuitBreaker.of(
                        "tariff",
                        CircuitBreakerConfig.custom()
                                .slidingWindowSize(10)
                                .minimumNumberOfCalls(5)
                                .failureRateThreshold(50)
                                .waitDurationInOpenState(Duration.ofSeconds(10))
                                // a refused request is an answer, not an outage
                                .ignoreExceptions(TariffRefusedException.class)
                                .build());
    }

    private record QuoteRequest(LocalDate date, List<QuoteLine> lines) {}

    private record QuoteLine(
            int lineNo, String goodsCode, String origin, BigDecimal customsValue) {}

    private record Quote(long tariffVersion, List<QuotedLine> lines) {}

    private record QuotedLine(int lineNo, BigDecimal ratePercent, BigDecimal dutyAmount) {}

    public Duty duty(LocalDate date, List<Line> lines) {
        var request =
                new QuoteRequest(
                        date,
                        IntStream.range(0, lines.size())
                                .mapToObj(i -> toQuoteLine(i + 1, lines.get(i)))
                                .toList());
        try {
            var quote = breaker.executeSupplier(() -> ask(request));
            return new Duty(
                    quote.tariffVersion(),
                    quote.lines().stream()
                            .map(l -> new Duty.Line(l.ratePercent(), l.dutyAmount()))
                            .toList());
        } catch (CallNotPermittedException | RestClientException e) {
            throw new TariffUnavailableException(e);
        }
    }

    private Quote ask(QuoteRequest request) {
        try {
            return http.post().uri("/v1/duty-quotes").body(request).retrieve().body(Quote.class);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.UNPROCESSABLE_CONTENT) {
                throw new TariffRefusedException(e.getResponseBodyAs(ProblemDetail.class));
            }
            throw e;
        }
    }

    private static QuoteLine toQuoteLine(int lineNo, Line line) {
        return new QuoteLine(lineNo, line.goodsCode(), line.origin(), line.customsValue());
    }
}
