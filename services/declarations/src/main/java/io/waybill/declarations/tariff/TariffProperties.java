package io.waybill.declarations.tariff;

import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("waybill.tariff")
record TariffProperties(
        @NotNull URI url, @NotNull Duration connectTimeout, @NotNull Duration readTimeout) {}
