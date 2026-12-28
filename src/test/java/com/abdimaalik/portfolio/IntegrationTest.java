package com.abdimaalik.portfolio;

import com.abdimaalik.portfolio.service.PortfolioService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Base for tests that need the application running against a real Postgres.
 * One container (and one cached Spring context) is shared by every subclass to
 * keep memory use low; Testcontainers removes it when the JVM exits.
 */
@SpringBootTest
public abstract class IntegrationTest {

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected DataSource dataSource;

    @Autowired
    protected PortfolioService portfolio;

    @BeforeEach
    protected void cleanDatabase() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("TRUNCATE TABLE audit_rejection_reasons, audit_log, applied_transactions, assets RESTART IDENTITY CASCADE");
        }
    }

    /** Compares amounts exactly, ignoring trailing zeros. */
    protected static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(new BigDecimal(expected).stripTrailingZeros(), actual.stripTrailingZeros());
    }

    protected int countRows(String table) {
        return new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    /** Current value of an asset that is expected to exist. */
    protected BigDecimal valueOf(String asset) {
        return portfolio.findAsset(asset).orElseThrow().getValue();
    }
}
