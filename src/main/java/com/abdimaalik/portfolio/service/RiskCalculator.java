package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.Money;
import com.abdimaalik.portfolio.model.PortfolioSummary;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Random;

public class RiskCalculator {

    private static Random random = new Random();

    /** Weighted risk: each asset's risk multiplied by its share of the total value. */
    static PortfolioSummary calculate(List<Asset> assets) {
        BigDecimal total = assets.stream().map(Asset::getValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.signum() == 0) {
            return new PortfolioSummary(total, 0, assets.size());
        }
        double risk = assets.stream()
                .mapToDouble(asset -> asset.getValue().doubleValue() / total.doubleValue() * asset.getRisk())
                .sum();
        return new PortfolioSummary(total, risk, assets.size());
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
