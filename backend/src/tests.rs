#[cfg(feature = "postgres-tests")]
#[path = "tests_account.rs"]
mod account_cases;
#[path = "tests_conditions.rs"]
mod condition_cases;
#[cfg(feature = "postgres-tests")]
#[path = "tests_sync.rs"]
mod sync_cases;
use super::*;
use axum::body::{Body, to_bytes};
use tower::ServiceExt;
const SITE: &str = "https://site.velox.test";

#[test]
fn rejects_unsafe_ids_and_labels() {
    for bad in ["a".repeat(21), "b".repeat(129), "+".repeat(29)] {
        assert_eq!(token(&bad), Err(Failure::Invalid));
    }
    for len in [22, 128] {
        assert!(token(&"A".repeat(len)).is_ok())
    }
    let s = secret();
    assert_eq!(s.len(), 43);
    assert_ne!(secret(), s);
    for bad in ["", " ", "test\nPanel", "\u{202E}Main", "\u{2068}hello"] {
        assert!(!clean(bad, 64))
    }
    assert!(clean("Lahore dashboard", 64));
}

#[cfg(feature = "postgres-tests")]
async fn wait_for_blocked_request(tx: &mut Tx<'_>) {
    // Wait for the real PostgreSQL lock conflict instead of assuming a schedule.
    tokio::time::timeout(Duration::from_secs(5), async {
        while !sqlx::query_scalar::<_, bool>(
            "SELECT EXISTS(SELECT FROM pg_locks WHERE NOT granted
             AND pg_backend_pid()=ANY(pg_blocking_pids(pid)))",
        )
        .fetch_one(&mut **tx)
        .await
        .unwrap()
        {
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
    })
    .await
    .unwrap();
}

