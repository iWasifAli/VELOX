use super::*;
use axum::body::{Body, to_bytes};
use tower::ServiceExt;

const STAFF: &str = "https://staff.velox.test";

async fn send(api: &Router, path: &str, cookie: &str, csrf: &str, input: Value) -> (u16, Value) {
    let mut req = axum::http::Request::builder()
        .uri(format!("/v1/admin/{path}"))
        .header(header::COOKIE, cookie)
        .header(header::ORIGIN, STAFF);
    let body = if input.is_null() {
        Body::empty()
    } else {
        req = req
            .method("POST")
            .header(header::CONTENT_TYPE, "application/json")
            .header("x-csrf-token", csrf);
        Body::from(input.to_string())
    };
    let res = api.clone().oneshot(req.body(body).unwrap()).await.unwrap();
    assert_eq!(res.headers()[header::CACHE_CONTROL], "private, no-store");
    let status = res.status().as_u16();
    let data =
        serde_json::from_slice(&to_bytes(res.into_body(), usize::MAX).await.unwrap()).unwrap();
    (status, data)
}

async fn fixture(db: &PgPool) -> (Router, Uuid, Uuid) {
    sqlx::raw_sql("CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid PRIMARY KEY);")
        .execute(db)
        .await
        .unwrap();
    migrate(db).await.unwrap();
    let staff = Uuid::new_v4();
    let driver = Uuid::new_v4();
    sqlx::query("INSERT INTO auth.users VALUES($1),($2)")
        .bind(staff)
        .bind(driver)
        .execute(db)
        .await
        .unwrap();
    sqlx::query("INSERT INTO velox.staff(id,services) VALUES($1,true)")
        .bind(staff)
        .execute(db)
        .await
        .unwrap();

    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let origin = format!("http://{}", listener.local_addr().unwrap());
    let factor = Uuid::new_v4();
    let claims = json!({"sub":staff,"aud":"authenticated","role":"authenticated","session_id":Uuid::new_v4(),
        "exp":Utc::now().timestamp()+900,"iss":format!("{origin}/auth/v1"),"aal":"aal2"});
    let jwt = format!(
        "test.{}.fixture",
        URL_SAFE_NO_PAD.encode(claims.to_string())
    );
    let valid = format!("Bearer {jwt}");
    let driver_factor = Uuid::new_v4();
    let provider_db = db.clone();
    let upstream=Router::new()
        .route("/auth/v1/token",post(move|Json(input):Json<Value>|async move{
            let (id,factors)=match input["password"].as_str(){
                Some("bad")=>return StatusCode::UNAUTHORIZED.into_response(),
                Some("no-factor")=>(staff,json!([])),
                Some("driver")=>(driver,json!([{"factor_type":"totp","status":"verified","id":driver_factor}])),
                _=>(staff,json!([{"factor_type":"totp","status":"verified","id":factor}])),
            };
            Json(json!({"access_token":"first","user":{"id":id,"factors":factors}})).into_response()
        }))
        .route("/auth/v1/factors/{id}/challenge",post(move|Path(id):Path<Uuid>|async move{
            // A driver must fail before starting a challenge.
            if id!=factor{return StatusCode::INTERNAL_SERVER_ERROR.into_response()}
            Json(json!({"id":"challenge"})).into_response()
        }))
        .route("/auth/v1/factors/{id}/verify",post(move|Json(input):Json<Value>|async move{
            if input["challenge_id"]!="challenge"{return StatusCode::UNAUTHORIZED.into_response()}
            if input["code"]=="654321" {
                // Change permissions while the successful MFA response is in flight.
                sqlx::query("UPDATE velox.staff SET releases=true WHERE id=$1").bind(staff)
                    .execute(&provider_db).await.unwrap();
            } else if input["code"]!="123456" {return StatusCode::UNAUTHORIZED.into_response()}
            Json(json!({"access_token":jwt})).into_response()
        }))
        .route("/auth/v1/user",get(move|headers:HeaderMap|async move{
            if headers[header::AUTHORIZATION]!=valid{return StatusCode::UNAUTHORIZED.into_response()}
            Json(json!({"id":staff,"aud":"authenticated","role":"authenticated","is_anonymous":false,
                "email_confirmed_at":Utc::now()+chrono::TimeDelta::seconds(3)})).into_response()
        }));
    tokio::spawn(async move { axum::serve(listener, upstream).await.unwrap() });
    let api = router(App {
        feeds: Default::default(),
        db: db.clone(),
        auth: auth::Supabase::new(origin, "sb_publishable_fixture".into()).unwrap(),
        origin: HeaderValue::from_static("https://site.velox.test"),
        admin_origin: Some(HeaderValue::from_static(STAFF)),
        vercel: false,
    });
    (api, staff, driver)
}

