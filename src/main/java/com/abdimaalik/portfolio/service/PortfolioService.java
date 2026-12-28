package com.abdimaalik.portfolio.service;

import com.abdimaalik.portfolio.model.Asset;
import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.Money;
import com.abdimaalik.portfolio.model.Page;
import com.abdimaalik.portfolio.model.PortfolioSummary;
import com.abdimaalik.portfolio.model.RejectionReason;
import com.abdimaalik.portfolio.model.Transaction;
import com.abdimaalik.portfolio.model.TransactionResult;
import com.abdimaalik.portfolio.repository.AssetRepository;
import com.abdimaalik.portfolio.repository.AuditRepository;
import com.abdimaalik.portfolio.repository.IdempotencyRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
    private final IdempotencyRepository idempotency;
    private final AuditRepository audit;

    public PortfolioService(AssetRepository assets, IdempotencyRepository idempotency,
                            AuditRepository audit) {
        this.assets = assets;
        this.idempotency = idempotency;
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

    public Page<AuditEntry> getAuditLog(int page, int size) {
        return new Page<>(audit.findPage(page, size), page, size, audit.count());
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

    /**
     * Applies a trade at most once per idempotency key. Claiming the key, changing
     * the value, writing the audit entry and storing the result are one database
     * transaction, so after a crash the same key can simply be retried.
     */
    @Transactional
    public TransactionResult applyTransaction(Transaction tx) {
        Optional<RejectionReason> invalidAmount = checkAmount(tx);
        if (invalidAmount.isPresent()) {
            // Never a valid request, so it does not use up the key.
            return record(AuditEntry.rejected(tx, null, List.of(invalidAmount.get())));
        }
        // Claimed before locking the asset: copies of a request may name different
        // assets, and every caller takes the two locks in this order.
        if (!idempotency.claim(tx.idempotencyKey())) {
            return replay(tx);
        }

        Asset asset = assets.lockByName(tx.assetName()).orElse(null);
        Optional<RejectionReason> refusal = checkAgainstAsset(tx, asset);

        TransactionResult result;
        if (refusal.isPresent()) {
            result = record(AuditEntry.rejected(tx, asset, List.of(refusal.get())));
        } else {
            Asset updated = assets.updateValue(asset, asset.getValue().add(tx.delta()));
            result = record(AuditEntry.applied(tx, asset, updated));
        }
        idempotency.storeResult(tx.idempotencyKey(), result.entry().id());
        return result;
    }

    private TransactionResult replay(Transaction tx) {
        Optional<AuditEntry> original = idempotency.findResult(tx.idempotencyKey()).flatMap(audit::findById);
        if (original.isEmpty() || !original.get().isFor(tx)) {
            return record(AuditEntry.rejected(tx, null, List.of(new RejectionReason(
                    RejectionReason.Code.IDEMPOTENCY_KEY_CONFLICT,
                    "Idempotency key was already used for a different request: " + tx.idempotencyKey()))));
        }
        audit.insert(AuditEntry.replayed(tx));
        return new TransactionResult(original.get(), true);
    }

    /** Reads the entry back so the first response is identical to any later replay. */
    private TransactionResult record(AuditEntry entry) {
        return new TransactionResult(audit.findById(audit.insert(entry)).orElseThrow(), false);
    }

    private static Optional<RejectionReason> checkAmount(Transaction tx) {
        Optional<String> problem = Money.findProblem(tx.amount());
        if (problem.isPresent()) {
            return Optional.of(new RejectionReason(RejectionReason.Code.INVALID_AMOUNT,
                    "Amount " + problem.get() + ". Got: " + tx.amount()));
        }
        if (tx.amount().signum() <= 0) {
            return Optional.of(new RejectionReason(RejectionReason.Code.NEGATIVE_OR_ZERO_AMOUNT,
                    "Amount must be greater than zero. Got: " + tx.amount()));
        }
        return Optional.empty();
    }

    private static Optional<RejectionReason> checkAgainstAsset(Transaction tx, Asset asset) {
        if (asset == null) {
            return Optional.of(new RejectionReason(RejectionReason.Code.UNKNOWN_ASSET,
                    "Asset does not exist: " + tx.assetName()));
        }
        BigDecimal newValue = asset.getValue().add(tx.delta());
        if (newValue.signum() < 0) {
            return Optional.of(new RejectionReason(RejectionReason.Code.INSUFFICIENT_ASSET_VALUE,
                    "Cannot sell " + tx.amount() + " from " + tx.assetName()
                            + " (only " + asset.getValue() + " available)."));
        }
        if (newValue.compareTo(Money.MAX) > 0) {
            return Optional.of(new RejectionReason(RejectionReason.Code.VALUE_LIMIT_EXCEEDED,
                    "Buying " + tx.amount() + " would take " + tx.assetName() + " above " + Money.MAX + "."));
        }
        return Optional.empty();
    }
}
