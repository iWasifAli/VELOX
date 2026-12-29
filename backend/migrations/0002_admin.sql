-- Keep passenger policy and active overrides across the upgrade.
ALTER TABLE velox.host_policy RENAME TO policies;
ALTER TABLE velox.policies DROP COLUMN singleton;
ALTER TABLE velox.policies RENAME COLUMN daily_sessions TO allowance;
ALTER TABLE velox.policies ADD COLUMN service text NOT NULL DEFAULT 'passenger' PRIMARY KEY
    CHECK (service IN ('traffic','weather','storage','passenger'));
ALTER TABLE velox.policies ADD COLUMN period text NOT NULL DEFAULT 'daily'
    CHECK (period IN ('daily','monthly','storage') AND (service='storage')=(period='storage'));
INSERT INTO velox.policies(service,period,allowance,paused) VALUES
    ('traffic','daily',0,true),('weather','daily',0,true),('storage','storage',0,true);
ALTER TABLE velox.host_allowances RENAME TO overrides;
ALTER TABLE velox.overrides DROP CONSTRAINT host_allowances_pkey;
ALTER TABLE velox.overrides RENAME COLUMN daily_sessions TO allowance;
ALTER TABLE velox.overrides ADD COLUMN service text NOT NULL DEFAULT 'passenger' REFERENCES velox.policies(service);
ALTER TABLE velox.overrides ADD COLUMN period text NOT NULL DEFAULT 'daily'
    CHECK (period IN ('daily','monthly','storage') AND (service='storage')=(period='storage'));
ALTER TABLE velox.overrides ADD PRIMARY KEY(driver,service);
CREATE VIEW velox.host_policy WITH (security_invoker=true) AS
    SELECT paused,allowance AS daily_sessions FROM velox.policies WHERE service='passenger';
CREATE VIEW velox.host_allowances WITH (security_invoker=true) AS
    SELECT driver,allowance AS daily_sessions,expires_at FROM velox.overrides WHERE service='passenger';

CREATE TABLE velox.usage (
    driver uuid REFERENCES auth.users(id) ON DELETE CASCADE,
    service text REFERENCES velox.policies(service),
    day_utc date NOT NULL,
    daily integer NOT NULL DEFAULT 0 CHECK(daily>=0),
    monthly integer NOT NULL DEFAULT 0 CHECK(monthly>=0),
    storage integer NOT NULL DEFAULT 0 CHECK(storage>=0),
    PRIMARY KEY (driver,service)
);
INSERT INTO velox.usage(driver,service,day_utc,daily,monthly)
SELECT u.id,'passenger',(now() AT TIME ZONE 'UTC')::date,c.used,c.used
FROM auth.users u JOIN velox.counters c ON c.subject=sha256(convert_to('sessions:'||u.id,'UTF8'))
WHERE c.resets_at>now();

-- Accounts are projected by opaque ID only. The runtime has no access to auth.users.
CREATE TABLE velox.staff (
    id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    services boolean NOT NULL DEFAULT false,
    releases boolean NOT NULL DEFAULT false,
    CHECK (services OR releases)
);
CREATE VIEW velox.accounts AS SELECT id FROM auth.users EXCEPT SELECT id FROM velox.staff;
CREATE TABLE velox.staff_sessions (
    token bytea PRIMARY KEY CHECK(octet_length(token)=32),
    actor uuid NOT NULL REFERENCES velox.staff(id) ON DELETE CASCADE,
    csrf text NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE INDEX staff_expiry ON velox.staff_sessions(expires_at);
CREATE TABLE velox.policy_version (
    singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton),
    revision integer NOT NULL DEFAULT 0 CHECK(revision>=0)
);
INSERT INTO velox.policy_version DEFAULT VALUES;
CREATE TABLE velox.channels (
    channel text PRIMARY KEY CHECK(channel IN ('stable','private','managed')),
    version text NOT NULL CHECK(version ~ '^[0-9]+\.[0-9]+\.[0-9]+$'),
    percent integer NOT NULL CHECK(percent BETWEEN 0 AND 100),
    min_android integer NOT NULL CHECK(min_android BETWEEN 9 AND 99),
    paused boolean NOT NULL,
    CHECK(channel <> 'stable' OR (percent=100 AND NOT paused))
);
CREATE TABLE velox.reviews (
    id uuid PRIMARY KEY,
    session bytea NOT NULL REFERENCES velox.staff_sessions(token) ON DELETE CASCADE,
    operation uuid NOT NULL,
    proposal jsonb NOT NULL,
    scope jsonb NOT NULL,
    expires_at timestamptz NOT NULL,
    UNIQUE(session,operation)
);
CREATE INDEX review_expiry ON velox.reviews(expires_at);
CREATE TABLE velox.audit (
    operation uuid PRIMARY KEY,
    actor text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    reason text NOT NULL,
    service text NOT NULL CHECK(service IN ('traffic','weather','storage','passenger','release')),
    account uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    prior jsonb NOT NULL,
    proposed jsonb NOT NULL
);
CREATE INDEX audit_time ON velox.audit(changed_at DESC);
REVOKE ALL ON ALL TABLES IN SCHEMA velox FROM PUBLIC;

