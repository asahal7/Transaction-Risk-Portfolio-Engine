package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.PortfolioSummary;

import java.math.BigDecimal;
import java.util.List;

final class RiskCalculator {

    private RiskCalculator() {
    }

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
}
