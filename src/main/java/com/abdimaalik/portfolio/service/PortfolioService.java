package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Money;
import com.abdimaalik.portfolio.model.PortfolioSummary;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.repository.AppliedTransactionRepository;
import com.abdimaalik.portfolio.repository.AssetRepository;
import com.abdimaalik.portfolio.repository.AuditRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Owns every change to portfolio state. Each public write method is one
 * database transaction: it commits as a whole or, on any exception, leaves
 * nothing behind.
 */
@Service
public class PortfolioService {

    private final AssetRepository assets;
    private final AppliedTransactionRepository appliedTransactions;
    private final AuditRepository audit;

    public PortfolioService(AssetRepository assets, AppliedTransactionRepository appliedTransactions,
                            AuditRepository audit) {
        this.assets = assets;
        this.appliedTransactions = appliedTransactions;
        this.audit = audit;
    }

    public List<Asset> getAssets() {
        return assets.findAll();
    }

    public Optional<Asset> findAsset(String name) {
        return assets.findByName(name);
    }

    public PortfolioSummary getSummary() {
        return RiskCalculator.calculate(assets.findAll());
    }

    public BigDecimal getTotalValue() {
        return getSummary().totalValue();
    }

    public List<AuditEntry> getAuditLog() {
        return audit.findAll();
    }

    @Transactional
    public void addAsset(Asset asset) {
        if (asset == null) {
            throw new IllegalArgumentException("Asset can not be null. Please enter a valid asset object");
        }
        try {
            assets.insert(asset);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("Asset already exists within the Portfolio. Unable to add duplicate.");
        }
    }

    @Transactional
    public void removeAsset(String name) {
        assets.delete(name);
    }

    /** Pushes an updated asset value straight to the database (used by market-fluctuation simulations). */
    @Transactional
    public void updateAssetValue(String name, BigDecimal newValue) {
        assets.lockByName(name).ifPresent(asset -> assets.updateValue(asset, newValue));
    }

    @Transactional
    public void applyTransaction(Transaction tx) {
        Objects.requireNonNull(tx, "Transaction cannot be null");

        Optional<RejectionReason> invalidAmount = checkAmount(tx);
        if (invalidAmount.isPresent()) {
            reject(tx, null, invalidAmount.get());
            return;
        }

        Asset asset = assets.lockByName(tx.getAssetName()).orElse(null);

        // Checked while holding the lock: a concurrent copy of this transaction
        // may have committed while we were waiting for it.
        if (appliedTransactions.contains(tx.getId())) {
            reject(tx, asset, new RejectionReason(RejectionReason.Code.DUPLICATE_TRANSACTION,
                    "Transaction already applied: " + tx.getId()));
            return;
        }

        Optional<RejectionReason> refusal = checkAgainstAsset(tx, asset);
        if (refusal.isPresent()) {
            reject(tx, asset, refusal.get());
            return;
        }

        Asset updated = assets.updateValue(asset, asset.getValue().add(tx.getDelta()));
        appliedTransactions.insert(tx.getId());
        audit.insert(AuditEntry.applied(tx, asset, updated));
    }

    private void reject(Transaction tx, Asset asset, RejectionReason reason) {
        audit.insert(AuditEntry.rejected(tx, asset, List.of(reason)));
    }

    private static Optional<RejectionReason> checkAmount(Transaction tx) {
        Optional<String> problem = Money.findProblem(tx.getAmount());
        if (problem.isPresent()) {
            return Optional.of(new RejectionReason(RejectionReason.Code.INVALID_AMOUNT,
                    "Amount " + problem.get() + ". Got: " + tx.getAmount()));
        }
        if (tx.getAmount().signum() <= 0) {
            return Optional.of(new RejectionReason(RejectionReason.Code.NEGATIVE_OR_ZERO_AMOUNT,
                    "Amount must be greater than zero. Got: " + tx.getAmount()));
        }
        return Optional.empty();
    }

    private static Optional<RejectionReason> checkAgainstAsset(Transaction tx, Asset asset) {
        if (asset == null) {
            return Optional.of(new RejectionReason(RejectionReason.Code.UNKNOWN_ASSET,
                    "Asset does not exist: " + tx.getAssetName()));
        }
        BigDecimal newValue = asset.getValue().add(tx.getDelta());
        if (newValue.signum() < 0) {
            return Optional.of(new RejectionReason(RejectionReason.Code.INSUFFICIENT_ASSET_VALUE,
                    "Cannot sell " + tx.getAmount() + " from " + tx.getAssetName()
                            + " (only " + asset.getValue() + " available)."));
        }
        if (newValue.compareTo(Money.MAX) > 0) {
            return Optional.of(new RejectionReason(RejectionReason.Code.VALUE_LIMIT_EXCEEDED,
                    "Buying " + tx.getAmount() + " would take " + tx.getAssetName() + " above " + Money.MAX + "."));
        }
        return Optional.empty();
    }
}
