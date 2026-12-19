package io.saaskernel.containment.ratelimit;

public record RateLimitDecision(
        boolean allowed,
        long remainingTokens,
        long retryAfterMillis,
        boolean degradedFallback
) {
    public long retryAfterSeconds() {
        if (allowed || retryAfterMillis <= 0) {
            return 0;
        }
        return Math.max(1L, (retryAfterMillis + 999L) / 1000L);
    }
}