async fn login(api: &Router, code: &str) -> String {
    attempt(api, "fixture", code).await
}
async fn attempt(api: &Router, password: &str, code: &str) -> String {
    let get = axum::http::Request::builder()
        .uri("/v1/admin/login")
        .body(Body::empty())
        .unwrap();
    let response = api.clone().oneshot(get).await.unwrap();
    assert_eq!(response.status(), 200);
    assert_eq!(response.headers()[header::REFERRER_POLICY], "strict-origin");
    let cookie = response.headers()[header::SET_COOKIE]
        .to_str()
        .unwrap()
        .split(';')
        .next()
        .unwrap();
    let csrf = cookie.split_once('=').unwrap().1;
    let req = axum::http::Request::builder()
        .method("POST")
        .uri("/v1/admin/login")
        .header(header::COOKIE, cookie)
        .header(header::ORIGIN, STAFF)
        .header(header::CONTENT_TYPE, "application/x-www-form-urlencoded")
        .body(Body::from(format!(
            "email=staff%40test.local&password={password}&code={code}&csrf={csrf}"
        )))
        .unwrap();
    let res = api.clone().oneshot(req).await.unwrap();
    if code != "123456" || password != "fixture" {
        assert_eq!(res.status(), 401);
        assert!(!res.headers().contains_key(header::SET_COOKIE));
        return String::new();
    }
    assert_eq!(res.status(), 303);
    let set = res.headers()[header::SET_COOKIE].to_str().unwrap();
    assert!(set.contains("HttpOnly; SameSite=Strict"));
    set.split(';').next().unwrap().to_string()
}

fn proposal(action: Value, revision: i32) -> Value {
    json!({"action":action,"operationId":Uuid::new_v4(),"reason":"Capacity planning","revision":revision})
}
fn confirm(preview: &Value, revision: i32) -> Value {
    json!({"reviewId":preview["reviewId"],"operationId":preview["operationId"],"revision":revision})
}

#[sqlx::test(migrations = false)]
async fn mfa_role_csrf_and_single_commit_under_concurrency(db: PgPool) {
    let (api, staff, driver) = fixture(&db).await;
    login(&api, "222222").await;
    let a = login(&api, "123456").await;
    let b = login(&api, "123456").await;
    let (status, snapshot) = send(&api, "snapshot", &a, "", Value::Null).await;
    assert_eq!(status, 200);
    assert_eq!(snapshot["assurance"], "aal2");
    assert_eq!(snapshot["services"]["accounts"], 1);
    assert_eq!(snapshot["releases"], Value::Null);
    let csrf = snapshot["csrf"].as_str().unwrap();
    let (_, second) = send(&api, "snapshot", &b, "", Value::Null).await;
    let csrf_b = second["csrf"].as_str().unwrap();
    assert_eq!(
        send(&api, "accounts/lookup", &a, csrf_b, json!({"id":driver}))
            .await
            .0,
        403
    );
    let change = proposal(
        json!({"kind":"limit","service":"passenger","next":{"value":1,"period":"monthly"}}),
        0,
    );
    let (status, p) = send(&api, "preview", &a, csrf, change).await;
    assert_eq!(status, 200);
    assert_eq!(p["affected"], 1);
    assert_eq!(p["before"]["value"], 24);
    let reviewed = confirm(&p, 0);
    assert_eq!(
        send(&api, "commit", &b, csrf_b, reviewed.clone()).await.0,
        409
    );
    let (first, second) = tokio::join!(
        send(&api, "commit", &a, csrf, reviewed.clone()),
        send(&api, "commit", &a, csrf, reviewed)
    );
    let mut codes = [first.0, second.0];
    codes.sort();
    assert_eq!(codes, [200, 409]);
    let (_, saved) = send(&api, "snapshot", &a, "", Value::Null).await;
    assert_eq!(saved["revision"], 1);
    assert_eq!(saved["audit"].as_array().unwrap().len(), 1);
    assert_eq!(
        saved["services"]["policies"]["passenger"]["period"],
        "monthly"
    );
    let release = proposal(
        json!({"kind":"release","next":{"channel":"managed","version":"1.0.0","percent":25,"minAndroid":9,"paused":false}}),
        1,
    );
    assert_eq!(send(&api, "preview", &a, csrf, release).await.0, 403);
    assert_eq!(send(&api, "logout", &a, csrf, json!({})).await.0, 200);
    assert_eq!(send(&api, "snapshot", &a, "", Value::Null).await.0, 401);
    sqlx::query("DELETE FROM velox.staff WHERE id=$1")
        .bind(staff)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(send(&api, "snapshot", &b, "", Value::Null).await.0, 401);
}

