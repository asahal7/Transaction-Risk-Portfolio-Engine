package com.abdimaalik.portfolio.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AssetTest {

    @Test
    void acceptsBoundaryValues() {
        assertDoesNotThrow(() -> new Asset("A", BigDecimal.ZERO, 0));
        assertDoesNotThrow(() -> new Asset("A", Money.MAX, 1));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"-0.0001", "0.00001", "1E+15"})
    void rejectsInvalidValues(BigDecimal value) {
        assertThrows(IllegalArgumentException.class, () -> new Asset("A", value, 0.5));
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.01, 1.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void rejectsInvalidRisk(double risk) {
        assertThrows(IllegalArgumentException.class, () -> new Asset("A", BigDecimal.ONE, risk));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "A\u0000B", "A\nB"})
    void rejectsInvalidNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> new Asset(name, BigDecimal.ONE, 0.5));
    }

    @Test
    void rejectsNamesLongerThanTheColumn() {
        assertDoesNotThrow(() -> new Asset("A".repeat(255), BigDecimal.ONE, 0.5));
        assertThrows(IllegalArgumentException.class, () -> new Asset("A".repeat(256), BigDecimal.ONE, 0.5));
    }
}
