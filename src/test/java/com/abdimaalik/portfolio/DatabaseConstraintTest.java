package com.abdimaalik.portfolio;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** Writes straight to the database, bypassing the Java checks. */
class DatabaseConstraintTest extends IntegrationTest {

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO assets (name, value, risk) VALUES ('AAPL', 100, 0.2)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.0001", "NaN", "Infinity", "1e15"})
    void assetValueMustBeAStorableNonNegativeNumber(String value) {
        assertRefused("UPDATE assets SET value = '" + value + "'::numeric");
    }

    @Test
    void balanceCannotBeDrivenBelowZero() {
        assertRefused("UPDATE assets SET value = value - 100.0001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.1", "1.1", "NaN"})
    void riskMustBeBetweenZeroAndOne(String risk) {
        assertRefused("UPDATE assets SET risk = '" + risk + "'::float8");
    }

    private void assertRefused(String sql) {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql));
    }
}
