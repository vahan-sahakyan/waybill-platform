package io.waybill.contracts;

import static java.util.Objects.requireNonNull;

import java.util.UUID;

/** The whole duty has arrived. Sent by {@code payments}, keyed by declaration id. */
public record DutyPaid(UUID declarationId) {

    public static final String TOPIC = "duty.paid";

    public DutyPaid {
        requireNonNull(declarationId, "declarationId");
    }
}
