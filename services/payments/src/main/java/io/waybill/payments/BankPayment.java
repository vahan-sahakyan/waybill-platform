package io.waybill.payments;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One transfer, in the bank's words. */
record BankPayment(
        @NotBlank String bankRef,
        @NotNull UUID declarationId,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
        @NotNull Instant paidAt) {

    enum Source {
        CALLBACK,
        STATEMENT
    }
}
