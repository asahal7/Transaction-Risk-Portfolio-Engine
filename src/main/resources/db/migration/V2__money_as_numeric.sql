-- Money was DOUBLE PRECISION. NUMERIC(19,4) cannot hold every double, so stop
-- with a clear message instead of guessing a replacement value.
DO $$
DECLARE
    bad TEXT;
BEGIN
    SELECT string_agg(format('%s=%s', name, value), ', ') INTO bad
    FROM assets
    WHERE value IN ('NaN', 'Infinity', '-Infinity') OR abs(value) >= 1e15;
    IF bad IS NOT NULL THEN
        RAISE EXCEPTION 'Cannot convert asset values to NUMERIC(19,4). Correct these assets first: %', bad;
    END IF;

    SELECT string_agg(id::text, ', ') INTO bad
    FROM audit_log
    WHERE before_total_value IN ('NaN', 'Infinity', '-Infinity') OR abs(before_total_value) >= 1e15
       OR after_total_value IN ('NaN', 'Infinity', '-Infinity') OR abs(after_total_value) >= 1e15;
    IF bad IS NOT NULL THEN
        RAISE EXCEPTION 'Cannot convert audit_log totals to NUMERIC(19,4). Correct these rows first: %', bad;
    END IF;
END $$;

-- Going through text keeps every significant digit of the double; a direct cast
-- to numeric keeps only 15. Anything past 4 decimal places is rounded.
ALTER TABLE assets DROP CONSTRAINT assets_value_check;
ALTER TABLE assets
    ALTER COLUMN value TYPE NUMERIC(19, 4) USING value::text::numeric;
-- NUMERIC also has a NaN, which Postgres sorts above every number, so
-- "value >= 0" alone would accept it.
ALTER TABLE assets
    ADD CONSTRAINT assets_value_check CHECK (value >= 0 AND value <> 'NaN');

ALTER TABLE audit_log
    ALTER COLUMN before_total_value TYPE NUMERIC(19, 4) USING before_total_value::text::numeric,
    ALTER COLUMN after_total_value TYPE NUMERIC(19, 4) USING after_total_value::text::numeric;
