use super::*;
#[cfg(feature = "postgres-tests")]
use account_cases::{release, role};
#[cfg(feature = "postgres-tests")]
use chrono::TimeDelta;

#[cfg(feature = "postgres-tests")]
const PATH: &str = "/v1/conditions";
const REGION: &str = "synthetic-grid";
fn payload(service: &str) -> Value {
    json!({"service":service,"region":REGION,"editionDigest":"a".repeat(64),"consent":true,"requestId":Uuid::new_v4()})
}
fn grant(service: &str) -> Value {
    let mut out = payload(service);
    out.as_object_mut().unwrap().remove("consent");
    out.as_object_mut().unwrap().remove("requestId");
    out.as_object_mut().unwrap().extend(
        json!({
            "bounds":[70,30,71,31],"source":"Fictional service","attribution":"Example attribution",
            "rights":"freeRedistribution","terms":"https://license.example.test/terms",
            "review":"Synthetic test only","validUntil":"2099-01-01T00:00:00Z",
            "url":"https://conditions.example.test/sample.json"
        })
        .as_object()
        .unwrap()
        .clone(),
    );
    out
}
#[test]
fn conditions_require_reviewed_fixed_https_sources_and_unique_regions() {
    assert!(conditions::catalog(include_str!("../conditions/catalog.json")).is_ok());
    let approved = grant("traffic");
    for (key, bad) in [
        ("region", json!("a/route")),
        ("bounds", json!([71, 29, 70, 32])),
        ("service", json!("ads")),
        ("editionDigest", json!("A".repeat(64))),
        ("url", json!("http://feeds.example.test/live")),
        ("url", json!("https://127.0.0.1/")),
        ("url", json!("https://metadata.internal/feed")),
        ("url", json!("https://home.arpa/feed")),
        ("url", json!("https://feeds.example.test/live?key=private")),
        ("terms", json!("https://token@license.example.test/terms")),
        ("rights", json!("paid")),
        ("review", json!("")),
        ("attribution", json!("a".repeat(241))),
        ("source", json!("Header\nNewline")),
    ] {
        let mut invalid = approved.clone();
        invalid[key] = bad;
        assert!(
            conditions::catalog(&json!([invalid]).to_string()).is_err(),
            "{key}"
        );
    }
    assert!(conditions::catalog(&json!([approved, approved]).to_string()).is_err());
    assert!(conditions::catalog(&json!([approved, grant("weather")]).to_string()).is_ok());
}

#[cfg(feature = "postgres-tests")]
fn sample(service: &str, at: DateTime<Utc>) -> Value {
    let mut value = payload(service);
    value.as_object_mut().unwrap().remove("consent");
    value.as_object_mut().unwrap().remove("requestId");
    value["observedAt"] = json!(at);
    value["expiresAt"] = json!(at + TimeDelta::seconds(240));
    value[service] = if service == "traffic" {
        json!({"incidents":[{"kind":"closure","from":[70.5,30.5],"to":[70.7,30.8],"delaySeconds":0}]})
    } else {
        json!({"temperatureC":15.5,"condition":"cloudy"})
    };
    value
}

