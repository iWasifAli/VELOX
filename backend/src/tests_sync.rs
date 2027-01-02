use super::*;

async fn panel(db: &PgPool, driver: Uuid) -> (Uuid, String) {
    let key = format!("vpx_{}", secret());
    let id: Uuid = sqlx::query_scalar(
        "INSERT INTO velox.devices(driver,name,credential)
        VALUES($1,'Stationary test panel',$2) RETURNING id",
    )
    .bind(driver)
    .bind(hash(&key))
    .fetch_one(db)
    .await
    .unwrap();
    (id, key)
}

async fn account(db: &PgPool) -> (Router, Uuid, String) {
    sqlx::raw_sql("CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid PRIMARY KEY);")
        .execute(db)
        .await
        .unwrap();
    migrate(db).await.unwrap();
    let driver = Uuid::new_v4();
    sqlx::query("INSERT INTO auth.users VALUES($1)")
        .bind(driver)
        .execute(db)
        .await
        .unwrap();
    let (api, owner) = fixture(db.clone(), driver).await;
    (api, driver, owner)
}

async fn setup(db: &PgPool) -> (Router, Uuid, String, String) {
    let (api, driver, _) = account(db).await;
    let a = panel(db, driver).await.1;
    let b = panel(db, driver).await.1;
    (api, driver, a, b)
}

async fn budget(db: &PgPool) {
    sqlx::query("UPDATE velox.policies SET paused=false,allowance=1 WHERE service='storage'")
        .execute(db)
        .await
        .unwrap();
}

async fn info(api: &Router, token: &str) -> Value {
    let r = request(api, "GET", "/v1/sync", token, Value::Null).await;
    assert_eq!(r.status, 200);
    r.body
}

async fn allow(api: &Router, token: &str, category: &str) -> i64 {
    let s = info(api, token).await;
    let r=request(api,"POST","/v1/sync/consent",token,json!({
       "category":category,"enabled":true,"erase":false,"version":s["categories"][category]["version"]
    })).await;
    assert_eq!(r.status, 200);
    r.body["version"].as_i64().unwrap()
}

fn appearance(version: i64, base: i64, theme: &str) -> Value {
    json!({"category":"appearance","version":version,"recordId":"default","mutationId":Uuid::new_v4(),
        "baseRevision":base,"resolve":false,"value":{"theme":theme,"light":"Day"}})
}
async fn write(api: &Router, key: &str, input: Value) -> Reply {
    request(api, "POST", "/v1/sync", key, input).await
}
async fn pull(api: &Router, key: &str, category: &str, version: i64, cursor: i64) -> Reply {
    request(
        api,
        "POST",
        "/v1/sync/pull",
        key,
        json!({"category":category,"version":version,"cursor":cursor}),
    )
    .await
}

const EDIT_SETTINGS: &str = "/v1/account/settings/edit";
const REVISIONS: &str = "/v1/sync/revisions";

async fn revisions(api: &Router, token: &str) -> Value {
    let response = request(api, "GET", REVISIONS, token, Value::Null).await;
    assert_eq!(response.status, 200);
    response.body
}