struct Reply {
    status: u16,
    body: Value,
    headers: HeaderMap,
}
async fn request(api: &Router, method: &str, path: &str, credential: &str, body: Value) -> Reply {
    let mut req = axum::http::Request::builder().uri(path).method(method);
    if !credential.is_empty() {
        if credential.starts_with("__Host-") {
            req = req.header(header::COOKIE, credential)
        } else {
            req = req.header(header::AUTHORIZATION, format!("Bearer {credential}"))
        }
    }
    if !credential.starts_with("vpx_") && path != "/v1/devices" {
        req = req.header(header::ORIGIN, SITE)
    }
    let content = if body.is_null() {
        Body::empty()
    } else {
        req = req.header(header::CONTENT_TYPE, "application/json");
        Body::from(body.to_string())
    };
    let response = api
        .clone()
        .oneshot(req.body(content).unwrap())
        .await
        .unwrap();
    let (parts, body) = response.into_parts();
    assert_eq!(parts.headers[header::CACHE_CONTROL], "no-store");
    let bytes = to_bytes(body, usize::MAX).await.unwrap();
    let body = if bytes.is_empty() {
        Value::Null
    } else {
        serde_json::from_slice(&bytes).unwrap()
    };
    if !parts.status.is_success() {
        assert_eq!(body.as_object().unwrap().len(), 2);
        assert!(body["code"].is_string());
        assert_eq!(
            body["correlationId"],
            parts.headers["x-request-id"].to_str().unwrap()
        );
    }
    Reply {
        status: parts.status.as_u16(),
        body,
        headers: parts.headers,
    }
}
fn test_app(db: PgPool, auth: auth::Supabase) -> Router {
    router(App {
        feeds: Default::default(),
        db,
        auth,
        vercel: false,
        origin: HeaderValue::from_static(SITE),
        admin_origin: Some(HeaderValue::from_static("https://staff.velox.test")),
    })
}
fn test_bearer(origin: &str, id: Uuid) -> String {
    let claims = json!({"sub":id,"aud":"authenticated","role":"authenticated","session_id":Uuid::new_v4(),
        "amr":[{"method":"otp","timestamp":Utc::now().timestamp()}],
        "exp":Utc::now().timestamp()+600,"iss":format!("{origin}/auth/v1")});
    format!(
        "test.{}.fixture",
        URL_SAFE_NO_PAD.encode(claims.to_string())
    )
}
async fn fixture(db: PgPool, driver: Uuid) -> (Router, String) {
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let origin = format!("http://{}", listener.local_addr().unwrap());
    let jwt = test_bearer(&origin, driver);
    let valid = format!("Bearer {jwt}");
    let service=Router::new().route("/auth/v1/user",get(move |headers:HeaderMap|async move{
        assert_eq!(headers["apikey"],"sb_publishable_fixture");
        if headers[header::AUTHORIZATION]!=valid {return StatusCode::UNAUTHORIZED.into_response()}
        Json(json!({"id":driver,"aud":"authenticated","role":"authenticated","is_anonymous":false,
            "email_confirmed_at":"2025-01-01T00:00:00Z","email":"owner@example.test"})).into_response()
    }));
    tokio::spawn(async move { axum::serve(listener, service).await.unwrap() });
    let auth = auth::Supabase::new(origin, "sb_publishable_fixture".into()).unwrap();
    (test_app(db, auth), jwt)
}
#[tokio::test]
async fn bad_origins_and_invalid_bearers_fail_before_storage() {
    let db = PgPool::connect_lazy("postgres://127.0.0.1/unused").unwrap();
    let (api, valid) = fixture(db, Uuid::new_v4()).await;
    let path = format!("/v1/auth/pairing/{}", secret());
    for invalid in [
        "",
        "broken",
        &test_bearer("https://unknown.test", Uuid::new_v4()),
        &valid.replace("fixture", "forged"),
    ] {
        let reply = request(&api, "GET", &path, invalid, Value::Null).await;
        assert_eq!(reply.status, 401);
        assert_eq!(reply.headers[header::ACCESS_CONTROL_ALLOW_ORIGIN], SITE);
        assert!(!reply.body.to_string().contains("pairing"));
    }
    let foreign = axum::http::Request::builder()
        .uri(&path)
        .header(header::ORIGIN, "https://bad.test")
        .body(Body::empty())
        .unwrap();
    assert_eq!(api.clone().oneshot(foreign).await.unwrap().status(), 403);
    let guest = format!("/v1/passenger/invitations/{}", secret());
    assert_eq!(
        request(&api, "GET", &guest, &valid, Value::Null)
            .await
            .status,
        403
    );
    let no_origin = axum::http::Request::builder()
        .method("POST")
        .uri(format!("{guest}/join"))
        .body(Body::empty())
        .unwrap();
    assert_eq!(api.clone().oneshot(no_origin).await.unwrap().status(), 403);
    let invalid = request(
        &api,
        "POST",
        "/v1/passenger/requests/invalid/songs",
        "",
        json!({"secret":"redact-me"}),
    )
    .await;
    assert_eq!(invalid.status, 400);
    assert!(!invalid.body.to_string().contains("redact-me"));
}

#[tokio::test]
async fn malformed_credentials_and_rejected_jwts_do_not_require_a_pool() {
    let db = PgPool::connect_lazy("postgres://127.0.0.1/unused").unwrap();
    db.close().await;
    let (api, valid) = fixture(db, Uuid::new_v4()).await;
    for invalid in ["", "broken", "vpx_bad", &valid.replace("fixture", "forged")] {
        assert_eq!(
            request(&api, "GET", "/v1/usage", invalid, Value::Null)
                .await
                .status,
            401
        );
    }
    for path in ["/v1/sync", "/v1/passenger/sessions/current"] {
        assert_eq!(
            request(&api, "GET", path, "vpx_bad", Value::Null)
                .await
                .status,
            401
        );
    }
    let path = format!("/v1/passenger/requests/{}", Uuid::new_v4());
    assert_eq!(
        request(&api, "GET", &path, "__Host-velox_guest=bad", Value::Null)
            .await
            .status,
        410
    );
    let lookup = json!({"service":"weather","region":"test","editionDigest":"0".repeat(64),
        "requestId":Uuid::new_v4(),"consent":true});
    assert_eq!(
        request(&api, "POST", "/v1/conditions", "vpx_bad", lookup)
            .await
            .status,
        401
    );
}

