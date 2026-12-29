-- Maintenance owner only. Run after confirming older recovery copies have expired.
DELETE FROM velox.account_closures WHERE completed_at <= now() - interval '30 days';