#[sqlx::test(migrations = false)]
async fn panel_revisions_expose_only_permitted_settings_and_never_enroll(db: PgPool) {
    let (api, owner, jwt) = account(&db).await;
    let (_, a) = panel(&db, owner).await;
    let (id, b) = panel(&db, owner).await;
    budget(&db).await;
    assert_eq!(
        request(&api, "GET", REVISIONS, &jwt, Value::Null)
            .await
            .status,
        403
    );
    assert_eq!(revisions(&api, &a).await, json!({}));
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM velox.sync_accounts")
            .fetch_one(&db)
            .await
            .unwrap(),
        0
    );

    let grant = allow(&api, &a, "appearance").await;
    assert_eq!(revisions(&api, &a).await, json!({}));
    let first = write(&api, &a, appearance(grant, 0, "Elegant")).await;
    assert_eq!(first.status, 200);
    // Put the first write in yesterday's window. Revision reads must be free
    // even when the driver's next two writes fall in a new UTC day.
    let subject = hash(&format!("sync:{owner}"));
    sqlx::query(
        "UPDATE velox.counters SET resets_at=resets_at-interval '24 hours' WHERE subject=$1",
    )
    .bind(&subject)
    .execute(&db)
    .await
    .unwrap();
    assert_eq!(revisions(&api, &b).await, json!({}));
    let second = allow(&api, &b, "appearance").await;
    let controls = allow(&api, &b, "controls").await;
    let dock = write(&api, &b, json!({"category":"controls","version":controls,
        "recordId":"default","baseRevision":0,"mutationId":Uuid::new_v4(),"resolve":false,
        "value":{"miles":false,"rightDriver":true,"order":["Home","Voice","Maps","Softer","Louder","Mute","Play","Next"]}})).await;
    assert_eq!(dock.status, 200);
    let edit = request(
        &api,
        "POST",
        EDIT_SETTINGS,
        &jwt,
        json!({"expectedAccountId":owner,
        "category":"appearance","revision":first.body["revision"].to_string(),"resolve":false,
        "value":{"theme":"Clean","light":"Night"}}),
    )
    .await;
    assert_eq!(edit.status, 200);
    let only_look = json!({"appearance":edit.body["revision"]});
    let only_dock = json!({"controls":dock.body["revision"].to_string()});
    assert_eq!(revisions(&api, &a).await, only_look);
    assert_eq!(
        revisions(&api, &b).await,
        json!({"appearance":only_look["appearance"],"controls":only_dock["controls"]})
    );
    let stop = json!({"category":"appearance","version":second,"enabled":false,"erase":false});
    assert_eq!(
        request(&api, "POST", "/v1/sync/consent", &b, stop)
            .await
            .status,
        200
    );
    assert_eq!(revisions(&api, &b).await, only_dock);
    assert_eq!(revisions(&api, &a).await, only_look);
    let writes: i64 = sqlx::query_scalar(
        "SELECT coalesce(sum(used),0)::bigint FROM velox.counters WHERE subject=$1",
    )
    .bind(subject)
    .fetch_one(&db)
    .await
    .unwrap();
    assert_eq!(writes, 3);
    sqlx::query("UPDATE velox.devices SET expires_at=now() WHERE id=$1")
        .bind(id)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(
        request(&api, "GET", REVISIONS, &b, Value::Null)
            .await
            .status,
        401
    );
}

#[sqlx::test(migrations = false)]
async fn startup_animation_round_trips_and_distinguishes_offline_copies(db: PgPool) {
    let (api, driver, jwt) = account(&db).await;
    let (_, key) = panel(&db, driver).await;
    budget(&db).await;
    let grant = allow(&api, &key, "appearance").await;
    let mut upload = appearance(grant, 0, "Modern");
    let legacy = upload["value"].clone();
    upload["value"]["skipStartupAnimation"] = json!(true);
    let first = write(&api, &key, upload.clone()).await;
    assert_eq!(first.status, 200);
    let send = |body| request(&api, "POST", EDIT_SETTINGS, &jwt, body);
    let mut edit = json!({"expectedAccountId":driver,"category":"appearance",
        "revision":first.body["revision"].to_string(),"resolve":false,"value":upload["value"]});
    let unchanged = send(edit.clone()).await;
    assert_eq!(unchanged.status, 200);
    assert_eq!(unchanged.body["revision"], edit["revision"]);
    upload["baseRevision"] = first.body["revision"].clone();
    upload["mutationId"] = json!(Uuid::new_v4());
    for invalid in [json!(false), Value::Null, json!("true")] {
        let mut bad = upload.clone();
        bad["value"]["skipStartupAnimation"] = invalid;
        let mut bad_edit = edit.clone();
        bad_edit["value"] = bad["value"].clone();
        assert_eq!(write(&api, &key, bad).await.status, 400);
        assert_eq!(send(bad_edit).await.status, 400);
    }
    edit["value"] = legacy.clone();
    let enabled = send(edit.clone()).await;
    assert_eq!(enabled.status, 200);
    assert_eq!(send(edit.clone()).await.status, 409);
    let state = info(&api, &key).await;
    assert_eq!(state["dailyWrites"]["used"], 2);
    assert_eq!(state["usedBytes"], legacy.to_string().len());

    let late = write(&api, &key, upload.clone()).await;
    assert_eq!(late.body["status"], "conflict");
    let saved = request(&api, "GET", "/v1/account/settings", &jwt, Value::Null).await;
    let copies = &saved.body["appearance"];
    assert_eq!(copies["value"], legacy);
    assert_eq!(copies["alternatives"], json!([upload["value"]]));
    edit["revision"] = copies["revision"].clone();
    edit["resolve"] = json!(true);
    edit["value"] = upload["value"].clone();
    assert_eq!(send(edit).await.status, 200);
    let restored = pull(&api, &key, "appearance", grant, 0).await;
    assert_eq!(restored.body["records"][0]["value"], upload["value"]);
    assert_eq!(restored.body["records"][0]["alternatives"], json!([]));
}

