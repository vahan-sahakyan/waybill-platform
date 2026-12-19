package io.waybill.contracts;

import static java.util.Objects.requireNonNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A trader handed in a declaration. Sent by {@code declarations}, keyed by declaration id. */
public record DeclarationLodged(
        UUID declarationId,
        String traderId,
        Instant lodgedAt,
        BigDecimal totalValue,
        List<Line> lines) {

    public static final String TOPIC = "declaration.lodged";

    public record Line(
            String goodsCode, String origin, BigDecimal quantity, BigDecimal customsValue) {}

    // a message without these is broken, and no retry will repair it
    public DeclarationLodged {
        requireNonNull(declarationId, "declarationId");
        requireNonNull(totalValue, "totalValue");
        requireNonNull(lines, "lines");
    }
}
