package io.saaskernel.metering.quota;

public enum CreditOutcome {
    ALLOWED,
    ALREADY_APPLIED,
    INSUFFICIENT_CREDITS,
    WALLET_MISSING,
    RESERVATION_MISSING,
    UNAVAILABLE
}