#[sqlx::test(migrations = false)]
async fn web_edit_serializes_retries_and_preserves_offline_alternatives(db: PgPool) {
    let (_, driver, _) = account(&db).await;
    let (role, pool) =
        account_cases::role(&db, "velox_api", include_str!("../maintenance/grants.sql")).await;
    let (api, jwt) = fixture(pool.clone(), driver).await;
    let (id, key) = panel(&db, driver).await;
    budget(&db).await;
    let grant = allow(&api, &key, "appearance").await;
    sqlx::query("UPDATE velox.sync_accounts SET revision=9007199254740992 WHERE driver=$1")
        .bind(driver)
        .execute(&db)
        .await
        .unwrap();
    let original = write(&api, &key, appearance(grant, 0, "Elegant")).await;
    assert_eq!(original.status, 200);
    let mut edit = json!({"expectedAccountId":driver, "category":"appearance",
        "revision":"9007199254740993","resolve":false,"value":{"theme":"Clean","light":"Day"}});
    let send = |body| request(&api, "POST", EDIT_SETTINGS, &jwt, body);
    let (a, b) = tokio::join!(send(edit.clone()), send(edit.clone()));
    let mut results = [a.status, b.status];
    results.sort();
    assert_eq!(results, [200, 409]);
    let saved = if a.status == 200 { a } else { b };
    assert_eq!(saved.body, json!({"revision":"9007199254740994"}));
    assert_eq!(
        revisions(&api, &key).await,
        json!({"appearance":"9007199254740994"})
    );
    assert_eq!(send(edit.clone()).await.status, 409);
    let state = info(&api, &key).await;
    assert_eq!(state["dailyWrites"]["used"], 2);
    assert_eq!(state["usedBytes"], edit["value"].to_string().len());
    let backup = pull(&api, &key, "appearance", grant, 0).await;
    assert_eq!(backup.body["records"][0]["value"], edit["value"]);

    let late = write(&api, &key, appearance(grant, 0, "Sport")).await;
    assert_eq!(late.body["status"], "conflict");
    assert_eq!(
        revisions(&api, &key).await,
        json!({"appearance":late.body["revision"].to_string()})
    );
    edit["revision"] = json!(late.body["revision"].to_string());
    edit["value"]["theme"] = json!("Modern");
    assert_eq!(send(edit.clone()).await.status, 409);
    edit["resolve"] = json!(true);
    assert_eq!(send(edit.clone()).await.status, 409);
    edit["value"]["theme"] = json!("Sport");
    sqlx::query("UPDATE velox.policies SET paused=true WHERE service='storage'")
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(send(edit.clone()).await.status, 200);
    assert_eq!(send(edit.clone()).await.status, 409);
    let latest = pull(&api, &key, "appearance", grant, 0).await;
    assert_eq!(latest.body["records"][0]["value"], edit["value"]);
    assert_eq!(latest.body["records"][0]["alternatives"], json!([]));
    edit["revision"] = json!(latest.body["records"][0]["revision"].to_string());
    edit["resolve"] = json!(false);
    edit["value"]["theme"] = json!("Simple");
    assert_eq!(send(edit.clone()).await.status, 429);
    assert_eq!(info(&api, &key).await["dailyWrites"]["used"], 4);
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM velox.sync_receipts")
            .fetch_one(&db)
            .await
            .unwrap(),
        2
    );
    assert_eq!(
        request(
            &api,
            "DELETE",
            &format!("/v1/devices/{id}"),
            &jwt,
            Value::Null
        )
        .await
        .status,
        204
    );
    assert_eq!(send(edit).await.status, 403);
    account_cases::release(&db, role, pool).await;
}

