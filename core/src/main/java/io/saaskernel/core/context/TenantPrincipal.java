package io.saaskernel.core.context;

import java.util.Objects;

public record TenantPrincipal(
        String tenantId,
        String actorId,
        String planTier
) {
    public TenantPrincipal {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        Objects.requireNonNull(actorId, "actorId must not be null");
    }
}