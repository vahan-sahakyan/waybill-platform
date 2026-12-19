package io.waybill.tariff.quote;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

record QuoteRequest(@NotNull LocalDate date, @NotEmpty List<@Valid Line> lines) {

    record Line(
            int lineNo,
            @NotBlank String goodsCode,
            @NotBlank String origin,
            @NotNull @PositiveOrZero BigDecimal customsValue) {}
}
