use super::*;
use axum::{
    Form,
    response::{Html, Redirect},
};

const LOGIN_COOKIE: &str = "__Host-velox_login";
const STAFF_COOKIE: &str = "__Host-velox_staff";
fn cookie(name: &str, value: &str, ttl: i64) -> HeaderValue {
    format!("{name}={value}; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age={ttl}")
        .parse()
        .unwrap()
}

fn value<'a>(headers: &'a HeaderMap, key: &str) -> Result<&'a str> {
    let mut cookies = headers
        .get_all(header::COOKIE)
        .iter()
        .filter_map(|v| v.to_str().ok())
        .flat_map(|s| s.split(';'))
        .filter_map(|part| part.trim().split_once('='))
        .filter(|(name, _)| *name == key)
        .map(|(_, value)| value);
    match (cookies.next(), cookies.next()) {
        (Some(token), None) if token.len() == 43 && safe_id(token) => Ok(token),
        _ => Err(Failure::Unauthorized),
    }
}

pub(super) async fn login() -> impl IntoResponse {
    let csrf = secret();
    (
        [
            (header::SET_COOKIE, cookie(LOGIN_COOKIE, &csrf, 300)),
            (
                header::CONTENT_SECURITY_POLICY,
                HeaderValue::from_static(
                    "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'",
                ),
            ),
            (
                header::REFERRER_POLICY,
                HeaderValue::from_static("strict-origin"),
            ),
        ],
        Html(include_str!("login.html").replace("{{token}}", &csrf)),
    )
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(super) struct Credentials {
    email: String,
    password: String,
    code: String,
    csrf: String,
}

pub(super) async fn sign_in(
    State(app): State<App>,
    headers: HeaderMap,
    Form(form): Form<Credentials>,
) -> Result<Response> {
    if value(&headers, LOGIN_COOKIE)? != form.csrf {
        return Err(Failure::Forbidden);
    }
    if !clean(&form.email, 254)
        || !(1..=1024).contains(&form.password.len())
        || form.code.len() != 6
        || !form.code.bytes().all(|b| b.is_ascii_digit())
    {
        return Err(Failure::Invalid);
    }
    let (actor, exp, grant) = app
        .auth
        .staff(&app.db, &form.email, &form.password, &form.code)
        .await?;
    let ttl = 600.min(exp - Utc::now().timestamp());
    if ttl < 1 {
        return Err(Failure::Unauthorized);
    }
    let token = secret();
    let mut tx = app.db.begin().await?;
    // Insert provisionally so the foreign key acquires its staff lock before the
    // policy lock, in the same order as changed_staff. No cookie leaves this
    // transaction until the original grant has been checked under that lock.
    let result = sqlx::query(
        "INSERT INTO velox.staff_sessions(token,actor,csrf,expires_at)
        SELECT $1,id,$2,to_timestamp($3) FROM velox.staff WHERE id=$4 AND grant_id=$5",
    )
    .bind(hash(&token))
    .bind(secret())
    .bind((Utc::now().timestamp() + ttl).min(exp) as f64)
    .bind(actor)
    .bind(grant)
    .execute(&mut *tx)
    .await
    .map_err(|err| match Failure::from(err) {
        Failure::Gone => Failure::Unauthorized,
        failure => failure,
    })?;
    if result.rows_affected() != 1 {
        return Err(Failure::Unauthorized);
    }
    sqlx::query("SELECT revision FROM velox.policy_version FOR SHARE")
        .fetch_one(&mut *tx)
        .await?;
    let current: Option<Uuid> = sqlx::query_scalar("SELECT grant_id FROM velox.staff WHERE id=$1")
        .bind(actor)
        .fetch_optional(&mut *tx)
        .await?;
    if current != Some(grant) || exp <= Utc::now().timestamp() {
        return Err(Failure::Unauthorized);
    }
    tx.commit().await?;
    let mut response = Redirect::to("/admin/").into_response();
    response
        .headers_mut()
        .append(header::SET_COOKIE, cookie(STAFF_COOKIE, &token, ttl));
    response
        .headers_mut()
        .append(header::SET_COOKIE, cookie(LOGIN_COOKIE, "", 0));
    Ok(response)
}

#[derive(sqlx::FromRow)]
pub(super) struct Staff {
    pub token: Vec<u8>,
    pub actor: Uuid,
    pub services: bool,
    pub releases: bool,
    pub csrf: String,
    pub expires_at: DateTime<Utc>,
    pub revision: i32,
}

pub(super) async fn authorize<'a>(
    app: &'a App,
    headers: &HeaderMap,
    write: bool,
    commit: bool,
) -> Result<(Tx<'a>, Staff)> {
    let token = hash(value(headers, STAFF_COOKIE)?);
    let mut tx = app.db.begin().await?;
    if commit {
        sqlx::query("SELECT revision FROM velox.policy_version FOR UPDATE")
            .fetch_one(&mut *tx)
            .await?;
    }
    let user:Staff=sqlx::query_as("SELECT s.*,r.services,r.releases,p.revision
        FROM velox.staff_sessions s JOIN velox.staff r ON r.id=s.actor CROSS JOIN velox.policy_version p
        WHERE s.token=$1 AND s.expires_at>clock_timestamp() FOR SHARE OF p")
        .bind(token).fetch_optional(&mut *tx).await?.ok_or(Failure::Unauthorized)?;
    if write
        && (headers.get_all("x-csrf-token").iter().count() != 1
            || headers.get("x-csrf-token").and_then(|v| v.to_str().ok()) != Some(&user.csrf))
    {
        return Err(Failure::Forbidden);
    }
    Ok((tx, user))
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(super) struct Empty {}
pub(super) async fn logout(
    State(app): State<App>,
    headers: HeaderMap,
    Json(_): Json<Empty>,
) -> Result<impl IntoResponse> {
    let (mut tx, user) = authorize(&app, &headers, true, true).await?;
    sqlx::query("DELETE FROM velox.staff_sessions WHERE token=$1")
        .bind(user.token)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok((
        [(header::SET_COOKIE, cookie(STAFF_COOKIE, "", 0))],
        Json(json!({"signedOut":true})),
    ))
}
