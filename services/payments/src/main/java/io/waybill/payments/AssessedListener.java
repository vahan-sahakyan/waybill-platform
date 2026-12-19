package io.waybill.payments;

import io.waybill.contracts.DeclarationAssessed;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class AssessedListener {

    private final Payments payments;

    AssessedListener(Payments payments) {
        this.payments = payments;
    }

    @KafkaListener(topics = DeclarationAssessed.TOPIC)
    void assessed(DeclarationAssessed declaration) {
        payments.owe(declaration);
    }
}