#[sqlx::test(migrations = false)]
async fn web_edit_requires_current_owner_permission_and_valid_portable_data(db: PgPool) {
    let (api, driver, jwt) = account(&db).await;
    let (id, key) = panel(&db, driver).await;
    budget(&db).await;
    let write_web = |body| request(&api, "POST", EDIT_SETTINGS, &jwt, body);
    let mut edit = json!({"expectedAccountId":driver,"category":"controls","revision":"1","resolve":false,
        "value":{"miles":false,"rightDriver":true,"order":["Home","Voice","Maps","Softer","Louder","Mute","Play","Next"]}});
    assert_eq!(write_web(edit.clone()).await.status, 403);
    let grant = allow(&api, &key, "controls").await;
    assert_eq!(write_web(edit.clone()).await.status, 409);
    let mut source = json!({"category":"controls","version":grant,"recordId":"default",
        "baseRevision":0,"mutationId":Uuid::new_v4(),"resolve":false,"value":edit["value"]});
    let stored = write(&api, &key, source.clone()).await;
    assert_eq!(stored.status, 200);
    edit["revision"] = json!(stored.body["revision"].to_string());
    edit["value"]["miles"] = json!(true);
    for (field, value, status) in [
        ("expectedAccountId", json!(Uuid::new_v4()), 403),
        ("category", json!("tracks"), 400),
        ("revision", json!("01"), 400),
        ("revision", json!("+2"), 400),
        ("revision", json!("0"), 400),
        ("revision", json!("9223372036854775808"), 400),
        ("value", Value::Null, 400),
        ("value", json!({"pin":"forbidden"}), 400),
        ("resolve", json!(true), 409),
    ] {
        let mut invalid = edit.clone();
        invalid[field] = value;
        assert_eq!(write_web(invalid).await.status, status, "{field}");
    }
    assert_eq!(
        request(&api, "POST", EDIT_SETTINGS, &key, edit.clone())
            .await
            .status,
        403
    );
    assert_eq!(
        request(&api, "POST", EDIT_SETTINGS, "", edit.clone())
            .await
            .status,
        401
    );
    let mut private = edit.clone();
    private["value"]["navigator"] = json!("local");
    assert_eq!(write_web(private).await.status, 400);
    let mut selector = edit.clone();
    selector["device"] = json!(id);
    assert_eq!(write_web(selector).await.status, 422);
    let saved = write_web(edit.clone()).await;
    assert_eq!(saved.status, 200);
    let revision = saved.body["revision"]
        .as_str()
        .unwrap()
        .parse::<i64>()
        .unwrap();
    edit["revision"] = saved.body["revision"].clone();
    let unchanged = write_web(edit.clone()).await;
    assert_eq!(unchanged.status, 200);
    assert_eq!(unchanged.body, saved.body);
    edit["value"]["miles"] = json!(false);
    assert_eq!(info(&api, &key).await["dailyWrites"]["used"], 2);
    sqlx::query("UPDATE velox.counters SET used=6000 WHERE subject=$1")
        .bind(hash(&format!("sync:{driver}")))
        .execute(&db)
        .await
        .unwrap();
    let limit = write_web(edit.clone()).await;
    assert_eq!(limit.status, 429);
    assert!(limit.headers.contains_key(header::RETRY_AFTER));
    sqlx::query("UPDATE velox.counters SET used=2 WHERE subject=$1")
        .bind(hash(&format!("sync:{driver}")))
        .execute(&db)
        .await
        .unwrap();
    source["value"] = Value::Null;
    source["baseRevision"] = json!(revision);
    source["mutationId"] = json!(Uuid::new_v4());
    let deleted = write(&api, &key, source.clone()).await;
    assert_eq!(deleted.status, 200);
    edit["revision"] = json!(deleted.body["revision"].to_string());
    assert_eq!(write_web(edit.clone()).await.status, 409);
    // A competing offline copy cannot revive a deletion without a decision.
    source["value"] = edit["value"].clone();
    source["mutationId"] = json!(Uuid::new_v4());
    let late = write(&api, &key, source).await;
    assert_eq!(late.body["status"], "conflict");
    edit["revision"] = json!(late.body["revision"].to_string());
    edit["resolve"] = json!(true);
    edit["value"] = Value::Null;
    let mut missing = edit.clone();
    missing.as_object_mut().unwrap().remove("value");
    assert_eq!(write_web(missing).await.status, 422);
    let kept = write_web(edit.clone()).await;
    assert_eq!(kept.status, 200);
    assert_ne!(kept.body["revision"], edit["revision"]);
    let state = info(&api, &key).await;
    assert_eq!(state["usedBytes"], 0);
    assert_eq!(state["dailyWrites"]["used"], 5);
    let retained = pull(&api, &key, "controls", grant, 0).await;
    let record = &retained.body["records"][0];
    assert_eq!(record["value"], Value::Null);
    assert_eq!(record["alternatives"], json!([]));
    assert_eq!(kept.body["revision"], record["revision"].to_string());
    sqlx::query("UPDATE velox.devices SET expires_at=now() WHERE id=$1")
        .bind(id)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(write_web(edit).await.status, 403);
}

#[sqlx::test(migrations = false)]
async fn web_edit_rechecks_permissions_after_waiting_for_a_panel_change(db: PgPool) {
    let (api, driver, jwt) = account(&db).await;
    let (id, key) = panel(&db, driver).await;
    budget(&db).await;
    let grant = allow(&api, &key, "appearance").await;
    let initial = write(&api, &key, appearance(grant, 0, "Modern")).await;
    let edit = json!({"expectedAccountId":driver,"category":"appearance",
        "revision":initial.body["revision"].to_string(),"resolve":false,
        "value":{"theme":"Clean","light":"Day"}});
    for revoke in [false, true] {
        let mut tx = db.begin().await.unwrap();
        // First change the grant version under the account lock, then revoke
        // under the device lock. The browser starts before either commit.
        if revoke {
            sqlx::query("DELETE FROM velox.devices WHERE id=$1")
                .bind(id)
                .execute(&mut *tx)
                .await
                .unwrap();
        } else {
            let version:i64=sqlx::query_scalar("UPDATE velox.sync_accounts SET revision=revision+2 WHERE driver=$1 RETURNING revision")
                .bind(driver).fetch_one(&mut *tx).await.unwrap();
            sqlx::query("UPDATE velox.sync_permissions SET version=$1 WHERE device=$2")
                .bind(version)
                .bind(id)
                .execute(&mut *tx)
                .await
                .unwrap();
        }
        let (client, token, body) = (api.clone(), jwt.clone(), edit.clone());
        let pending = tokio::spawn(async move {
            request(&client, "POST", EDIT_SETTINGS, &token, body)
                .await
                .status
        });
        wait_for_blocked_request(&mut tx).await;
        tx.commit().await.unwrap();
        assert_eq!(pending.await.unwrap(), 403);
        let current = request(&api, "GET", "/v1/account/settings", &jwt, Value::Null).await;
        assert_eq!(current.body["appearance"]["revision"], edit["revision"]);
        assert_eq!(current.body["appearance"]["value"]["theme"], "Modern");
    }
}

