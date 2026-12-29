use super::*;
mod policy;
mod session;
use policy::{Proposal, apply, scope};
use session::{Staff, authorize};

pub fn routes() -> Router<App> {
    Router::new()
        .route(
            "/v1/admin/login",
            get(session::login).post(session::sign_in),
        )
        .route("/v1/admin/logout", post(session::logout))
        .route("/v1/admin/snapshot", get(snapshot))
        .route("/v1/admin/accounts/lookup", post(lookup))
        .route("/v1/admin/preview", post(preview))
        .route("/v1/admin/commit", post(commit))
}

async fn snapshot(State(app): State<App>, headers: HeaderMap) -> Result<Json<Value>> {
    let (mut tx, user) = authorize(&app, &headers, false, false).await?;
    let response = projection(&mut tx, &user).await?;
    tx.commit().await?;
    Ok(Json(response))
}

async fn count(tx: &mut Tx<'_>) -> Result<i64> {
    Ok(sqlx::query_scalar("SELECT count(*) FROM velox.accounts")
        .fetch_one(&mut **tx)
        .await?)
}

async fn projection(tx: &mut Tx<'_>, user: &Staff) -> Result<Value> {
    let now = Utc::now();
    let (daily, monthly) = usage::resets(now);
    let mut roles = vec![];
    let mut services = Value::Null;
    let mut releases = Value::Null;
    if user.services {
        roles.push("services");
        services = json!({"policies":usage::policies(tx).await?,"dailyReset":daily,"monthlyReset":monthly,
            "accounts":count(tx).await?});
    }
    if user.releases {
        roles.push("releases");
        releases=Value::Array(sqlx::query_scalar(
            "SELECT jsonb_build_object('channel',channel,'version',version,'minAndroid',min_android,
             'percent',percent,'paused',paused) FROM velox.channels ORDER BY channel DESC")
            .fetch_all(&mut **tx).await?);
    }
    let audit: Vec<Value> = sqlx::query_scalar(
        r#"SELECT jsonb_build_object('operationId',operation,'actor',actor,
        'time',to_char(changed_at AT TIME ZONE 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
        'service',service,'account',account,'reason',reason,'before',prior,'after',proposed)
        FROM velox.audit WHERE changed_at>now()-interval '180 days'
        AND CASE WHEN service='release' THEN $1 ELSE $2 END ORDER BY changed_at DESC LIMIT 100"#,
    )
    .bind(user.releases)
    .bind(user.services)
    .fetch_all(&mut **tx)
    .await?;
    Ok(
        json!({"actor":user.actor,"assurance":"aal2","expiresAt":user.expires_at,"asOf":now,
        "csrf":user.csrf,"revision":user.revision,"permissions":roles,"services":services,
        "releases":releases,"audit":audit}),
    )
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Lookup {
    id: Uuid,
}
async fn account(tx: &mut Tx<'_>, id: Uuid) -> Result<()> {
    sqlx::query("SELECT id FROM velox.accounts WHERE id=$1")
        .bind(id)
        .fetch_one(&mut **tx)
        .await?;
    Ok(())
}
async fn lookup(
    State(app): State<App>,
    headers: HeaderMap,
    Json(input): Json<Lookup>,
) -> Result<Json<Value>> {
    let (mut tx, user) = authorize(&app, &headers, true, false).await?;
    if !user.services {
        return Err(Failure::Forbidden);
    }
    account(&mut tx, input.id).await?;
    let usage = usage::usage(&mut tx, input.id, Utc::now()).await?;
    tx.commit().await?;
    Ok(Json(
        json!({"id":input.id,"revision":user.revision,"usage":usage}),
    ))
}

async fn preview(
    State(app): State<App>,
    headers: HeaderMap,
    Json(input): Json<Proposal>,
) -> Result<Json<Value>> {
    let (mut tx, user) = authorize(&app, &headers, true, false).await?;
    let mut review = scope(&mut tx, &user, &input).await?;
    let id = Uuid::new_v4();
    let now = Utc::now();
    let expiry = (now + chrono::Duration::seconds(60)).min(user.expires_at);
    sqlx::query(
        "INSERT INTO velox.reviews(id,session,operation,proposal,scope,expires_at)
        VALUES($1,$2,$3,$4,$5,$6)",
    )
    .bind(id)
    .bind(user.token)
    .bind(input.operation_id)
    .bind(json!(input))
    .bind(&review)
    .bind(expiry)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    review["reviewId"] = json!(id);
    review["expiresAt"] = json!(expiry);
    review["time"] = json!(now);
    Ok(Json(review))
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
struct Commit {
    operation_id: Uuid,
    revision: i32,
    review_id: Uuid,
}
async fn commit(
    State(app): State<App>,
    headers: HeaderMap,
    Json(input): Json<Commit>,
) -> Result<Json<Value>> {
    let (mut tx, mut user) = authorize(&app, &headers, true, true).await?;
    if user.revision != input.revision {
        return Err(Failure::Conflict);
    }
    let (proposal, review): (Value, Value) = sqlx::query_as(
        "DELETE FROM velox.reviews WHERE id=$1 AND session=$2 AND operation=$3
         AND expires_at>clock_timestamp() RETURNING proposal,scope",
    )
    .bind(input.review_id)
    .bind(&user.token)
    .bind(input.operation_id)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or(Failure::Conflict)?;
    let proposal: Proposal = serde_json::from_value(proposal).map_err(|_| Failure::Conflict)?;
    if proposal.operation_id != input.operation_id
        || scope(&mut tx, &user, &proposal).await? != review
    {
        return Err(Failure::Conflict);
    }
    apply(&mut tx, &proposal.action).await?;
    let account: Option<Uuid> =
        serde_json::from_value(review["account"].clone()).map_err(|_| Failure::Conflict)?;
    sqlx::query(
        "INSERT INTO velox.audit(operation,actor,reason,service,account,prior,proposed)
        VALUES($1,$2,$3,$4,$5,$6,$7)",
    )
    .bind(input.operation_id)
    .bind(user.actor.to_string())
    .bind(proposal.reason)
    .bind(review["service"].as_str().ok_or(Failure::Invalid)?)
    .bind(account)
    .bind(&review["before"])
    .bind(&review["after"])
    .execute(&mut *tx)
    .await?;
    user.revision = sqlx::query_scalar(
        "UPDATE velox.policy_version SET revision=revision+1 RETURNING revision",
    )
    .fetch_one(&mut *tx)
    .await?;
    let response = projection(&mut tx, &user).await?;
    tx.commit().await?;
    Ok(Json(response))
}
