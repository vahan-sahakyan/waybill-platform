package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;

/** The names that alerts and the dashboard rely on. */
@AutoConfigureMetrics
class MetricsTest extends ApiTest {

    @Test
    void showsHowLongEventsHaveBeenWaiting() {
        jdbc.sql(
                        """
                        INSERT INTO outbox (topic, key, payload, created_at)
                        VALUES ('t', 'k', '{}', now() - interval '90 seconds')
                        """)
                .update();
        lodged();
        jdbc.sql("UPDATE search_queue SET queued_at = now() - interval '70 seconds'").update();

        var metrics = scrape();

        assertThat(value(metrics, "waybill_outbox_age_seconds")).isBetween(90.0, 120.0);
        assertThat(value(metrics, "waybill_search_queue_age_seconds")).isBetween(70.0, 100.0);
        assertThat(metrics)
                .contains("http_server_requests_seconds_bucket{")
                .contains("hikaricp_connections_pending{");
    }

    @Test
    void nothingIsWaiting() {
        assertThat(value(scrape(), "waybill_outbox_age_seconds")).isZero();
    }

    private String scrape() {
        var response = mvc.get().uri("/actuator/prometheus").exchange();
        assertThat(response).hasStatusOk();
        try {
            return response.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double value(String metrics, String name) {
        return metrics.lines()
                .filter(line -> line.startsWith(name))
                .map(line -> line.substring(line.lastIndexOf(' ')))
                .mapToDouble(Double::parseDouble)
                .findFirst()
                .orElseThrow();
    }
}
