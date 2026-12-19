package io.waybill.notices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import io.waybill.contracts.DeclarationAssessed;
import io.waybill.contracts.GoodsReleased;
import io.waybill.testtokens.TestTokens;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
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
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {"waybill.notices.retry-after=1s", "waybill.notices.attempts=3"})
@AutoConfigureMockMvc
@Import(Containers.class)
class NoticesTest {

    private static final TestTokens TOKENS = new TestTokens();
    private static final Duration SOON = Duration.ofSeconds(30);
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final GenericContainer<?> S3 =
            new GenericContainer<>("versity/versitygw:v1.12.0")
                    .withEnv("ROOT_ACCESS_KEY", "test")
                    .withEnv("ROOT_SECRET_KEY", "test")
                    .withCreateContainerCmdModifier(c -> c.withEntrypoint("sh", "-c"))
                    // an array: a single string would be split at its spaces
                    .withCommand(
                            new String[] {
                                "mkdir -p /data/certificates"
                                        + " && exec versitygw --health /health posix /data"
                            })
                    .withExposedPorts(7070)
                    .waitingFor(Wait.forHttp("/health"));

    /** Takes every mail and shows it, and fails on request. */
    private static final GenericContainer<?> MAIL =
            new GenericContainer<>("axllent/mailpit:v1.35.1")
                    .withEnv("MP_ENABLE_CHAOS", "true")
                    .withExposedPorts(1025, 8025)
                    .waitingFor(Wait.forHttp("/readyz").forPort(8025));

    static {
        S3.start();
        MAIL.start();
    }

    @Autowired MockMvcTester mvc;
    @Autowired JdbcClient jdbc;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired RabbitTemplate rabbit;
    @Autowired RabbitListenerEndpointRegistry workers;
    @Autowired JsonMapper json;
    @Autowired MeterRegistry metrics;

    private final UUID declaration = UUID.randomUUID();

    @DynamicPropertySource
    static void others(DynamicPropertyRegistry registry) {
        TOKENS.properties().forEach((name, value) -> registry.add(name, () -> value));
        registry.add(
                "waybill.files.url",
                () -> "http://%s:%d".formatted(S3.getHost(), S3.getMappedPort(7070)));
        registry.add("waybill.files.access-key", () -> "test");
        registry.add("waybill.files.secret-key", () -> "test");
        registry.add("spring.mail.host", MAIL::getHost);
        registry.add("spring.mail.port", () -> MAIL.getMappedPort(1025));
    }

    @BeforeEach
    void startClean() {
        mailServerAnswers(0);
        mail("DELETE", "/api/v1/messages", "{}");
        jdbc.sql("TRUNCATE notice, address").update();
    }

    @Test
    void releasedGoodsComeWithACertificate() throws IOException {
        setAddress("trader");
        released("trader");

        await().atMost(SOON).until(() -> subjects().equals(List.of("Your goods are released")));
        var message = mail("GET", "/api/v1/message/latest", "");
        assertThat(JsonPath.<String>read(message, "$.To[0].Address"))
                .isEqualTo("trader@example.com");
        assertThat(JsonPath.<String>read(message, "$.Attachments[0].ContentType"))
                .isEqualTo("application/pdf");

        var certificate = certificate("trader");
        assertThat(certificate).hasStatusOk().hasContentType(MediaType.APPLICATION_PDF);
        try (var pdf = Loader.loadPDF(certificate.getResponse().getContentAsByteArray())) {
            assertThat(new PDFTextStripper().getText(pdf))
                    .contains(declaration.toString(), "Duty paid  120.50");
        }
    }

    @Test
    void theSameEventTwiceIsOneMail() {
        setAddress("trader");
        released("trader");
        await().atMost(SOON).until(() -> unsent() == 0 && subjects().size() == 1);
        released("trader");
        // sent after it, so the second one has been through by then
        assessed("trader", "10");

        await().atMost(SOON).until(() -> subjects().contains("Duty to pay: 10.0000"));
        assertThat(subjects()).containsOnlyOnce("Your goods are released");
    }

    @Test
    void withoutAnAddressItWaitsForOne() {
        released("trader");
        await().atMost(SOON).until(() -> certificate("trader").getResponse().getStatus() == 200);
        assertThat(subjects()).isEmpty();

        setAddress("trader");
        await().atMost(SOON).until(() -> subjects().size() == 1);
    }

    @Test
    void nothingToPayIsNoNotice() {
        setAddress("trader");
        assessed("trader", "0");
        assessed("trader", "10");
        await().atMost(SOON).until(() -> !subjects().isEmpty());
        assertThat(subjects()).containsExactly("Duty to pay: 10.0000");
    }

