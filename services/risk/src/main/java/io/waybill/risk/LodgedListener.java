package io.waybill.risk;

import io.waybill.contracts.DeclarationLodged;
import io.waybill.contracts.RiskAssessed;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Saves a decision, then sends it. There is no outbox here: the incoming event is only marked as
 * read after this method returns, so a crash in between delivers it again and the stored decision
 * is sent then.
 */
@Component
class LodgedListener {

    private final Decisions decisions;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    LodgedListener(Decisions decisions, KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.decisions = decisions;
        this.kafka = kafka;
        this.json = json;
    }

    @KafkaListener(topics = DeclarationLodged.TOPIC)
    void lodged(DeclarationLodged declaration) {
        var decision = decisions.decide(declaration);
        kafka.send(
                        RiskAssessed.TOPIC,
                        decision.declarationId().toString(),
                        json.writeValueAsString(decision))
                .join();
    }
}
