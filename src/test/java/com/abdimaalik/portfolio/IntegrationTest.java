package com.abdimaalik.portfolio;

import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.service.MarketService;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Base for tests that need the application running against a real Postgres.
 * One container (and one cached Spring context) is shared by every subclass to
 * keep memory use low; Testcontainers removes it when the JVM exits.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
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

    @Autowired
    protected MarketService market;

    @BeforeEach
    protected void cleanDatabase() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("TRUNCATE TABLE audit_rejection_reasons, audit_log, idempotency_keys, assets RESTART IDENTITY CASCADE");
        }
    }

    /** Compares amounts exactly, ignoring trailing zeros. */
    protected static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(new BigDecimal(expected).stripTrailingZeros(), actual.stripTrailingZeros());
    }

    /** Returns once some connection is waiting for a lock held by another one. */
    protected void waitUntilBlockedOnLock() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        for (int attempt = 0; attempt < 500; attempt++) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                    + " AND datname = current_database()", Integer.class) > 0) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        fail("no connection became blocked on a lock");
    }

    protected List<AuditEntry> auditLog() {
        return portfolio.getAuditLog(0, 10_000).items();
    }

    /** A transaction with its own, never repeated, key. */
    protected static Transaction trade(Transaction.Type type, String asset, BigDecimal amount) {
        return new Transaction(UUID.randomUUID().toString(), type, asset, amount);
    }

    protected int countRows(String table) {
        return new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    /** Current value of an asset that is expected to exist. */
    protected BigDecimal valueOf(String asset) {
        return portfolio.findAsset(asset).orElseThrow().getValue();
    }
}