#[cfg(feature = "postgres-tests")]
mod postgres {
    use super::*;
    async fn setup(db: &PgPool) -> (Router, String) {
        sqlx::raw_sql("CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid PRIMARY KEY);")
            .execute(db)
            .await
            .unwrap();
        migrate(db).await.unwrap();
        migrate(db).await.unwrap();
        let histories: i64 =
            sqlx::query_scalar("SELECT count(*) FROM pg_tables WHERE tablename='_sqlx_migrations'")
                .fetch_one(db)
                .await
                .unwrap();
        assert_eq!(histories, 1);
        let id = Uuid::new_v4();
        sqlx::query("INSERT INTO auth.users VALUES($1)")
            .bind(id)
            .execute(db)
            .await
            .unwrap();
        fixture(db.clone(), id).await
    }

    #[sqlx::test(migrations = false)]
    async fn privileged_database_handle_is_not_ready(db: PgPool) {
        let (api, _) = setup(&db).await;
        assert_eq!(
            request(&api, "GET", "/health", "", Value::Null)
                .await
                .status,
            200
        );
        assert_eq!(
            request(&api, "GET", "/ready", "", Value::Null).await.status,
            503
        );
    }

    // Separate from service tests because this also drives the two browser applications.
    #[sqlx::test(migrations = false)]
    #[ignore = "requires tools/test-connected with compiled browser clients"]
    async fn browser_pairing_and_guest_revocation(db: PgPool) {
        browser_flow(db, false).await;
    }

    #[sqlx::test(migrations = false)]
    #[ignore = "requires tools/test-connected --cockpit with browser and Kotlin clients"]
    async fn browser_to_android_restore(db: PgPool) {
        browser_flow(db, true).await;
    }

    async fn browser_flow(db: PgPool, android: bool) {
        let root = std::env::var("VELOX_TEST_SITE").unwrap();
        let (api, jwt) = setup(&db).await;
        sqlx::query("UPDATE velox.policies SET paused=false,allowance=1 WHERE service='storage'")
            .execute(&db)
            .await
            .unwrap();
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        let server = tokio::spawn(async move { axum::serve(listener, api).await.unwrap() });
        let result = tokio::task::spawn_blocking(move || {
            use std::io::Write;
            use std::process::{Command, Stdio};
            let mut command = Command::new("node");
            command.env_clear();
            for key in ["PATH", "HOME", "CHROMIUM_PATH", "PLAYWRIGHT_BROWSERS_PATH"] {
                if let Some(value) = std::env::var_os(key) {
                    command.env(key, value);
                }
            }
            command
                .arg("../web/site/tests/connected.mjs")
                .arg(root)
                .arg(port.to_string());
            if android {
                let java = std::path::PathBuf::from(std::env::var_os("JAVA_HOME").unwrap())
                    .join("bin/java");
                command
                    .arg(java)
                    .arg(std::env::var_os("VELOX_BACKUP_TEST_CP").unwrap());
            }
            let mut child = command
                .stdin(Stdio::piped())
                .stdout(Stdio::piped())
                .spawn()
                .unwrap();
            child
                .stdin
                .take()
                .unwrap()
                .write_all(jwt.as_bytes())
                .unwrap();
            child.wait_with_output().unwrap()
        })
        .await
        .unwrap();
        server.abort();
        assert!(result.status.success(), "connected journey failed");
        if android {
            assert!(
                result.stdout == b"restored appearance and controls\n",
                "Kotlin restore was not verified"
            );
        }
        let remaining: i64 = sqlx::query_scalar("SELECT count(*) FROM velox.devices")
            .fetch_one(&db)
            .await
            .unwrap();
        assert_eq!(remaining, 0);
    }

