package io.waybill.declarations.declaration;

import java.util.Set;

public enum Status {
    DRAFT,
    LODGED,
    UNDER_REVIEW,
    ASSESSED,
    PAID,
    RELEASED,
    REJECTED,
    CANCELLED;

    private Set<Status> next() {
        return switch (this) {
            case DRAFT -> Set.of(LODGED, CANCELLED);
            // green goes straight to assessed, the rest to an officer
            case LODGED -> Set.of(UNDER_REVIEW, ASSESSED);
            case UNDER_REVIEW -> Set.of(ASSESSED, REJECTED);
            case ASSESSED -> Set.of(PAID);
            case PAID -> Set.of(RELEASED);
            case RELEASED, REJECTED, CANCELLED -> Set.of();
        };
    }

    boolean canBecome(Status target) {
        return next().contains(target);
    }
}
