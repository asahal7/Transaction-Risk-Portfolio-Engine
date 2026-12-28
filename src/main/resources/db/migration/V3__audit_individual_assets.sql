-- Audit entries now describe one asset: what changed, its value before and
-- after, and a per-asset version that puts the changes in order.
ALTER TABLE assets
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Existing entries only hold totals across all assets, which cannot be turned
-- into per-asset values. They are kept as they are and marked LEGACY.
ALTER TABLE audit_log
    ADD COLUMN event_type    VARCHAR(20) NOT NULL DEFAULT 'LEGACY',
    ADD COLUMN asset_name    VARCHAR(255),
    ADD COLUMN amount        NUMERIC(19, 4),
    ADD COLUMN rate          NUMERIC(9, 6),
    ADD COLUMN value_before  NUMERIC(19, 4),
    ADD COLUMN value_after   NUMERIC(19, 4),
    ADD COLUMN asset_version BIGINT,
    ALTER COLUMN before_total_value DROP NOT NULL,
    ALTER COLUMN after_total_value DROP NOT NULL;
ALTER TABLE audit_log
    ALTER COLUMN event_type DROP DEFAULT;

COMMENT ON COLUMN audit_log.before_total_value IS 'LEGACY entries only: total of all assets';
COMMENT ON COLUMN audit_log.after_total_value IS 'LEGACY entries only: total of all assets';

ALTER TABLE audit_log
    ADD CONSTRAINT audit_log_event_type_check
        CHECK (event_type IN ('LEGACY', 'BUY', 'SELL', 'MARKET_UPDATE')),
    ADD CONSTRAINT audit_log_applied_is_complete CHECK (
        status <> 'APPLIED' OR event_type = 'LEGACY'
        OR (asset_name IS NOT NULL AND value_before IS NOT NULL
            AND value_after IS NOT NULL AND asset_version IS NOT NULL)),
    ADD CONSTRAINT audit_log_trade_adds_up CHECK (
        status <> 'APPLIED' OR event_type NOT IN ('BUY', 'SELL')
        OR (amount IS NOT NULL
            AND value_after = value_before + CASE event_type WHEN 'BUY' THEN amount ELSE -amount END)),
    ADD CONSTRAINT audit_log_market_update_has_rate CHECK (
        status <> 'APPLIED' OR event_type <> 'MARKET_UPDATE' OR (rate IS NOT NULL AND rate > 0));

CREATE INDEX audit_rejection_reasons_entry_idx ON audit_rejection_reasons (audit_entry_id);
