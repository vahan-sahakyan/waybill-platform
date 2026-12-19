package io.waybill.transit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.waybill.contracts.TruckPosition;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.DependsOn;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Takes positions in batches. One that cannot be used is counted and dropped: the next one comes in
 * a minute, and a batch must not wait for it.
 */
@Component
@DependsOn("partitions")
class PositionListener {

    private static final Duration CLOCKS_DIFFER_BY = Duration.ofMinutes(5);

    private final Positions positions;
    private final JsonMapper json;
    private final Duration keep;
    private final Counter unreadable;
    private final Counter impossible;

    PositionListener(
            Positions positions,
            JsonMapper json,
            MeterRegistry metrics,
            @Value("${waybill.positions.keep-days}") int keepDays) {
        this.positions = positions;
        this.json = json;
        // a day less than is kept, so its partition is there for certain
        this.keep = Duration.ofDays(keepDays - 1);
        this.unreadable = metrics.counter("waybill.positions.dropped", "why", "unreadable");
        this.impossible = metrics.counter("waybill.positions.dropped", "why", "time");
    }

    @KafkaListener(topics = TruckPosition.TOPIC)
    void receive(List<String> messages) {
        var now = Instant.now();
        var usable = new ArrayList<TruckPosition>(messages.size());
        for (var message : messages) {
            try {
                var position = json.readValue(message, TruckPosition.class);
                if (position.at().isAfter(now.plus(CLOCKS_DIFFER_BY))
                        || position.at().isBefore(now.minus(keep))) {
                    impossible.increment();
                } else {
                    usable.add(position);
                }
            } catch (JacksonException | IllegalArgumentException e) {
                unreadable.increment();
            }
        }
        if (!usable.isEmpty()) {
            positions.save(usable);
        }
    }
}
