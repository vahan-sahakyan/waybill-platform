package io.waybill.messaging;

import org.apache.kafka.common.errors.RetriableException;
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
    CommonErrorHandler eventErrorHandler(KafkaTemplate<String, String> kafka) {
        var retries = new ExponentialBackOffWithMaxRetries(3);
        retries.setInitialInterval(500);
        retries.setMultiplier(3);
        var handler = new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafka), retries);
        handler.setBackOffFunction((message, e) -> isOutage(e) ? UNTIL_IT_WORKS : null);
        return handler;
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
        OutboxRelay outboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka) {
            return new OutboxRelay(jdbc, kafka);
        }
    }
}
