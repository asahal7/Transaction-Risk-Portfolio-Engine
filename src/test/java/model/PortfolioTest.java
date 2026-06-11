package model;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import service.RiskCalculator;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
public class PortfolioTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    static DataSource dataSource;

    @BeforeAll
    static void setUpDatabase() throws IOException, SQLException {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        dataSource = ds;

        String schema = Files.readString(Path.of("db/schema.sql"));
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute(schema);
        }
    }

    @AfterEach
    void cleanDatabase() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("TRUNCATE TABLE audit_rejection_reasons, audit_log, applied_transactions, assets RESTART IDENTITY CASCADE");
        }
    }

    @Test
    void buyTransactionShouldIncreaseTotalValue() {

        Portfolio portfolio = new Portfolio(dataSource);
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

        Portfolio portfolio = new Portfolio(dataSource);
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

        Portfolio portfolio = new Portfolio(dataSource);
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

        Portfolio portfolio = new Portfolio(dataSource);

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

        Portfolio portfolio = new Portfolio(dataSource);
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

        Portfolio portfolio = new Portfolio(dataSource);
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

        Portfolio portfolio = new Portfolio(dataSource);
        portfolio.addAsset(new Asset("Stock", 1000, 0.2));
        portfolio.addAsset(new Asset("Bond", 1000, 0.0));

        double risk = RiskCalculator.calculatePortfolioRisk(portfolio);

        // Equal weighting: (0.5 * 0.2) + (0.5 * 0.0) = 0.1
        assertEquals(0.1, risk, 1e-9);
    }

    @Test
    void emptyPortfolioRiskShouldBeZero() {

        Portfolio portfolio = new Portfolio(dataSource);

        assertEquals(0, RiskCalculator.calculatePortfolioRisk(portfolio));
    }

    @Test
    void marketFluctuationsWithSeededRandomShouldBeDeterministic() {

        Portfolio portfolioA = new Portfolio(dataSource);
        portfolioA.addAsset(new Asset("Stock", 1000, 0.2));
        RiskCalculator.simulateMarketFluctuations(portfolioA, new Random(42));
        double totalA = portfolioA.getTotalValue();

        cleanDatabaseQuietly();

        Portfolio portfolioB = new Portfolio(dataSource);
        portfolioB.addAsset(new Asset("Stock", 1000, 0.2));
        RiskCalculator.simulateMarketFluctuations(portfolioB, new Random(42));
        double totalB = portfolioB.getTotalValue();

        assertEquals(totalA, totalB, 1e-9);
    }

    @Test
    void stateShouldPersistAcrossPortfolioInstances() {

        Portfolio first = new Portfolio(dataSource);
        first.addAsset(new Asset("AAPL", 1000, 0.2));
        first.applyTransaction(new Transaction(Transaction.Type.BUY, "AAPL", 500));

        // A second Portfolio instance backed by the same database should see the same state
        Portfolio second = new Portfolio(dataSource);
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
