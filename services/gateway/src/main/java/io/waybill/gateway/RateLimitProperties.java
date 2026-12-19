package io.waybill.gateway;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How much one user may ask.
 *
 * @param burst requests that may come at once
 * @param perSecond how fast the burst fills up again
 */
@Validated
@ConfigurationProperties("waybill.rate-limit")
record RateLimitProperties(@Positive int burst, @Positive int perSecond) {}