    @Test
    void aFailedOneComesBackLater() {
        setAddress("trader");
        mailServerAnswers(100);
        released("trader");
        await().atMost(SOON).until(() -> rabbit.execute(c -> c.messageCount(Queues.WAITING)) == 1);

        mailServerAnswers(0);
        await().atMost(SOON).until(() -> subjects().size() == 1);
        assertThat(unsent()).isZero();
    }

    @Test
    void afterTheLastAttemptAPersonHasToLook() {
        double before = deadLetters();
        setAddress("trader");
        mailServerAnswers(100);
        released("trader");

        var dead = rabbit.receive(Queues.DEAD, SOON.toMillis());
        assertThat(dead).isNotNull();
        assertThat(new String(dead.getBody())).contains(declaration.toString());
        assertThat(deadLetters() - before).isEqualTo(1);
    }

    @Test
    void whatCannotBeReadIsBuriedAtOnce() {
        rabbit.convertAndSend("", Queues.WORK, "{broken");
        assertThat(rabbit.receive(Queues.DEAD, SOON.toMillis())).isNotNull();
    }

    @Test
    void releasedGoodsOvertake() {
        setAddress("trader");
        workers.stop();
        for (int i = 0; i < 40; i++) {
            kafkaSend(
                    DeclarationAssessed.TOPIC,
                    new DeclarationAssessed(UUID.randomUUID(), "trader", BigDecimal.TEN));
        }
        await().atMost(SOON).until(() -> queued() == 40);
        released("trader");
        await().atMost(SOON).until(() -> queued() == 41);
        workers.start();

        await().atMost(SOON).until(() -> unsent() == 0);
        long sentBefore =
                jdbc.sql(
                                """
                                SELECT count(*) FROM notice WHERE sent_at <
                                    (SELECT sent_at FROM notice WHERE kind = 'RELEASED')
                                """)
                        .query(Long.class)
                        .single();
        // some were already taken by the other workers
        assertThat(sentBefore).isLessThan(10);
    }

    @Test
    void certificatesAreForTheOwnerAndOfficers() {
        released("trader");
        await().atMost(SOON).until(() -> certificate("trader").getResponse().getStatus() == 200);
        assertThat(certificate("officer")).hasStatusOk();
        assertThat(call("stranger", "TRADER", HttpMethod.GET, path(), ""))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(
                        call(
                                "trader",
                                "TRADER",
                                HttpMethod.PUT,
                                "/v1/notices/address",
                                "{\"email\": \"no address\"}"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    private void released(String trader) {
        kafkaSend(
                GoodsReleased.TOPIC,
                new GoodsReleased(declaration, trader, new BigDecimal("120.50"), Instant.now()));
    }

    private void assessed(String trader, String duty) {
        kafkaSend(
                DeclarationAssessed.TOPIC,
                new DeclarationAssessed(UUID.randomUUID(), trader, new BigDecimal(duty)));
    }

    private void kafkaSend(String topic, Object event) {
        kafka.send(topic, json.writeValueAsString(event)).join();
    }

    private void setAddress(String trader) {
        assertThat(
                        call(
                                trader,
                                "TRADER",
                                HttpMethod.PUT,
                                "/v1/notices/address",
                                "{\"email\": \"%s@example.com\"}".formatted(trader)))
                .hasStatus(HttpStatus.NO_CONTENT);
    }

    private String path() {
        return "/v1/notices/" + declaration + "/certificate";
    }

    private MvcTestResult certificate(String user) {
        return call(user, user.toUpperCase(), HttpMethod.GET, path(), "");
    }

    private MvcTestResult call(
            String user, String role, HttpMethod method, String uri, String content) {
        return mvc.method(method)
                .uri(uri)
                .headers(h -> h.setBearerAuth(TOKENS.valid(user, role)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(content)
                .exchange();
    }

    private long unsent() {
        return jdbc.sql("SELECT count(*) FROM notice WHERE sent_at IS NULL")
                .query(Long.class)
                .single();
    }

    private long queued() {
        return rabbit.execute(c -> c.messageCount(Queues.WORK));
    }

    private double deadLetters() {
        return metrics.counter("waybill.dead.letters", "topic", Queues.WORK).count();
    }

    private static List<String> subjects() {
        return JsonPath.read(
                mail("GET", "/api/v1/messages?limit=100", ""), "$.messages[*].Subject");
    }

    /** Temporarily unavailable, in so many of a hundred cases. */
    private static void mailServerAnswers(int percent) {
        mail(
                "PUT",
                "/api/v1/chaos",
                "{\"Sender\": {\"ErrorCode\": 451, \"Probability\": %d}}".formatted(percent));
    }

    private static String mail(String method, String path, String body) {
        var uri = URI.create("http://" + MAIL.getHost() + ":" + MAIL.getMappedPort(8025) + path);
        var request =
                HttpRequest.newBuilder(uri)
                        .method(method, HttpRequest.BodyPublishers.ofString(body))
                        .build();
        try {
            return HTTP.send(request, HttpResponse.BodyHandlers.ofString()).body();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
