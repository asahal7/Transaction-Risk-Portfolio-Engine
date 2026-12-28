package com.abdimaalik.portfolio.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class IdempotencyRepository {

    private final JdbcClient jdbc;

    public IdempotencyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Claims the key for the surrounding transaction. If another transaction has
     * claimed it but not finished, this waits: a commit there returns false here,
     * and a rollback there lets this claim succeed.
     */
    public boolean claim(String key) {
        return jdbc.sql("INSERT INTO idempotency_keys (idempotency_key) VALUES (?) ON CONFLICT DO NOTHING")
                .param(key).update() == 1;
    }

    public void storeResult(String key, long auditEntryId) {
        jdbc.sql("UPDATE idempotency_keys SET audit_entry_id = ? WHERE idempotency_key = ?")
                .params(auditEntryId, key).update();
    }

    /** The audit entry holding the key's original result; empty for keys from before results were stored. */
    public Optional<Long> findResult(String key) {
        return jdbc.sql("""
                        SELECT audit_entry_id FROM idempotency_keys
                        WHERE idempotency_key = ? AND audit_entry_id IS NOT NULL
                        """)
                .param(key).query(Long.class).optional();
    }
}