    #[sqlx::test(migrations = false)]
    async fn separate_proof_and_single_atomic_approval_and_redeem(db: PgPool) {
        let (api, jwt) = setup(&db).await;
        let issue = request(
            &api,
            "POST",
            "/v1/auth/pairing",
            "",
            json!({"panelName":"Test panel"}),
        )
        .await;
        assert_eq!(issue.status, 201, "{:?}", issue.body);
        let key = issue.body["token"].as_str().unwrap();
        let path = format!("/v1/auth/pairing/{key}");
        let exchange = format!("{path}/exchange");
        let approve = format!("{path}/approve");
        let proof = json!({"proof":issue.body["proof"]});
        let info = request(&api, "GET", &path, &jwt, Value::Null).await;
        assert_eq!(info.body["panelName"], "Test panel");
        assert_eq!(info.body.as_object().unwrap().len(), 2);
        assert_eq!(
            request(&api, "POST", &exchange, "", proof.clone())
                .await
                .status,
            202
        );
        assert_eq!(
            request(&api, "POST", &exchange, "", json!({"proof":key}))
                .await
                .status,
            410
        );
        let (a, b) = tokio::join!(
            request(&api, "POST", &approve, &jwt, Value::Null),
            request(&api, "POST", &approve, &jwt, Value::Null)
        );
        let mut codes = [a.status, b.status];
        codes.sort();
        assert_eq!(codes, [204, 410]);
        let (a, b) = tokio::join!(
            request(&api, "POST", &exchange, "", proof.clone()),
            request(&api, "POST", &exchange, "", proof)
        );
        let mut codes = [a.status, b.status];
        codes.sort();
        assert_eq!(codes, [200, 410]);
        let granted = if a.status == 200 { a } else { b };
        let access = granted.body["accessToken"].as_str().unwrap();
        assert!(access.starts_with("vpx_") && access != jwt);
        assert_eq!(
            request(&api, "GET", &path, access, Value::Null)
                .await
                .status,
            401
        );
        let devices = request(&api, "GET", "/v1/devices", &jwt, Value::Null).await;
        assert_eq!(devices.body["devices"].as_array().unwrap().len(), 1);
        assert!(!devices.body.to_string().contains(access));
        let revoke = format!("/v1/devices/{}", granted.body["deviceId"].as_str().unwrap());
        assert_eq!(
            request(&api, "DELETE", &revoke, &jwt, Value::Null)
                .await
                .status,
            204
        );
        assert_eq!(
            request(&api, "POST", "/v1/passenger/sessions", access, tracks())
                .await
                .status,
            401
        );
    }

    fn tracks() -> Value {
        json!({"panelName":"Test panel","tracks":[
        {"id":"track-1","title":"First title","artist":"First artist"},
        {"id":"track-2","title":"Second title","artist":"Second artist"}]})
    }
    async fn panel(api: &Router, jwt: &str) -> String {
        let d = request(
            api,
            "POST",
            "/v1/devices",
            jwt,
            json!({"panelName":"Test panel"}),
        )
        .await;
        assert_eq!(d.status, 201, "{:?}", d.body);
        d.body["accessToken"].as_str().unwrap().into()
    }
    async fn host(api: &Router, access: &str) -> String {
        let start = request(api, "POST", "/v1/passenger/sessions", access, tracks()).await;
        assert_eq!(start.status, 201, "{:?}", start.body);
        format!(
            "/v1/passenger/sessions/{}",
            start.body["sessionId"].as_str().unwrap()
        )
    }
    async fn invitation(api: &Router, host: &str, access: &str) -> String {
        let issue = request(
            api,
            "POST",
            &format!("{host}/invitations"),
            access,
            Value::Null,
        )
        .await;
        assert_eq!(issue.status, 201);
        format!(
            "/v1/passenger/invitations/{}",
            issue.body["token"].as_str().unwrap()
        )
    }

