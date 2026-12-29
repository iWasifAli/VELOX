-- Purge expired records regularly. Request-time checks apply even if cleanup is late.
DELETE FROM velox.pairings WHERE expires_at <= now();
DELETE FROM velox.invitations WHERE expires_at <= now();
DELETE FROM velox.guests WHERE NOT approved AND admit_until <= now();
DELETE FROM velox.sessions WHERE expires_at <= now();
DELETE FROM velox.devices WHERE expires_at <= now();
DELETE FROM velox.counters WHERE resets_at <= now();
DELETE FROM velox.overrides WHERE expires_at <= now();
DELETE FROM velox.reviews WHERE expires_at <= now();
DELETE FROM velox.staff_sessions WHERE expires_at <= now();
DELETE FROM velox.audit WHERE changed_at <= now() - interval '180 days';
DELETE FROM velox.usage WHERE storage=0 AND day_utc < date_trunc('month',now() AT TIME ZONE 'UTC')::date;
DELETE FROM velox.condition_snapshots WHERE observed_at <= now() - interval '24 hours';
DELETE FROM velox.condition_receipts WHERE created_at <= now() - interval '24 hours';
