package io.saaskernel.worker.consumer;

import io.saaskernel.core.metering.UsageEvent;
import io.saaskernel.observability.log.LogMarkers;
import io.saaskernel.worker.ledger.BillingLedgerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class UsageEventListener {

    private static final Logger log = LoggerFactory.getLogger(UsageEventListener.class);

    private final BillingLedgerService ledgerService;

    public UsageEventListener(BillingLedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @KafkaListener(
            topics = "${saas.worker.topic:saas.usage.events}",
            groupId = "${saas.worker.group-id:saas-billing-worker}",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onUsageEvent(UsageEvent event) {
        MDC.put("tenant_id", event.tenantId());
        MDC.put("event_id", event.eventId().toString());
        if (event.traceId() != null) {
            MDC.put("trace_id", event.traceId());
        }
        try {
            boolean recorded = ledgerService.recordUsageEvent(event);
            if (recorded) {
                log.info(LogMarkers.APP,
                        "Recorded billing event entry_type={} credits_cu={} op={}",
                        event.entryType(), event.creditsCu(), event.operation());
            } else {
                log.info(LogMarkers.APP,
                        "Skipped duplicate billing event event_id={}",
                        event.eventId());
            }
        } finally {
            MDC.remove("tenant_id");
            MDC.remove("event_id");
            MDC.remove("trace_id");
        }
    }
}