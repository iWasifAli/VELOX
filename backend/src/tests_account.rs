use super::*;

pub(super) async fn role(db: &PgPool, name: &str, script: &str) -> (String, PgPool) {
    let role = format!("{name}_{}", Uuid::new_v4().simple());
    sqlx::raw_sql(&format!(
        "CREATE ROLE {role} NOLOGIN; {}",
        script.replace(name, &role)
    ))
    .execute(db)
    .await
    .unwrap();
    let sql = format!("SET ROLE {role}");
    let pool = PgPoolOptions::new()
        .max_connections(2)
        .after_connect(move |connection, _| {
            let command = sql.clone();
            Box::pin(async move {
                sqlx::query(&command).execute(connection).await?;
                Ok(())
            })
        })
        .connect_with(db.connect_options().as_ref().clone())
        .await
        .unwrap();
    (role, pool)
}

pub(super) async fn release(db: &PgPool, role: String, pool: PgPool) {
    pool.close().await;
    sqlx::raw_sql(&format!("DROP OWNED BY {role}; DROP ROLE {role}"))
        .execute(db)
        .await
        .unwrap();
}

async fn setup(db: &PgPool, runtime: Option<PgPool>) -> (Router, String, Uuid) {
    let owner = Uuid::new_v4();
    let (api, jwt) = fixture(runtime.unwrap_or_else(|| db.clone()), owner).await;
    let claims: Value = serde_json::from_slice(
        &URL_SAFE_NO_PAD
            .decode(jwt.split('.').nth(1).unwrap())
            .unwrap(),
    )
    .unwrap();
    sqlx::query("INSERT INTO auth.users(id) VALUES($1)")
        .bind(owner)
        .execute(db)
        .await
        .unwrap();
    sqlx::query("INSERT INTO auth.sessions(id,user_id) VALUES($1,$2)")
        .bind(
            claims["session_id"]
                .as_str()
                .unwrap()
                .parse::<Uuid>()
                .unwrap(),
        )
        .bind(owner)
        .execute(db)
        .await
        .unwrap();
    (api, jwt, owner)
}