    #[sqlx::test(migrations = false)]
    async fn panel_revocation_and_inactive_driver_scoping(db: PgPool) {
        let (api, jwt) = setup(&db).await;
        let bearer = panel(&api, &jwt).await;
        let id: Uuid = sqlx::query_scalar("SELECT id FROM velox.devices")
            .fetch_one(&db)
            .await
            .unwrap();
        let path = format!("/v1/devices/{id}");
        let revoke = axum::http::Request::builder()
            .method("DELETE")
            .uri(&path)
            .header(header::ORIGIN, SITE)
            .header(header::AUTHORIZATION, format!("Bearer {bearer}"))
            .body(Body::empty())
            .unwrap();
        assert_eq!(api.clone().oneshot(revoke).await.unwrap().status(), 403);
        assert_eq!(
            request(
                &api,
                "DELETE",
                &path,
                &format!("vpx_{}", secret()),
                Value::Null
            )
            .await
            .status,
            401
        );
        assert_eq!(
            request(&api, "DELETE", &path, &bearer, Value::Null)
                .await
                .status,
            204
        );
        assert_eq!(
            request(&api, "DELETE", &path, &bearer, Value::Null)
                .await
                .status,
            401
        );
        let key = panel(&api, &jwt).await;
        let session = host(&api, &key).await;
        let invite = invitation(&api, &session, &key).await;
        sqlx::query("INSERT INTO velox.staff(id,services) SELECT id,true FROM auth.users")
            .execute(&db)
            .await
            .unwrap();
        for path in [
            "/v1/sync",
            "/v1/usage",
            "/v1/passenger/sessions/current",
            &session,
        ] {
            assert_eq!(
                request(&api, "GET", path, &key, Value::Null).await.status,
                401
            );
        }
        assert_eq!(
            request(&api, "GET", &invite, "", Value::Null).await.status,
            410
        );
    }

    #[sqlx::test(migrations = false)]
    async fn polling_guest_does_not_block_the_revocation_it_waits_for(db: PgPool) {
        let (api, jwt) = setup(&db).await;
        let panel = panel(&api, &jwt).await;
        let session = host(&api, &panel).await;
        let invite = invitation(&api, &session, &panel).await;
        let admitted = request(&api, "POST", &format!("{invite}/join"), "", Value::Null).await;
        let cookie = admitted.headers[header::SET_COOKIE]
            .to_str()
            .unwrap()
            .split(';')
            .next()
            .unwrap()
            .to_owned();
        let path = format!(
            "/v1/passenger/requests/{}",
            admitted.body["requestId"].as_str().unwrap()
        );
        let mut revoke = db.begin().await.unwrap();
        sqlx::query("SELECT id FROM velox.devices FOR UPDATE")
            .fetch_one(&mut *revoke)
            .await
            .unwrap();
        let pending = tokio::spawn(async move {
            request(&api, "GET", &path, &cookie, Value::Null)
                .await
                .status
        });
        wait_for_blocked_request(&mut revoke).await;
        sqlx::query("DELETE FROM velox.devices")
            .execute(&mut *revoke)
            .await
            .unwrap();
        revoke.commit().await.unwrap();
        assert_eq!(pending.await.unwrap(), 410);
    }

    #[sqlx::test(migrations = false)]
    async fn lost_start_response_can_be_recovered_only_by_issuing_device(db: PgPool) {
        let (api, jwt) = setup(&db).await;
        let a = panel(&api, &jwt).await;
        let b = panel(&api, &jwt).await;
        let path = "/v1/passenger/sessions/current";
        let session = host(&api, &a).await;
        assert_eq!(
            request(&api, "GET", path, &b, Value::Null).await.status,
            410
        );
        assert_eq!(
            request(&api, "GET", path, &jwt, Value::Null).await.status,
            403
        );
        sqlx::query("UPDATE velox.host_policy SET paused=true,daily_sessions=0")
            .execute(&db)
            .await
            .unwrap();
        let recovered = request(&api, "GET", path, &a, Value::Null).await;
        assert_eq!(recovered.status, 200);
        assert_eq!(recovered.body.as_object().unwrap().len(), 2);
        let id = recovered.body["sessionId"].as_str().unwrap();
        assert_eq!(session, format!("/v1/passenger/sessions/{id}"));
        assert_eq!(
            request(&api, "DELETE", &session, &a, Value::Null)
                .await
                .status,
            204
        );
        assert_eq!(
            request(&api, "GET", path, &a, Value::Null).await.status,
            410
        );
    }

