package io.saaskernel.metering.quota;

public record CreditResult(
        CreditOutcome outcome,
        long remainingCredits,
        long deltaCredits,
        boolean degradedFallback
) {
    public boolean permitted() {
        return outcome == CreditOutcome.ALLOWED || outcome == CreditOutcome.ALREADY_APPLIED;
    }
}