async fn prepare(db: &PgPool) {
    sqlx::raw_sql("CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid PRIMARY KEY);
        CREATE TABLE auth.sessions(id uuid PRIMARY KEY,user_id uuid REFERENCES auth.users ON DELETE CASCADE,
        created_at timestamptz NOT NULL DEFAULT clock_timestamp(),not_after timestamptz);").execute(db).await.unwrap();
    migrate(db).await.unwrap();
}

const EXPORT: &str = "/v1/account/export";
const ACCOUNT: &str = "/v1/account";
const SETTINGS: &str = "/v1/account/settings";

#[sqlx::test(migrations = false)]
async fn cockpit_settings_show_only_the_owners_portable_values_and_active_grants(db: PgPool) {
    prepare(&db).await;
    let (name, runtime) = role(&db, "velox_api", include_str!("../maintenance/grants.sql")).await;
    let (api, jwt, owner) = setup(&db, Some(runtime.clone())).await;
    let (other_api, other_jwt, other) = setup(&db, Some(runtime.clone())).await;
    let empty = json!({"enabledPanels":0, "revision":null, "value":null, "alternatives":[]});
    let initial = request(&api, "GET", SETTINGS, &jwt, Value::Null).await;
    assert_eq!(initial.status, 200);
    assert_eq!(
        initial.body,
        json!({"accountId":owner,"appearance":empty,"controls":empty})
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM velox.sync_accounts")
            .fetch_one(&db)
            .await
            .unwrap(),
        0
    );

    let mut active = Vec::new();
    for (driver, theme) in [(owner, "Elegant"), (other, "Sport")] {
        sqlx::query("INSERT INTO velox.sync_accounts(driver,revision) VALUES($1,9007199254740993)")
            .bind(driver)
            .execute(&db)
            .await
            .unwrap();
        sqlx::query("INSERT INTO velox.sync_records(driver,category,record_id,revision,value,alternatives,bytes)
            VALUES ($1,'appearance','default',9007199254740993,$2,'[null,{\"theme\":\"Clean\",\"light\":\"Night\"}]',100),
                   ($1,'controls','default',8,'null','[]',10),
                   ($1,'places','default',7,'{\"name\":\"Private place\"}','[]',10),
                   ($1,'appearance','other',6,'{\"private\":true}','[]',10)")
            .bind(driver).bind(json!({"theme":theme,"light":"Day","brightness":85}))
            .execute(&db).await.unwrap();
        for (live, enabled) in [(true, true), (false, true), (true, false)] {
            let device:Uuid=sqlx::query_scalar("INSERT INTO velox.devices(driver,name,credential,expires_at)
                VALUES($1,'Private name',$2,now()+CASE WHEN $3 THEN interval '1 hour' ELSE interval '-1 hour' END) RETURNING id")
                .bind(driver).bind(hash(&secret())).bind(live).fetch_one(&db).await.unwrap();
            sqlx::query(
                "INSERT INTO velox.sync_permissions(driver,device,category,version,enabled)
                VALUES($1,$2,'appearance',4,$3)",
            )
            .bind(driver)
            .bind(device)
            .bind(enabled)
            .execute(&db)
            .await
            .unwrap();
            if live && enabled {
                active.push(device);
            }
        }
    }
    let mut expected = json!({"accountId":owner,
        "appearance":{"enabledPanels":1, "revision":"9007199254740993",
          "value":{"theme":"Elegant","light":"Day","brightness":85},
          "alternatives":[null,{"theme":"Clean","light":"Night"}]},
        "controls":{"enabledPanels":0,"revision":"8","value":null,"alternatives":[]}});
    assert_eq!(
        request(&api, "GET", SETTINGS, &jwt, Value::Null).await.body,
        expected
    );
    let second = request(&other_api, "GET", SETTINGS, &other_jwt, Value::Null).await;
    assert_eq!(second.body["accountId"], other.to_string());
    assert_eq!(second.body["appearance"]["value"]["theme"], "Sport");
    assert_eq!(second.body["appearance"]["enabledPanels"], 1);
    let target = format!("/v1/devices/{}", active[0]);
    assert_eq!(
        request(&api, "DELETE", &target, &jwt, Value::Null)
            .await
            .status,
        204
    );
    expected["appearance"]["enabledPanels"] = json!(0);
    assert_eq!(
        request(&api, "GET", SETTINGS, &jwt, Value::Null).await.body,
        expected
    );
    for column in [
        "value = '{\"pin\":\"invalid\"}'",
        "value = 'null', alternatives = '[{\"navigator\":\"private\"}]'",
    ] {
        sqlx::query(&format!(
            "UPDATE velox.sync_records SET {column} WHERE driver=$1 AND category='controls'"
        ))
        .bind(owner)
        .execute(&db)
        .await
        .unwrap();
        assert_eq!(
            request(&api, "GET", SETTINGS, &jwt, Value::Null)
                .await
                .status,
            503
        );
    }
    release(&db, name, runtime).await;
}

#[sqlx::test(migrations = false)]
async fn cockpit_settings_require_an_active_driver_session_and_reject_selectors(db: PgPool) {
    prepare(&db).await;
    let (api, jwt, owner) = setup(&db, None).await;
    for token in ["", "vpx_fixture", "__Host-velox-guest=fixture"] {
        assert_eq!(
            request(&api, "GET", SETTINGS, token, Value::Null)
                .await
                .status,
            401
        );
    }
    assert_eq!(
        request(
            &api,
            "GET",
            "/v1/account/settings?category=places",
            &jwt,
            Value::Null
        )
        .await
        .status,
        400
    );
    assert_eq!(
        request(&api, "POST", SETTINGS, &jwt, json!({"accountId":owner}))
            .await
            .status,
        405
    );
    assert_eq!(
        request(&api, "GET", "/v1/sync", &jwt, Value::Null)
            .await
            .status,
        403
    );
    sqlx::query("INSERT INTO velox.staff(id,services) VALUES($1,true)")
        .bind(owner)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(
        request(&api, "GET", SETTINGS, &jwt, Value::Null)
            .await
            .status,
        401
    );
}

#[sqlx::test(migrations = false)]
async fn recent_session_and_exact_confirmation_required_even_with_valid_jwt(db: PgPool) {
    prepare(&db).await;
    let (api, jwt, owner) = setup(&db, None).await;
    for (invalid, code) in [
        (json!({}), 422),
        (json!({"confirmation":"delete"}), 400),
        (json!({"confirmation":"DELETE","accountId":owner}), 422),
    ] {
        assert_eq!(
            request(&api, "DELETE", ACCOUNT, &jwt, invalid).await.status,
            code
        );
    }
    assert_eq!(
        request(&api, "POST", EXPORT, &jwt, json!({"accountId":owner}))
            .await
            .status,
        422
    );
    assert_eq!(
        request(&api, "POST", EXPORT, "vpx_fixture", json!({}))
            .await
            .status,
        403
    );
    let no_origin = axum::http::Request::builder()
        .method("DELETE")
        .uri(ACCOUNT)
        .header(header::AUTHORIZATION, format!("Bearer {jwt}"))
        .header(header::CONTENT_TYPE, "application/json")
        .body(Body::from(r#"{"confirmation":"DELETE"}"#))
        .unwrap();
    assert_eq!(api.clone().oneshot(no_origin).await.unwrap().status(), 403);
    sqlx::query("UPDATE auth.sessions SET created_at=now()+interval '4 seconds'")
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(
        request(&api, "POST", EXPORT, &jwt, json!({})).await.status,
        200
    );
    for change in [
        "UPDATE auth.sessions SET created_at=now()+interval '30 seconds'",
        "UPDATE auth.sessions SET created_at=now()-interval '11 minutes'",
        "UPDATE auth.sessions SET created_at=now(),not_after=now()-interval '1 minute'",
        "UPDATE auth.sessions SET not_after=NULL,id=gen_random_uuid()",
    ] {
        sqlx::query(change).execute(&db).await.unwrap();
        assert_eq!(
            request(&api, "POST", EXPORT, &jwt, json!({})).await.status,
            403
        );
        assert_eq!(
            request(
                &api,
                "DELETE",
                ACCOUNT,
                &jwt,
                json!({"confirmation":"DELETE"})
            )
            .await
            .status,
            403
        );
    }
    let (staff_api, staff_jwt, staff) = setup(&db, None).await;
    sqlx::query("INSERT INTO velox.staff(id,services) VALUES($1,true)")
        .bind(staff)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(
        request(
            &staff_api,
            "DELETE",
            ACCOUNT,
            &staff_jwt,
            json!({"confirmation":"DELETE"})
        )
        .await
        .status,
        403
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM velox.account_closures")
            .fetch_one(&db)
            .await
            .unwrap(),
        0
    );
}

#[sqlx::test(migrations = false)]
async fn restricted_owner_pagination_revocation_and_closure_exclude_other_drivers(db: PgPool) {
    prepare(&db).await;
    let (name, runtime) = role(&db, "velox_api", include_str!("../maintenance/grants.sql")).await;
    for sql in [
        "SELECT * FROM auth.users",
        "SELECT * FROM auth.sessions",
        "SELECT * FROM velox.account_closures",
        "SELECT * FROM velox.pending_closures",
        "SELECT velox.finish_closure(gen_random_uuid())",
    ] {
        assert!(sqlx::query(sql).execute(&runtime).await.is_err());
    }
    let (api, jwt, owner) = setup(&db, Some(runtime.clone())).await;
    let (other_api, other_jwt, other) = setup(&db, Some(runtime.clone())).await;
    let mut panels = Vec::new();
    for (driver, label, count) in [(owner, "My dashboard", 18), (other, "Foreign dashboard", 1)] {
        let key = format!("vpx_{}", secret());
        let id: Uuid = sqlx::query_scalar(
            "INSERT INTO velox.devices(driver,name,credential) VALUES($1,$2,$3) RETURNING id",
        )
        .bind(driver)
        .bind(label)
        .bind(hash(&key))
        .fetch_one(&db)
        .await
        .unwrap();
        panels.push((id, key));
        sqlx::query("INSERT INTO velox.sync_accounts(driver,revision) VALUES($1,20)")
            .bind(driver)
            .execute(&db)
            .await
            .unwrap();
        sqlx::query("INSERT INTO velox.sync_records(driver,category,record_id,revision,value,alternatives,bytes)
            SELECT $1,'places',gen_random_uuid()::text,i,jsonb_build_object('name',$2::text),'[null]',30
            FROM generate_series(1,$3) i").bind(driver).bind(label).bind(count).execute(&db).await.unwrap();
    }
    let panel = &panels[0].1;
    let mut cursor = json!({});
    let mut received = 0;
    let mut pages = 0;
    loop {
        let page = request(&api, "POST", EXPORT, &jwt, cursor).await;
        assert_eq!(page.status, 200);
        pages += 1;
        assert!(pages < 9);
        assert_eq!(page.body["accountId"], owner.to_string());
        assert_eq!(page.body["email"], "owner@example.test");
        let text = page.body.to_string();
        assert!(!text.contains("Foreign") && !text.contains("credential") && !text.contains(panel));
        if page.body["section"] == "backups" {
            for entry in page.body["entries"].as_array().unwrap() {
                assert_eq!(entry["alternatives"], json!([null]));
                assert_eq!(entry["value"]["name"], "My dashboard");
                received += 1;
            }
        }
        cursor = page.body["next"].clone();
        if cursor.is_null() {
            break;
        }
    }
    assert_eq!(received, 18);
    assert_eq!(
        request(&api, "POST", EXPORT, &jwt, json!({"revision":19}))
            .await
            .status,
        409
    );
    let foreign = format!("/v1/devices/{}", panels[1].0);
    assert_eq!(
        request(&api, "DELETE", &foreign, &jwt, Value::Null)
            .await
            .status,
        410
    );
    assert_eq!(
        request(&api, "GET", "/v1/sync", panel, Value::Null)
            .await
            .status,
        200
    );
    let closed = request(
        &api,
        "DELETE",
        ACCOUNT,
        &jwt,
        json!({"confirmation":"DELETE"}),
    )
    .await;
    assert_eq!(closed.status, 202);
    assert_eq!(
        request(&api, "GET", "/v1/sync", panel, Value::Null)
            .await
            .status,
        401
    );
    for path in ["/v1/usage", "/v1/devices", SETTINGS] {
        assert_eq!(
            request(&api, "GET", path, &jwt, Value::Null).await.status,
            401
        );
    }
    assert_eq!(
        request(
            &api,
            "POST",
            "/v1/devices",
            &jwt,
            json!({"panelName":"Replayed"})
        )
        .await
        .status,
        401
    );
    assert_eq!(
        request(&api, "POST", EXPORT, &jwt, json!({})).await.status,
        403
    );
    assert_eq!(
        request(
            &api,
            "DELETE",
            ACCOUNT,
            &jwt,
            json!({"confirmation":"DELETE"})
        )
        .await
        .status,
        403
    );
    assert_eq!(
        request(&other_api, "GET", "/v1/devices", &other_jwt, Value::Null)
            .await
            .body["devices"][0]["panelName"],
        "Foreign dashboard"
    );
    for sql in [
        "INSERT INTO velox.devices(driver,name,credential) VALUES($1,'replay',sha256('stale'))",
        "INSERT INTO velox.staff(id,services) VALUES($1,true)",
        "INSERT INTO velox.pairings(driver,name,token,proof) VALUES($1,'replay',sha256('a'),sha256('b'))",
    ] {
        assert!(sqlx::query(sql).bind(owner).execute(&db).await.is_err());
    }
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM velox.sync_records")
            .fetch_one(&db)
            .await
            .unwrap(),
        1
    );
    drop(api);
    drop(other_api);
    release(&db, name, runtime).await;
}

#[sqlx::test(migrations = false)]
async fn isolated_worker_retries_failed_and_uncertain_deletions(db: PgPool) {
    prepare(&db).await;
    let (api, jwt, owner) = setup(&db, None).await;
    let (_, _, other) = setup(&db, None).await;
    assert_eq!(
        request(
            &api,
            "DELETE",
            ACCOUNT,
            &jwt,
            json!({"confirmation":"DELETE"})
        )
        .await
        .status,
        202
    );
    let (name, worker) = role(
        &db,
        "velox_privacy",
        include_str!("../maintenance/privacy-grants.sql"),
    )
    .await;
    assert!(
        sqlx::query("SELECT * FROM velox.devices")
            .execute(&worker)
            .await
            .is_err()
    );
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let origin = format!("http://{}", listener.local_addr().unwrap());
    let mock = Router::new().route(
        "/auth/v1/admin/users/{id}",
        delete(
            move |Path(id): Path<Uuid>, headers: HeaderMap, Json(body): Json<Value>| async move {
                assert_eq!(id, owner);
                assert_eq!(body["should_soft_delete"], false);
                assert_eq!(headers["apikey"], "sb_secret_fixture");
                StatusCode::NOT_FOUND
            },
        ),
    );
    tokio::spawn(async move { axum::serve(listener, mock).await.unwrap() });
    assert!(
        account::erase_pending(&worker, &origin, "sb_publishable_fixture")
            .await
            .is_err()
    );
    assert!(
        account::erase_pending(&worker, &origin, "sb_secret_fixture")
            .await
            .is_err()
    );
    sqlx::query("DELETE FROM auth.users WHERE id=$1")
        .bind(owner)
        .execute(&db)
        .await
        .unwrap();
    account::erase_pending(&worker, &origin, "sb_secret_fixture")
        .await
        .unwrap();
    assert_eq!(
        sqlx::query_scalar::<_, Uuid>("SELECT id FROM auth.users")
            .fetch_one(&db)
            .await
            .unwrap(),
        other
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM velox.pending_closures")
            .fetch_one(&worker)
            .await
            .unwrap(),
        0
    );
    release(&db, name, worker).await;
}