#[sqlx::test(migrations = false)]
async fn explicit_per_panel_consent_blocks_stale_transfers_and_cross_account_reads(db: PgPool) {
    let (api, owner, a, b) = setup(&db).await;
    budget(&db).await;
    let state = info(&api, &a).await;
    assert_eq!(state["accountId"], owner.to_string());
    assert_eq!(state["usedBytes"], 0);
    assert_eq!(state["categories"].as_object().unwrap().len(), 6);
    assert_eq!(write(&api, &a, appearance(0, 0, "Clean")).await.status, 403);
    let version = allow(&api, &a, "appearance").await;
    let edit = appearance(version, 0, "Modern");
    let ok = write(&api, &a, edit.clone()).await;
    assert_eq!(ok.status, 200);
    assert_eq!(pull(&api, &b, "appearance", version, 0).await.status, 403);
    assert_eq!(pull(&api, &a, "tracks", version, 0).await.status, 403);
    let second = allow(&api, &b, "appearance").await;
    assert_eq!(
        pull(&api, &b, "appearance", second, 0).await.body["records"][0]["value"],
        edit["value"]
    );
    let other = Uuid::new_v4();
    sqlx::query("INSERT INTO auth.users VALUES($1)")
        .bind(other)
        .execute(&db)
        .await
        .unwrap();
    let outsider = panel(&db, other).await.1;
    assert_eq!(info(&api, &outsider).await["dailyWrites"]["used"], 0);
    assert_eq!(info(&api, &b).await["dailyWrites"]["used"], 1);
    let permission = allow(&api, &outsider, "appearance").await;
    assert_eq!(revisions(&api, &outsider).await, json!({}));
    assert_eq!(
        pull(&api, &outsider, "appearance", permission, 0)
            .await
            .body["records"],
        json!([])
    );
    let stop = json!({"category":"appearance","version":version,"enabled":false,"erase":false});
    let off = request(&api, "POST", "/v1/sync/consent", &a, stop.clone()).await;
    assert_eq!(off.status, 200);
    assert_eq!(
        request(&api, "POST", "/v1/sync/consent", &a, stop)
            .await
            .status,
        409
    );
    assert_eq!(write(&api, &a, edit.clone()).await.status, 403);
    let fresh = allow(&api, &a, "appearance").await;
    assert_ne!(fresh, version);
    assert_eq!(write(&api, &a, edit).await.status, 403);
    assert_eq!(pull(&api, &b, "appearance", second, 0).await.status, 200);
    let erase = json!({"category":"appearance","version":fresh,"enabled":false,"erase":true});
    assert_eq!(
        request(&api, "POST", "/v1/sync/consent", &a, erase)
            .await
            .status,
        200
    );
    assert_eq!(pull(&api, &b, "appearance", second, 0).await.status, 403);
    assert_eq!(revisions(&api, &b).await, json!({}));
    assert_eq!(
        write(&api, &b, appearance(second, 0, "Elegant"))
            .await
            .status,
        403
    );
    let reset = allow(&api, &b, "appearance").await;
    assert_eq!(
        pull(&api, &b, "appearance", reset, 0).await.body["records"],
        json!([])
    );
    assert_eq!(info(&api, &a).await["usedBytes"], 0);
    let receipts: i64 = sqlx::query_scalar("SELECT count(*) FROM velox.sync_receipts")
        .fetch_one(&db)
        .await
        .unwrap();
    assert_eq!(receipts, 0);
}

