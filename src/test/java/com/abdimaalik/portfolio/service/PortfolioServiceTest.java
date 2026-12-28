package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Money;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.repository.AppliedTransactionRepository;
import com.abdimaalik.portfolio.repository.AssetRepository;
import com.abdimaalik.portfolio.repository.AuditRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

public class PortfolioServiceTest extends IntegrationTest {

    @Test
    void buyTransactionShouldIncreaseTotalValue() {
        Asset stock = new Asset("AAPL", BigDecimal.valueOf(1000), 0.2);
        portfolio.addAsset(stock);

        Transaction buy = new Transaction(Transaction.Type.BUY, "AAPL", BigDecimal.valueOf(500));

        BigDecimal before = portfolio.getTotalValue();

        portfolio.applyTransaction(buy);

        BigDecimal after = portfolio.getTotalValue();

        assertEquals(before.add(BigDecimal.valueOf(500)), after);
    }

    @Test
    void sellTransactionShouldDecreaseTotalValue() {
        Asset bond = new Asset("BOND", BigDecimal.valueOf(2000), 0.05);
        portfolio.addAsset(bond);

        Transaction sell = new Transaction(Transaction.Type.SELL, "BOND", BigDecimal.valueOf(300));

        BigDecimal before = portfolio.getTotalValue();

        portfolio.applyTransaction(sell);

        BigDecimal after = portfolio.getTotalValue();

        assertEquals(before.subtract(BigDecimal.valueOf(300)), after);
    }

    @Test
    void duplicateTransactionShouldBeRejected() {
        Asset crypto = new Asset("BTC", BigDecimal.valueOf(1000), 0.8);
        portfolio.addAsset(crypto);

        Transaction tx = new Transaction(Transaction.Type.BUY, "BTC", BigDecimal.valueOf(200));

        portfolio.applyTransaction(tx);

        BigDecimal afterFirst = portfolio.getTotalValue();

        // Apply the same transaction again
        portfolio.applyTransaction(tx);

        BigDecimal afterSecond = portfolio.getTotalValue();

        // Total value should not change the second time
        assertEquals(afterFirst, afterSecond);

        // Audit log should contain a rejection entry
        assertEquals(2, portfolio.getAuditLog().size());
        assertEquals(AuditEntry.Status.REJECTED,
                portfolio.getAuditLog().get(1).getStatus());
    }

    @Test
    void unknownAssetTransactionShouldBeRejected() {
        Transaction tx = new Transaction(Transaction.Type.BUY, "GHOST", BigDecimal.valueOf(100));

        portfolio.applyTransaction(tx);

        assertMoney("0", portfolio.getTotalValue());
        assertEquals(1, portfolio.getAuditLog().size());

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(AuditEntry.Status.REJECTED, entry.getStatus());
        assertEquals(1, entry.getReasons().size());
        assertEquals(RejectionReason.Code.UNKNOWN_ASSET, entry.getReasons().get(0).getCode());
    }

    @Test
    void sellingMoreThanAvailableShouldBeRejected() {
        Asset stock = new Asset("AAPL", BigDecimal.valueOf(1000), 0.2);
        portfolio.addAsset(stock);

        Transaction sell = new Transaction(Transaction.Type.SELL, "AAPL", BigDecimal.valueOf(5000));

        portfolio.applyTransaction(sell);

        assertMoney("1000", portfolio.getTotalValue());

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(AuditEntry.Status.REJECTED, entry.getStatus());
        assertEquals(RejectionReason.Code.INSUFFICIENT_ASSET_VALUE, entry.getReasons().get(0).getCode());
    }

    @Test
    void zeroOrNegativeAmountTransactionShouldBeRejected() {
        Asset stock = new Asset("AAPL", BigDecimal.valueOf(1000), 0.2);
        portfolio.addAsset(stock);

        Transaction negativeAmount = new Transaction(Transaction.Type.BUY, "AAPL", BigDecimal.valueOf(-50));
        portfolio.applyTransaction(negativeAmount);

        assertMoney("1000", portfolio.getTotalValue());

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(AuditEntry.Status.REJECTED, entry.getStatus());
        assertEquals(RejectionReason.Code.NEGATIVE_OR_ZERO_AMOUNT, entry.getReasons().get(0).getCode());
    }

