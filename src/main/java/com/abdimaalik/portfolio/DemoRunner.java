package com.abdimaalik.portfolio;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.Portfolio;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.service.RiskCalculator;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** The original console demo. Runs only with the "demo" profile. */
@Component
@Profile("demo")
class DemoRunner implements CommandLineRunner {

    private final Portfolio portfolio;

    DemoRunner(Portfolio portfolio) {
        this.portfolio = portfolio;
    }

    @Override
    public void run(String... args) {
        // Seed assets (skip any that already exist from a previous run)
        for (Asset asset : new Asset[] {
                new Asset("Stock A", 1000, 0.2),
                new Asset("Bond B", 5000, 0.05),
                new Asset("Crypto C", 2000, 0.8)
        }) {
            if (!portfolio.hasAsset(asset.getName())) {
                portfolio.addAsset(asset);
            }
        }

        System.out.println("Initial Portfolio:");
        System.out.println(portfolio);
        System.out.println("Initial Risk: " + RiskCalculator.calculatePortfolioRisk(portfolio));

        // Apply transactions
        Transaction buyStock = new Transaction(Transaction.Type.BUY, "Stock A", 2000);
        Transaction sellBond = new Transaction(Transaction.Type.SELL, "Bond B", 1000);
        portfolio.applyTransaction(buyStock);
        portfolio.applyTransaction(sellBond);

        System.out.println("\nAfter Transactions:");
        System.out.println(portfolio);
        System.out.println("Risk: " + RiskCalculator.calculatePortfolioRisk(portfolio));

        // Simulate market changes
        RiskCalculator.simulateMarketFluctuations(portfolio);
        System.out.println("\nAfter Market Fluctuations:");
        System.out.println(portfolio);
        System.out.println("Risk: " + RiskCalculator.calculatePortfolioRisk(portfolio));
    }
}
