package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.Portfolio;

import java.util.Random;

public class RiskCalculator {

    private static Random random = new Random();

    // Weighted risk based on asset value
    public static double calculatePortfolioRisk(Portfolio portfolio) {
        double totalValue = portfolio.getTotalValue();
        if (totalValue == 0) return 0;

        double weightedRisk = 0;
        for (Asset asset : portfolio.getAssetsView()) {
            weightedRisk += (asset.getValue() / totalValue) * asset.getRisk();
        }
        return weightedRisk;
    }

    // Simulate risk fluctuations
    public static void simulateMarketFluctuations(Portfolio portfolio) {
        simulateMarketFluctuations(portfolio, random);
    }

    // Overload allowing a seeded Random to be injected for deterministic testing
    public static void simulateMarketFluctuations(Portfolio portfolio, Random random) {
        for (Asset asset : portfolio.getAssetsView()) {
            double changeFactor = 0.9 + 0.2 * random.nextDouble(); // +/-10%
            portfolio.updateAssetValue(asset.getName(), asset.getValue() * changeFactor);
        }
    }
}
