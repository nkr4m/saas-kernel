package io.saaskernel.tenancy.web;

import io.saaskernel.core.context.TenantContext;
import io.saaskernel.core.context.TenantPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class TenantFilter extends OncePerRequestFilter {

    private static final String HEADER_TENANT_ID = "X-Tenant-Id";
    private static final String HEADER_ACTOR_ID = "X-Actor-Id";
    private static final String HEADER_PLAN_TIER = "X-Plan-Tier";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String tenantId = request.getHeader(HEADER_TENANT_ID);
        if (tenantId == null || tenantId.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        String actorId = request.getHeader(HEADER_ACTOR_ID);
        if (actorId == null || actorId.isBlank()) {
            actorId = "anonymous";
        }
        String planTier = request.getHeader(HEADER_PLAN_TIER);
        if (planTier == null || planTier.isBlank()) {
            planTier = "FREE";
        }

        // Check against core/.../TenantPrincipal.java if your record takes extra fields (e.g., DeploymentMode)
        TenantPrincipal principal = new TenantPrincipal(tenantId.trim(), actorId.trim(), planTier.trim());
        TenantContext.set(principal);
        MDC.put("tenant_id", principal.tenantId());
        try {
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            MDC.remove("tenant_id");
        }
    }
}