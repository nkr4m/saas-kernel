package io.saaskernel.core.exception;

public class TenantMismatchException extends RuntimeException {

    private final String expectedTenantId;
    private final String actualTenantId;

    public TenantMismatchException(String expectedTenantId, String actualTenantId) {
        super("Tenant mismatch: expected='" + expectedTenantId + "', actual='" + actualTenantId + "'");
        this.expectedTenantId = expectedTenantId;
        this.actualTenantId = actualTenantId;
    }

    public TenantMismatchException(String message) {
        super(message);
        this.expectedTenantId = null;
        this.actualTenantId = null;
    }

    public String expectedTenantId() {
        return expectedTenantId;
    }

    public String actualTenantId() {
        return actualTenantId;
    }
}