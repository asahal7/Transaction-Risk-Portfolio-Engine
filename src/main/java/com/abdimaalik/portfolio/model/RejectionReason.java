package com.abdimaalik.portfolio.model;

public final class RejectionReason {

    public enum Code {
        /** No longer produced, but may be present in older audit entries. */
        NULL_TRANSACTION,
        DUPLICATE_TRANSACTION,
        UNKNOWN_ASSET,
        INVALID_AMOUNT,
        NEGATIVE_OR_ZERO_AMOUNT,
        INSUFFICIENT_ASSET_VALUE,
        VALUE_LIMIT_EXCEEDED
    }

    private final Code code;
    private final String message;

    public RejectionReason(Code code, String message) {
        this.code = code;
        this.message = message;
    }

    public Code getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