    @Test
    void portfolioRiskShouldBeWeightedByAssetValue() {
        portfolio.addAsset(new Asset("Stock", BigDecimal.valueOf(1000), 0.2));
        portfolio.addAsset(new Asset("Bond", BigDecimal.valueOf(1000), 0.0));

        double risk = portfolio.getSummary().risk();

        // Equal weighting: (0.5 * 0.2) + (0.5 * 0.0) = 0.1
        assertEquals(0.1, risk, 1e-9);
    }

    @Test
    void riskShouldComeFromOneSnapshotWhileTradesAreRunning() throws Exception {
        // Every asset has risk 0.5, so any consistent snapshot must give 0.5.
        portfolio.addAsset(new Asset("A", BigDecimal.valueOf(1000), 0.5));
        portfolio.addAsset(new Asset("B", BigDecimal.valueOf(1000), 0.5));

        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?> trades = pool.submit(() -> {
                for (int i = 0; i < 200; i++) {
                    portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "A", BigDecimal.valueOf(500)));
                }
            });
            while (!trades.isDone()) {
                assertEquals(0.5, portfolio.getSummary().risk(), 1e-9);
            }
            trades.get();
        }
    }

    @Test
    void emptyPortfolioRiskShouldBeZero() {
        assertEquals(0, portfolio.getSummary().risk());
    }

    @Test
    void marketFluctuationsWithSeededRandomShouldBeDeterministic() {
        portfolio.addAsset(new Asset("Stock", BigDecimal.valueOf(1000), 0.2));
        RiskCalculator.simulateMarketFluctuations(portfolio, new Random(42));
        BigDecimal totalA = portfolio.getTotalValue();

        cleanDatabaseQuietly();

        portfolio.addAsset(new Asset("Stock", BigDecimal.valueOf(1000), 0.2));
        RiskCalculator.simulateMarketFluctuations(portfolio, new Random(42));
        BigDecimal totalB = portfolio.getTotalValue();

        assertEquals(totalA, totalB);
    }

    @Test
    void stateShouldPersistAcrossPortfolioInstances() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));
        portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", BigDecimal.valueOf(500)));

        // A second Portfolio instance backed by the same database should see the same state
        JdbcClient jdbc = JdbcClient.create(dataSource);
        PortfolioService second = new PortfolioService(new AssetRepository(jdbc),
                new AppliedTransactionRepository(jdbc), new AuditRepository(jdbc));
        assertMoney("1500", second.getTotalValue());
        assertEquals(1, second.getAuditLog().size());
    }

    private void cleanDatabaseQuietly() {
        try {
            cleanDatabase();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void decimalsAreExact() {
        portfolio.addAsset(new Asset("AAPL", new BigDecimal("0.1"), 0.2));

        portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", new BigDecimal("0.2")));

        assertMoney("0.3", valueOf("AAPL"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0.00001", "1E+1000000"})
    void amountsThatCannotBeStoredExactlyShouldBeRejected(BigDecimal amount) {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));

        portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", amount));

        assertMoney("1000", valueOf("AAPL"));
        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(RejectionReason.Code.INVALID_AMOUNT, entry.getReasons().get(0).getCode());
    }

    @Test
    void zeroAmountShouldBeRejected() {
        portfolio.addAsset(new Asset("AAPL", BigDecimal.valueOf(1000), 0.2));

        portfolio.applyTransaction(new Transaction(Transaction.Type.SELL, "AAPL", BigDecimal.ZERO));

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(RejectionReason.Code.NEGATIVE_OR_ZERO_AMOUNT, entry.getReasons().get(0).getCode());
    }

    @Test
    void sellingTheExactBalanceShouldLeaveZeroAndNothingMoreToSell() {
        portfolio.addAsset(new Asset("AAPL", new BigDecimal("10.0001"), 0.2));

        portfolio.applyTransaction(new Transaction(Transaction.Type.SELL, "AAPL", new BigDecimal("10.0001")));
        portfolio.applyTransaction(new Transaction(Transaction.Type.SELL, "AAPL", new BigDecimal("0.0001")));

        assertMoney("0", valueOf("AAPL"));
        assertEquals(AuditEntry.Status.REJECTED, portfolio.getAuditLog().get(1).getStatus());
    }

    @Test
    void buyingPastTheLargestStorableValueShouldBeRejected() {
        portfolio.addAsset(new Asset("AAPL", Money.MAX, 0.2));

        portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", new BigDecimal("0.0001")));

        assertEquals(Money.MAX, valueOf("AAPL"));
        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(RejectionReason.Code.VALUE_LIMIT_EXCEEDED, entry.getReasons().get(0).getCode());
    }
}
