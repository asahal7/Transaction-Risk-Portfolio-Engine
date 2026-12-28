package com.abdimaalik.portfolio.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A request to buy or sell. The caller chooses the idempotency key and reuses
 * it when retrying, so that the same request is never applied twice.
 */
public record Transaction(String idempotencyKey, Type type, String assetName, BigDecimal amount) {

    public static final int MAX_KEY_LENGTH = 255;

    public enum Type { BUY, SELL }

    public Transaction {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH
                || idempotencyKey.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Idempotency key must be 1 to " + MAX_KEY_LENGTH
                    + " characters with no control characters");
        }
        Objects.requireNonNull(type, "Transaction type cannot be null");
        Asset.requireValidName(assetName);
    }

    /** The signed change this transaction makes to the asset's value. */
    public BigDecimal delta() {
        return type == Type.BUY ? amount : amount.negate();
    }
}
