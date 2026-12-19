package io.waybill.contracts;

import static java.util.Objects.requireNonNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The trader can take the goods. Sent by {@code declarations}, keyed by declaration id. */
public record GoodsReleased(
        UUID declarationId, String traderId, BigDecimal totalDuty, Instant releasedAt) {

    public static final String TOPIC = "goods.released";

    public GoodsReleased {
        requireNonNull(declarationId, "declarationId");
        requireNonNull(traderId, "traderId");
        requireNonNull(totalDuty, "totalDuty");
        requireNonNull(releasedAt, "releasedAt");
    }
}
