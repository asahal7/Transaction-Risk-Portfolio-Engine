package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;

public class RiskCalculator {

    private static Random random = new Random();

    // Weighted risk based on asset value
    public static double calculatePortfolioRisk(PortfolioService portfolio) {
        double totalValue = portfolio.getTotalValue().doubleValue();
        if (totalValue == 0) return 0;

        double weightedRisk = 0;
        for (Asset asset : portfolio.getAssets()) {
            weightedRisk += (asset.getValue().doubleValue() / totalValue) * asset.getRisk();
        }
        return weightedRisk;
    }

    // Simulate risk fluctuations
    public static void simulateMarketFluctuations(PortfolioService portfolio) {
        simulateMarketFluctuations(portfolio, random);
    }

    // Overload allowing a seeded Random to be injected for deterministic testing
    public static void simulateMarketFluctuations(PortfolioService portfolio, Random random) {
        for (Asset asset : portfolio.getAssets()) {
            double changeFactor = 0.9 + 0.2 * random.nextDouble(); // +/-10%
            portfolio.updateAssetValue(asset.getName(), asset.getValue().multiply(BigDecimal.valueOf(changeFactor))
                    .setScale(Money.DECIMAL_PLACES, RoundingMode.HALF_EVEN));
        }
    }
}
