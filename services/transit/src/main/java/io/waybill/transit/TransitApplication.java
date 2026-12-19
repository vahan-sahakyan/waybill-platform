package io.waybill.transit;

import io.waybill.contracts.TruckPosition;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

@SpringBootApplication
@EnableScheduling
public class TransitApplication {

    public static void main(String[] args) {
        SpringApplication.run(TransitApplication.class, args);
    }

    /** Nobody asks for yesterday's raw messages: the database has them. */
    @Bean
    NewTopic positionTopic() {
        return TopicBuilder.name(TruckPosition.TOPIC)
                .partitions(3)
                .config("retention.ms", String.valueOf(24 * 60 * 60 * 1000))
                .build();
    }

    /**
     * Unreadable messages are dropped before this, so what fails here is the database. A batch is
     * repeated until it works, there is no dead-letter topic for positions.
     */
    @Bean
    CommonErrorHandler untilItWorks() {
        return new DefaultErrorHandler(new FixedBackOff(2_000, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
