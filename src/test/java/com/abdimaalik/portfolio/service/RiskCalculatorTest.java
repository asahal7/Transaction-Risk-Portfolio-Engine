package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RiskCalculatorTest {

    @Test
    void weightsEachAssetByItsShareOfTheTotal() {
        List<Asset> assets = List.of(
                new Asset("Stock", BigDecimal.valueOf(3000), 0.2),
                new Asset("Crypto", BigDecimal.valueOf(1000), 0.8));

        assertEquals(0.75 * 0.2 + 0.25 * 0.8, RiskCalculator.calculate(assets).risk(), 1e-12);
    }

    @Test
    void singleAssetHasItsOwnRisk() {
        assertEquals(0.8, RiskCalculator.calculate(List.of(new Asset("A", BigDecimal.ONE, 0.8))).risk(), 1e-12);
    }

    @Test
    void worthlessAssetsDoNotAffectRisk() {
        List<Asset> assets = List.of(new Asset("A", BigDecimal.TEN, 0.1), new Asset("B", BigDecimal.ZERO, 1));

        assertEquals(0.1, RiskCalculator.calculate(assets).risk(), 1e-12);
    }

    @Test
    void riskIsZeroWithoutAnyValue() {
        assertEquals(0, RiskCalculator.calculate(List.of()).risk());
        assertEquals(0, RiskCalculator.calculate(List.of(new Asset("A", BigDecimal.ZERO, 1))).risk());
    }

    @Test
    void totalIsExactEvenPastTheLimitForOneAsset() {
        List<Asset> assets = List.of(new Asset("A", Money.MAX, 1), new Asset("B", Money.MAX, 1));

        assertEquals(new BigDecimal("1999999999999999.9998"), RiskCalculator.calculate(assets).totalValue());
        assertEquals(1, RiskCalculator.calculate(assets).risk(), 1e-12);
    }
}