#[sqlx::test(migrations = false)]
async fn concurrent_edits_preserve_choices_and_deduplicate_retries(db: PgPool) {
    let (api, _owner, a, b) = setup(&db).await;
    budget(&db).await;
    let first = allow(&api, &a, "appearance").await;
    let second = allow(&api, &b, "appearance").await;
    let initial = appearance(first, 0, "Sport");
    let (one, two) = tokio::join!(
        write(&api, &a, initial.clone()),
        write(&api, &a, initial.clone())
    );
    assert_eq!(one.status, 200);
    assert_eq!(one.body, two.body);
    let base = one.body["revision"].as_i64().unwrap();
    let mut changed = initial.clone();
    changed["value"]["theme"] = json!("Simple");
    assert_eq!(write(&api, &a, changed).await.status, 409);
    let (a1, b1) = tokio::join!(
        write(&api, &a, appearance(first, base, "Simple")),
        write(&api, &b, appearance(second, base, "Clean"))
    );
    assert_eq!((a1.status, b1.status), (200, 200));
    assert_ne!(a1.body["status"], b1.body["status"]);
    let state = pull(&api, &a, "appearance", first, base).await;
    let head = &state.body["records"][0];
    assert_eq!(head["alternatives"].as_array().unwrap().len(), 1);
    assert_ne!(head["value"], head["alternatives"][0]);
    let mut choose = appearance(first, base, "Clean");
    choose["resolve"] = json!(true);
    assert_eq!(write(&api, &a, choose.clone()).await.status, 409);
    choose["baseRevision"] = head["revision"].clone();
    choose["value"]["theme"] = json!("Futuristic");
    assert_eq!(write(&api, &a, choose.clone()).await.status, 409);
    choose["value"] = head["alternatives"][0].clone();
    let resolved = write(&api, &a, choose.clone()).await;
    assert_eq!(resolved.body["status"], "complete");
    assert_eq!(write(&api, &a, initial).await.body, one.body);
    let restored = pull(&api, &b, "appearance", second, 0).await;
    assert_eq!(restored.body["records"][0]["value"], choose["value"]);
    assert_eq!(restored.body["records"][0]["alternatives"], json!([]));
    let cursor = restored.body["nextCursor"].as_i64().unwrap();
    assert_eq!(
        pull(&api, &a, "appearance", first, cursor).await.body["records"],
        json!([])
    );
    let mut delete = appearance(first, cursor, "Clean");
    delete["value"] = Value::Null;
    assert_eq!(write(&api, &a, delete).await.status, 200);
    let tomb = pull(&api, &b, "appearance", second, cursor).await;
    assert_eq!(tomb.body["records"][0]["recordId"], "default");
    assert!(tomb.body["records"][0]["value"].is_null());
    assert_eq!(info(&api, &a).await["usedBytes"], 0);
}

#[sqlx::test(migrations = false)]
async fn daily_write_budget_is_shared_and_replays_still_work_at_the_limit(db: PgPool) {
    let (api, owner, a, b) = setup(&db).await;
    budget(&db).await;
    let first = allow(&api, &a, "appearance").await;
    let second = allow(&api, &b, "appearance").await;
    let subject = hash(&format!("sync:{owner}"));
    let reset: DateTime<Utc> = sqlx::query_scalar(
        "INSERT INTO velox.counters(subject,resets_at,used)
        VALUES ($1,date_trunc('day',now(),'UTC') + interval '24 hours',5999)
        RETURNING resets_at",
    )
    .bind(&subject)
    .fetch_one(&db)
    .await
    .unwrap();
    assert_eq!(
        info(&api, &a).await["dailyWrites"],
        json!({"used":5999,"limit":6000,"resetAtMs":reset.timestamp_millis()})
    );

    let edit = appearance(first, 0, "Modern");
    let accepted = write(&api, &a, edit.clone()).await;
    assert_eq!(accepted.status, 200);
    assert_eq!(write(&api, &a, edit.clone()).await.body, accepted.body);
    let pending = appearance(second, accepted.body["revision"].as_i64().unwrap(), "Clean");
    let denied = write(&api, &b, pending.clone()).await;
    assert_eq!(denied.status, 429);
    assert_eq!(
        denied.headers[header::RETRY_AFTER],
        reset.format("%a, %d %b %Y %H:%M:%S GMT").to_string()
    );
    assert_eq!(info(&api, &b).await["dailyWrites"]["used"], 6000);
    assert_eq!(
        pull(&api, &b, "appearance", second, 0).await.body["records"][0]["value"],
        edit["value"]
    );

    // Advance the counter fixture to an expired window without changing the database clock.
    sqlx::query(
        "UPDATE velox.counters SET resets_at=resets_at-interval '24 hours' WHERE subject=$1",
    )
    .bind(&subject)
    .execute(&db)
    .await
    .unwrap();
    assert_eq!(info(&api, &b).await["dailyWrites"]["used"], 0);
    assert_eq!(write(&api, &b, pending).await.status, 200);
    assert_eq!(info(&api, &a).await["dailyWrites"]["used"], 1);
}

