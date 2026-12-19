package io.saaskernel.containment.bulkhead;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class TenantBulkheadRegistry {

    private final ConcurrentHashMap<String, Slot> slots = new ConcurrentHashMap<>();

    public Lease tryAcquire(String tenantId, int maxConcurrent) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        if (maxConcurrent <= 0) {
            throw new IllegalArgumentException("maxConcurrent must be > 0");
        }

        boolean[] acquired = {false};
        int[] observed = {0};

        slots.compute(tenantId, (key, existing) -> {
            int current = existing != null ? existing.inFlight() : 0;
            if (current >= maxConcurrent) {
                observed[0] = current;
                return existing;
            }
            int next = current + 1;
            acquired[0] = true;
            observed[0] = next;
            return new Slot(next);
        });

        if (!acquired[0]) {
            return new Lease(false, observed[0], maxConcurrent, null);
        }

        AtomicBoolean released = new AtomicBoolean(false);
        return new Lease(true, observed[0], maxConcurrent, () -> {
            if (released.compareAndSet(false, true)) {
                release(tenantId);
            }
        });
    }

    public int inFlight(String tenantId) {
        Slot slot = slots.get(tenantId);
        return slot != null ? slot.inFlight() : 0;
    }

    public int activeTenantCount() {
        return slots.size();
    }

    private void release(String tenantId) {
        slots.computeIfPresent(tenantId, (key, existing) -> {
            int next = existing.inFlight() - 1;
            return next <= 0 ? null : new Slot(next);
        });
    }

    private record Slot(int inFlight) {}

    public record Lease(boolean acquired, int inFlight, int limit, Runnable releaser)
            implements AutoCloseable {

        @Override
        public void close() {
            if (acquired && releaser != null) {
                releaser.run();
            }
        }

        public String slotLabel() {
            return inFlight + "/" + limit;
        }
    }
}