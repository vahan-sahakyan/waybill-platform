package io.waybill.notices;

import io.waybill.contracts.DeclarationAssessed;
import io.waybill.contracts.GoodsReleased;
import io.waybill.notices.Notice.Kind;
import java.time.Instant;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Turns what happened into work. Saved first, then queued: the event is only marked as read after
 * that, so a crash in between delivers it again.
 */
@Component
class EventListener {

    private final NoticeRepository notices;
    private final Queues queues;

    EventListener(NoticeRepository notices, Queues queues) {
        this.notices = notices;
        this.queues = queues;
    }

    @KafkaListener(topics = DeclarationAssessed.TOPIC)
    void assessed(DeclarationAssessed d) {
        // nobody pays zero, the goods are released right away
        if (d.totalDuty().signum() > 0) {
            accept(
                    new Notice(
                            d.declarationId(),
                            Kind.TO_PAY,
                            d.traderId(),
                            d.totalDuty(),
                            Instant.now(),
                            null));
        }
    }

    @KafkaListener(topics = GoodsReleased.TOPIC)
    void released(GoodsReleased d) {
        accept(
                new Notice(
                        d.declarationId(),
                        Kind.RELEASED,
                        d.traderId(),
                        d.totalDuty(),
                        d.releasedAt(),
                        null));
    }

    private void accept(Notice notice) {
        notices.add(notice);
        queues.add(notice.key());
    }
}
