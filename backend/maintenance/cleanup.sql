-- Purge expired records regularly. Request-time checks apply even if cleanup is late.
DELETE FROM velox.pairings WHERE expires_at <= now();
DELETE FROM velox.invitations WHERE expires_at <= now();
DELETE FROM velox.guests WHERE NOT approved AND admit_until <= now();
DELETE FROM velox.sessions WHERE expires_at <= now();
DELETE FROM velox.devices WHERE expires_at <= now();
DELETE FROM velox.counters WHERE resets_at <= now();
DELETE FROM velox.host_allowances WHERE expires_at <= now();
