package io.waybill.payments;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** What we agreed with the bank. */
@Validated
@ConfigurationProperties("waybill.bank")
record BankProperties(@NotBlank String secret) {}