    #[sqlx::test(migrations = false)]
    async fn guest_scope_idempotency_acknowledgment_and_closure(db: PgPool) {
        let (api, jwt) = setup(&db).await;
        let access = panel(&api, &jwt).await;
        let other = panel(&api, &jwt).await;
        let host = host(&api, &access).await;
        let invitation = invitation(&api, &host, &access).await;
        assert_eq!(
            request(&api, "GET", &invitation, "", Value::Null)
                .await
                .status,
            200
        );
        let join = format!("{invitation}/join");
        let (a, b) = tokio::join!(
            request(&api, "POST", &join, "", Value::Null),
            request(&api, "POST", &join, "", Value::Null)
        );
        let mut codes = [a.status, b.status];
        codes.sort();
        assert_eq!(codes, [202, 410]);
        let receipt = if a.status == 202 { a } else { b };
        let set_cookie = receipt.headers[header::SET_COOKIE].to_str().unwrap();
        for flag in [
            "__Host-velox_guest=",
            "HttpOnly",
            "Secure",
            "SameSite=Strict",
            "Path=/",
        ] {
            assert!(set_cookie.contains(flag))
        }
        let cookie = set_cookie.split(';').next().unwrap();
        let id = receipt.body["requestId"].as_str().unwrap();
        let review = format!("/v1/passenger/requests/{id}");
        let admit = format!("{host}/guests/{id}");
        let submit = format!("{review}/songs");
        assert_eq!(
            request(&api, "GET", &review, "", Value::Null).await.status,
            410
        );
        let pending = request(&api, "GET", &review, cookie, Value::Null).await;
        assert_eq!(pending.body["status"], "pending");
        assert_eq!(pending.body["tracks"], json!([]));
        let song_id = Uuid::new_v4();
        let song = json!({"id":song_id,"trackId":"track-1"});
        assert_eq!(
            request(&api, "POST", &submit, cookie, song.clone())
                .await
                .status,
            403
        );
        let approve = json!({"status":"approved"});
        assert_eq!(
            request(&api, "POST", &admit, &other, approve.clone())
                .await
                .status,
            410
        );
        assert_eq!(
            request(&api, "POST", &admit, &access, approve).await.status,
            204
        );
        assert_eq!(
            request(&api, "GET", &review, cookie, Value::Null)
                .await
                .body["tracks"],
            tracks()["tracks"]
        );
        let (a, b) = tokio::join!(
            request(&api, "POST", &submit, cookie, song.clone()),
            request(&api, "POST", &submit, cookie, song.clone())
        );
        assert_eq!((a.status, b.status), (202, 202));
        assert_eq!(a.body, b.body);
        assert_eq!(a.body["status"], "pending");
        assert_eq!(
            request(
                &api,
                "POST",
                &submit,
                cookie,
                json!({"id":song_id,"trackId":"track-2"})
            )
            .await
            .status,
            409
        );
        let host_state = request(&api, "GET", &host, &access, Value::Null).await;
        assert_eq!(host_state.body["requests"], json!([a.body]));
        assert_eq!(host_state.body["guests"][0]["label"], pending.body["label"]);
        let ack = format!("{host}/songs/{song_id}");
        for _ in 0..2 {
            assert_eq!(
                request(&api, "POST", &ack, &access, json!({"status":"queued"}))
                    .await
                    .status,
                204
            )
        }
        assert_eq!(
            request(&api, "POST", &submit, cookie, song).await.body["status"],
            "queued"
        );
        assert_eq!(
            request(&api, "POST", &admit, &access, json!({"status":"revoked"}))
                .await
                .status,
            204
        );
        assert_eq!(
            request(&api, "GET", &review, cookie, Value::Null)
                .await
                .status,
            410
        );
        assert_eq!(
            request(&api, "DELETE", &host, &access, Value::Null)
                .await
                .status,
            204
        );
        assert_eq!(
            request(&api, "GET", &host, &access, Value::Null)
                .await
                .status,
            410
        );
    }

