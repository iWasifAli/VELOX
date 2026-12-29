-- The account row serializes cursor advancement, consent and shared-byte accounting.
-- Account deletion cascades through all records. Device revocation drops that
-- device's consents and receipts, but leaves the driver's selected cloud copies.
CREATE TABLE velox.sync_accounts (
    driver uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    revision bigint NOT NULL DEFAULT 0 CHECK (revision >= 0),
    used_bytes bigint NOT NULL DEFAULT 0 CHECK (used_bytes >= 0)
);
CREATE TABLE velox.sync_permissions (
    driver uuid NOT NULL REFERENCES velox.sync_accounts(driver) ON DELETE CASCADE,
    category text NOT NULL CHECK (category IN ('appearance','controls','scenes','places','summaries','tracks')),
    device uuid REFERENCES velox.devices(id) ON DELETE CASCADE,
    enabled boolean NOT NULL,
    version bigint NOT NULL CHECK (version > 0),
    -- A null-device row is the category reset version after an account-wide erase.
    CHECK (device IS NOT NULL OR NOT enabled),
    UNIQUE NULLS NOT DISTINCT (driver, category, device)
);
CREATE TABLE velox.sync_records (
    driver uuid NOT NULL REFERENCES velox.sync_accounts(driver) ON DELETE CASCADE,
    category text NOT NULL CHECK (category IN ('appearance','controls','scenes','places','summaries','tracks')),
    record_id text NOT NULL CHECK (length(record_id) BETWEEN 1 AND 36),
    revision bigint NOT NULL CHECK (revision > 0),
    value jsonb NOT NULL CHECK (jsonb_typeof(value) IN ('object','null')),
    alternatives jsonb NOT NULL CHECK (jsonb_typeof(alternatives) = 'array' AND jsonb_array_length(alternatives) <= 4),
    bytes bigint NOT NULL CHECK (bytes >= 0),
    PRIMARY KEY (driver, category, record_id),
    UNIQUE (driver, category, revision)
);
CREATE TABLE velox.sync_receipts (
    driver uuid NOT NULL REFERENCES velox.sync_accounts(driver) ON DELETE CASCADE,
    device uuid NOT NULL REFERENCES velox.devices(id) ON DELETE CASCADE,
    category text NOT NULL,
    mutation uuid NOT NULL,
    fingerprint bytea NOT NULL CHECK (octet_length(fingerprint) = 32),
    revision bigint NOT NULL CHECK (revision > 0),
    conflict boolean NOT NULL,
    PRIMARY KEY (driver, mutation)
);
CREATE INDEX sync_receipt_device ON velox.sync_receipts(device);
CREATE INDEX sync_permission_device ON velox.sync_permissions(device);
-- Set by authenticated server code only. A missing/cleared setting matches no row.
DO $$
DECLARE rel text;
BEGIN
  FOREACH rel IN ARRAY ARRAY['sync_accounts','sync_permissions','sync_records','sync_receipts'] LOOP
    EXECUTE format('ALTER TABLE velox.%I ENABLE ROW LEVEL SECURITY',rel);
    EXECUTE format('CREATE POLICY sync_owner ON velox.%I USING
      (driver = nullif(current_setting(''velox.sync_owner'', true), '''')::uuid)', rel);
  END LOOP;
END $$;
