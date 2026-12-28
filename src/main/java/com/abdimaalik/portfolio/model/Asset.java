package com.abdimaalik.portfolio.model;

import java.math.BigDecimal;

public final class Asset {
    public static final int MAX_NAME_LENGTH = 255;

    private final String name;
    private final BigDecimal value;
    private final double risk; // risk factor between 0 and 1
    private final long version; // increases by one with every change to the value

    public Asset(String name, BigDecimal value, double risk) {
        this(name, value, risk, 0);
    }

    public Asset(String name, BigDecimal value, double risk, long version) {
        requireValidName(name);
        Money.findProblem(value).ifPresent(problem -> {
            throw new IllegalArgumentException("Asset value " + problem + ".");
        });
        if (value.signum() < 0) {
            throw new IllegalArgumentException("Asset value cannot be negative.");
        }
        // Written so that NaN, which fails every comparison, is rejected too.
        if (!(risk >= 0 && risk <= 1)) {
            throw new IllegalArgumentException("Risk must be between 0 and 1.");
        }
        this.name = name;
        this.value = value;
        this.risk = risk;
        this.version = version;
    }

    /** Not blank, short enough for its column, and safe to store and log. */
    public static boolean isValidName(String name) {
        return name != null && !name.isBlank() && name.length() <= MAX_NAME_LENGTH
                && name.chars().noneMatch(Character::isISOControl);
    }

    static void requireValidName(String name) {
        if (!isValidName(name)) {
            throw new IllegalArgumentException("Asset name must be 1 to " + MAX_NAME_LENGTH
                    + " characters, not blank, with no control characters");
        }
    }

    public String getName() {
        return name;
    }

    public BigDecimal getValue() {
        return value;
    }

    public double getRisk() {
        return risk;
    }

    public long getVersion() {
        return version;
    }

    @Override
    public String toString() {
        return name + " | Value: " + value + " | Risk: " + risk;
    }
}
