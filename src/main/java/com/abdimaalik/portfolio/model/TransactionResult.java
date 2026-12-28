package com.abdimaalik.portfolio.model;

/**
 * The outcome of submitting a transaction.
 *
 * @param entry    the audit entry of the decision, whether applied or rejected
 * @param replayed true if the key was used before and this is the original outcome
 */
public record TransactionResult(AuditEntry entry, boolean replayed) {
}
