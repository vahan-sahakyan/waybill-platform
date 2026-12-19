package io.waybill.declarations;

import io.waybill.contracts.DeclarationAssessed;
import io.waybill.contracts.DeclarationLodged;
import io.waybill.contracts.GoodsReleased;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin.NewTopics;

/** The topics this service sends to. The dead-letter topic needs as many partitions as its own. */
@Configuration(proxyBeanMethods = false)
class Topics {

    private static final int PARTITIONS = 3;

    @Bean
    NewTopics declarationTopics() {
        return new NewTopics(
                topic(DeclarationLodged.TOPIC),
                topic(DeclarationLodged.TOPIC + "-dlt"),
                topic(DeclarationAssessed.TOPIC),
                topic(DeclarationAssessed.TOPIC + "-dlt"),
                topic(GoodsReleased.TOPIC),
                topic(GoodsReleased.TOPIC + "-dlt"));
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(PARTITIONS).build();
    }
}
