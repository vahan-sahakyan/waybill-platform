package io.waybill.notices;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record Notice(
        UUID declarationId,
        Kind kind,
        String traderId,
        BigDecimal totalDuty,
        Instant happenedAt,
        Instant sentAt) {

    /** What goes through the queue: which one, everything else is in the database. */
    record Key(UUID declarationId, Kind kind) {}

    enum Kind {
        TO_PAY(1),
        // a truck is waiting for this one. Quorum queues know two levels, above 4 goes first
        RELEASED(5);

        final int priority;

        Kind(int priority) {
            this.priority = priority;
        }
    }

    Key key() {
        return new Key(declarationId, kind);
    }
}
