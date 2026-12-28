package com.abdimaalik.portfolio.repository;

import com.abdimaalik.portfolio.model.AuditEntry;
import com.abdimaalik.portfolio.model.RejectionReason;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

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
                        INSERT INTO audit_log (transaction_id, status, before_total_value, after_total_value)
                        VALUES (:transactionId, :status, :before, :after) RETURNING id
                        """)
                .param("transactionId", entry.getTransactionId(), java.sql.Types.OTHER)
                .param("status", entry.getStatus().name())
                .param("before", entry.getBeforeTotalValue())
                .param("after", entry.getAfterTotalValue())
                .query(Long.class).single();

        for (RejectionReason reason : entry.getReasons()) {
            jdbc.sql("INSERT INTO audit_rejection_reasons (audit_entry_id, code, message) VALUES (?, ?, ?)")
                    .params(id, reason.getCode().name(), reason.getMessage())
                    .update();
        }
    }

    public List<AuditEntry> findAll() {
        return jdbc.sql("SELECT * FROM audit_log ORDER BY id")
                .query((rs, row) -> new AuditEntry(
                        rs.getObject("transaction_id", UUID.class),
                        rs.getTimestamp("created_at").toInstant(),
                        AuditEntry.Status.valueOf(rs.getString("status")),
                        findReasons(rs.getLong("id")),
                        rs.getBigDecimal("before_total_value"),
                        rs.getBigDecimal("after_total_value")))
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
