package com.abdimaalik.portfolio.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * One row of the audit log.
 *
 * <p>For an applied change, {@code valueBefore} and {@code valueAfter} are the
 * asset's own value, read and written under its row lock, and
 * {@code assetVersion} is the version the change produced. Fields that do not
 * apply to an entry are null. The database assigns {@code id} and
 * {@code createdAt} when the entry is inserted.
 */
public record AuditEntry(
        long id,
        Instant createdAt,
        EventType eventType,
        Status status,
        String idempotencyKey,
        String assetName,
        BigDecimal amount,
        BigDecimal rate,
        BigDecimal valueBefore,
        BigDecimal valueAfter,
        Long assetVersion,
        List<RejectionReason> reasons) {

    public enum EventType {
        /** Written before entries described individual assets. */
        LEGACY,
        BUY,
        SELL,
        MARKET_UPDATE
    }

    public enum Status {
        APPLIED,
        REJECTED,
        /** A repeat of an earlier request, answered with the original result. */
        REPLAYED
    }

    public static AuditEntry applied(Transaction tx, Asset before, Asset after) {
        return new AuditEntry(0, null, eventTypeOf(tx), Status.APPLIED, tx.idempotencyKey(), tx.assetName(),
                tx.amount(), null, before.getValue(), after.getValue(), after.getVersion(), List.of());
    }

    /** @param asset the locked asset, or null if the transaction was rejected before locking one */
    public static AuditEntry rejected(Transaction tx, Asset asset, List<RejectionReason> reasons) {
        // An amount that breaks the money rules does not fit the column; the reason's message records it.
        BigDecimal amount = Money.findProblem(tx.amount()).isEmpty() ? tx.amount() : null;
        BigDecimal value = asset == null ? null : asset.getValue();
        return new AuditEntry(0, null, eventTypeOf(tx), Status.REJECTED, tx.idempotencyKey(), tx.assetName(),
                amount, null, value, value, asset == null ? null : asset.getVersion(), reasons);
    }

    public static AuditEntry replayed(Transaction tx) {
        return new AuditEntry(0, null, eventTypeOf(tx), Status.REPLAYED, tx.idempotencyKey(), tx.assetName(),
                tx.amount(), null, null, null, null, List.of());
    }

    public static AuditEntry marketUpdate(Asset before, Asset after, BigDecimal rate) {
        return new AuditEntry(0, null, EventType.MARKET_UPDATE, Status.APPLIED, null, before.getName(),
                null, rate, before.getValue(), after.getValue(), after.getVersion(), List.of());
    }

    public static AuditEntry marketUpdateRejected(Asset asset, BigDecimal rate) {
        return new AuditEntry(0, null, EventType.MARKET_UPDATE, Status.REJECTED, null, asset.getName(),
                null, rate, asset.getValue(), asset.getValue(), asset.getVersion(),
                List.of(new RejectionReason(RejectionReason.Code.VALUE_LIMIT_EXCEEDED,
                        "A rate of " + rate + " would take " + asset.getName() + " above " + Money.MAX + ".")));
    }

    /** Whether this entry records the same request, regardless of how the amount was written. */
    public boolean isFor(Transaction tx) {
        return eventType == eventTypeOf(tx) && assetName.equals(tx.assetName()) && amount.compareTo(tx.amount()) == 0;
    }

    private static EventType eventTypeOf(Transaction tx) {
        return tx.type() == Transaction.Type.BUY ? EventType.BUY : EventType.SELL;
    }
}
