-- Accept small forward skew without extending the maximum age or session expiry.
CREATE OR REPLACE FUNCTION velox.recent_owner(owner_id uuid, session_id uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER STRICT SET search_path='' AS $$
DECLARE checked_at timestamptz := clock_timestamp();
BEGIN
    RETURN EXISTS (
        SELECT 1 FROM auth.sessions s JOIN velox.accounts a ON a.id=s.user_id
        WHERE s.id=session_id AND s.user_id=owner_id
          AND s.created_at BETWEEN checked_at-interval '10 minutes' AND checked_at+interval '5 seconds'
          AND (s.not_after IS NULL OR s.not_after>checked_at)
    );
END $$;
REVOKE ALL ON FUNCTION velox.recent_owner(uuid,uuid) FROM PUBLIC;

-- Bind MFA to a single staff grant, even if a role changes and changes back
-- while the upstream identity provider is completing the challenge.
ALTER TABLE velox.staff ADD COLUMN grant_id uuid NOT NULL DEFAULT gen_random_uuid();
CREATE OR REPLACE FUNCTION velox.revoke_staff_sessions() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM revision FROM velox.policy_version FOR UPDATE;
    DELETE FROM velox.staff_sessions WHERE actor=OLD.id;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    NEW.grant_id := gen_random_uuid();
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION velox.revoke_staff_sessions() FROM PUBLIC;