#[sqlx::test(migrations = false)]
async fn expiry_and_override_keep_prior_usage(db: PgPool) {
    let (api, _, driver) = fixture(&db).await;
    let cookie = login(&api, "123456").await;
    let (_, snapshot) = send(&api, "snapshot", &cookie, "", Value::Null).await;
    let csrf = snapshot["csrf"].as_str().unwrap();
    let mut tx = db.begin().await.unwrap();
    usage::charge(&mut tx, driver, "passenger").await.unwrap();
    tx.commit().await.unwrap();
    let override_limit = proposal(
        json!({"kind":"override","service":"passenger","account":driver,
        "next":{"value":1,"period":"daily","expiresAt":Utc::now()+chrono::Duration::hours(2)}}),
        0,
    );
    let (status, p) = send(&api, "preview", &cookie, csrf, override_limit).await;
    assert_eq!(status, 200);
    assert_eq!(
        send(&api, "commit", &cookie, csrf, confirm(&p, 0)).await.0,
        200
    );
    let mut tx = db.begin().await.unwrap();
    assert_eq!(
        usage::charge(&mut tx, driver, "passenger").await,
        Err(Failure::Limited)
    );
    tx.rollback().await.unwrap();
    let (_, account) = send(&api, "accounts/lookup", &cookie, csrf, json!({"id":driver})).await;
    assert_eq!(account["usage"]["passenger"]["daily"], 1);
    assert_eq!(account["usage"]["passenger"]["override"]["value"], 1);
    sqlx::query("UPDATE velox.overrides SET expires_at=now()")
        .execute(&db)
        .await
        .unwrap();
    let mut tx = db.begin().await.unwrap();
    usage::charge(&mut tx, driver, "passenger").await.unwrap();
    tx.commit().await.unwrap();
    let (status, account) =
        send(&api, "accounts/lookup", &cookie, csrf, json!({"id":driver})).await;
    assert_eq!(status, 200);
    assert_eq!(account["usage"]["passenger"]["daily"], 2);
    assert_eq!(account["usage"]["passenger"]["monthly"], 2);
    assert_eq!(account["usage"]["passenger"]["override"], Value::Null);
}

#[sqlx::test(migrations = false)]
async fn release_scope_protects_stable_and_audit_retention(db: PgPool) {
    let (api, staff, driver) = fixture(&db).await;
    let old = login(&api, "123456").await;
    sqlx::query("UPDATE velox.staff SET services=false,releases=true WHERE id=$1")
        .bind(staff)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(send(&api, "snapshot", &old, "", Value::Null).await.0, 401);
    for channel in ["stable", "managed"] {
        sqlx::query("SELECT velox.record_publication(gen_random_uuid(),$1,'1.2.3',9)")
            .bind(channel)
            .execute(&db)
            .await
            .unwrap();
    }
    let cookie = login(&api, "123456").await;
    let (_, snap) = send(&api, "snapshot", &cookie, "", Value::Null).await;
    let csrf = snap["csrf"].as_str().unwrap();
    assert!(snap["services"].is_null());
    assert_eq!(snap["audit"].as_array().unwrap().len(), 2);
    assert_eq!(
        send(&api, "accounts/lookup", &cookie, csrf, json!({"id":driver}))
            .await
            .0,
        403
    );
    let release = |channel: &str| {
        proposal(
            json!({"kind":"release","next":{"channel":channel,"version":"1.2.3",
        "percent":25,"minAndroid":9,"paused":false}}),
            2,
        )
    };
    assert_eq!(
        send(&api, "preview", &cookie, csrf, release("stable"))
            .await
            .0,
        400
    );
    let (status, p) = send(&api, "preview", &cookie, csrf, release("managed")).await;
    assert_eq!(status, 200);
    let (status, result) = send(&api, "commit", &cookie, csrf, confirm(&p, 2)).await;
    assert_eq!(status, 200);
    assert_eq!(result["audit"][0]["after"]["percent"], 25);
    sqlx::query("UPDATE velox.audit SET changed_at=now()-interval '181 days'")
        .execute(&db)
        .await
        .unwrap();
    sqlx::raw_sql(include_str!("../maintenance/cleanup.sql"))
        .execute(&db)
        .await
        .unwrap();
    let remaining: i64 = sqlx::query_scalar("SELECT count(*) FROM velox.audit")
        .fetch_one(&db)
        .await
        .unwrap();
    assert_eq!(remaining, 0);
}

