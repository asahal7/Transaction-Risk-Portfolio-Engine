package com.abdimaalik.portfolio.model;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Portfolio state (assets, applied transactions, audit log) is persisted in
 * Postgres. Every operation reads/writes the database directly — there is no
 * in-memory cache of asset values or totals.
 */
public class Portfolio {

    private final DataSource dataSource;

    public Portfolio(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "DataSource cannot be null");
    }

    public Collection<Asset> getAssetsView() {
        String sql = "SELECT name, value, risk FROM assets ORDER BY name";
        List<Asset> assets = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                assets.add(new Asset(rs.getString("name"), rs.getDouble("value"), rs.getDouble("risk")));
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to load assets", e);
        }
        return Collections.unmodifiableList(assets);
    }

    public boolean hasAsset(String name) {
        String sql = "SELECT 1 FROM assets WHERE name = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to check asset", e);
        }
    }

    public double getAssetValue(String name) {
        String sql = "SELECT value FROM assets WHERE name = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getDouble("value") : 0;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to load asset value", e);
        }
    }

    public void addAsset(Asset asset) {
        if (asset == null) {
            throw new IllegalArgumentException("Asset can not be null. Please enter a valid asset object");
        }
        String sql = "INSERT INTO assets (name, value, risk) VALUES (?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, asset.getName());
            ps.setDouble(2, asset.getValue());
            ps.setDouble(3, asset.getRisk());
            ps.executeUpdate();
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) {
                throw new IllegalArgumentException("Asset already exists within the Portfolio. Unable to add duplicate.");
            }
            throw new RuntimeException("Failed to add asset", e);
        }
    }

    public void removeAsset(String assetName) {
        String sql = "DELETE FROM assets WHERE name = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, assetName);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to remove asset", e);
        }
    }

    public double getTotalValue() {
        try (Connection conn = dataSource.getConnection()) {
            return getTotalValue(conn);
        } catch (SQLException e) {
            throw new RuntimeException("Failed to compute total value", e);
        }
    }

    /** Pushes an updated asset value straight to the database (used by market-fluctuation simulations). */
    public void updateAssetValue(String name, double newValue) {
        String sql = "UPDATE assets SET value = ? WHERE name = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDouble(1, newValue);
            ps.setString(2, name);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to update asset value", e);
        }
    }

    public void applyTransaction(Transaction tx) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                double before = getTotalValue(conn);

                ValidationResult validation = validate(conn, tx);
                if (!validation.isOk()) {
                    insertAuditEntry(conn, tx == null ? null : tx.getId(), AuditEntry.Status.REJECTED,
                            validation.getReasons(), before, before);
                    conn.commit();
                    return;
                }

                applyInternal(conn, tx);
                markApplied(conn, tx.getId());
                double after = getTotalValue(conn);
                insertAuditEntry(conn, tx.getId(), AuditEntry.Status.APPLIED,
                        Collections.emptyList(), before, after);
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw new RuntimeException("Failed to apply transaction", e);
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Database error", e);
        }
    }

    public List<AuditEntry> getAuditLog() {
        String entrySql = "SELECT id, transaction_id, status, before_total_value, after_total_value, created_at " +
                "FROM audit_log ORDER BY id";
        String reasonSql = "SELECT code, message FROM audit_rejection_reasons WHERE audit_entry_id = ? ORDER BY code";

        List<AuditEntry> entries = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement entryPs = conn.prepareStatement(entrySql);
             ResultSet entryRs = entryPs.executeQuery()) {

            while (entryRs.next()) {
                long auditId = entryRs.getLong("id");
                UUID transactionId = (UUID) entryRs.getObject("transaction_id");
                AuditEntry.Status status = AuditEntry.Status.valueOf(entryRs.getString("status"));
                double before = entryRs.getDouble("before_total_value");
                double after = entryRs.getDouble("after_total_value");
                Timestamp createdAt = entryRs.getTimestamp("created_at");

                List<RejectionReason> reasons = new ArrayList<>();
                try (PreparedStatement reasonPs = conn.prepareStatement(reasonSql)) {
                    reasonPs.setLong(1, auditId);
                    try (ResultSet reasonRs = reasonPs.executeQuery()) {
                        while (reasonRs.next()) {
                            reasons.add(new RejectionReason(
                                    RejectionReason.Code.valueOf(reasonRs.getString("code")),
                                    reasonRs.getString("message")));
                        }
                    }
                }

                entries.add(new AuditEntry(transactionId, createdAt.toInstant(), status, reasons, before, after));
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to load audit log", e);
        }
        return Collections.unmodifiableList(entries);
    }

    private double getTotalValue(Connection conn) throws SQLException {
        String sql = "SELECT COALESCE(SUM(value), 0) AS total FROM assets";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getDouble("total");
        }
    }

    private ValidationResult validate(Connection conn, Transaction tx) throws SQLException {
        List<RejectionReason> reasons = new ArrayList<>();

        if (tx == null) {
            reasons.add(new RejectionReason(RejectionReason.Code.NULL_TRANSACTION, "Transaction cannot be null."));
            return ValidationResult.rejected(reasons);
        }

        if (isAlreadyApplied(conn, tx.getId())) {
            reasons.add(new RejectionReason(RejectionReason.Code.DUPLICATE_TRANSACTION,
                    "Transaction already applied: " + tx.getId()));
            return ValidationResult.rejected(reasons);
        }

        if (tx.getAmount() <= 0) {
            reasons.add(new RejectionReason(RejectionReason.Code.NEGATIVE_OR_ZERO_AMOUNT,
                    "Amount must be greater than zero. Got: " + tx.getAmount()));
        }

        Double assetValue = lockAssetValue(conn, tx.getAssetName());
        if (assetValue == null) {
            reasons.add(new RejectionReason(RejectionReason.Code.UNKNOWN_ASSET,
                    "Asset does not exist: " + tx.getAssetName()));
            return ValidationResult.rejected(reasons);
        }

        // Re-check under the row lock: a concurrent copy of this transaction may
        // have committed while we were waiting for the lock. Under READ COMMITTED
        // this query sees that commit, so the duplicate is rejected and audited
        // here instead of failing later on the applied_transactions primary key.
        if (isAlreadyApplied(conn, tx.getId())) {
            return ValidationResult.rejected(List.of(new RejectionReason(
                    RejectionReason.Code.DUPLICATE_TRANSACTION,
                    "Transaction already applied: " + tx.getId())));
        }

        if (tx.getType() == Transaction.Type.SELL && assetValue < tx.getAmount()) {
            reasons.add(new RejectionReason(RejectionReason.Code.INSUFFICIENT_ASSET_VALUE,
                    "Cannot sell " + tx.getAmount() + " from " + tx.getAssetName()
                            + " (only " + assetValue + " available)."));
        }

        return reasons.isEmpty() ? ValidationResult.ok() : ValidationResult.rejected(reasons);
    }

    /** Locks the asset's row for the remainder of the transaction and returns its current value. */
    private Double lockAssetValue(Connection conn, String assetName) throws SQLException {
        String sql = "SELECT value FROM assets WHERE name = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, assetName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getDouble("value") : null;
            }
        }
    }

    private boolean isAlreadyApplied(Connection conn, UUID transactionId) throws SQLException {
        String sql = "SELECT 1 FROM applied_transactions WHERE transaction_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, transactionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private void applyInternal(Connection conn, Transaction tx) throws SQLException {
        double delta = tx.getType() == Transaction.Type.BUY ? tx.getAmount() : -tx.getAmount();
        String sql = "UPDATE assets SET value = value + ? WHERE name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDouble(1, delta);
            ps.setString(2, tx.getAssetName());
            ps.executeUpdate();
        }
    }

    private void markApplied(Connection conn, UUID transactionId) throws SQLException {
        String sql = "INSERT INTO applied_transactions (transaction_id) VALUES (?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, transactionId);
            ps.executeUpdate();
        }
    }

    private void insertAuditEntry(Connection conn, UUID transactionId, AuditEntry.Status status,
                                   List<RejectionReason> reasons, double before, double after) throws SQLException {
        String sql = "INSERT INTO audit_log (transaction_id, status, before_total_value, after_total_value) " +
                "VALUES (?, ?, ?, ?) RETURNING id";
        long auditId;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, transactionId);
            ps.setString(2, status.name());
            ps.setDouble(3, before);
            ps.setDouble(4, after);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                auditId = rs.getLong("id");
            }
        }

        if (reasons == null || reasons.isEmpty()) {
            return;
        }

        String reasonSql = "INSERT INTO audit_rejection_reasons (audit_entry_id, code, message) VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(reasonSql)) {
            for (RejectionReason reason : reasons) {
                ps.setLong(1, auditId);
                ps.setString(2, reason.getCode().name());
                ps.setString(3, reason.getMessage());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Portfolio:\n");
        for (Asset a : getAssetsView()) {
            sb.append(a.toString()).append("\n");
        }
        sb.append("Total Value: ").append(getTotalValue());
        return sb.toString();
    }
}
