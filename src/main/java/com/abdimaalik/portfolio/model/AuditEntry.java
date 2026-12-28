package com.abdimaalik.portfolio.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class AuditEntry {

    public enum Status {
        APPLIED,
        REJECTED
    }

    private final UUID transactionId;
    private final Instant timestamp;
    private final Status status;
    private final List<RejectionReason> reasons;
    private final BigDecimal beforeTotalValue;
    private final BigDecimal afterTotalValue;

    public AuditEntry(UUID transactionId,
                      Status status,
                      List<RejectionReason> reasons,
                      BigDecimal beforeTotalValue,
                      BigDecimal afterTotalValue) {
        this(transactionId, Instant.now(), status, reasons, beforeTotalValue, afterTotalValue);
    }

    /**
     * Used when reconstructing an entry from a stored row, where the
     * timestamp was already assigned at insert time.
     */
    public AuditEntry(UUID transactionId,
                      Instant timestamp,
                      Status status,
                      List<RejectionReason> reasons,
                      BigDecimal beforeTotalValue,
                      BigDecimal afterTotalValue) {

        this.transactionId = transactionId;
        this.timestamp = timestamp;
        this.status = status;
        this.reasons = reasons == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(reasons);
        this.beforeTotalValue = beforeTotalValue;
        this.afterTotalValue = afterTotalValue;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public Status getStatus() {
        return status;
    }

    public List<RejectionReason> getReasons() {
        return reasons;
    }

    public BigDecimal getBeforeTotalValue() {
        return beforeTotalValue;
    }

    public BigDecimal getAfterTotalValue() {
        return afterTotalValue;
    }
}

