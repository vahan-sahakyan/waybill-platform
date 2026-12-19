package io.waybill.contracts;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.UUID;

/** The lane a declaration goes through. Sent by {@code risk}, keyed by declaration id. */
public record RiskAssessed(UUID declarationId, Lane lane, List<String> reasons) {

    public static final String TOPIC = "risk.assessed";

    /** From least to most suspicious. */
    public enum Lane {
        GREEN,
        YELLOW,
        RED
    }

    public RiskAssessed {
        requireNonNull(declarationId, "declarationId");
        requireNonNull(lane, "lane");
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }
}
