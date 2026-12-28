package com.abdimaalik.portfolio.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/** The rules for monetary values, matching the NUMERIC(19,4) columns that store them. */
public final class Money {

    public static final int DECIMAL_PLACES = 4;
    public static final BigDecimal MAX = new BigDecimal("999999999999999.9999");

    private Money() {
    }

    /** Explains why the value cannot be stored exactly, or returns empty if it can. */
    public static Optional<String> findProblem(BigDecimal value) {
        if (value == null) {
            return Optional.of("must not be null");
        }
        // Magnitude first: it is cheap even for inputs like 1E+1000000000.
        if (value.abs().compareTo(MAX) > 0) {
            return Optional.of("must not be greater than " + MAX);
        }
        if (value.stripTrailingZeros().scale() > DECIMAL_PLACES) {
            return Optional.of("must have at most " + DECIMAL_PLACES + " decimal places");
        }
        return Optional.empty();
    }

    /**
     * Multiplies a value by a market rate. This is the only place money is
     * rounded: half to even, so ties do not drift in one direction over time.
     */
    public static BigDecimal applyRate(BigDecimal value, BigDecimal rate) {
        return value.multiply(rate).setScale(DECIMAL_PLACES, RoundingMode.HALF_EVEN);
    }
}
