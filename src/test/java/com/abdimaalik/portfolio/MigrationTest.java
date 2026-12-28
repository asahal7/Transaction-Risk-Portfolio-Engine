package com.abdimaalik.portfolio;

import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.service.PortfolioService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Starts the real application, with its own configuration, against fresh and pre-Flyway databases. */
class MigrationTest extends IntegrationTest {

    @Test
    void existingDatabaseIsUpgradedWithoutLosingData() throws Exception {
        String url = createLegacyDatabase("legacy_db");
        JdbcTemplate jdbc = new JdbcTemplate(connectTo(url));
        jdbc.update("INSERT INTO assets VALUES ('AAPL', 1500, 0.2)");
        jdbc.update("INSERT INTO applied_transactions VALUES (gen_random_uuid())");
        jdbc.update("INSERT INTO audit_log (transaction_id, status, before_total_value, after_total_value) "
                + "SELECT transaction_id, 'APPLIED', 1000, 1500 FROM applied_transactions");

        try (ConfigurableApplicationContext app = startApplication(url)) {
            PortfolioService portfolio = app.getBean(PortfolioService.class);
            assertMoney("1500", portfolio.getTotalValue());
            assertEquals(1, portfolio.getAuditLog(0, 10).items().size());
            String oldId = jdbc.queryForObject("SELECT idempotency_key FROM idempotency_keys", String.class);
            assertEquals(oldId, portfolio.getAuditLog(0, 10).items().get(0).idempotencyKey());

            assertEquals(AuditEntry.EventType.LEGACY, portfolio.getAuditLog(0, 10).items().get(0).eventType());

            portfolio.applyTransaction(trade(Transaction.Type.BUY, "AAPL", BigDecimal.valueOf(500)));
            assertMoney("2000", portfolio.getTotalValue());
            // What an old id was used for is unknown, so reusing it must not apply anything.
            assertEquals(RejectionReason.Code.IDEMPOTENCY_KEY_CONFLICT, portfolio.applyTransaction(
                    new Transaction(oldId, Transaction.Type.BUY, "AAPL", BigDecimal.valueOf(500)))
                    .entry().reasons().get(0).code());
            assertMoney("2000", portfolio.getTotalValue());
            assertEquals(AuditEntry.Status.APPLIED, portfolio.getAuditLog(0, 10).items().get(1).status());
        }

        // Restarting must not try to migrate again.
        startApplication(url).close();
        assertEquals(2000, jdbc.queryForObject("SELECT value FROM assets", Integer.class));
    }

    @Test
    void freshAndUpgradedDatabasesEndUpWithTheSameSchema() throws Exception {
        String freshUrl = createDatabase("fresh_schema_db");
        String upgradedUrl = createLegacyDatabase("upgraded_schema_db");

        startApplication(freshUrl).close();
        startApplication(upgradedUrl).close();

        assertEquals(describeSchema(freshUrl), describeSchema(upgradedUrl));
    }

    @Test
    void doublesAreConvertedToExactDecimals() throws Exception {
        String url = createLegacyDatabase("money_db");
        JdbcTemplate jdbc = new JdbcTemplate(connectTo(url));
        jdbc.update("INSERT INTO assets VALUES ('sum', 0.1::float8 + 0.2::float8, 0), ('long', 12345678901234.5678, 0)");

        startApplication(url).close();

        assertEquals(new BigDecimal("0.3000"), valueIn(jdbc, "sum"));
        // A double only holds about 16 digits; all of those must survive.
        assertEquals(new BigDecimal("12345678901234.5680"), valueIn(jdbc, "long"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "1e15"})
    void migrationStopsOnValuesItCannotConvert(String value) throws Exception {
        String url = createLegacyDatabase("bad_" + value.toLowerCase());
        JdbcTemplate jdbc = new JdbcTemplate(connectTo(url));
        jdbc.update("INSERT INTO assets VALUES ('broken', ?::float8, 0)", value);

        Exception failure = assertThrows(Exception.class, () -> startApplication(url));

        assertTrue(NestedExceptionUtils.getMostSpecificCause(failure).getMessage().contains("Correct these assets first: broken="));
        assertEquals("double precision", jdbc.queryForObject(
                "SELECT data_type FROM information_schema.columns WHERE table_name = 'assets' AND column_name = 'value'",
                String.class), "a failed migration must leave the table unchanged");
    }

    private static BigDecimal valueIn(JdbcTemplate jdbc, String asset) {
        return jdbc.queryForObject("SELECT value FROM assets WHERE name = ?", BigDecimal.class, asset);
    }

    private String createLegacyDatabase(String name) throws Exception {
        String url = createDatabase(name);
        try (Connection conn = connectTo(url).getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("legacy-schema.sql"));
        }
        return url;
    }

    private String createDatabase(String name) {
        new JdbcTemplate(dataSource).execute("CREATE DATABASE " + name);
        return "jdbc:postgresql://%s:%d/%s".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), name);
    }

    private static DriverManagerDataSource connectTo(String url) {
        return new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static ConfigurableApplicationContext startApplication(String url) {
        return new SpringApplicationBuilder(PortfolioApplication.class).run(
                "--server.port=0",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword());
    }

    /** Every column and constraint, as text, excluding Flyway's own table. */
    private static List<String> describeSchema(String url) {
        List<String> schema = new JdbcTemplate(connectTo(url)).queryForList("""
                SELECT concat_ws(' ', table_name, column_name, data_type, character_maximum_length,
                                 numeric_precision, numeric_scale, is_nullable, column_default)
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                UNION ALL
                SELECT concat_ws(' ', conrelid::regclass, conname, pg_get_constraintdef(oid))
                FROM pg_constraint
                WHERE connamespace = 'public'::regnamespace
                  AND conrelid::regclass::text <> 'flyway_schema_history'
                ORDER BY 1
                """, String.class);
        assertTrue(schema.stream().anyMatch(line -> line.startsWith("assets value ")));
        return schema;
    }
}
