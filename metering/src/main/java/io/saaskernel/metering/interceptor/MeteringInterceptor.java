package io.saaskernel.metering.interceptor;

import io.saaskernel.core.context.TenantContext;
import io.saaskernel.core.context.TenantPrincipal;
import io.saaskernel.core.id.UuidV7;
import io.saaskernel.core.metering.CostCalculator;
import io.saaskernel.core.metering.EntryType;
import io.saaskernel.core.metering.UsageEvent;
import io.saaskernel.metering.publisher.UsageEventPublisher;
import io.saaskernel.metering.quota.CreditOutcome;
import io.saaskernel.metering.quota.CreditResult;
import io.saaskernel.metering.quota.RedisCreditQuotaService;
import io.saaskernel.observability.log.CanonicalLogLine;
import io.saaskernel.observability.log.LogMarkers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public class MeteringInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(MeteringInterceptor.class);
    private static final String CHARGE_ATTR = MeteringInterceptor.class.getName() + ".CHARGE";

    private final RedisCreditQuotaService quotaService;
    private final UsageEventPublisher publisher;
    private final CostCalculator costCalculator;
    private final String pricingVersion;

    public MeteringInterceptor(RedisCreditQuotaService quotaService,
                               UsageEventPublisher publisher,
                               CostCalculator costCalculator,
                               String pricingVersion) {
        this.quotaService = quotaService;
        this.publisher = publisher;
        this.costCalculator = costCalculator;
        this.pricingVersion = (pricingVersion == null || pricingVersion.isBlank()) ? "v1.0" : pricingVersion;
    }

    @Override
    public boolean preHandle(HttpServletRequest request,
                             HttpServletResponse response,
                             Object handler) throws IOException {
        Optional<TenantPrincipal> maybePrincipal = TenantContext.get();
        if (maybePrincipal.isEmpty()) {
            return true;
        }

        TenantPrincipal principal = maybePrincipal.get();
        String routePattern = resolveRoutePattern(request);
        long cost = costCalculator.calculateCredits(request.getMethod(), routePattern, principal.planTier());
        if (cost <= 0) {
            return true;
        }

        CreditResult result = quotaService.consume(principal.tenantId(), cost);
        CanonicalLogLine line = CanonicalLogLine.current();
        if (line != null) {
            line.put("credits_required", cost)
                .put("credits_remaining", result.remainingCredits())
                .put("pricing_version", pricingVersion);
        }

        if (result.outcome() == CreditOutcome.INSUFFICIENT_CREDITS) {
            if (line != null) {
                line.put("quota_exceeded", true);
            }
            log.warn(LogMarkers.APP,
                    "Insufficient credits for tenant_id={} required={} remaining={}",
                    principal.tenantId(), cost, result.remainingCredits());
            writePaymentRequired(response, cost, result.remainingCredits());
            return false;
        }

        if (!result.permitted() && !result.degradedFallback()) {
            log.warn(LogMarkers.APP,
                    "Credit check blocked (fail-closed) for tenant_id={} outcome={}",
                    principal.tenantId(), result.outcome());
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"metering_unavailable\"}");
            return false;
        }

        boolean deducted = (result.outcome() == CreditOutcome.ALLOWED);
        String operation = request.getMethod() + " " + routePattern;
        UUID eventId = UuidV7.generate();
        request.setAttribute(CHARGE_ATTR, new PendingCharge(
                eventId,
                principal.tenantId(),
                principal.actorId(),
                MDC.get("trace_id"),
                operation,
                cost,
                deducted
        ));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request,
                                HttpServletResponse response,
                                Object handler,
                                Exception ex) {
        Object attr = request.getAttribute(CHARGE_ATTR);
        if (!(attr instanceof PendingCharge charge)) {
            return;
        }
        request.removeAttribute(CHARGE_ATTR);

        int status = ex != null ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();
        CanonicalLogLine line = CanonicalLogLine.current();

        // Skip billing on server errors, rate limits, and quota rejections
        if (status >= 500 || status == 429 || status == 402) {
            if (charge.deducted()) {
                quotaService.rollback(charge.tenantId(), charge.eventId(), charge.cost());
            }
            if (line != null) {
                line.put("billing_skipped", true)
                    .put("billing_refunded", charge.deducted());
            }
            return;
        }

        UsageEvent event = new UsageEvent(
                charge.eventId(),
                charge.tenantId(),
                charge.actorId(),
                charge.traceId(),
                charge.operation(),
                EntryType.CHARGE,
                charge.cost(),
                pricingVersion,
                status,
                Instant.now()
        );
        publisher.publish(event);

        if (line != null) {
            line.put("billing_event_id", charge.eventId().toString())
                .put("credits_charged", charge.cost());
        }
    }

    private static String resolveRoutePattern(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return pattern != null ? pattern.toString() : request.getRequestURI();
    }

    private static void writePaymentRequired(HttpServletResponse response,
                                             long required,
                                             long remaining) throws IOException {
        response.setStatus(HttpServletResponse.SC_PAYMENT_REQUIRED);
        response.setContentType("application/json");
        response.getWriter().write(
                "{\"error\":\"insufficient_credits\",\"required\":" + required
                        + ",\"remaining\":" + remaining + "}"
        );
    }

    private record PendingCharge(
            UUID eventId,
            String tenantId,
            String actorId,
            String traceId,
            String operation,
            long cost,
            boolean deducted
    ) {}
}