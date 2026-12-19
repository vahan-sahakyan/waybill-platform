package io.waybill.declarations.declaration;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;

/** One line of the audit trail. */
@Entity
@Immutable
class DeclarationEvent {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Declaration declaration;

    @Enumerated(EnumType.STRING)
    private Status fromStatus;

    @Enumerated(EnumType.STRING)
    private Status toStatus;

    private String actor;
    private String reason;
    private Instant at;

    protected DeclarationEvent() {}

    DeclarationEvent(Declaration declaration, Status from, Status to, String actor, String reason) {
        this.declaration = declaration;
        this.fromStatus = from;
        this.toStatus = to;
        this.actor = actor;
        this.reason = reason;
        this.at = Instant.now();
    }

    Status fromStatus() {
        return fromStatus;
    }

    Status toStatus() {
        return toStatus;
    }

    String actor() {
        return actor;
    }

    String reason() {
        return reason;
    }

    Instant at() {
        return at;
    }
}