#[cfg(feature = "postgres-tests")]
#[sqlx::test(migrations = false)]
async fn authorized_regional_conditions_are_per_service_per_owner_and_never_reveal_a_route(
    db: PgPool,
) {
    sqlx::raw_sql("CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid PRIMARY KEY);")
        .execute(&db)
        .await
        .unwrap();
    migrate(&db).await.unwrap();
    let (reader, api_db) = role(&db, "velox_api", include_str!("../maintenance/grants.sql")).await;
    let (writer, refresh_db) = role(
        &db,
        "velox_conditions",
        include_str!("../maintenance/conditions-grants.sql"),
    )
    .await;
    assert!(
        sqlx::query("SELECT * FROM velox.devices")
            .execute(&refresh_db)
            .await
            .is_err()
    );
    assert!(
        sqlx::query("DELETE FROM velox.condition_snapshots")
            .execute(&api_db)
            .await
            .is_err()
    );
    let owner = Uuid::new_v4();
    let panel = format!("vpx_{}", secret());
    sqlx::query("INSERT INTO auth.users VALUES($1)")
        .bind(owner)
        .execute(&db)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO velox.devices(driver,name,credential) VALUES($1,'Stationary fixture',$2)",
    )
    .bind(owner)
    .bind(hash(&panel))
    .execute(&db)
    .await
    .unwrap();
    let mut retired = grant("weather");
    retired["region"] = json!("expired-license");
    retired["validUntil"] = json!("2000-01-01T00:00:00Z");
    let feeds =
        conditions::catalog(&json!([grant("weather"), grant("traffic"), retired]).to_string())
            .unwrap();
    let api = router(App {
        db: api_db.clone(),
        vercel: false,
        origin: HeaderValue::from_static(SITE),
        admin_origin: None,
        auth: auth::Supabase::new(
            "https://identity.example.test".into(),
            "sb_publishable_fixture".into(),
        )
        .unwrap(),
        feeds: feeds.clone(),
    });
    let post = |body| request(&api, "POST", PATH, &panel, body);
    let mut retired = payload("weather");
    retired["region"] = json!("expired-license");
    assert_eq!(post(retired).await.body["status"], "uncovered");
    for field in ["consent", "requestId"] {
        let mut malformed = payload("traffic");
        malformed.as_object_mut().unwrap().remove(field);
        assert_eq!(post(malformed).await.status, 422);
    }
    let mut test = payload("weather");
    test["consent"] = json!(false);
    assert_eq!(post(test).await.status, 403);
    assert_eq!(
        request(&api, "POST", PATH, "vpx_revoked", payload("weather"))
            .await
            .status,
        401
    );
    assert_eq!(
        request(&api, "POST", PATH, "web-user", payload("weather"))
            .await
            .status,
        403
    );
    for key in ["coordinates", "driver", "url", "stops", "route", "query"] {
        let mut value = payload("weather");
        value[key] = json!("private");
        assert_eq!(post(value).await.status, 422);
    }
    for key in ["editionDigest", "region"] {
        let mut value = payload("traffic");
        value[key] = if key == "region" {
            json!("uncovered")
        } else {
            json!("f".repeat(64))
        };
        let reply = post(value).await;
        assert_eq!(reply.body["status"], "uncovered");
        assert_eq!(reply.body.as_object().unwrap().len(), 4);
    }
    let now = DateTime::from_timestamp(Utc::now().timestamp() - 1, 0).unwrap();
    assert_eq!(post(payload("weather")).await.body["status"], "unavailable");
    // A malformed feed never creates or populates a regional cache.
    let item = sample("traffic", now)["traffic"]["incidents"][0].clone();
    for (path, value) in [
        ("/region", json!("foreign")),
        ("/editionDigest", json!("c".repeat(64))),
        ("/traffic/incidents/0/to", json!([70.5, 30.5])),
        ("/traffic/incidents/0/to", json!([72.5, 30.5])),
        ("/traffic/incidents/0/kind", json!("unknown")),
        ("/traffic/incidents/0/delaySeconds", json!(21601)),
        ("/traffic/incidents", json!([item, item])),
        ("/traffic/incidents", json!(vec![&item; 129])),
        ("/expiresAt", json!(now + TimeDelta::seconds(301))),
        ("/expiresAt", json!(now)),
        ("/observedAt", json!(now + TimeDelta::seconds(2))),
    ] {
        let mut row = sample("traffic", now);
        *row.pointer_mut(path).unwrap() = value;
        assert_eq!(
            conditions::publish(&refresh_db, &feeds[1], row, now).await,
            Err(Failure::Invalid),
            "{path}"
        );
    }
    let mut invalid = sample("weather", now);
    invalid["weather"]["temperatureC"] = json!(66);
    assert_eq!(
        conditions::publish(&refresh_db, &feeds[0], invalid, now).await,
        Err(Failure::Invalid)
    );
    let mut invalid = sample("weather", now);
    invalid["route"] = json!("private");
    assert_eq!(
        conditions::publish(&refresh_db, &feeds[0], invalid, now).await,
        Err(Failure::Invalid)
    );
    assert_eq!(post(payload("traffic")).await.body["status"], "unavailable");
    for (i, kind) in ["weather", "traffic"].iter().enumerate() {
        let old = now - TimeDelta::seconds(3600);
        let stale = sample(kind, old);
        conditions::publish(&refresh_db, &feeds[i], stale, old)
            .await
            .unwrap();
        let response = post(payload(kind)).await;
        assert_eq!(response.body["status"], "stale");
        assert!(response.body.get(*kind).is_none());
        conditions::publish(&refresh_db, &feeds[i], sample(kind, now), now)
            .await
            .unwrap();
        assert_eq!(post(payload(kind)).await.status, 429);
        assert!(
            conditions::publish(&refresh_db, &feeds[i], sample(kind, old), old)
                .await
                .is_err()
        );
    }
    sqlx::query(
        "UPDATE velox.policies SET allowance=1,paused=false WHERE service IN ('weather','traffic')",
    )
    .execute(&db)
    .await
    .unwrap();
    let (left, right) = tokio::join!(post(payload("weather")), post(payload("weather")));
    let (ok, limited) = if left.status == 200 {
        (left, right)
    } else {
        (right, left)
    };
    assert_eq!(ok.body["weather"]["temperatureC"], 15.5);
    assert_eq!(ok.body["status"], "available");
    assert_eq!(ok.body["attribution"], "Example attribution");
    assert!(ok.body.get("traffic").is_none());
    assert!(ok.body.get("url").is_none());
    assert_eq!(limited.status, 429);
    let mut invalid = payload("traffic");
    invalid["requestId"] = json!(Uuid::nil());
    assert_eq!(post(invalid).await.status, 400);
    let retry = payload("traffic");
    let (a, b) = tokio::join!(post(retry.clone()), post(retry.clone()));
    let (road, duplicate) = if a.status == 200 { (a, b) } else { (b, a) };
    assert_eq!(duplicate.status, 409);
    assert_eq!(road.body["traffic"]["incidents"][0]["kind"], "closure");
    assert_eq!(post(payload("traffic")).await.status, 429);
    sqlx::query(
        "INSERT INTO velox.overrides(driver,service,period,allowance,expires_at)
         VALUES($1,'traffic','monthly',2,now()+interval '1 hour')",
    )
    .bind(owner)
    .execute(&db)
    .await
    .unwrap();
    assert_eq!(post(retry).await.status, 409);
    assert_eq!(post(payload("traffic")).await.status, 200);
    assert_eq!(post(payload("traffic")).await.status, 429);
    let usage = request(&api, "GET", "/v1/usage", &panel, Value::Null).await;
    assert_eq!(usage.body["services"]["traffic"]["used"], 2);
    assert_eq!(usage.body["services"]["weather"]["used"], 1);
    assert!(!usage.body.to_string().contains(REGION));
    assert!(!usage.body.to_string().contains("closure"));
    let receipts = "SELECT count(*) FROM velox.condition_receipts";
    assert_eq!(
        sqlx::query_scalar::<_, i64>(receipts)
            .fetch_one(&db)
            .await
            .unwrap(),
        3
    );
    sqlx::query("DELETE FROM velox.devices WHERE driver=$1")
        .bind(owner)
        .execute(&db)
        .await
        .unwrap();
    assert_eq!(post(payload("weather")).await.status, 401);
    assert_eq!(
        sqlx::query_scalar::<_, i64>(receipts)
            .fetch_one(&db)
            .await
            .unwrap(),
        0
    );
    drop(api);
    release(&db, writer, refresh_db).await;
    release(&db, reader, api_db).await;
}