    #[sqlx::test(migrations = false)]
    async fn expiration_and_account_removal_invalidate_pending_access(db: PgPool) {
        let (api, jwt) = setup(&db).await;
        let issue = request(
            &api,
            "POST",
            "/v1/auth/pairing",
            "",
            json!({"panelName":"Expiry"}),
        )
        .await;
        let raw = issue.body["token"].as_str().unwrap();
        let pair = format!("/v1/auth/pairing/{raw}");
        let wrong = format!("/v1/passenger/invitations/{raw}");
        assert_eq!(
            request(&api, "GET", &wrong, "", Value::Null).await.status,
            410
        );
        sqlx::query("UPDATE velox.pairings SET expires_at=clock_timestamp()")
            .execute(&db)
            .await
            .unwrap();
        assert_eq!(
            request(&api, "GET", &pair, &jwt, Value::Null).await.status,
            410
        );
        assert_eq!(
            request(&api, "POST", &format!("{pair}/approve"), &jwt, Value::Null)
                .await
                .status,
            410
        );
        let access = panel(&api, &jwt).await;
        let host = host(&api, &access).await;
        let link = invitation(&api, &host, &access).await;
        sqlx::query("UPDATE velox.invitations SET expires_at=clock_timestamp()")
            .execute(&db)
            .await
            .unwrap();
        assert_eq!(
            request(&api, "POST", &format!("{link}/join"), "", Value::Null)
                .await
                .status,
            410
        );
        let current = invitation(&api, &host, &access).await;
        let receipt = request(&api, "POST", &format!("{current}/join"), "", Value::Null).await;
        let cookie = receipt.headers[header::SET_COOKIE]
            .to_str()
            .unwrap()
            .split(';')
            .next()
            .unwrap();
        let request_id = receipt.body["requestId"].as_str().unwrap();
        let review = format!("/v1/passenger/requests/{request_id}");
        assert_eq!(
            request(&api, "GET", &review, cookie, Value::Null)
                .await
                .status,
            200
        );
        sqlx::query("UPDATE velox.sessions SET expires_at=clock_timestamp()")
            .execute(&db)
            .await
            .unwrap();
        assert_eq!(
            request(&api, "GET", &review, cookie, Value::Null)
                .await
                .status,
            410
        );
        assert_eq!(
            request(&api, "GET", &host, &access, Value::Null)
                .await
                .status,
            410
        );
        sqlx::raw_sql(include_str!("../maintenance/cleanup.sql"))
            .execute(&db)
            .await
            .unwrap();
        let left:i64=sqlx::query_scalar("SELECT (SELECT count(*) FROM velox.guests)+(SELECT count(*) FROM velox.sessions)+(SELECT count(*) FROM velox.pairings)").fetch_one(&db).await.unwrap();
        assert_eq!(left, 0);
        let session = self::host(&api, &access).await;
        let invite = invitation(&api, &session, &access).await;
        sqlx::query("DELETE FROM auth.users")
            .execute(&db)
            .await
            .unwrap();
        assert_eq!(
            request(&api, "GET", &invite, "", Value::Null).await.status,
            410
        );
        assert_eq!(
            request(&api, "GET", &session, &access, Value::Null)
                .await
                .status,
            401
        );
    }