#[sqlx::test(migrations = false)]
async fn storage_pause_and_quota_preserve_existing_backups(db: PgPool) {
    let (_, _, driver) = fixture(&db).await;
    let apply = |old: i32, new: i32| {
        sqlx::query_scalar::<_, bool>("SELECT velox.change_storage($1,$2,$3)")
            .bind(driver)
            .bind(old)
            .bind(new)
            .fetch_one(&db)
    };
    assert!(!apply(0, 1).await.unwrap());
    sqlx::query("UPDATE velox.policies SET allowance=100,paused=false WHERE service='storage'")
        .execute(&db)
        .await
        .unwrap();
    assert!(apply(0, 90).await.unwrap());
    assert!(!apply(0, 50).await.unwrap());
    sqlx::query("UPDATE velox.policies SET allowance=50 WHERE service='storage'")
        .execute(&db)
        .await
        .unwrap();
    assert!(!apply(90, 91).await.unwrap());
    assert!(apply(90, 70).await.unwrap());
    assert!(apply(70, 40).await.unwrap());
    assert!(apply(40, 50).await.unwrap());
}

#[sqlx::test(migrations = false)]
async fn late_charges_do_not_roll_the_meter_back_or_bypass_caps(db: PgPool) {
    let (_, _, driver) = fixture(&db).await;
    for period in ["daily", "monthly"] {
        sqlx::query("UPDATE velox.policies SET period=$1,allowance=3 WHERE service='passenger'")
            .bind(period)
            .execute(&db)
            .await
            .unwrap();
        sqlx::query(
            "INSERT INTO velox.usage(driver,service,day_utc,daily,monthly)
            VALUES($1,'passenger','2100-01-01',2,2) ON CONFLICT(driver,service)
            DO UPDATE SET day_utc='2100-01-01', daily=2,monthly=2",
        )
        .bind(driver)
        .execute(&db)
        .await
        .unwrap();
        let mut tx = db.begin().await.unwrap();
        usage::charge(&mut tx, driver, "passenger").await.unwrap();
        assert_eq!(
            usage::charge(&mut tx, driver, "passenger").await,
            Err(Failure::Limited)
        );
        let counters: (String, i32, i32) =
            sqlx::query_as("SELECT day_utc::text,daily,monthly FROM velox.usage")
                .fetch_one(&mut *tx)
                .await
                .unwrap();
        assert_eq!(counters, ("2100-01-01".into(), 3, 3));
        tx.commit().await.unwrap();
    }
}

#[sqlx::test(migrations = false)]
async fn same_override_with_different_fraction_precision_is_a_noop(db: PgPool) {
    let (api, _, driver) = fixture(&db).await;
    let cookie = login(&api, "123456").await;
    let (_, snapshot) = send(&api, "snapshot", &cookie, "", Value::Null).await;
    let csrf = snapshot["csrf"].as_str().unwrap();
    sqlx::query("INSERT INTO velox.overrides(driver,allowance,expires_at) VALUES($1,42,'2100-01-01T00:00:00Z')")
        .bind(driver).execute(&db).await.unwrap();
    for expiry in [
        "2100-01-01T00:00:00Z",
        "2100-01-01T00:00:00.000000Z",
        "2100-01-01T01:00:00+01:00",
    ] {
        let action = json!({"kind":"override","service":"passenger","account":driver,
            "next":{"value":42,"period":"daily","expiresAt":expiry}});
        assert_eq!(
            send(&api, "preview", &cookie, csrf, proposal(action, 0))
                .await
                .0,
            400
        );
    }
}

#[sqlx::test(migrations = false)]
async fn invalid_login_and_role_change_during_mfa_never_create_sessions(db: PgPool) {
    let (api, _, _) = fixture(&db).await;
    for (password, code) in [
        ("bad", "123456"),
        ("no-factor", "123456"),
        ("driver", "123456"),
        ("fixture", "000000"),
        ("fixture", "654321"),
    ] {
        assert!(attempt(&api, password, code).await.is_empty());
    }
    let sessions: i64 = sqlx::query_scalar("SELECT count(*) FROM velox.staff_sessions")
        .fetch_one(&db)
        .await
        .unwrap();
    assert_eq!(sessions, 0);
    assert!(!login(&api, "123456").await.is_empty());
}
