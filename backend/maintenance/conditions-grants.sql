-- Apply with the migration owner after provisioning the unprivileged refresh worker.
GRANT USAGE ON SCHEMA velox TO velox_conditions;
GRANT SELECT, INSERT, UPDATE ON velox.condition_snapshots TO velox_conditions;
GRANT SELECT (service,paused) ON velox.policies TO velox_conditions;
