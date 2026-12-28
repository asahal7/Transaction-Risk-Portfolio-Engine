package com.abdimaalik.portfolio.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoneyTest {

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.0001", "1.50000", "1E+3", "-5", "999999999999999.9999"})
    void acceptsValuesThatCanBeStoredExactly(String value) {
        assertTrue(Money.findProblem(new BigDecimal(value)).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00001", "1.23456", "1E-1000000"})
    void rejectsTooManyDecimalPlaces(String value) {
        assertEquals("must have at most 4 decimal places", Money.findProblem(new BigDecimal(value)).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000000000000000", "-1000000000000000", "1E+1000000000"})
    void rejectsValuesTooLargeToStore(String value) {
        assertTrue(Money.findProblem(new BigDecimal(value)).orElseThrow().startsWith("must not be greater than"));
    }

    @Test
    void rejectsNull() {
        assertEquals("must not be null", Money.findProblem(null).orElseThrow());
    }
}
