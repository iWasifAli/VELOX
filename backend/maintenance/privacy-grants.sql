-- Apply as the migration owner to a separate, unprivileged worker login.
GRANT USAGE ON SCHEMA velox TO velox_privacy;
GRANT SELECT ON velox.pending_closures TO velox_privacy;
GRANT EXECUTE ON FUNCTION velox.finish_closure(uuid) TO velox_privacy;
