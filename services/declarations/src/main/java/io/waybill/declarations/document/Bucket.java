package io.waybill.declarations.document;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Where the files are. They never pass through this service, it only signs addresses. */
@Component
class Bucket implements AutoCloseable {

    private final DocumentProperties properties;
    private final S3Client s3;
    private final S3Presigner presigner;

    Bucket(DocumentProperties properties) {
        this.properties = properties;
        var region = Region.of(properties.region());
        var credentials =
                StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
        this.s3 =
                S3Client.builder()
                        .endpointOverride(properties.url())
                        .forcePathStyle(true)
                        .region(region)
                        .credentialsProvider(credentials)
                        .httpClientBuilder(
                                UrlConnectionHttpClient.builder()
                                        .connectionTimeout(Duration.ofSeconds(1))
                                        .socketTimeout(Duration.ofSeconds(2)))
                        .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(5)))
                        .build();
        this.presigner =
                S3Presigner.builder()
                        .endpointOverride(properties.publicUrl())
                        .serviceConfiguration(
                                S3Configuration.builder().pathStyleAccessEnabled(true).build())
                        .region(region)
                        .credentialsProvider(credentials)
                        .build();
    }

    /** An address that works for a while, without any login. */
    record SignedUrl(String method, URI url, Map<String, String> headers, Instant until) {}

    /** Accepts this file only: size, type and checksum are part of the signature. */
    SignedUrl upload(Document document) {
        var signed =
                presigner.presignPutObject(p ->
                        p.signatureDuration(properties.uploadWithin())
                                .putObjectRequest(put ->
                                        put.bucket(properties.bucket())
                                                .key(key(document.id()))
                                                .contentType(document.type())
                                                .contentLength(document.size())
                                                .checksumSHA256(base64(document.sha256()))));
        var headers =
                signed.signedHeaders().entrySet().stream()
                        .filter(h -> !h.getKey().equalsIgnoreCase("host"))
                        .collect(
                                Collectors.toMap(
                                        Map.Entry::getKey, h -> String.join(",", h.getValue())));
        return new SignedUrl(
                "PUT", URI.create(signed.url().toString()), headers, signed.expiration());
    }

    /** Saved as a file, never opened in the browser: it comes from a stranger. */
    SignedUrl download(Document document) {
        var disposition =
                ContentDisposition.attachment()
                        .filename(document.name(), java.nio.charset.StandardCharsets.UTF_8)
                        .build();
        var signed =
                presigner.presignGetObject(p ->
                        p.signatureDuration(properties.downloadWithin())
                                .getObjectRequest(get ->
                                        get.bucket(properties.bucket())
                                                .key(key(document.id()))
                                                .responseContentDisposition(
                                                        disposition.toString())));
        return new SignedUrl(
                "GET", URI.create(signed.url().toString()), Map.of(), signed.expiration());
    }

    boolean has(Document document) {
        try {
            var found = s3.headObject(h -> h.bucket(properties.bucket()).key(key(document.id())));
            return found.contentLength() == document.size();
        } catch (NoSuchKeyException e) {
            return false;
        }
    }

    void delete(UUID id) {
        s3.deleteObject(d -> d.bucket(properties.bucket()).key(key(id)));
    }

    @Override
    public void close() {
        presigner.close();
        s3.close();
    }

    private static String key(UUID id) {
        return id.toString();
    }

    private static String base64(String hex) {
        return Base64.getEncoder().encodeToString(HexFormat.of().parseHex(hex));
    }
}
