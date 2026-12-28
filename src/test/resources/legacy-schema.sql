-- Frozen copy of db/schema.sql as it was before Flyway. Do not edit: it stands in for an existing database.
CREATE TABLE IF NOT EXISTS assets (
    name  VARCHAR(255) PRIMARY KEY,
    value DOUBLE PRECISION NOT NULL CHECK (value >= 0),
    risk  DOUBLE PRECISION NOT NULL CHECK (risk >= 0 AND risk <= 1)
);

CREATE TABLE IF NOT EXISTS applied_transactions (
    transaction_id UUID PRIMARY KEY
);

CREATE TABLE IF NOT EXISTS audit_log (
    id                  BIGSERIAL PRIMARY KEY,
    transaction_id      UUID,
    status              VARCHAR(20) NOT NULL,
    before_total_value  DOUBLE PRECISION NOT NULL,
    after_total_value   DOUBLE PRECISION NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS audit_rejection_reasons (
    audit_entry_id BIGINT NOT NULL REFERENCES audit_log(id) ON DELETE CASCADE,
    code           VARCHAR(50) NOT NULL,
    message        TEXT NOT NULL
);
