package io.waybill.declarations.review;

import io.waybill.contracts.DutyPaid;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class PaidListener {

    private final ReviewService reviews;

    PaidListener(ReviewService reviews) {
        this.reviews = reviews;
    }

    @KafkaListener(topics = DutyPaid.TOPIC)
    void paid(DutyPaid duty) {
        reviews.paid(duty.declarationId());
    }
}
