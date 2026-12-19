package io.waybill.declarations.declaration;

import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/** One kind of goods. Rate and duty stay empty until the declaration is assessed. */
@Embeddable
public record Line(
        String goodsCode,
        String description,
        String origin,
        BigDecimal quantity,
        BigDecimal customsValue,
        BigDecimal dutyRate,
        BigDecimal dutyAmount) {

    Line withDuty(BigDecimal rate, BigDecimal amount) {
        return new Line(goodsCode, description, origin, quantity, customsValue, rate, amount);
    }
}
