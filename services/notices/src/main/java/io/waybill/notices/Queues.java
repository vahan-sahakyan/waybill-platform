package io.waybill.notices;

import io.micrometer.core.instrument.MeterRegistry;
import io.waybill.notices.Notice.Key;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Work to do, one message each. A failed one is thrown into a queue nobody reads, and comes back
 * when its time there is over.
 */
@Component
class Queues {

    static final String WORK = "notices";
    static final String WAITING = "notices.waiting";
    static final String DEAD = "notices.dead";

    private static final Logger log = LoggerFactory.getLogger(Queues.class);

    private final RabbitTemplate rabbit;
    private final JsonMapper json;
    private final MeterRegistry metrics;

    Queues(RabbitTemplate rabbit, JsonMapper json, MeterRegistry metrics) {
        this.rabbit = rabbit;
        this.json = json;
        this.metrics = metrics;
    }

    @Configuration(proxyBeanMethods = false)
    static class Topology {

        @Bean
        Declarables topology(NoticeProperties properties) {
            return new Declarables(
                    passingOnTo(WAITING, QueueBuilder.durable(WORK)),
                    passingOnTo(
                            WORK,
                            QueueBuilder.durable(WAITING)
                                    .ttl(Math.toIntExact(properties.retryAfter().toMillis()))),
                    QueueBuilder.durable(DEAD).quorum().build());
        }

        private static Queue passingOnTo(String next, QueueBuilder queue) {
            return queue.quorum()
                    .deadLetterExchange("")
                    .deadLetterRoutingKey(next)
                    // the default gives a message away without waiting for the next queue to have
                    // it
                    .withArgument("x-dead-letter-strategy", "at-least-once")
                    .withArgument("x-overflow", "reject-publish")
                    .build();
        }
    }

    void add(Key key) {
        send(
                WORK,
                MessageBuilder.withBody(json.writeValueAsBytes(key))
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                        .setPriority(key.kind().priority)
                        .build());
    }

    /** For a person to look at. Counted, so that somebody does. */
    void bury(Message message, Exception why) {
        log.error("Given up: {}", new String(message.getBody()), why);
        send(DEAD, MessageBuilder.withBody(message.getBody()).build());
        metrics.counter("waybill.dead.letters", "topic", WORK).increment();
    }

    /** Returns when the broker has it on disk. Anything else is an outage, worth trying again. */
    private void send(String queue, Message message) {
        var answer = new CorrelationData();
        try {
            rabbit.send("", queue, message, answer);
            var confirm = answer.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.ack() || answer.getReturned() != null) {
                throw new TransientDataAccessResourceException("Not accepted by " + queue);
            }
        } catch (org.springframework.amqp.AmqpException | ExecutionException | TimeoutException e) {
            throw new TransientDataAccessResourceException("No broker", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransientDataAccessResourceException("Interrupted", e);
        }
    }
}
