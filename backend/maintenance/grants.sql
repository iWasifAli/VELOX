-- Apply as the migration owner after provisioning the unprivileged login velox_api.
GRANT USAGE ON SCHEMA velox TO velox_api;
GRANT SELECT, INSERT, UPDATE, DELETE ON
    velox.pairings, velox.devices, velox.sessions, velox.invitations,
    velox.guests, velox.songs, velox.counters TO velox_api;
GRANT SELECT ON velox.host_policy, velox.host_allowances TO velox_api;
