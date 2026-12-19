package io.waybill.transit;

import jakarta.annotation.PostConstruct;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** One table per day: made ahead of time, dropped when nobody needs it. */
@Component
class Partitions {

    private static final int AHEAD = 2;
    private static final DateTimeFormatter NAME =
            DateTimeFormatter.ofPattern("'position_'uuuuMMdd");

    private final JdbcTemplate jdbc;
    private final int keepDays;

    Partitions(JdbcTemplate jdbc, @Value("${waybill.positions.keep-days}") int keepDays) {
        this.jdbc = jdbc;
        this.keepDays = keepDays;
    }

    @Scheduled(
            initialDelayString = "${waybill.positions.partitions-every}",
            fixedDelayString = "${waybill.positions.partitions-every}")
    void maintain() {
        maintain(LocalDate.now(ZoneOffset.UTC));
    }

    /** Before the first message is read: without a partition there is no place to write to. */
    @PostConstruct
    void atStart() {
        maintain();
    }

    void maintain(LocalDate today) {
        var oldest = today.minusDays(keepDays);
        for (var day = oldest; !day.isAfter(today.plusDays(AHEAD)); day = day.plusDays(1)) {
            // names and dates are made here, nothing comes from outside
            jdbc.execute(
                    """
                    CREATE TABLE IF NOT EXISTS %s PARTITION OF position
                    FOR VALUES FROM ('%s 00:00+00') TO ('%s 00:00+00')
                    """
                            .formatted(NAME.format(day), day, day.plusDays(1)));
        }
        var expired =
                jdbc.queryForList(
                        """
                        SELECT inhrelid::regclass::text FROM pg_inherits
                        WHERE inhparent = 'position'::regclass AND inhrelid::regclass::text < ?
                        """,
                        String.class,
                        NAME.format(oldest));
        expired.forEach(name -> jdbc.execute("DROP TABLE IF EXISTS " + name));
    }
}
