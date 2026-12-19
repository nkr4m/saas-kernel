package io.saaskernel.containment.web;

import io.saaskernel.containment.bulkhead.TenantBulkheadRegistry;
import io.saaskernel.containment.ratelimit.CostResolver;
import io.saaskernel.containment.ratelimit.RateLimitDecision;
import io.saaskernel.containment.ratelimit.RedisTokenBucketRateLimiter;
import io.saaskernel.core.context.TenantContext;
import io.saaskernel.core.context.TenantPrincipal;
import io.saaskernel.observability.log.CanonicalLogLine;
import io.saaskernel.observability.log.LogMarkers;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

public class ContainmentFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ContainmentFilter.class);
    private static final Set<String> IGNORED_PATHS = Set.of("/actuator/health", "/actuator/prometheus");

    private final RedisTokenBucketRateLimiter rateLimiter;
    private final TenantBulkheadRegistry bulkheadRegistry;
    private final CostResolver costResolver;
    private final int bucketCapacity;
    private final double refillPerSecond;
    private final int maxConcurrency;

    public ContainmentFilter(RedisTokenBucketRateLimiter rateLimiter,
                             TenantBulkheadRegistry bulkheadRegistry,
                             CostResolver costResolver,
                             int bucketCapacity,
                             double refillPerSecond,
                             int maxConcurrency) {
        this.rateLimiter = rateLimiter;
        this.bulkheadRegistry = bulkheadRegistry;
        this.costResolver = costResolver != null ? costResolver : req -> 1;
        this.bucketCapacity = bucketCapacity;
        this.refillPerSecond = refillPerSecond;
        this.maxConcurrency = maxConcurrency;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return IGNORED_PATHS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Optional<TenantPrincipal> maybePrincipal = TenantContext.get();
        if (maybePrincipal.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        String tenantId = maybePrincipal.get().tenantId();
        int cost = costResolver.resolveCost(request);
        CanonicalLogLine line = CanonicalLogLine.current();

        // 1. Distributed weighted cost token bucket
        RateLimitDecision decision = rateLimiter.tryConsume(
                tenantId, bucketCapacity, refillPerSecond, cost);

        if (line != null) {
            line.put("request_cost", cost)
                .put("rate_limited", !decision.allowed())
                .put("rate_limit_remaining", decision.remainingTokens())
                .put("rate_limit_fallback", decision.degradedFallback() ? true : null);
        }

        if (!decision.allowed()) {
            long retrySec = decision.retryAfterSeconds();
            log.warn(LogMarkers.APP,
                    "Rate limit exceeded for tenant_id={} cost={} retry_after_s={}",
                    tenantId, cost, retrySec);
            writeTooManyRequests(response, "rate_limit_exceeded", retrySec);
            return;
        }

        // 2. Local per-tenant concurrency bulkhead
        try (TenantBulkheadRegistry.Lease lease = bulkheadRegistry.tryAcquire(tenantId, maxConcurrency)) {
            if (line != null) {
                line.put("concurrency_slot", lease.slotLabel());
            }
            if (!lease.acquired()) {
                if (line != null) {
                    line.put("bulkhead_rejected", true);
                }
                log.warn(LogMarkers.APP,
                        "Concurrency bulkhead full for tenant_id={} slot={}",
                        tenantId, lease.slotLabel());
                writeTooManyRequests(response, "concurrency_limit_exceeded", 1);
                return;
            }
            filterChain.doFilter(request, response);
        }
    }

    private void writeTooManyRequests(HttpServletResponse response,
                                      String reason,
                                      long retryAfterSeconds) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        response.setContentType("application/json");
        response.getWriter().write(
                "{\"error\":\"" + reason + "\",\"retry_after_seconds\":" + retryAfterSeconds + "}"
        );
    }
}