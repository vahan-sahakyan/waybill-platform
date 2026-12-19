package io.waybill.transit;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class Silence {

    private final Trips trips;
    private final Duration after;

    Silence(Trips trips, @Value("${waybill.silence.after}") Duration after) {
        this.trips = trips;
        this.after = after;
    }

    @Scheduled(
            initialDelayString = "${waybill.silence.check-every}",
            fixedDelayString = "${waybill.silence.check-every}")
    void check() {
        trips.reportSilent(after);
    }
}
