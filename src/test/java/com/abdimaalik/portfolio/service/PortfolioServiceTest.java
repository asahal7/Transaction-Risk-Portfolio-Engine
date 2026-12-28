package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.IntegrationTest;
import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.repository.AppliedTransactionRepository;
import com.abdimaalik.portfolio.repository.AssetRepository;
import com.abdimaalik.portfolio.repository.AuditRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.SQLException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

public class PortfolioServiceTest extends IntegrationTest {

    @Test
    void buyTransactionShouldIncreaseTotalValue() {
        Asset stock = new Asset("AAPL", 1000, 0.2);
        portfolio.addAsset(stock);

        Transaction buy = new Transaction(Transaction.Type.BUY, "AAPL", 500);

        double before = portfolio.getTotalValue();

        portfolio.applyTransaction(buy);

        double after = portfolio.getTotalValue();

        assertEquals(before + 500, after);
    }

    @Test
    void sellTransactionShouldDecreaseTotalValue() {
        Asset bond = new Asset("BOND", 2000, 0.05);
        portfolio.addAsset(bond);

        Transaction sell = new Transaction(Transaction.Type.SELL, "BOND", 300);

        double before = portfolio.getTotalValue();

        portfolio.applyTransaction(sell);

        double after = portfolio.getTotalValue();

        assertEquals(before - 300, after);
    }

    @Test
    void duplicateTransactionShouldBeRejected() {
        Asset crypto = new Asset("BTC", 1000, 0.8);
        portfolio.addAsset(crypto);

        Transaction tx = new Transaction(Transaction.Type.BUY, "BTC", 200);

        portfolio.applyTransaction(tx);

        double afterFirst = portfolio.getTotalValue();

        // Apply the same transaction again
        portfolio.applyTransaction(tx);

        double afterSecond = portfolio.getTotalValue();

        // Total value should not change the second time
        assertEquals(afterFirst, afterSecond);

        // Audit log should contain a rejection entry
        assertEquals(2, portfolio.getAuditLog().size());
        assertEquals(AuditEntry.Status.REJECTED,
                portfolio.getAuditLog().get(1).getStatus());
    }

    @Test
    void unknownAssetTransactionShouldBeRejected() {
        Transaction tx = new Transaction(Transaction.Type.BUY, "GHOST", 100);

        portfolio.applyTransaction(tx);

        assertEquals(0, portfolio.getTotalValue());
        assertEquals(1, portfolio.getAuditLog().size());

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(AuditEntry.Status.REJECTED, entry.getStatus());
        assertEquals(1, entry.getReasons().size());
        assertEquals(RejectionReason.Code.UNKNOWN_ASSET, entry.getReasons().get(0).getCode());
    }

    @Test
    void sellingMoreThanAvailableShouldBeRejected() {
        Asset stock = new Asset("AAPL", 1000, 0.2);
        portfolio.addAsset(stock);

        Transaction sell = new Transaction(Transaction.Type.SELL, "AAPL", 5000);

        portfolio.applyTransaction(sell);

        assertEquals(1000, portfolio.getTotalValue());

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(AuditEntry.Status.REJECTED, entry.getStatus());
        assertEquals(RejectionReason.Code.INSUFFICIENT_ASSET_VALUE, entry.getReasons().get(0).getCode());
    }

    @Test
    void zeroOrNegativeAmountTransactionShouldBeRejected() {
        Asset stock = new Asset("AAPL", 1000, 0.2);
        portfolio.addAsset(stock);

        Transaction negativeAmount = new Transaction(Transaction.Type.BUY, "AAPL", -50);
        portfolio.applyTransaction(negativeAmount);

        assertEquals(1000, portfolio.getTotalValue());

        AuditEntry entry = portfolio.getAuditLog().get(0);
        assertEquals(AuditEntry.Status.REJECTED, entry.getStatus());
        assertEquals(RejectionReason.Code.NEGATIVE_OR_ZERO_AMOUNT, entry.getReasons().get(0).getCode());
    }

    @Test
    void portfolioRiskShouldBeWeightedByAssetValue() {
        portfolio.addAsset(new Asset("Stock", 1000, 0.2));
        portfolio.addAsset(new Asset("Bond", 1000, 0.0));

        double risk = RiskCalculator.calculatePortfolioRisk(portfolio);

        // Equal weighting: (0.5 * 0.2) + (0.5 * 0.0) = 0.1
        assertEquals(0.1, risk, 1e-9);
    }

    @Test
    void emptyPortfolioRiskShouldBeZero() {
        assertEquals(0, RiskCalculator.calculatePortfolioRisk(portfolio));
    }

    @Test
    void marketFluctuationsWithSeededRandomShouldBeDeterministic() {
        portfolio.addAsset(new Asset("Stock", 1000, 0.2));
        RiskCalculator.simulateMarketFluctuations(portfolio, new Random(42));
        double totalA = portfolio.getTotalValue();

        cleanDatabaseQuietly();

        portfolio.addAsset(new Asset("Stock", 1000, 0.2));
        RiskCalculator.simulateMarketFluctuations(portfolio, new Random(42));
        double totalB = portfolio.getTotalValue();

        assertEquals(totalA, totalB, 1e-9);
    }

    @Test
    void stateShouldPersistAcrossPortfolioInstances() {
        portfolio.addAsset(new Asset("AAPL", 1000, 0.2));
        portfolio.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", 500));

        // A second Portfolio instance backed by the same database should see the same state
        JdbcClient jdbc = JdbcClient.create(dataSource);
        PortfolioService second = new PortfolioService(new AssetRepository(jdbc),
                new AppliedTransactionRepository(jdbc), new AuditRepository(jdbc));
        assertEquals(1500, second.getTotalValue());
        assertEquals(1, second.getAuditLog().size());
    }

    private void cleanDatabaseQuietly() {
        try {
            cleanDatabase();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
