package io.saaskernel.observability.filter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import io.saaskernel.core.context.TenantContext;
import io.saaskernel.core.context.TenantPrincipal;
import org.slf4j.MDC;
import org.slf4j.Marker;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public class DynamicPerTenantDebugTurboFilter extends TurboFilter {

    private static final String MDC_TENANT_KEY = "tenant_id";
    private static final int MAX_CACHE_ENTRIES = 10_000;
    private static final ThreadLocal<Boolean> IN_EVALUATION = new ThreadLocal<>();

    private final Predicate<String> tenantDebugLookup;
    private final long cacheTtlNanos;
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public DynamicPerTenantDebugTurboFilter(Predicate<String> tenantDebugLookup) {
        this(tenantDebugLookup, Duration.ZERO);
    }

    public DynamicPerTenantDebugTurboFilter(Predicate<String> tenantDebugLookup, Duration cacheTtl) {
        this.tenantDebugLookup = Objects.requireNonNull(tenantDebugLookup, "tenantDebugLookup must not be null");
        Objects.requireNonNull(cacheTtl, "cacheTtl must not be null");
        if (cacheTtl.isNegative()) {
            throw new IllegalArgumentException("cacheTtl must not be negative");
        }
        this.cacheTtlNanos = cacheTtl.toNanos();
    }

    @Override
    public FilterReply decide(
            Marker marker,
            Logger logger,
            Level level,
            String format,
            Object[] params,
            Throwable t) {
        if (level == null || level.toInt() != Level.DEBUG_INT) {
            return FilterReply.NEUTRAL;
        }
        if (Boolean.TRUE.equals(IN_EVALUATION.get())) {
            return FilterReply.NEUTRAL;
        }

        IN_EVALUATION.set(Boolean.TRUE);
        try {
            String tenantId = resolveTenantId();
            if (tenantId == null || tenantId.isBlank()) {
                return FilterReply.NEUTRAL;
            }
            return isDebugEnabled(tenantId) ? FilterReply.ACCEPT : FilterReply.NEUTRAL;
        } finally {
            IN_EVALUATION.remove();
        }
    }

    public boolean isDebugEnabled(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return false;
        }
        if (cacheTtlNanos <= 0L) {
            return lookupSafely(tenantId);
        }

        long now = System.nanoTime();
        CacheEntry cached = cache.get(tenantId);
        if (cached != null && cached.expiresAtNanos() - now > 0L) {
            return cached.enabled();
        }

        boolean enabled = lookupSafely(tenantId);
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.entrySet().removeIf(entry -> entry.getValue().expiresAtNanos() - now <= 0L);
        }
        if (cache.size() < MAX_CACHE_ENTRIES) {
            cache.put(tenantId, new CacheEntry(enabled, now + cacheTtlNanos));
        }
        return enabled;
    }

    @Override
    public void stop() {
        cache.clear();
        IN_EVALUATION.remove();
        super.stop();
    }

    private boolean lookupSafely(String tenantId) {
        try {
            return tenantDebugLookup.test(tenantId);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private String resolveTenantId() {
        String fromContext = TenantContext.get()
                .map(TenantPrincipal::tenantId)
                .orElse(null);
        if (fromContext != null && !fromContext.isBlank()) {
            return fromContext;
        }
        return MDC.get(MDC_TENANT_KEY);
    }

    private record CacheEntry(boolean enabled, long expiresAtNanos) {
    }
}