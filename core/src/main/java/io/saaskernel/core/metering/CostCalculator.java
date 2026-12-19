package io.saaskernel.core.metering;

@FunctionalInterface
public interface CostCalculator {
    /**
     * Returns deterministic credit units (CU) for an operation.
     * Return 0 for unbilled endpoints (health checks, metadata reads, etc.).
     */
    long calculateCredits(String httpMethod, String routePattern, String planTier);
}