package com.abdimaalik.portfolio.model;

import java.math.BigDecimal;
import java.util.UUID;

public final class Transaction {
    public enum Type { BUY, SELL }

    private final UUID id;
    private final Type type;
    private final String assetname;
    private final BigDecimal amount;

    public Transaction(Type type, String assetname, BigDecimal amount) {
        if (type == null) {
            throw new IllegalArgumentException("Transaction type cannot be null");
        }
        Asset.requireValidName(assetname);

        this.type = type;
        this.assetname = assetname;
        this.amount = amount;
        this.id = UUID.randomUUID();
    }

    public UUID getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public String getAssetName() {
        return assetname;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    /** The signed change this transaction makes to the asset's value. */
    public BigDecimal getDelta() {
        return type == Type.BUY ? amount : amount.negate();
    }

    @Override
    public String toString() {
        return "ID: " + id + " | " + type + " " + assetname + " | Amount: " + amount;
    }
}