#[sqlx::test(migrations = false)]
async fn quotas_denials_pauses_and_revocations_leave_existing_copies_intact(db: PgPool) {
    let (api, owner, a, b) = setup(&db).await;
    let grant = allow(&api, &a, "appearance").await;
    let change = appearance(grant, 0, "Clean");
    let paused = write(&api, &a, change.clone()).await;
    assert_eq!(paused.status, 429);
    assert!(!paused.headers.contains_key(header::RETRY_AFTER));
    assert_eq!(info(&api, &a).await["paused"], true);
    assert_eq!(info(&api, &a).await["dailyWrites"]["used"], 0);
    budget(&db).await;
    let ok = write(&api, &a, change.clone()).await;
    assert_eq!(ok.status, 200);
    let bytes = info(&api, &a).await["usedBytes"].as_i64().unwrap();
    assert_eq!(bytes, change["value"].to_string().len() as i64);
    sqlx::query(
        "INSERT INTO velox.overrides(driver,service,allowance,period,expires_at)
        VALUES($1,'storage',0,'storage',clock_timestamp()+interval '1 hour')",
    )
    .bind(owner)
    .execute(&db)
    .await
    .unwrap();
    let base = ok.body["revision"].as_i64().unwrap();
    let pending = appearance(grant, base, "Futuristic");
    let full = write(&api, &a, pending.clone()).await;
    assert_eq!(full.status, 429);
    assert!(!full.headers.contains_key(header::RETRY_AFTER));
    let state = info(&api, &a).await;
    assert_eq!(state["dailyWrites"]["used"], 1);
    assert_eq!(state["limitBytes"], 0);
    assert_eq!(state["usedBytes"], bytes);
    assert_eq!(
        pull(&api, &a, "appearance", grant, 0).await.body["records"][0]["value"],
        change["value"]
    );
    sqlx::query("DELETE FROM velox.devices WHERE credential=$1")
        .bind(hash(&a))
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(write(&api, &a, pending).await.status, 401);
    assert_eq!(write(&api, &a, change).await.status, 401);
    let second = allow(&api, &b, "appearance").await;
    let erase = json!({"category":"appearance","version":second,"enabled":false,"erase":true});
    assert_eq!(
        request(&api, "POST", "/v1/sync/consent", &b, erase)
            .await
            .status,
        200
    );
    assert_eq!(info(&api, &b).await["usedBytes"], 0);
}

#[sqlx::test(migrations = false)]
async fn paginated_data_validation_and_deleted_accounts_cannot_be_recreated(db: PgPool) {
    let (api, owner, a, _) = setup(&db).await;
    budget(&db).await;
    let version = allow(&api, &a, "places").await;
    let mut entry = json!({"category":"places","version":version,"baseRevision":0,"resolve":false,"mutationId":Uuid::new_v4(),
        "recordId":Uuid::new_v4(),"value":{"name":"Museum","lat":31.58,"lon":74.3,"at":1234}});
    entry["value"]["token"] = json!("private-test-sentinel");
    let invalid = write(&api, &a, entry.clone()).await;
    assert_eq!(invalid.status, 400);
    assert!(!invalid.body.to_string().contains("private-test-sentinel"));
    entry["value"].as_object_mut().unwrap().remove("token");
    for _ in 0..17 {
        entry["mutationId"] = json!(Uuid::new_v4());
        entry["recordId"] = json!(Uuid::new_v4());
        assert_eq!(write(&api, &a, entry.clone()).await.status, 200);
    }
    let page = pull(&api, &a, "places", version, 0).await;
    assert_eq!(revisions(&api, &a).await, json!({}));
    assert_eq!(page.body["records"].as_array().unwrap().len(), 16);
    assert_eq!(page.body["more"], true);
    let next = pull(
        &api,
        &a,
        "places",
        version,
        page.body["nextCursor"].as_i64().unwrap(),
    )
    .await;
    assert_eq!(next.body["records"].as_array().unwrap().len(), 1);
    assert_eq!(next.body["more"], false);
    sqlx::query("DELETE FROM auth.users WHERE id=$1")
        .bind(owner)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(write(&api, &a, entry).await.status, 401);
    let stale: i64 = sqlx::query_scalar(
        "SELECT (SELECT count(*) FROM velox.sync_records)
        +(SELECT count(*) FROM velox.sync_permissions)+(SELECT count(*) FROM velox.sync_receipts)
        +(SELECT count(*) FROM velox.sync_accounts)+(SELECT count(*) FROM velox.usage)",
    )
    .fetch_one(&db)
    .await
    .unwrap();
    assert_eq!(stale, 0);
}

