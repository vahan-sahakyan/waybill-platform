package io.waybill.messaging;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.errors.RetriableException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJacksonJsonMessageConverter;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.databind.json.JsonMapper;

/** How every service sends and receives events. Technical only: no topics, no business rules. */
@AutoConfiguration
public class MessagingAutoConfiguration {

    private static final FixedBackOff UNTIL_IT_WORKS =
            new FixedBackOff(2_000, FixedBackOff.UNLIMITED_ATTEMPTS);

    /** Reads JSON into the type of the listener's parameter. */
    @Bean
    RecordMessageConverter eventConverter(JsonMapper json) {
        return new StringJacksonJsonMessageConverter(json);
    }

    /**
     * A message that cannot be read goes to the dead-letter topic at once, one that keeps failing
     * after three retries. An outage is not the message's fault: that is retried until it is over.
     */
    @Bean
    CommonErrorHandler eventErrorHandler(
            KafkaTemplate<String, String> kafka, ObjectProvider<MeterRegistry> metrics) {
        var retries = new ExponentialBackOffWithMaxRetries(3);
        retries.setInitialInterval(500);
        retries.setMultiplier(3);
        var handler = new DefaultErrorHandler(new DeadLetters(kafka, metrics), retries);
        handler.setBackOffFunction((message, e) -> isOutage(e) ? UNTIL_IT_WORKS : null);
        return handler;
    }

    /** Counts them too: somebody has to look at each one. */
    private static class DeadLetters extends DeadLetterPublishingRecoverer {

        private final ObjectProvider<MeterRegistry> metrics;

        DeadLetters(KafkaTemplate<String, String> kafka, ObjectProvider<MeterRegistry> metrics) {
            super(kafka);
            this.metrics = metrics;
        }

        @Override
        public void accept(ConsumerRecord<?, ?> message, Consumer<?, ?> consumer, Exception e) {
            super.accept(message, consumer, e);
            metrics.ifAvailable(
                    m -> m.counter("waybill.dead.letters", "topic", message.topic()).increment());
        }
    }

    private static boolean isOutage(Throwable e) {
        for (var cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof CannotCreateTransactionException
                    || cause instanceof CannotGetJdbcConnectionException
                    || cause instanceof TransientDataAccessException
                    || cause instanceof RetriableException) {
                return true;
            }
        }
        return false;
    }

    /** Only for services that have an outbox table. */
    @EnableScheduling
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty("waybill.outbox.every")
    static class OutboxConfiguration {

        @Bean
        Outbox outbox(JdbcClient jdbc, JsonMapper json) {
            return new Outbox(jdbc, json);
        }

        @Bean
        MeterBinder outboxAge(Outbox outbox) {
            return registry ->
                    Gauge.builder("waybill.outbox.age", outbox, Outbox::age)
                            .baseUnit("seconds")
                            .register(registry);
        }

        @Bean
        OutboxRelay outboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka) {
            return new OutboxRelay(jdbc, kafka);
        }
    }
}
