package io.saaskernel.core.metering;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record UsageEvent(
        UUID eventId,
        String tenantId,
        String actorId,
        String traceId,
        String operation,
        EntryType entryType,
        long creditsCu,
        String pricingVersion,
        int httpStatus,
        Instant occurredAt
) {
    public UsageEvent {
        Objects.requireNonNull(eventId, "eventId must not be null");
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        Objects.requireNonNull(actorId, "actorId must not be null");
        Objects.requireNonNull(operation, "operation must not be null");
        Objects.requireNonNull(entryType, "entryType must not be null");
        Objects.requireNonNull(pricingVersion, "pricingVersion must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        if (entryType == EntryType.CHARGE && creditsCu <= 0) {
            throw new IllegalArgumentException("CHARGE creditsCu must be > 0");
        }
        if (entryType == EntryType.REFUND && creditsCu >= 0) {
            throw new IllegalArgumentException("REFUND creditsCu must be < 0");
        }
        if (entryType == EntryType.ADJUSTMENT && creditsCu == 0) {
            throw new IllegalArgumentException("ADJUSTMENT creditsCu must be != 0");
        }
    }
}