package io.waybill.declarations.document;

import static org.assertj.core.api.Assertions.assertThat;

import io.waybill.declarations.ApiTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** Documents with a real S3 server. The test plays the trader's computer. */
class DocumentTest extends ApiTest {

    private static final GenericContainer<?> S3 =
            new GenericContainer<>("versity/versitygw:v1.12.0")
                    .withEnv("ROOT_ACCESS_KEY", "test")
                    .withEnv("ROOT_SECRET_KEY", "test")
                    .withCreateContainerCmdModifier(c -> c.withEntrypoint("sh", "-c"))
                    // an array: a single string would be split at its spaces
                    .withCommand(
                            new String[] {
                                "mkdir -p /data/documents"
                                        + " && exec versitygw --health /health posix /data"
                            })
                    .withExposedPorts(7070)
                    .waitingFor(Wait.forHttp("/health"));

    private static final byte[] INVOICE = "%PDF invoice".getBytes(StandardCharsets.UTF_8);

    @Autowired Cleanup cleanup;

    private final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void bucket(DynamicPropertyRegistry registry) {
        S3.start();
        var url = "http://localhost:" + S3.getMappedPort(7070);
        registry.add("waybill.documents.url", () -> url);
        registry.add("waybill.documents.public-url", () -> url);
    }

    @Test
    void theOfficerGetsWhatTheTraderSent() throws Exception {
        var declaration = draft();
        var attached = attach(declaration, "invoice 1.pdf", INVOICE);
        assertThat(upload(attached, INVOICE)).isEqualTo(200);
        assertThat(complete(declaration, attached)).hasStatusOk();

        var download = get("officer", documents(declaration) + "/" + documentId(attached));
        var file =
                http.send(
                        HttpRequest.newBuilder(URI.create(read(download, "$.download.url")))
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());

        assertThat(file.body()).isEqualTo(INVOICE);
        assertThat(file.headers().firstValue("Content-Disposition").orElseThrow())
                .startsWith("attachment");
        assertThat(get("officer", documents(declaration)))
                .bodyJson()
                .extractingPath("$[0].name")
                .isEqualTo("invoice 1.pdf");
    }

    @Test
    void theAddressTakesNoOtherFile() throws Exception {
        var declaration = draft();
        var attached = attach(declaration, "invoice.pdf", INVOICE);

        var sameLength = "%PDF INVOICE".getBytes(StandardCharsets.UTF_8);
        assertThat(upload(attached, sameLength)).isBetween(400, 499);
        assertThat(upload(attached, new byte[5_000])).isBetween(400, 499);

        assertThat(complete(declaration, attached)).hasStatus(HttpStatus.CONFLICT);
        assertThat(get("trader", documents(declaration) + "/" + documentId(attached)))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void theSameFileTwiceIsOneDocument() throws Exception {
        var declaration = draft();
        var first = attach(declaration, "invoice.pdf", INVOICE);
        var again = attach(declaration, "invoice.pdf", INVOICE);
        assertThat(documentId(again)).isEqualTo(documentId(first));

        upload(again, INVOICE);
        complete(declaration, again);
        complete(declaration, again);

        var third = attach(declaration, "copy.pdf", INVOICE);
        assertThat(documentId(third)).isEqualTo(documentId(first));
        assertThat(ApiTest.<Object>read(third, "$.upload")).isNull();
    }

    @Test
    void nobodyElseSeesOrAddsAnything() throws Exception {
        var declaration = draft();
        var attached = attach(declaration, "invoice.pdf", INVOICE);
        upload(attached, INVOICE);
        complete(declaration, attached);

        assertThat(get("trader-2", documents(declaration))).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(get("trader-2", documents(declaration) + "/" + documentId(attached)))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(attach("trader-2", declaration, "x.pdf", INVOICE))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(attach("officer", declaration, "x.pdf", INVOICE))
                .hasStatus(HttpStatus.FORBIDDEN);
        // the document of one declaration under the address of another
        assertThat(get("officer", documents(draft()) + "/" + documentId(attached)))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void nothingIsAddedAfterTheDecision() throws Exception {
        var declaration = underReview();
        assertThat(attach("trader", declaration, "invoice.pdf", INVOICE)).hasStatusOk();
        send(
                "officer",
                HttpMethod.POST,
                "/v1/reviews/" + declaration + "/reject",
                "{\"reason\": \"no invoice\"}");

        assertThat(attach("trader", declaration, "late.pdf", new byte[] {1}))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @ParameterizedTest
    @CsvSource({
        "../etc/passwd, application/pdf, 12",
        "a.html, text/html, 12",
        "a.pdf, application/pdf, 10485761",
        "a.pdf, application/pdf, 0"
    })
    void refusesNamesTypesAndSizes(String name, String type, long size) {
        assertThat(announce("trader", draft(), name, type, size, "0".repeat(64)))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void anUploadThatNeverFinishedIsForgotten() throws Exception {
        var declaration = draft();
        var unfinished = attach(declaration, "old.pdf", INVOICE);
        upload(unfinished, INVOICE);
        var finished = attach(declaration, "new.pdf", new byte[] {1, 2});
        upload(finished, new byte[] {1, 2});
        complete(declaration, finished);
        jdbc.sql("UPDATE document SET created_at = created_at - interval '2 hours'").update();

        cleanup.run();

        assertThat(count("SELECT count(*) FROM document")).isEqualTo(1);
        assertThat(complete(declaration, unfinished)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(S3.execInContainer("ls", "/data/documents").getStdout().trim())
                .doesNotContain(documentId(unfinished))
                .contains(documentId(finished));
    }

    private MvcTestResult attach(UUID declaration, String name, byte[] content) throws Exception {
        var attached = attach("trader", declaration, name, content);
        assertThat(attached).hasStatusOk();
        return attached;
    }

    private MvcTestResult attach(String user, UUID declaration, String name, byte[] content)
            throws Exception {
        var sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        return announce(user, declaration, name, "application/pdf", content.length, sha256);
    }

    private MvcTestResult announce(
            String user, UUID declaration, String name, String type, long size, String sha256) {
        return send(
                user,
                HttpMethod.POST,
                documents(declaration),
                """
                {"name": "%s", "type": "%s", "size": %d, "sha256": "%s"}\
                """
                        .formatted(name, type, size, sha256));
    }

    /** With exactly the headers the service named. The client adds the length itself. */
    private int upload(MvcTestResult attached, byte[] content) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create(read(attached, "$.upload.url")))
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(content));
        Map<String, String> headers = read(attached, "$.upload.headers");
        headers.forEach((name, value) -> {
            if (!name.equalsIgnoreCase("content-length")) {
                request.header(name, value);
            }
        });
        return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private MvcTestResult complete(UUID declaration, MvcTestResult attached) {
        return post("trader", documents(declaration) + "/" + documentId(attached) + "/complete");
    }

    private static String documents(UUID declaration) {
        return "/v1/declarations/" + declaration + "/documents";
    }

    private static String documentId(MvcTestResult attached) {
        return read(attached, "$.document.id");
    }
}
