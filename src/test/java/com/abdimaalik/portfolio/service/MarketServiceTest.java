package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Money;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketServiceTest extends IntegrationTest {

    @Test
    void recordsTheRateAndRoundedValueForEachAsset() {
        portfolio.addAsset(new Asset("A", new BigDecimal("0.0001"), 0.2));
        portfolio.addAsset(new Asset("B", new BigDecimal("100.0001"), 0.2));

        market.applyRates(() -> new BigDecimal("1.05"));

        List<AuditEntry> entries = portfolio.getAuditLog();
        assertEquals(2, entries.size());
        AuditEntry b = entries.get(1);
        assertEquals(AuditEntry.EventType.MARKET_UPDATE, b.eventType());
        assertMoney("1.05", b.rate());
        assertMoney("100.0001", b.valueBefore());
        assertMoney("105.0001", b.valueAfter()); // 105.000105
        assertEquals(1, b.assetVersion());
        assertMoney("0.0001", valueOf("A")); // 0.000105
    }

    @Test
    void tradeDuringAnUpdateIsNotLost() throws Exception {
        portfolio.addAsset(new Asset("A", BigDecimal.valueOf(1000), 0.2));
        AtomicReference<Future<?>> trade = new AtomicReference<>();

        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            market.applyRates(() -> {
                // The update has read the value by now, so this trade has to wait for it.
                trade.set(pool.submit(() -> portfolio.applyTransaction(
                        new Transaction(Transaction.Type.BUY, "A", BigDecimal.valueOf(500)))));
                waitUntilBlockedOnLock();
                return new BigDecimal("1.1");
            });
            trade.get().get();
        }

        assertMoney("1600", valueOf("A")); // 1000 * 1.1 + 500
    }

    @Test
    void randomRatesStayWithinTenPercent() {
        portfolio.addAsset(new Asset("A", BigDecimal.valueOf(1000), 0.2));
        Random random = new Random(1);
        for (int i = 0; i < 50; i++) {
            market.simulateFluctuations(random);
        }

        for (AuditEntry entry : portfolio.getAuditLog()) {
            assertTrue(entry.rate().compareTo(new BigDecimal("0.9")) >= 0
                    && entry.rate().compareTo(new BigDecimal("1.1")) <= 0, "rate " + entry.rate());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1000", "1.0000001"})
    void invalidRateChangesNoAsset(String invalid) {
        portfolio.addAsset(new Asset("A", BigDecimal.valueOf(1000), 0.2));
        portfolio.addAsset(new Asset("B", BigDecimal.valueOf(1000), 0.2));
        Iterator<BigDecimal> rates = List.of(new BigDecimal("1.1"), new BigDecimal(invalid)).iterator();

        assertThrows(IllegalArgumentException.class, () -> market.applyRates(rates::next));

        assertMoney("1000", valueOf("A"));
        assertEquals(0, countRows("audit_log"));
    }

    @Test
    void assetAtTheLimitIsSkippedAndTheRestStillMove() {
        portfolio.addAsset(new Asset("A", Money.MAX, 0.2));
        portfolio.addAsset(new Asset("B", BigDecimal.valueOf(1000), 0.2));

        market.applyRates(() -> new BigDecimal("1.1"));

        assertEquals(Money.MAX, valueOf("A"));
        assertMoney("1100", valueOf("B"));
        AuditEntry skipped = portfolio.getAuditLog().get(0);
        assertEquals(RejectionReason.Code.VALUE_LIMIT_EXCEEDED, skipped.reasons().get(0).getCode());
    }
}
