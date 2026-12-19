package io.waybill.notices;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param retryAfter how long a failed notice waits
 * @param attempts after that many a person has to look
 */
@Validated
@ConfigurationProperties("waybill.notices")
record NoticeProperties(
        @NotBlank @Email String from, @NotNull Duration retryAfter, @Positive int attempts) {}
