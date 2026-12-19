package io.saaskernel.containment.ratelimit;

import jakarta.servlet.http.HttpServletRequest;

@FunctionalInterface
public interface CostResolver {
    int resolveCost(HttpServletRequest request);
}