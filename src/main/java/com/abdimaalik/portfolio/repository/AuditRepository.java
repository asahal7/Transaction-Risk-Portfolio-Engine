package com.abdimaalik.portfolio.repository;

import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.RejectionReason;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.UUID;

@Repository
public class AuditRepository {

    private final JdbcClient jdbc;

    public AuditRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(AuditEntry entry) {
        long id = jdbc.sql("""
                        INSERT INTO audit_log (event_type, status, transaction_id, asset_name, amount, rate,
                                               value_before, value_after, asset_version)
                        VALUES (:eventType, :status, :transactionId, :assetName, :amount, :rate,
                                :valueBefore, :valueAfter, :assetVersion)
                        RETURNING id
                        """)
                .param("eventType", entry.eventType().name())
                .param("status", entry.status().name())
                .param("transactionId", entry.transactionId(), Types.OTHER)
                .param("assetName", entry.assetName())
                .param("amount", entry.amount(), Types.NUMERIC)
                .param("rate", entry.rate(), Types.NUMERIC)
                .param("valueBefore", entry.valueBefore(), Types.NUMERIC)
                .param("valueAfter", entry.valueAfter(), Types.NUMERIC)
                .param("assetVersion", entry.assetVersion(), Types.BIGINT)
                .query(Long.class).single();

        for (RejectionReason reason : entry.reasons()) {
            jdbc.sql("INSERT INTO audit_rejection_reasons (audit_entry_id, code, message) VALUES (?, ?, ?)")
                    .params(id, reason.getCode().name(), reason.getMessage())
                    .update();
        }
    }

    public List<AuditEntry> findAll() {
        return jdbc.sql("SELECT * FROM audit_log ORDER BY id")
                .query((rs, row) -> new AuditEntry(
                        rs.getLong("id"),
                        rs.getTimestamp("created_at").toInstant(),
                        AuditEntry.EventType.valueOf(rs.getString("event_type")),
                        AuditEntry.Status.valueOf(rs.getString("status")),
                        rs.getObject("transaction_id", UUID.class),
                        rs.getString("asset_name"),
                        rs.getBigDecimal("amount"),
                        rs.getBigDecimal("rate"),
                        rs.getBigDecimal("value_before"),
                        rs.getBigDecimal("value_after"),
                        rs.getObject("asset_version", Long.class),
                        findReasons(rs.getLong("id"))))
                .list();
    }

    private List<RejectionReason> findReasons(long auditEntryId) {
        return jdbc.sql("SELECT code, message FROM audit_rejection_reasons WHERE audit_entry_id = ? ORDER BY code")
                .param(auditEntryId)
                .query((rs, row) -> new RejectionReason(
                        RejectionReason.Code.valueOf(rs.getString("code")), rs.getString("message")))
                .list();
    }
}
