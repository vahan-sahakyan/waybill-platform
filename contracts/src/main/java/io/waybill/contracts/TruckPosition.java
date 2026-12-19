package io.waybill.contracts;

import static java.util.Objects.requireNonNull;

import java.time.Instant;

/** Where a truck was. Sent by the boxes in the trucks about once a minute, keyed by truck. */
public record TruckPosition(String truckId, Instant at, double latitude, double longitude) {

    public static final String TOPIC = "truck.position";

    public TruckPosition {
        requireNonNull(truckId, "truckId");
        requireNonNull(at, "at");
    }
}
