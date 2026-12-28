package com.abdimaalik.portfolio;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.service.MarketService;
import com.abdimaalik.portfolio.service.PortfolioService;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Random;
import java.util.UUID;

/** The original console demo. Runs only with the "demo" profile. */
@Component
@Profile("demo")
class DemoRunner implements CommandLineRunner {

    private final PortfolioService portfolio;
    private final MarketService market;

    DemoRunner(PortfolioService portfolio, MarketService market) {
        this.portfolio = portfolio;
        this.market = market;
    }

    @Override
    public void run(String... args) {
        // Seed assets (skip any that already exist from a previous run)
        for (Asset asset : new Asset[] {
                new Asset("Stock A", BigDecimal.valueOf(1000), 0.2),
                new Asset("Bond B", BigDecimal.valueOf(5000), 0.05),
                new Asset("Crypto C", BigDecimal.valueOf(2000), 0.8)
        }) {
            if (portfolio.findAsset(asset.getName()).isEmpty()) {
                portfolio.addAsset(asset);
            }
        }

        System.out.println("Initial Portfolio:");
        print(portfolio);
        System.out.println("Initial Risk: " + portfolio.getSummary().risk());

        // Apply transactions
        Transaction buyStock = new Transaction(UUID.randomUUID().toString(), Transaction.Type.BUY, "Stock A", BigDecimal.valueOf(2000));
        Transaction sellBond = new Transaction(UUID.randomUUID().toString(), Transaction.Type.SELL, "Bond B", BigDecimal.valueOf(1000));
        portfolio.applyTransaction(buyStock);
        portfolio.applyTransaction(sellBond);

        System.out.println("\nAfter Transactions:");
        print(portfolio);
        System.out.println("Risk: " + portfolio.getSummary().risk());

        // Simulate market changes
        market.simulateFluctuations(new Random());
        System.out.println("\nAfter Market Fluctuations:");
        print(portfolio);
        System.out.println("Risk: " + portfolio.getSummary().risk());
    }

    private static void print(PortfolioService portfolio) {
        portfolio.getAssets().forEach(System.out::println);
        System.out.println("Total Value: " + portfolio.getTotalValue());
    }
}
