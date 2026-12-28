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
import java.util.ArrayList;
import java.util.List;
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
        assets.updateValue(name, newValue);
    }

    @Transactional
    public void applyTransaction(Transaction tx) {
        BigDecimal before = getTotalValue();

        List<RejectionReason> reasons = validate(tx);
        if (!reasons.isEmpty()) {
            audit.insert(new AuditEntry(tx == null ? null : tx.getId(), AuditEntry.Status.REJECTED,
                    reasons, before, before));
            return;
        }

        BigDecimal current = assets.findByName(tx.getAssetName()).orElseThrow().getValue();
        assets.updateValue(tx.getAssetName(), current.add(tx.getDelta()));
        appliedTransactions.insert(tx.getId());
        audit.insert(new AuditEntry(tx.getId(), AuditEntry.Status.APPLIED, List.of(), before, getTotalValue()));
    }

    /** Returns every reason to reject the transaction; on success the asset's row is left locked. */
    private List<RejectionReason> validate(Transaction tx) {
        if (tx == null) {
            return List.of(new RejectionReason(RejectionReason.Code.NULL_TRANSACTION, "Transaction cannot be null."));
        }
        if (appliedTransactions.contains(tx.getId())) {
            return List.of(duplicate(tx));
        }

        List<RejectionReason> reasons = new ArrayList<>();
        Optional<String> problem = Money.findProblem(tx.getAmount());
        if (problem.isPresent()) {
            return List.of(new RejectionReason(RejectionReason.Code.INVALID_AMOUNT,
                    "Amount " + problem.get() + ". Got: " + tx.getAmount()));
        }
        if (tx.getAmount().signum() <= 0) {
            reasons.add(new RejectionReason(RejectionReason.Code.NEGATIVE_OR_ZERO_AMOUNT,
                    "Amount must be greater than zero. Got: " + tx.getAmount()));
        }

        Optional<Asset> asset = assets.lockByName(tx.getAssetName());
        if (asset.isEmpty()) {
            reasons.add(new RejectionReason(RejectionReason.Code.UNKNOWN_ASSET,
                    "Asset does not exist: " + tx.getAssetName()));
            return reasons;
        }

        // Re-check under the row lock: a concurrent copy of this transaction may
        // have committed while we were waiting for the lock.
        if (appliedTransactions.contains(tx.getId())) {
            return List.of(duplicate(tx));
        }

        BigDecimal available = asset.get().getValue();
        if (tx.getType() == Transaction.Type.SELL && available.compareTo(tx.getAmount()) < 0) {
            reasons.add(new RejectionReason(RejectionReason.Code.INSUFFICIENT_ASSET_VALUE,
                    "Cannot sell " + tx.getAmount() + " from " + tx.getAssetName()
                            + " (only " + available + " available)."));
        }
        if (available.add(tx.getDelta()).compareTo(Money.MAX) > 0) {
            reasons.add(new RejectionReason(RejectionReason.Code.VALUE_LIMIT_EXCEEDED,
                    "Buying " + tx.getAmount() + " would take " + tx.getAssetName() + " above " + Money.MAX + "."));
        }
        return reasons;
    }

    private static RejectionReason duplicate(Transaction tx) {
        return new RejectionReason(RejectionReason.Code.DUPLICATE_TRANSACTION,
                "Transaction already applied: " + tx.getId());
    }
}
