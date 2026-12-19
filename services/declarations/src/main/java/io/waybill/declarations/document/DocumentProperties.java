package io.waybill.declarations.document;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The S3 bucket for documents.
 *
 * @param url where this service reaches it
 * @param publicUrl where traders and officers reach it, part of every signature
 * @param uploadWithin how long an upload address works
 * @param downloadWithin how long a download address works
 * @param forgetAfter when an upload that never came is given up, longer than uploadWithin
 */
@Validated
@ConfigurationProperties("waybill.documents")
record DocumentProperties(
        @NotNull URI url,
        @NotNull URI publicUrl,
        @NotBlank String region,
        @NotBlank String bucket,
        @NotBlank String accessKey,
        @NotBlank String secretKey,
        @NotNull Duration uploadWithin,
        @NotNull Duration downloadWithin,
        @NotNull Duration forgetAfter) {}
