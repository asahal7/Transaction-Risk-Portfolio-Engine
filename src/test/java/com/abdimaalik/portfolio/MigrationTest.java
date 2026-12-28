package com.abdimaalik.portfolio;

import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.service.PortfolioService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Starts the real application, with its own configuration, against fresh and pre-Flyway databases. */
class MigrationTest extends IntegrationTest {

    @Test
    void existingDatabaseIsUpgradedWithoutLosingData() throws Exception {
        String url = createDatabase("legacy_db");
        DriverManagerDataSource legacy = connectTo(url);
        try (Connection conn = legacy.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("legacy-schema.sql"));
        }
        JdbcTemplate jdbc = new JdbcTemplate(legacy);
        jdbc.update("INSERT INTO assets VALUES ('AAPL', 1500, 0.2)");
        jdbc.update("INSERT INTO applied_transactions VALUES (gen_random_uuid())");
        jdbc.update("INSERT INTO audit_log (transaction_id, status, before_total_value, after_total_value) "
                + "SELECT transaction_id, 'APPLIED', 1000, 1500 FROM applied_transactions");

        try (ConfigurableApplicationContext app = startApplication(url)) {
            PortfolioService portfolio = app.getBean(PortfolioService.class);
            assertEquals(1500, portfolio.getTotalValue());
            assertEquals(1, portfolio.getAuditLog().size());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM applied_transactions", Integer.class));

            portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", 500));
            assertEquals(2000, portfolio.getTotalValue());
            assertEquals(AuditEntry.Status.APPLIED, portfolio.getAuditLog().get(1).getStatus());
        }

        // Restarting must not try to migrate again.
        startApplication(url).close();
        assertEquals(2000, jdbc.queryForObject("SELECT value FROM assets", Integer.class));
    }

    @Test
    void freshAndUpgradedDatabasesEndUpWithTheSameSchema() throws Exception {
        String freshUrl = createDatabase("fresh_schema_db");
        String upgradedUrl = createDatabase("upgraded_schema_db");
        try (Connection conn = connectTo(upgradedUrl).getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("legacy-schema.sql"));
        }

        startApplication(freshUrl).close();
        startApplication(upgradedUrl).close();

        assertEquals(describeSchema(freshUrl), describeSchema(upgradedUrl));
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
        assertEquals(true, schema.stream().anyMatch(line -> line.startsWith("assets value ")));
        return schema;
    }
}
