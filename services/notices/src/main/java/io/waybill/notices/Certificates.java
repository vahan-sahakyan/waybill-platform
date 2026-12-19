package io.waybill.notices;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/** The paper that goes with the goods. */
@Component
class Certificates implements AutoCloseable {

    private static final int LEFT = 70;
    private static final int TOP = 750;

    private final S3Client s3;
    private final String bucket;

    Certificates(FileProperties properties) {
        this.bucket = properties.bucket();
        this.s3 =
                S3Client.builder()
                        .endpointOverride(properties.url())
                        .forcePathStyle(true)
                        .region(Region.of(properties.region()))
                        .credentialsProvider(
                                StaticCredentialsProvider.create(
                                        AwsBasicCredentials.create(
                                                properties.accessKey(), properties.secretKey())))
                        .httpClientBuilder(
                                UrlConnectionHttpClient.builder()
                                        .connectionTimeout(Duration.ofSeconds(1))
                                        .socketTimeout(Duration.ofSeconds(2)))
                        .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(5)))
                        .build();
    }

    /** One place per declaration, so storing it again replaces it with the same. */
    byte[] store(Notice notice) {
        var pdf = write(notice);
        s3.putObject(
                put ->
                        put.bucket(bucket)
                                .key(key(notice.declarationId()))
                                .contentType("application/pdf"),
                RequestBody.fromBytes(pdf));
        return pdf;
    }

    Optional<byte[]> find(UUID declarationId) {
        try {
            return Optional.of(
                    s3.getObjectAsBytes(get -> get.bucket(bucket).key(key(declarationId)))
                            .asByteArray());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public void close() {
        s3.close();
    }

    private static String key(UUID declarationId) {
        return declarationId + ".pdf";
    }

    private static byte[] write(Notice notice) {
        var lines =
                List.of(
                        "Declaration  " + notice.declarationId(),
                        "Trader  " + printable(notice.traderId()),
                        "Duty paid  " + notice.totalDuty().toPlainString(),
                        "Released  " + notice.happenedAt().truncatedTo(ChronoUnit.SECONDS));
        try (var document = new PDDocument()) {
            var page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (var content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.newLineAtOffset(LEFT, TOP);
                content.setLeading(24);
                content.setFont(new PDType1Font(FontName.HELVETICA_BOLD), 18);
                content.showText("Release certificate");
                content.setFont(new PDType1Font(FontName.HELVETICA), 11);
                for (var line : lines) {
                    content.newLine();
                    content.showText(line);
                }
                content.endText();
            }
            var bytes = new ByteArrayOutputStream();
            document.save(bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The fonts every reader has know western letters only, and refuse all others. */
    private static String printable(String text) {
        return text.replaceAll("[^\\x20-\\x7e]", "?");
    }
}