#[sqlx::test(migrations = false)]
async fn concurrent_last_bytes_on_two_panels_use_one_shared_quota(db: PgPool) {
    let (api, _, a, b) = setup(&db).await;
    budget(&db).await;
    let first = allow(&api, &a, "tracks").await;
    let second = allow(&api, &b, "tracks").await;
    let points: Vec<_> = (0..256)
        .map(|n| json!({"lat":31.55123456,"lon":74.33123456,"at":1_760_000_000_000_i64+n}))
        .collect();
    let value = json!({"points":points});
    let bytes = value.to_string().len();
    let count = 1_048_576 / bytes;
    let change = |version: i64| {
        json!({"category":"tracks","version":version,"baseRevision":0,"mutationId":Uuid::new_v4(),
        "recordId":Uuid::new_v4(),"resolve":false,"value":value})
    };
    for _ in 0..count - 1 {
        assert_eq!(write(&api, &a, change(first)).await.status, 200)
    }
    let usage = request(&api, "GET", "/v1/usage", &b, Value::Null).await;
    let space = &usage.body["services"]["storage"];
    assert_eq!(space["status"], "available");
    assert!(space["remaining"].as_f64().unwrap() > 0.0);
    let (one, two) = tokio::join!(
        write(&api, &a, change(first)),
        write(&api, &b, change(second))
    );
    let mut statuses = [one.status, two.status];
    statuses.sort();
    assert_eq!(statuses, [200, 429]);
    assert_eq!(info(&api, &b).await["usedBytes"], count * bytes);
    let page = pull(&api, &b, "tracks", second, 0).await;
    assert_eq!(page.body["more"], true);
    assert!(page.body.to_string().len() <= 256 * 1024);
}

#[sqlx::test(migrations = false)]
async fn resolving_to_the_stored_value_adds_no_bytes_even_with_a_tombstone(db: PgPool) {
    let (api, _, a, _) = setup(&db).await;
    budget(&db).await;
    let grant = allow(&api, &a, "places").await;
    let id = Uuid::new_v4();
    let edit = |base: i64, value: Value, resolve: bool| {
        json!({
            "category":"places","version":grant,"recordId":id,"mutationId":Uuid::new_v4(),
            "baseRevision":base,"resolve":resolve,"value":value
        })
    };
    let place = json!({"name":"Lahore","lat":31,"lon":74,"at":0});
    let typed = json!({"name":"Lahore","lat":31.0,"lon":74.0,"at":0});
    let saved = write(&api, &a, edit(0, place, false)).await.body;
    let bytes = info(&api, &a).await["usedBytes"].clone();
    assert_eq!(
        write(&api, &a, edit(0, typed.clone(), false)).await.body,
        saved
    );
    for paused in [true, false] {
        budget(&db).await;
        let conflict = write(&api, &a, edit(0, Value::Null, false)).await.body;
        assert_eq!(conflict["status"], "conflict");
        let revision = conflict["revision"].as_i64().unwrap();
        sqlx::query("UPDATE velox.policies SET paused=$1,allowance=0 WHERE service='storage'")
            .bind(paused)
            .execute(&db)
            .await
            .unwrap();
        let repair = edit(revision, typed.clone(), true);
        let result = write(&api, &a, repair.clone()).await;
        assert_eq!(result.status, 200);
        assert_eq!(result.body["status"], "complete");
        assert_eq!(write(&api, &a, repair).await.body, result.body);
        assert_eq!(info(&api, &a).await["usedBytes"], bytes);
        assert_eq!(
            write(&api, &a, edit(0, Value::Null, false)).await.status,
            429
        );
    }
}

#[sqlx::test(migrations = false)]
#[ignore = "requires tools/test-connected --backup with compiled Kotlin clients"]
async fn android_queue_recovery(db: PgPool) {
    let (api, driver, owner) = account(&db).await;
    budget(&db).await;
    let (first, a) = panel(&db, driver).await;
    let (second, b) = panel(&db, driver).await;
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let port = listener.local_addr().unwrap().port();
    let server = tokio::spawn(async move { axum::serve(listener, api).await.unwrap() });
    let result = tokio::task::spawn_blocking(move || {
        use std::io::Write;
        use std::process::{Command, Stdio};
        let java =
            std::path::PathBuf::from(std::env::var_os("JAVA_HOME").unwrap()).join("bin/java");
        let mut child = Command::new(java)
            .env_clear()
            .args(["-Xmx512m", "-cp"])
            .arg(std::env::var_os("VELOX_BACKUP_TEST_CP").unwrap())
            .arg("work.velox.launcher.sync.BackupJourneyKt")
            .stdin(Stdio::piped())
            .spawn()
            .unwrap();
        writeln!(
            child.stdin.take().unwrap(),
            "{port}\n{owner}\n{first}\n{a}\n{second}\n{b}"
        )
        .unwrap();
        child.wait().unwrap()
    })
    .await
    .unwrap();
    server.abort();
    assert!(result.success(), "Android queue journey failed");
}
