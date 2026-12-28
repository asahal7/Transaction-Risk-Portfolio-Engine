package com.abdimaalik.portfolio.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TransactionTest {

    @Test
    void deltaIsPositiveForBuysAndNegativeForSells() {
        assertEquals(BigDecimal.TEN, new Transaction("k", Transaction.Type.BUY, "A", BigDecimal.TEN).delta());
        assertEquals(BigDecimal.TEN.negate(), new Transaction("k", Transaction.Type.SELL, "A", BigDecimal.TEN).delta());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "a\u0000b"})
    void rejectsInvalidKeys(String key) {
        assertThrows(IllegalArgumentException.class, () -> withKey(key));
    }

    @Test
    void keyLengthIsLimited() {
        assertDoesNotThrow(() -> withKey("k".repeat(255)));
        assertThrows(IllegalArgumentException.class, () -> withKey("k".repeat(256)));
    }

    @Test
    void typeAndAssetAreRequired() {
        assertThrows(NullPointerException.class, () -> new Transaction("k", null, "A", BigDecimal.TEN));
        assertThrows(IllegalArgumentException.class,
                () -> new Transaction("k", Transaction.Type.BUY, " ", BigDecimal.TEN));
    }

    private static Transaction withKey(String key) {
        return new Transaction(key, Transaction.Type.BUY, "A", BigDecimal.TEN);
    }
}
