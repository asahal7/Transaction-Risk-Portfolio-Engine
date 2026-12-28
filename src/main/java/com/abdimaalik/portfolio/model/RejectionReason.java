package com.abdimaalik.portfolio.model;

public record RejectionReason(Code code, String message) {

    public enum Code {
        INVALID_AMOUNT,
        NEGATIVE_OR_ZERO_AMOUNT,
        UNKNOWN_ASSET,
        INSUFFICIENT_ASSET_VALUE,
        VALUE_LIMIT_EXCEEDED,
        IDEMPOTENCY_KEY_CONFLICT,

        // No longer produced, but may be present in older audit entries.
        NULL_TRANSACTION,
        DUPLICATE_TRANSACTION
    }
}
