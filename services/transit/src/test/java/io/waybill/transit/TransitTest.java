package io.waybill.transit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import io.waybill.contracts.TruckPosition;
import io.waybill.testtokens.TestTokens;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(Containers.class)
class TransitTest {

    private static final TestTokens TOKENS = new TestTokens();
    private static final Duration SOON = Duration.ofSeconds(30);

    @Autowired MockMvcTester mvc;
    @Autowired JdbcClient jdbc;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JsonMapper json;
    @Autowired Positions positions;
    @Autowired Trips trips;
    @Autowired Partitions partitions;
    @Autowired MeterRegistry metrics;

    private final Instant start = Instant.now().minusSeconds(3600).truncatedTo(ChronoUnit.MILLIS);

    @DynamicPropertySource
    static void login(DynamicPropertyRegistry registry) {
        TOKENS.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void startClean() {
        jdbc.sql("TRUNCATE position, truck, trip CASCADE").update();
    }

    @Test
    void theSamePositionTwiceIsOneRow() {
        var batch = List.of(onRoute("A", 0), onRoute("A", 1), onRoute("A", 0), onRoute("B", 0));

        positions.save(batch);
        positions.save(batch);

        assertThat(count("SELECT count(*) FROM position")).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM truck")).isEqualTo(2);
    }

    @Test
    void aLatePositionDoesNotTurnTheTruckBack() {
        positions.save(List.of(onRoute("A", 5)));
        positions.save(List.of(onRoute("A", 2)));

        assertThat(count("SELECT count(*) FROM position")).isEqualTo(2);
        assertThat(
                        jdbc.sql("SELECT last_at FROM truck")
                                .query(java.time.OffsetDateTime.class)
                                .single()
                                .toInstant())
                .isEqualTo(start.plus(Duration.ofMinutes(5)));
    }

    @Test
    void twoPositionsOffTheRouteAreOneAlert() {
        var trip = trip("A");

        positions.save(List.of(onRoute("A", 0), offRoute("A", 1)));
        assertThat(openAlerts()).isEmpty();

        // in another batch, and the second one twice
        positions.save(List.of(offRoute("A", 2), offRoute("A", 3)));
        positions.save(List.of(offRoute("A", 2), offRoute("A", 3), offRoute("A", 4)));
        assertThat(openAlerts()).containsExactly("OFF_ROUTE");

        positions.save(List.of(onRoute("A", 5)));
        assertThat(openAlerts()).isEmpty();
        assertThat(JsonPath.<List<String>>read(body(get("/trips/" + trip)), "$.alerts[*].kind"))
                .containsExactly("OFF_ROUTE");
    }

    @Test
    void oneWrongReadingIsNoAlert() {
        trip("A");
        positions.save(List.of(onRoute("A", 0), offRoute("A", 1), onRoute("A", 2)));
        positions.save(List.of(offRoute("A", 3), onRoute("A", 4), offRoute("A", 5)));

        assertThat(count("SELECT count(*) FROM alert")).isZero();
    }

    @Test
    void anOldDetourThatArrivesLateIsNoAlert() {
        trip("A");
        positions.save(List.of(onRoute("A", 10)));
        positions.save(List.of(offRoute("A", 1), offRoute("A", 2), offRoute("A", 3)));

        assertThat(count("SELECT count(*) FROM alert")).isZero();
    }

    @Test
    void theOrderInsideABatchDoesNotMatter() {
        trip("A");
        var batch = new ArrayList<TruckPosition>();
        for (int i = 0; i < 20; i++) {
            batch.add(i < 10 ? onRoute("A", i) : offRoute("A", i));
        }
        Collections.shuffle(batch);

        positions.save(batch);

        assertThat(openAlerts()).containsExactly("OFF_ROUTE");
    }

    @Test
    void aSilentTruckIsReportedOnceUntilItSpeaks() {
        trip("A");
        positions.save(List.of(onRoute("A", 0)));
        assertThat(trips.reportSilent(Duration.ofMinutes(10))).isZero();
        jdbc.sql("UPDATE trip SET started_at = now() - interval '2 hours'").update();

        assertThat(trips.reportSilent(Duration.ofMinutes(10))).isEqualTo(1);
        assertThat(trips.reportSilent(Duration.ofMinutes(10))).isZero();
        assertThat(openAlerts()).containsExactly("SILENT");

        positions.save(List.of(onRoute("A", 59)));
        assertThat(openAlerts()).isEmpty();
    }

    @Test
    void uselessMessagesAreDroppedAndTheRestIsStored() {
        double unreadable = dropped("unreadable");
        double time = dropped("time");
        kafka.send(TruckPosition.TOPIC, "A", "{broken");
        kafka.send(TruckPosition.TOPIC, "A", "{\"truckId\": null}");
        send(new TruckPosition("A", Instant.now().plus(Duration.ofDays(1)), 0, 0));
        send(new TruckPosition("A", Instant.parse("2001-01-01T00:00:00Z"), 0, 0));
        send(onRoute("A", 0));

        await().atMost(SOON).until(() -> count("SELECT count(*) FROM position") == 1);
        assertThat(dropped("unreadable") - unreadable).isEqualTo(2);
        assertThat(dropped("time") - time).isEqualTo(2);
    }

    @Test
    void daysComeAndGo() {
        var later = LocalDate.now(ZoneOffset.UTC).plusDays(30);
        partitions.maintain(later);
        assertThat(count("SELECT count(*) FROM pg_inherits WHERE inhparent = 'position'::regclass"))
                .isEqualTo(10);
        // back to now for the other tests
        partitions.maintain();
        positions.save(List.of(onRoute("A", 0)));
        jdbc
                .sql("SELECT tablename FROM pg_tables WHERE tablename LIKE 'position\\_%'")
                .query(String.class)
                .list()
                .stream()
                .filter(name -> name.compareTo("position_" + compact(later.minusDays(7))) >= 0)
                .forEach(name -> jdbc.sql("DROP TABLE " + name).update());
    }

    @Test
    void aTruckIsOnOneTripAtATime() {
        var first = trip("A");
        assertThat(start("A", "east")).hasStatus(HttpStatus.CONFLICT);
        assertThat(send("officer", HttpMethod.POST, "/trips/" + first + "/end", "")).hasStatusOk();
        assertThat(start("A", "east")).hasStatus(HttpStatus.CREATED);
        assertThat(start("B", "nowhere")).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    void theMapShowsTrucksThatAreOnATrip() {
        var trip = trip("T1");
        trip("T2");
        positions.save(List.of(offRoute("T1", 1), offRoute("T1", 2)));

        var map = body(get("/map"));
        List<String> routes = JsonPath.read(map, "$.routes[*].id");
        assertThat(routes).containsExactly("east", "north");
        List<String> lost = JsonPath.read(map, "$.trucks[?(@.truckId == 'T1')].alerts[*]");
        assertThat(lost).containsExactly("OFF_ROUTE");
        List<Object> unknown = JsonPath.read(map, "$.trucks[?(@.truckId == 'T2')].latitude");
        assertThat(unknown).containsOnlyNulls().hasSize(1);

        send("officer", HttpMethod.POST, "/trips/" + trip + "/end", "");
        List<String> left = JsonPath.read(body(get("/map")), "$.trucks[*].truckId");
        assertThat(left).containsExactly("T2");
    }

    @Test
    void tradersSeeNothing() {
        assertThat(send("trader", HttpMethod.GET, "/alerts", "")).hasStatus(HttpStatus.FORBIDDEN);
    }

    private static String compact(LocalDate day) {
        return day.toString().replace("-", "");
    }

    private TruckPosition onRoute(String truck, int minute) {
        return new TruckPosition(truck, start.plus(Duration.ofMinutes(minute)), 0.4, 0.15);
    }

    private TruckPosition offRoute(String truck, int minute) {
        return new TruckPosition(truck, start.plus(Duration.ofMinutes(minute)), 0.4, 0.5);
    }

    private void send(TruckPosition position) {
        kafka.send(TruckPosition.TOPIC, position.truckId(), json.writeValueAsString(position));
    }

    private double dropped(String why) {
        return metrics.counter("waybill.positions.dropped", "why", why).count();
    }

    private UUID trip(String truck) {
        var started = start(truck, "north");
        assertThat(started).hasStatus(HttpStatus.CREATED);
        return UUID.fromString(JsonPath.read(body(started), "$.id"));
    }

    private MvcTestResult start(String truck, String route) {
        return send(
                "officer",
                HttpMethod.POST,
                "/trips",
                "{\"truckId\": \"%s\", \"route\": \"%s\"}".formatted(truck, route));
    }

    private List<String> openAlerts() {
        return JsonPath.read(body(get("/alerts")), "$[*].kind");
    }

    private MvcTestResult get(String uri) {
        return send("officer", HttpMethod.GET, uri, "");
    }

    private MvcTestResult send(String user, HttpMethod method, String uri, String content) {
        return mvc.method(method)
                .uri("/v1/transit" + uri)
                .headers(h -> h.setBearerAuth(TOKENS.valid(user, user.toUpperCase())))
                .contentType(MediaType.APPLICATION_JSON)
                .content(content)
                .exchange();
    }

    private static String body(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
