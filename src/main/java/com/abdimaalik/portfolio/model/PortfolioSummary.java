package com.abdimaalik.portfolio.model;

import java.math.BigDecimal;

/** Total value and weighted risk (0 to 1), both taken from the same snapshot of the assets. */
public record PortfolioSummary(BigDecimal totalValue, double risk, int assetCount) {
}
