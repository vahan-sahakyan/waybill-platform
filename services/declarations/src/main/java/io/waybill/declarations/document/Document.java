package io.waybill.declarations.document;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.UUID;

/**
 * A file that belongs to a declaration.
 *
 * @param storedAt empty until the file has arrived
 */
record Document(
        UUID id,
        @JsonIgnore UUID declarationId,
        String name,
        String type,
        long size,
        String sha256,
        Instant storedAt) {

    boolean isStored() {
        return storedAt != null;
    }
}
