package io.saaskernel.core.context;

import java.util.Optional;

public final class TenantContext {

    private static final ThreadLocal<TenantPrincipal> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    public static void set(TenantPrincipal principal) {
        CURRENT.set(principal);
    }

    public static Optional<TenantPrincipal> get() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static TenantPrincipal require() {
        TenantPrincipal principal = CURRENT.get();
        if (principal == null) {
            throw new IllegalStateException("No TenantPrincipal bound to the current thread");
        }
        return principal;
    }

    public static String requireTenantId() {
        return require().tenantId();
    }

    public static void clear() {
        CURRENT.remove();
    }
}