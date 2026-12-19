package io.waybill.declarations.declaration;

import java.math.BigDecimal;
import java.util.List;

/** What the tariff service answered: one line of duty per declaration line, in the same order. */
public record Duty(long tariffVersion, List<Line> lines) {

    public record Line(BigDecimal rate, BigDecimal amount) {}
}
