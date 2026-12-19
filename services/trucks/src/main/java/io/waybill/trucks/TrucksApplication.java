package io.waybill.trucks;

import io.waybill.contracts.TruckPosition;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pretends to be many trucks, each reporting once a minute. One position in a hundred is sent
 * twice, one in a hundred is five minutes old, and one truck in a hundred is on the wrong road.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class TrucksApplication implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(TrucksApplication.class);

    @ConfigurationProperties("waybill.trucks")
    record Settings(int count, int minutes) {}

    private final Settings settings;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final AtomicLong failed = new AtomicLong();

    TrucksApplication(Settings settings, KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.settings = settings;
        this.kafka = kafka;
        this.json = json;
    }

    public static void main(String[] args) {
        System.exit(SpringApplication.exit(SpringApplication.run(TrucksApplication.class, args)));
    }

    @Override
    public void run(String... args) {
        long messages = (long) settings.count() * settings.minutes();
        double nanosApart = 60e9 / settings.count();
        long start = System.nanoTime();
        long sent = 0;
        for (long n = 0; n < messages; n++) {
            // by the clock, not by pauses: a slow moment is caught up with
            long early = start + (long) (n * nanosApart) - System.nanoTime();
            if (early > 1_000_000) {
                LockSupport.parkNanos(early);
            }
            int truck = (int) (n % settings.count());
            var at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            var position = position(truck, n % 100 == 7 ? at.minus(Duration.ofMinutes(5)) : at);
            send(position);
            sent++;
            if (n % 100 == 3) {
                send(position);
                sent++;
            }
        }
        kafka.flush();
        // read by load/trucks.sh
        log.info(
                "done: sent={} different={} failed={} seconds={}",
                sent,
                messages,
                failed,
                Duration.ofNanos(System.nanoTime() - start).toSeconds());
    }

    private static TruckPosition position(int truck, Instant at) {
        // along the first piece of the route "north", up and down
        double along = Math.abs((at.getEpochSecond() / 60 + truck) % 200 - 100) / 100.0;
        double astray = truck % 100 == 42 ? 0.3 : 0;
        return new TruckPosition("T" + truck, at, 0.8 * along, 0.3 * along + astray);
    }

    private void send(TruckPosition position) {
        kafka.send(TruckPosition.TOPIC, position.truckId(), json.writeValueAsString(position))
                .whenComplete((result, e) -> {
                    if (e != null && failed.incrementAndGet() == 1) {
                        log.error("First message that was not sent", e);
                    }
                });
    }
}
