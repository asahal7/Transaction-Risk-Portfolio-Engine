package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Page;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.repository.AuditRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditTest extends IntegrationTest {

    @Test
    void recordsTheAssetsOwnValueNotTheTotal() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));
        portfolio.addAsset(new Asset("BTC", BigDecimal.valueOf(9000), 0.8));

        portfolio.applyTransaction(buy("AAPL", 500));

        AuditEntry entry = auditLog().get(0);
        assertEquals("AAPL", entry.assetName());
        assertEquals(AuditEntry.EventType.BUY, entry.eventType());
        assertMoney("500", entry.amount());
        assertMoney("1000", entry.valueBefore());
        assertMoney("1500", entry.valueAfter());
        assertEquals(1, entry.assetVersion());
    }

    @Test
    void recordsTheValueSeenAfterWaitingForTheLock() throws Exception {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
             Connection other = dataSource.getConnection();
             Statement st = other.createStatement()) {
            other.setAutoCommit(false);
            st.executeUpdate("UPDATE assets SET value = 2000 WHERE name = 'AAPL'");
            Future<?> blocked = pool.submit(() -> portfolio.applyTransaction(buy("AAPL", 500)));
            waitUntilBlockedOnLock();
            other.commit();
            blocked.get();
        }

        AuditEntry entry = auditLog().get(0);
        assertMoney("2000", entry.valueBefore());
        assertMoney("2500", entry.valueAfter());
    }

    @Test
    void rejectionLeavesValueAndVersionUnchanged() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(100), 0.2));

        portfolio.applyTransaction(new Transaction(Transaction.Type.SELL, "AAPL", BigDecimal.valueOf(101)));

        AuditEntry entry = auditLog().get(0);
        assertMoney("100", entry.valueBefore());
        assertMoney("100", entry.valueAfter());
        assertEquals(0, portfolio.findAsset("AAPL").orElseThrow().getVersion());
    }

    @Test
    void pagesAreInOrderAndDoNotOverlap() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));
        for (int amount = 1; amount <= 5; amount++) {
            portfolio.applyTransaction(buy("AAPL", amount));
        }

        Page<AuditEntry> first = portfolio.getAuditLog(0, 2);
        Page<AuditEntry> last = portfolio.getAuditLog(2, 2);

        assertEquals(5, first.totalItems());
        assertEquals(List.of(1L, 2L), first.items().stream().map(e -> e.amount().longValue()).toList());
        assertEquals(List.of(5L), last.items().stream().map(e -> e.amount().longValue()).toList());
        assertEquals(List.of(), portfolio.getAuditLog(Integer.MAX_VALUE, 100).items());
    }

    @Test
    void entryWithSeveralReasonsCountsOnceTowardsThePage() {
        // Older versions could store more than one reason for an entry.
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO audit_log (event_type, status) VALUES ('LEGACY', 'REJECTED'), ('LEGACY', 'APPLIED')");
        jdbc.update("INSERT INTO audit_rejection_reasons VALUES (1, 'UNKNOWN_ASSET', 'b'), (1, 'NEGATIVE_OR_ZERO_AMOUNT', 'a')");

        List<AuditEntry> entries = portfolio.getAuditLog(0, 2).items();

        assertEquals(2, entries.size());
        assertEquals(List.of("a", "b"), entries.get(0).reasons().stream().map(r -> r.getMessage()).toList());
        assertEquals(List.of(), entries.get(1).reasons());
    }

    @Test
    void loadsAnyNumberOfEntriesWithOneQuery() {
        for (int i = 0; i < 20; i++) {
            portfolio.applyTransaction(buy("GHOST", 1));
        }
        AtomicInteger queries = new AtomicInteger();
        DataSource counting = new DelegatingDataSource(dataSource) {
            @Override
            public Connection getConnection() throws SQLException {
                queries.incrementAndGet(); // outside a transaction, JdbcClient takes one connection per query
                return super.getConnection();
            }
        };

        List<AuditEntry> entries = new AuditRepository(JdbcClient.create(counting)).findPage(0, 100);

        assertEquals(20, entries.size());
        assertEquals(1, entries.get(19).reasons().size());
        assertEquals(1, queries.get());
    }

    private static Transaction buy(String asset, long amount) {
        return new Transaction(Transaction.Type.BUY, asset, BigDecimal.valueOf(amount));
    }
}
