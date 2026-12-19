package io.saaskernel.core.exception;

public class QuotaExceededException extends RuntimeException {

    private final String tenantId;
    private final long requiredCredits;
    private final long remainingCredits;

    public QuotaExceededException(String tenantId, long requiredCredits, long remainingCredits) {
        super("Insufficient credits for tenant '" + tenantId + "': required="
                + requiredCredits + ", remaining=" + remainingCredits);
        this.tenantId = tenantId;
        this.requiredCredits = requiredCredits;
        this.remainingCredits = remainingCredits;
    }

    public String tenantId() {
        return tenantId;
    }

    public long requiredCredits() {
        return requiredCredits;
    }

    public long remainingCredits() {
        return remainingCredits;
    }
}