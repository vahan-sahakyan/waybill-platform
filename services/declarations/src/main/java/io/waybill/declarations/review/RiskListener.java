package io.waybill.declarations.review;

import io.waybill.contracts.RiskAssessed;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class RiskListener {

    private final ReviewService reviews;

    RiskListener(ReviewService reviews) {
        this.reviews = reviews;
    }

    @KafkaListener(topics = RiskAssessed.TOPIC)
    void assessed(RiskAssessed risk) {
        reviews.setLane(risk.declarationId(), risk.lane(), risk.reasons());
    }
}
