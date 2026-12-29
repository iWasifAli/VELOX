-- Public regional observations only. There is no relation to a device or driver.
CREATE TABLE velox.condition_snapshots (
    feed bytea PRIMARY KEY CHECK (octet_length(feed)=32),
    observed_at timestamptz NOT NULL,
    snapshot jsonb NOT NULL CHECK (jsonb_typeof(snapshot)='object' AND octet_length(snapshot::text)<=65536)
);
REVOKE ALL ON velox.condition_snapshots FROM PUBLIC;

-- One short-lived retry receipt per successful panel operation. No geography or payload.
CREATE TABLE velox.condition_receipts (
    device uuid REFERENCES velox.devices(id) ON DELETE CASCADE,
    request_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(device,request_id)
);
REVOKE ALL ON velox.condition_receipts FROM PUBLIC;
CREATE INDEX condition_receipts_expiry ON velox.condition_receipts(created_at);
