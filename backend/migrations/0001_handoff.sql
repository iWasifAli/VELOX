-- Run as a migration owner against Supabase. Keep this schema outside PostgREST.
CREATE SCHEMA velox;
REVOKE ALL ON SCHEMA velox FROM PUBLIC;
CREATE TABLE velox.pairings (
    token bytea PRIMARY KEY CHECK (octet_length(token) = 32),
    proof bytea NOT NULL CHECK (octet_length(proof) = 32),
    name text NOT NULL CHECK (char_length(name) BETWEEN 1 AND 64),
    driver uuid REFERENCES auth.users(id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL DEFAULT clock_timestamp() + interval '2 minutes'
);
CREATE TABLE velox.devices (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    driver uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name text NOT NULL CHECK (char_length(name) BETWEEN 1 AND 64),
    credential bytea NOT NULL UNIQUE CHECK (octet_length(credential) = 32),
    expires_at timestamptz NOT NULL DEFAULT clock_timestamp() + interval '30 days'
);
CREATE INDEX devices_driver ON velox.devices(driver);
CREATE TABLE velox.sessions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    device uuid NOT NULL UNIQUE REFERENCES velox.devices(id) ON DELETE CASCADE,
    name text NOT NULL CHECK (char_length(name) BETWEEN 1 AND 64),
    tracks jsonb NOT NULL CHECK (jsonb_typeof(tracks) = 'array' AND jsonb_array_length(tracks) BETWEEN 1 AND 250),
    expires_at timestamptz NOT NULL DEFAULT clock_timestamp() + interval '4 hours'
);
CREATE TABLE velox.invitations (
    token bytea PRIMARY KEY CHECK (octet_length(token) = 32),
    session uuid NOT NULL REFERENCES velox.sessions(id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL
);
CREATE INDEX invitations_session ON velox.invitations(session);
CREATE TABLE velox.guests (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    session uuid NOT NULL REFERENCES velox.sessions(id) ON DELETE CASCADE,
    binding bytea NOT NULL UNIQUE CHECK (octet_length(binding) = 32),
    admit_until timestamptz NOT NULL,
    approved boolean NOT NULL DEFAULT false
);
CREATE INDEX guests_session ON velox.guests(session);
CREATE TABLE velox.songs (
    id uuid PRIMARY KEY,
    guest uuid NOT NULL REFERENCES velox.guests(id) ON DELETE CASCADE,
    track_id text NOT NULL CHECK (track_id ~ '^[A-Za-z0-9_-]{1,64}$'),
    status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','queued','unavailable')),
    submitted_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX songs_guest ON velox.songs(guest, submitted_at);
CREATE TABLE velox.counters (
    subject bytea NOT NULL,
    resets_at timestamptz NOT NULL,
    used integer NOT NULL CHECK (used > 0),
    PRIMARY KEY(subject,resets_at)
);
CREATE TABLE velox.host_policy (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    paused boolean NOT NULL DEFAULT false,
    daily_sessions integer NOT NULL CHECK (daily_sessions >= 0)
);
-- A deployment default, editable by the operator. A pause also suspends guest access.
INSERT INTO velox.host_policy(daily_sessions) VALUES (24);
CREATE TABLE velox.host_allowances (
    driver uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    daily_sessions integer NOT NULL CHECK (daily_sessions >= 0),
    expires_at timestamptz NOT NULL
);
CREATE INDEX pairing_expiry ON velox.pairings (expires_at);
CREATE INDEX invitation_expiry ON velox.invitations (expires_at);
CREATE INDEX counter_expiry ON velox.counters (resets_at);
CREATE INDEX session_expiry ON velox.sessions (expires_at);
CREATE INDEX device_expiry ON velox.devices (expires_at);
REVOKE ALL ON ALL TABLES IN SCHEMA velox FROM PUBLIC;