-- Role changes serialize with policy commits. New permissions always require fresh MFA.
CREATE FUNCTION velox.revoke_staff_sessions() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM revision FROM velox.policy_version FOR UPDATE;
    DELETE FROM velox.staff_sessions WHERE actor=OLD.id;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION velox.revoke_staff_sessions() FROM PUBLIC;
CREATE TRIGGER changed_staff BEFORE UPDATE OR DELETE ON velox.staff
    FOR EACH ROW EXECUTE FUNCTION velox.revoke_staff_sessions();

-- Commit a backup metadata change and its usage in the same transaction. A stale
-- expected size or denied increase must abort that change. Deletion stays possible.
CREATE FUNCTION velox.change_storage(owner_id uuid, expected integer, proposed integer)
RETURNS boolean LANGUAGE plpgsql STRICT AS $$
DECLARE permitted integer;
BEGIN
    IF expected<0 OR proposed<0 THEN RETURN false; END IF;
    PERFORM revision FROM velox.policy_version FOR SHARE;
    SELECT coalesce(o.allowance,p.allowance) INTO permitted FROM velox.policies p
    LEFT JOIN velox.overrides o ON o.driver=owner_id AND o.service=p.service AND o.expires_at>clock_timestamp()
    WHERE p.service='storage' AND NOT p.paused;
    IF proposed>expected AND (permitted IS NULL OR proposed>permitted) THEN RETURN false; END IF;
    INSERT INTO velox.usage(driver,service,day_utc) VALUES(owner_id,'storage',(now() AT TIME ZONE 'UTC')::date)
    ON CONFLICT DO NOTHING;
    UPDATE velox.usage SET storage=proposed WHERE driver=owner_id AND service='storage' AND storage=expected;
    RETURN FOUND;
END $$;
REVOKE ALL ON FUNCTION velox.change_storage(uuid,integer,integer) FROM PUBLIC;

-- The release operator imports confirmed publications independently of the console.
-- The runtime is not granted EXECUTE. Stable availability is owned by GitHub Releases.
CREATE FUNCTION velox.record_publication(operation_id uuid, source_channel text, release_version text, minimum integer)
RETURNS void LANGUAGE plpgsql STRICT AS $$
DECLARE prior jsonb; proposed jsonb;
BEGIN
    PERFORM revision FROM velox.policy_version FOR UPDATE;
    SELECT jsonb_build_object('channel',channel,'version',version,'percent',percent,'paused',paused,
        'minAndroid',min_android) INTO prior FROM velox.channels WHERE channel=source_channel;
    IF prior->>'version'=release_version OR release_version !~ '^(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$'
        OR string_to_array(release_version,'.')::int[] > ARRAY[2100,0,0]
        OR release_version='0.0.0'
        OR (source_channel='stable' AND string_to_array(release_version,'.')::int[] <=
            string_to_array(prior->>'version','.')::int[]) THEN RAISE EXCEPTION 'Invalid publication'; END IF;
    INSERT INTO velox.channels(channel,version,min_android,percent,paused)
    VALUES(source_channel,release_version,minimum,CASE WHEN source_channel='stable' THEN 100 ELSE 0 END,
        source_channel<>'stable')
    ON CONFLICT(channel) DO UPDATE SET version=excluded.version,min_android=excluded.min_android,
        percent=excluded.percent,paused=excluded.paused
    RETURNING jsonb_build_object('channel',channel,'version',version,'percent',percent,'paused',paused,
        'minAndroid',min_android) INTO proposed;
    INSERT INTO velox.audit(operation,actor,reason,service,prior,proposed)
    VALUES(operation_id,'release-import','Release validation','release',coalesce(prior,'null'::jsonb),proposed);
    UPDATE velox.policy_version SET revision=revision+1;
END $$;
REVOKE ALL ON FUNCTION velox.record_publication(uuid,text,text,integer) FROM PUBLIC;
