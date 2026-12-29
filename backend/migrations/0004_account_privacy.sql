-- This ledger intentionally survives removal of the Supabase Auth identity.
CREATE TABLE velox.account_closures (
    driver uuid PRIMARY KEY,
    requested_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    completed_at timestamptz
);
REVOKE ALL ON velox.account_closures FROM PUBLIC;
CREATE OR REPLACE VIEW velox.accounts AS
    SELECT id FROM auth.users EXCEPT SELECT id FROM velox.staff
    EXCEPT SELECT driver FROM velox.account_closures;

-- The verified bearer supplies the session UUID. Refreshing it cannot reset the age.
CREATE FUNCTION velox.recent_owner(owner_id uuid, session_id uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER STRICT SET search_path='' AS $$
BEGIN
    RETURN EXISTS (
        SELECT 1 FROM auth.sessions s JOIN velox.accounts a ON a.id=s.user_id
        WHERE s.id=session_id AND s.user_id=owner_id
          AND s.created_at BETWEEN clock_timestamp()-interval '10 minutes' AND clock_timestamp()
          AND (s.not_after IS NULL OR s.not_after>clock_timestamp())
    );
END $$;
REVOKE ALL ON FUNCTION velox.recent_owner(uuid,uuid) FROM PUBLIC;

-- Serialize enrollment and staff promotion against closure, including requests
-- already authenticated when closure starts. Sign-out never creates a tombstone.
CREATE FUNCTION velox.block_closed_owner()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE owner_id uuid;
BEGIN
    IF TG_TABLE_NAME='staff' THEN owner_id:=NEW.id; ELSE owner_id:=NEW.driver; END IF;
    IF owner_id IS NULL THEN RETURN NEW; END IF;
    -- An exchange can already hold a pairing row needed by closure.
    -- Fail a racing grant instead of waiting in the opposite lock order.
    IF NOT pg_catalog.pg_try_advisory_xact_lock_shared(pg_catalog.hashtextextended(owner_id::text,11009))
        THEN RAISE EXCEPTION 'Inactive account' USING ERRCODE='23503'; END IF;
    IF EXISTS(SELECT 1 FROM velox.account_closures WHERE driver=owner_id)
        THEN RAISE EXCEPTION 'Inactive account' USING ERRCODE='23503'; END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION velox.block_closed_owner() FROM PUBLIC;
CREATE TRIGGER active_panel_owner BEFORE INSERT OR UPDATE OF driver ON velox.devices
    FOR EACH ROW EXECUTE FUNCTION velox.block_closed_owner();
CREATE TRIGGER active_pairing_owner BEFORE INSERT OR UPDATE OF driver ON velox.pairings
    FOR EACH ROW EXECUTE FUNCTION velox.block_closed_owner();
CREATE TRIGGER active_staff_owner BEFORE INSERT OR UPDATE OF id ON velox.staff
    FOR EACH ROW EXECUTE FUNCTION velox.block_closed_owner();

-- Only this function can enqueue a closure. No runtime access to the ledger
-- or Auth tables. All application-side effects commit together, or none do.
CREATE FUNCTION velox.close_account(owner_id uuid, session_id uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER STRICT SET search_path='' AS $$
BEGIN
    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(owner_id::text,11009));
    IF NOT velox.recent_owner(owner_id,session_id) THEN RETURN false; END IF;
    INSERT INTO velox.account_closures(driver) VALUES(owner_id);
    DELETE FROM velox.devices WHERE driver=owner_id;
    DELETE FROM velox.pairings WHERE driver=owner_id;
    PERFORM revision FROM velox.policy_version FOR UPDATE;
    DELETE FROM velox.sync_accounts WHERE driver=owner_id;
    DELETE FROM velox.usage WHERE driver=owner_id;
    DELETE FROM velox.overrides WHERE driver=owner_id;
    DELETE FROM velox.reviews WHERE scope->>'account'=owner_id::text;
    UPDATE velox.audit SET account=NULL WHERE account=owner_id;
    RETURN true;
END $$;
REVOKE ALL ON FUNCTION velox.close_account(uuid,uuid) FROM PUBLIC;

-- A separate job owns the Admin API secret. An unexpected 404, a wrong
-- deployment, or a provider outage must never mark an existing user removed.
CREATE VIEW velox.pending_closures AS
    SELECT c.driver,c.requested_at FROM velox.account_closures c
    WHERE c.completed_at IS NULL AND NOT EXISTS(SELECT 1 FROM velox.staff s WHERE s.id=c.driver);
CREATE FUNCTION velox.finish_closure(owner_id uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER STRICT SET search_path='' AS $$
BEGIN
    UPDATE velox.account_closures SET completed_at=clock_timestamp()
    WHERE driver=owner_id AND completed_at IS NULL
        AND NOT EXISTS(SELECT 1 FROM auth.users WHERE id=owner_id);
    RETURN FOUND;
END $$;
REVOKE ALL ON FUNCTION velox.finish_closure(uuid) FROM PUBLIC;
REVOKE ALL ON velox.pending_closures FROM PUBLIC;
