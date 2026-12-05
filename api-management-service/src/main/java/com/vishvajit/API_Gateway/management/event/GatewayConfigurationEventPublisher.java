package com.vishvajit.API_Gateway.management.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
public class GatewayConfigurationEventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String topic;

    public GatewayConfigurationEventPublisher(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${gateway.kafka.configuration-topic}") String topic
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public  void publishToKafka(GatewayConfigurationChangeEvent event) {
        String key = event.getOrganizationId() + ":" + event.getEventId();

        try {

            kafkaTemplate.send(topic, key, objectMapper.writeValueAsString(event))
                    .whenComplete((result, exception) -> {
                        log.atInfo().log("Published events result: "+result);

                        log.atError().setCause(exception)
                                .log(
                                    "Exception occurs while publishing event: "
                                    + exception.getMessage()
                                );
                    });

        } catch (Exception e) {
            log.atError()
                    .setCause(e)
                    .log("Could not create gateway configuration event: "+ event.getEventType());
        }
    }
}
