package io.saaskernel.containment.fairqueue;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public class WeightedFairQueue<T> {

    private final int maxPerTenant;
    private final int maxTotal;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();
    private final Map<String, TenantQueue<T>> queues = new HashMap<>();
    private final Deque<String> activeTenants = new ArrayDeque<>();
    private int totalSize = 0;

    public WeightedFairQueue(int maxPerTenant, int maxTotal) {
        if (maxPerTenant <= 0 || maxTotal <= 0) {
            throw new IllegalArgumentException("Queue bounds must be > 0");
        }
        this.maxPerTenant = maxPerTenant;
        this.maxTotal = maxTotal;
    }

    public boolean offer(String tenantId, T item, int weight) {
        if (tenantId == null || tenantId.isBlank() || item == null) {
            throw new IllegalArgumentException("tenantId and item must be non-null/non-blank");
        }
        int effectiveWeight = Math.max(1, weight);

        lock.lock();
        try {
            if (totalSize >= maxTotal) {
                return false;
            }
            TenantQueue<T> tq = queues.get(tenantId);
            if (tq == null) {
                tq = new TenantQueue<>(effectiveWeight);
                queues.put(tenantId, tq);
                activeTenants.addLast(tenantId);
            } else {
                if (tq.queue.size() >= maxPerTenant) {
                    return false;
                }
                tq.weight = effectiveWeight;
            }
            tq.queue.addLast(item);
            totalSize++;
            notEmpty.signal();
            return true;
        } finally {
            lock.unlock();
        }
    }

    public T poll(long timeout, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(timeout);
        lock.lockInterruptibly();
        try {
            while (activeTenants.isEmpty()) {
                if (nanos <= 0L) {
                    return null;
                }
                nanos = notEmpty.awaitNanos(nanos);
            }
            String tenantId = activeTenants.peekFirst();
            TenantQueue<T> tq = queues.get(tenantId);
            if (tq.remaining <= 0) {
                tq.remaining = tq.weight;
            }
            T item = tq.queue.pollFirst();
            tq.remaining--;
            totalSize--;

            if (tq.queue.isEmpty()) {
                activeTenants.pollFirst();
                queues.remove(tenantId);
            } else if (tq.remaining <= 0) {
                activeTenants.pollFirst();
                activeTenants.addLast(tenantId);
            }
            return item;
        } finally {
            lock.unlock();
        }
    }

    public int totalSize() {
        lock.lock();
        try {
            return totalSize;
        } finally {
            lock.unlock();
        }
    }

    public int sizeForTenant(String tenantId) {
        lock.lock();
        try {
            TenantQueue<T> tq = queues.get(tenantId);
            return tq != null ? tq.queue.size() : 0;
        } finally {
            lock.unlock();
        }
    }

    private static final class TenantQueue<T> {
        final Deque<T> queue = new ArrayDeque<>();
        int weight;
        int remaining;

        TenantQueue(int weight) {
            this.weight = weight;
            this.remaining = weight;
        }
    }
}