    #[sqlx::test(migrations = false)]
    async fn pause_invalid_catalog_and_atomic_last_hosting_unit(db: PgPool) {
        let (api, jwt) = setup(&db).await;
        let (a, b) = tokio::join!(panel(&api, &jwt), panel(&api, &jwt));
        let start = "/v1/passenger/sessions";
        let mut duplicate = tracks();
        duplicate["tracks"][1]["id"] = json!("track-1");
        assert_eq!(
            request(&api, "POST", start, &a, duplicate).await.status,
            400
        );
        sqlx::query("UPDATE velox.host_policy SET paused=true")
            .execute(&db)
            .await
            .unwrap();
        assert_eq!(request(&api, "POST", start, &a, tracks()).await.status, 429);
        sqlx::query("UPDATE velox.host_policy SET paused=false,daily_sessions=1")
            .execute(&db)
            .await
            .unwrap();
        let (one, two) = tokio::join!(
            request(&api, "POST", start, &a, tracks()),
            request(&api, "POST", start, &b, tracks())
        );
        let mut codes = [one.status, two.status];
        codes.sort();
        assert_eq!(codes, [201, 429]);
        for access in [&a, &b, &jwt] {
            let data = request(&api, "GET", "/v1/usage", access, Value::Null).await;
            assert_eq!(data.status, 200);
            let passenger = &data.body["services"]["passenger"];
            assert_eq!(passenger["status"], "exhausted");
            assert_eq!(passenger["used"], 1);
            assert_eq!(passenger["remaining"], 0);
            assert_eq!(passenger["period"], "daily");
            assert!(passenger["resetAt"].is_string());
            assert!(data.body["services"]["storage"]["resetAt"].is_null());
        }
        let foreign = request(&api, "GET", "/v1/usage?account=other", &a, Value::Null).await;
        assert_eq!(foreign.status, 400);
        sqlx::query(
            "INSERT INTO velox.overrides(driver,service,period,allowance,expires_at)
             SELECT id,'passenger','monthly',4,now()+interval '1 hour' FROM velox.accounts",
        )
        .execute(&db)
        .await
        .unwrap();
        let usage = request(&api, "GET", "/v1/usage", &a, Value::Null).await;
        let passenger = &usage.body["services"]["passenger"];
        assert_eq!(passenger["status"], "available");
        assert_eq!(passenger["period"], "monthly");
        assert_eq!(passenger["remaining"], 3);
        assert!(passenger["overrideExpiresAt"].is_string());
        let (holder, created) = if one.status == 201 {
            (a, one)
        } else {
            (b, two)
        };
        let id = created.body["sessionId"].as_str().unwrap();
        sqlx::query("UPDATE velox.host_policy SET paused=true")
            .execute(&db)
            .await
            .unwrap();
        let session = format!("{start}/{id}");
        assert_eq!(
            request(
                &api,
                "POST",
                &format!("{session}/invitations"),
                &holder,
                Value::Null
            )
            .await
            .status,
            429
        );
        assert_eq!(
            request(&api, "DELETE", &session, &holder, Value::Null)
                .await
                .status,
            204
        );
    }
}

#[tokio::test]
async fn maintenance_exposes_only_liveness_and_declines_customer_traffic() {
    let api = maintenance();
    let live = request(&api, "GET", "/health", "", Value::Null).await;
    assert_eq!(live.status, 200);
    assert_eq!(live.body, json!({"status":"maintenance"}));
    for (method, path) in [
        ("GET", "/ready"),
        ("GET", "/v1/devices"),
        ("POST", "/v1/auth/pairing"),
    ] {
        let response = request(&api, method, path, "", Value::Null).await;
        assert_eq!(response.status, 503);
        assert_eq!(response.body["code"], "service_unavailable");
    }
}

#[tokio::test]
async fn hosted_invitation_routes_fail_closed_until_gateway_review() {
    let api = router(App {
        feeds: Default::default(),
        db: PgPool::connect_lazy("postgres://127.0.0.1/unused").unwrap(),
        auth: auth::Supabase::new(SITE.to_owned(), "sb_publishable_fixture".into()).unwrap(),
        vercel: true,
        origin: HeaderValue::from_static(SITE),
        admin_origin: None,
    });
    for path in [
        "/v1/auth/pairing/fixture",
        "/v1/passenger/invitations/fixture",
    ] {
        assert_eq!(
            request(&api, "GET", path, "", Value::Null).await.status,
            503
        );
    }
    assert_eq!(
        request(&api, "GET", "/v1/devices", "", Value::Null)
            .await
            .status,
        401
    );
}
