package io.waybill.contracts;

import static java.util.Objects.requireNonNull;

import java.math.BigDecimal;
import java.util.UUID;

/** The duty is known. Sent by {@code declarations}, keyed by declaration id. */
public record DeclarationAssessed(UUID declarationId, String traderId, BigDecimal totalDuty) {

    public static final String TOPIC = "declaration.assessed";

    public DeclarationAssessed {
        requireNonNull(declarationId, "declarationId");
        requireNonNull(totalDuty, "totalDuty");
    }
}
