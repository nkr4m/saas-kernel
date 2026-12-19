package io.saaskernel.metering.publisher;

import io.saaskernel.core.metering.UsageEvent;
import io.saaskernel.observability.log.LogMarkers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

public class UsageEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(UsageEventPublisher.class);

    private final KafkaTemplate<String, UsageEvent> kafkaTemplate;
    private final String topic;

    public UsageEventPublisher(KafkaTemplate<String, UsageEvent> kafkaTemplate, String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = (topic == null || topic.isBlank()) ? "saas.usage.events" : topic;
    }

    public void publish(UsageEvent event) {
        try {
            kafkaTemplate.send(topic, event.tenantId(), event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error(LogMarkers.APP,
                                    "Failed to publish UsageEvent event_id={} tenant_id={} credits={}",
                                    event.eventId(), event.tenantId(), event.creditsCu(), ex);
                        }
                    });
        } catch (Exception ex) {
            log.error(LogMarkers.APP,
                    "Synchronous failure enqueueing UsageEvent event_id={} tenant_id={}",
                    event.eventId(), event.tenantId(), ex);
        }
    }
}