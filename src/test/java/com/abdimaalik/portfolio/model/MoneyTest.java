package com.abdimaalik.portfolio.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    @ParameterizedTest
    @CsvSource({
            "0.0005, 0.9, 0.0004",     // 0.00045: tie, rounds down to even
            "0.0015, 0.9, 0.0014",     // 0.00135: tie, rounds up to even
            "0.0001, 1.6, 0.0002",     // 0.00016: above half
            "0.0001, 1.4, 0.0001",     // 0.00014: below half
            "1000, 1.000001, 1000.0010",
            "0, 1.1, 0.0000"
    })
    void appliesRatesRoundingHalfToEven(BigDecimal value, BigDecimal rate, BigDecimal expected) {
        assertEquals(expected, Money.applyRate(value, rate));
    }
}
