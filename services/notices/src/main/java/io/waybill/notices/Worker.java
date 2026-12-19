package io.waybill.notices;

import io.waybill.notices.Notice.Key;
import java.util.List;
import java.util.Map;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
class Worker {

    private final Notices notices;
    private final Queues queues;
    private final JsonMapper json;
    private final int attempts;

    Worker(Notices notices, Queues queues, JsonMapper json, NoticeProperties properties) {
        this.notices = notices;
        this.queues = queues;
        this.json = json;
        this.attempts = properties.attempts();
    }

    @RabbitListener(queues = Queues.WORK)
    void work(Message message) {
        Key key;
        try {
            key = json.readValue(message.getBody(), Key.class);
        } catch (JacksonException e) {
            queues.bury(message, e);
            return;
        }
        try {
            notices.send(key);
        } catch (RuntimeException e) {
            if (failedBefore(message) + 1 >= attempts) {
                queues.bury(message, e);
            } else {
                throw new AmqpRejectAndDontRequeueException("Again later", e);
            }
        }
    }

    /** The broker keeps count of how often a message was thrown out of which queue. */
    private static long failedBefore(Message message) {
        List<Map<String, ?>> deaths = message.getMessageProperties().getXDeathHeader();
        if (deaths == null) {
            return 0;
        }
        return deaths.stream()
                .filter(death -> Queues.WORK.equals(String.valueOf(death.get("queue"))))
                .mapToLong(death -> ((Number) death.get("count")).longValue())
                .sum();
    }
}
