package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Money;
import com.abdimaalik.portfolio.repository.AssetRepository;
import com.abdimaalik.portfolio.repository.AuditRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Random;
import java.util.function.Supplier;

/** Applies market movements to every asset. */
@Service
public class MarketService {

    /** Matches the NUMERIC(9,6) audit column, so the stored rate is exactly the one applied. */
    private static final int RATE_DECIMAL_PLACES = 6;
    private static final BigDecimal RATE_LIMIT = BigDecimal.valueOf(1000);

    private final AssetRepository assets;
    private final AuditRepository audit;

    public MarketService(AssetRepository assets, AuditRepository audit) {
        this.assets = assets;
        this.audit = audit;
    }

    /** Moves each asset by its own random rate between -10% and +10%. */
    @Transactional
    public void simulateFluctuations(Random random) {
        applyRates(() -> BigDecimal.valueOf(900_000 + random.nextInt(200_001), RATE_DECIMAL_PLACES));
    }

    /**
     * Multiplies each asset's value by the next rate, in one transaction. All rows
     * are locked, in name order, before any is read, so concurrent trades are
     * never overwritten and concurrent market updates cannot deadlock.
     */
    @Transactional
    public void applyRates(Supplier<BigDecimal> nextRate) {
        for (Asset asset : assets.lockAll()) {
            BigDecimal rate = requireValidRate(nextRate.get());
            BigDecimal newValue = Money.applyRate(asset.getValue(), rate);
            if (newValue.compareTo(Money.MAX) > 0) {
                audit.insert(AuditEntry.marketUpdateRejected(asset, rate));
                continue;
            }
            audit.insert(AuditEntry.marketUpdate(asset, assets.updateValue(asset, newValue), rate));
        }
    }

    private static BigDecimal requireValidRate(BigDecimal rate) {
        if (rate.signum() <= 0 || rate.compareTo(RATE_LIMIT) >= 0
                || rate.stripTrailingZeros().scale() > RATE_DECIMAL_PLACES) {
            throw new IllegalArgumentException("Rate must be above 0, below " + RATE_LIMIT
                    + " and have at most " + RATE_DECIMAL_PLACES + " decimal places. Got: " + rate);
        }
        return rate;
    }
}
