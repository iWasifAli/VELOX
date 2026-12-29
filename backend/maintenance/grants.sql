-- Apply as the migration owner after provisioning the unprivileged login velox_api.
GRANT USAGE ON SCHEMA velox TO velox_api;
GRANT SELECT, INSERT, UPDATE, DELETE ON
    velox.pairings, velox.devices, velox.sessions, velox.invitations,
    velox.guests, velox.songs, velox.counters TO velox_api;
GRANT SELECT ON velox.host_policy, velox.host_allowances TO velox_api;
GRANT SELECT ON velox.staff, velox.accounts TO velox_api;
GRANT SELECT,INSERT,DELETE ON velox.staff_sessions, velox.reviews TO velox_api;
GRANT SELECT,INSERT ON velox.audit TO velox_api;
GRANT SELECT,UPDATE ON velox.policies,velox.policy_version TO velox_api;
GRANT SELECT,UPDATE(percent,min_android,paused) ON velox.channels TO velox_api;
GRANT SELECT,INSERT,UPDATE,DELETE ON velox.overrides TO velox_api;
GRANT SELECT,INSERT,UPDATE ON velox.usage TO velox_api;
GRANT EXECUTE ON FUNCTION velox.change_storage(uuid,integer,integer) TO velox_api;
GRANT SELECT,INSERT,UPDATE ON velox.sync_accounts TO velox_api;
GRANT SELECT,INSERT,UPDATE,DELETE ON velox.sync_permissions,velox.sync_records TO velox_api;
GRANT SELECT,INSERT,DELETE ON velox.sync_receipts TO velox_api;
GRANT EXECUTE ON FUNCTION velox.recent_owner(uuid,uuid),velox.close_account(uuid,uuid) TO velox_api;
GRANT SELECT ON velox.condition_snapshots TO velox_api;
GRANT INSERT (device,request_id) ON velox.condition_receipts TO velox_api;
