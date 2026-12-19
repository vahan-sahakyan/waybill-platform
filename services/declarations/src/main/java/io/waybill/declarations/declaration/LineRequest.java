package io.waybill.declarations.declaration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;

record LineRequest(
        @NotBlank String goodsCode,
        @NotBlank String description,
        @NotNull @Pattern(regexp = "[A-Z]{2}") String origin,
        @NotNull @Positive BigDecimal quantity,
        @NotNull @PositiveOrZero BigDecimal customsValue) {

    Line toLine() {
        return new Line(goodsCode, description, origin, quantity, customsValue, null, null);
    }
}
