package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Transaction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditTest extends IntegrationTest {

    @Test
    void recordsTheAssetsOwnValueNotTheTotal() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));
        portfolio.addAsset(new Asset("BTC", BigDecimal.valueOf(9000), 0.8));

        portfolio.applyTransaction(buy("AAPL", 500));

        AuditEntry entry = portfolio.getAuditLog().get(0);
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

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertMoney("2000", entry.valueBefore());
        assertMoney("2500", entry.valueAfter());
    }

    @Test
    void rejectionLeavesValueAndVersionUnchanged() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(100), 0.2));

        portfolio.applyTransaction(new Transaction(Transaction.Type.SELL, "AAPL", BigDecimal.valueOf(101)));

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertMoney("100", entry.valueBefore());
        assertMoney("100", entry.valueAfter());
        assertEquals(0, portfolio.findAsset("AAPL").orElseThrow().getVersion());
    }

    private static Transaction buy(String asset, long amount) {
        return new Transaction(Transaction.Type.BUY, asset, BigDecimal.valueOf(amount));
    }
}
