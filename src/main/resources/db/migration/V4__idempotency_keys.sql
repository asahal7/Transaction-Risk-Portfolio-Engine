-- Keys now come from the caller, so they can be any short string, and each one
-- points at the audit entry holding its original result.
ALTER TABLE applied_transactions RENAME TO idempotency_keys;
ALTER TABLE idempotency_keys RENAME COLUMN transaction_id TO idempotency_key;
ALTER TABLE idempotency_keys
    ALTER COLUMN idempotency_key TYPE VARCHAR(255) USING idempotency_key::text;
ALTER TABLE idempotency_keys
    ADD COLUMN audit_entry_id BIGINT REFERENCES audit_log (id);

COMMENT ON COLUMN idempotency_keys.audit_entry_id IS
    'The original result. Null only for ids recorded before results were stored';

ALTER TABLE audit_log RENAME COLUMN transaction_id TO idempotency_key;
ALTER TABLE audit_log
    ALTER COLUMN idempotency_key TYPE VARCHAR(255) USING idempotency_key::text;
ALTER TABLE audit_log
    ADD CONSTRAINT audit_log_status_check CHECK (status IN ('APPLIED', 'REJECTED', 'REPLAYED'));
