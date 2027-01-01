use axum::{
    Json, Router,
    extract::{DefaultBodyLimit, Path, Request, State},
    http::{HeaderMap, HeaderValue, Method, StatusCode, header},
    middleware::{self, Next},
    response::{IntoResponse, Response},
    routing::{delete, get, post},
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use sqlx::{
    ConnectOptions, PgPool, Postgres, Transaction,
    postgres::{PgConnectOptions, PgPoolOptions, PgSslMode},
};
use std::{env, net::IpAddr, str::FromStr, time::Duration};
use tower_http::cors::CorsLayer;
use uuid::Uuid;

mod account;
mod admin;
mod auth;
mod conditions;
mod passenger;
mod sync;
mod usage;

#[derive(Clone)]
struct App {
    feeds: conditions::Catalog,
    db: PgPool,
    auth: auth::Supabase,
    origin: HeaderValue,
    admin_origin: Option<HeaderValue>,
    vercel: bool,
}

#[derive(Debug, Clone, Copy, PartialEq)]
enum Failure {
    Invalid,
    Unauthorized,
    Forbidden,
    Gone,
    Conflict,
    Limited,
    DailyWriteLimit(DateTime<Utc>),
    Unavailable,
}
type Result<T> = std::result::Result<T, Failure>;
type Tx<'a> = Transaction<'a, Postgres>;

impl From<sqlx::Error> for Failure {
    fn from(err: sqlx::Error) -> Self {
        match err {
            sqlx::Error::RowNotFound => Self::Gone,
            sqlx::Error::Database(ref e) if e.is_unique_violation() => Self::Conflict,
            sqlx::Error::Database(ref e) if e.is_foreign_key_violation() => Self::Gone,
            _ => Self::Unavailable,
        }
    }
}
impl IntoResponse for Failure {
    fn into_response(self) -> Response {
        use Failure::*;
        match self {
            Invalid => StatusCode::BAD_REQUEST,
            Unauthorized => StatusCode::UNAUTHORIZED,
            Forbidden => StatusCode::FORBIDDEN,
            Gone => StatusCode::GONE,
            Conflict => StatusCode::CONFLICT,
            Limited => StatusCode::TOO_MANY_REQUESTS,
            DailyWriteLimit(reset) => {
                let date = reset.format("%a, %d %b %Y %H:%M:%S GMT").to_string();
                return (StatusCode::TOO_MANY_REQUESTS, [(header::RETRY_AFTER, date)])
                    .into_response();
            }
            Unavailable => StatusCode::SERVICE_UNAVAILABLE,
        }
        .into_response()
    }
}
fn secret() -> String {
    URL_SAFE_NO_PAD.encode(rand::random::<[u8; 32]>())
}
fn hash(text: &str) -> Vec<u8> {
    Sha256::digest(text.as_bytes()).to_vec()
}
fn safe_id(s: &str) -> bool {
    s.bytes()
        .all(|c| c.is_ascii_alphanumeric() || matches!(c, b'-' | b'_'))
}
fn token(s: &str) -> Result<Vec<u8>> {
    if !(22..=128).contains(&s.len()) || !safe_id(s) {
        return Err(Failure::Invalid);
    }
    Ok(hash(s))
}
fn clean(s: &str, n: usize) -> bool {
    !s.is_empty()
        && s.trim() == s
        && s.chars().count() <= n
        && !s
            .chars()
            .any(|c| c.is_control() || matches!(c,'\u{202a}'..='\u{202e}'|'\u{2066}'..='\u{2069}'))
}

// Reserve one unit, including under concurrent serverless invocations.
async fn reserve(tx: &mut Tx<'_>, subject: &str, max: i32, daily: bool) -> Result<()> {
    let ok = sqlx::query(
        "INSERT INTO velox.counters(subject,resets_at,used)
        SELECT $1, CASE WHEN $2 THEN date_trunc('day',now(),'UTC') + interval '24 hours'
                        ELSE date_trunc('minute',now()) + interval '1 minute' END, 1 WHERE $3>0
        ON CONFLICT (subject,resets_at) DO UPDATE SET used=velox.counters.used+1
        WHERE velox.counters.used<$3",
    )
    .bind(hash(subject))
    .bind(daily)
    .bind(max)
    .execute(&mut **tx)
    .await?;
    if ok.rows_affected() == 0 {
        return Err(Failure::Limited);
    }
    Ok(())
}

async fn gate(State(app): State<App>, req: Request, next: Next) -> Result<Response> {
    // These integrations put one-use references in paths. Keep issuance and
    // redemption off until the hosting gateway and cookie policy are qualified.
    let path = req.uri().path();
    if app.vercel
        && (path.starts_with("/v1/auth/pairing") || path.starts_with("/v1/passenger/"))
        && env::var("VELOX_INVITATIONS").as_deref() != Ok("enabled")
    {
        return Err(Failure::Unavailable);
    }
    let headers = req.headers();
    let staff = req.uri().path().starts_with("/v1/admin/");
    let expected = if staff {
        if headers
            .get("sec-fetch-site")
            .is_some_and(|v| v != "same-origin" && v != "none")
            || (req.method() == Method::POST && !headers.contains_key(header::ORIGIN))
        {
            return Err(Failure::Forbidden);
        }
        app.admin_origin.as_ref().ok_or(Failure::Forbidden)?
    } else {
        &app.origin
    };
    if headers.get_all(header::ORIGIN).iter().count() > 1
        || headers.get(header::ORIGIN).is_some_and(|v| v != expected)
    {
        return Err(Failure::Forbidden);
    }
    if req.uri().query().is_some() || req.uri().path().contains('%') || req.method() == Method::HEAD
    {
        return Err(Failure::Invalid);
    }
    if req.method() == Method::POST {
        let route = req
            .extensions()
            .get::<axum::extract::MatchedPath>()
            .map(|p| p.as_str())
            .unwrap_or("");
        let guest = route.ends_with("/join") || route.starts_with("/v1/passenger/requests/");
        if guest && !headers.contains_key(header::ORIGIN) {
            return Err(Failure::Forbidden);
        }
        if route == "/v1/admin/login"
            || route == "/v1/auth/pairing"
            || route == "/v1/devices"
            || route.ends_with("/approve")
            || route.ends_with("/join")
        {
            // Only the Vercel edge supplies this header. Never trust direct X-Forwarded-For.
            let ip = if app.vercel {
                headers
                    .get("x-vercel-forwarded-for")
                    .and_then(|x| x.to_str().ok())
                    .and_then(|x| x.parse::<IpAddr>().ok())
                    .ok_or(Failure::Unavailable)?
            } else {
                IpAddr::from([127, 0, 0, 1])
            };
            let mut tx = app.db.begin().await?;
            if staff {
                reserve(&mut tx, &format!("staff-login:{ip}"), 8, false).await?;
            } else {
                reserve(&mut tx, &format!("enroll:{ip}"), 30, false).await?;
            }
            tx.commit().await?;
        }
    }
    Ok(next.run(req).await)
}

// Replace framework errors too. Neither invalid payloads nor path tokens reach logs.
async fn respond(req: Request, next: Next) -> Response {
    let staff = req.uri().path().starts_with("/v1/admin/");
    let id = Uuid::new_v4().to_string();
    let start = std::time::Instant::now();
    let mut res = tokio::time::timeout(Duration::from_secs(9), next.run(req))
        .await
        .unwrap_or_else(|_| Failure::Unavailable.into_response());
    let status = res.status();
    if status.is_client_error() || status.is_server_error() {
        let code = match status.as_u16() {
            401 => "unauthorized",
            403 => "forbidden",
            404 => "not_found",
            405 => "method_not_allowed",
            409 => "conflict",
            410 => "expired_or_used",
            413 => "payload_too_large",
            429 => "rate_limited",
            500..=599 => "service_unavailable",
            _ => "invalid_request",
        };
        let retry = res.headers_mut().remove(header::RETRY_AFTER);
        res = (status, Json(json!({"code":code,"correlationId":id}))).into_response();
        if status == StatusCode::TOO_MANY_REQUESTS
            && let Some(retry) = retry
        {
            res.headers_mut().insert(header::RETRY_AFTER, retry);
        }
    }
    res.headers_mut().insert(
        header::CACHE_CONTROL,
        HeaderValue::from_static(if staff {
            "private, no-store"
        } else {
            "no-store"
        }),
    );
    res.headers_mut()
        .insert("x-request-id", id.parse().unwrap());
    tracing::info!(correlation_id=%id,status=status.as_u16(),elapsed_ms=start.elapsed().as_millis() as u64);
    res
}

// Explicit operator switch. A missing or broken production setting must still fail startup.
fn maintenance() -> Router {
    Router::new()
        .route(
            "/health",
            get(|| async { Json(json!({"status":"maintenance"})) }),
        )
        .fallback(|| async { Failure::Unavailable })
        .layer(middleware::from_fn(respond))
}

async fn ready(State(app): State<App>) -> Result<Json<Value>> {
    let ok = sqlx::query_scalar::<_, bool>(
        "SELECT rolname = 'velox_api' AND NOT (rolsuper OR rolbypassrls OR rolcreatedb OR rolcreaterole)
         AND has_table_privilege(current_user, 'velox.devices', 'SELECT')
         FROM pg_roles WHERE rolname = current_user",
    )
    .fetch_one(&app.db)
    .await?;
    if !ok {
        return Err(Failure::Unavailable);
    }
    Ok(Json(json!({"status":"ready"})))
}

fn router(app: App) -> Router {
    let cors = CorsLayer::new()
        .allow_origin(app.origin.clone())
        .allow_credentials(true)
        .allow_methods([Method::GET, Method::POST, Method::DELETE])
        .allow_headers([header::CONTENT_TYPE, header::AUTHORIZATION]);
    Router::new()
        .route("/health", get(|| async { Json(json!({"status":"ok"})) }))
        .route("/ready", get(ready))
        .merge(auth::routes())
        .merge(account::routes())
        .route(
            "/v1/conditions",
            post(conditions::lookup).layer(DefaultBodyLimit::max(1024)),
        )
        .merge(passenger::routes())
        .merge(sync::routes())
        .route("/v1/usage", get(usage::own))
        .layer(DefaultBodyLimit::max(128 * 1024))
        .layer(middleware::from_fn_with_state(app.clone(), gate))
        .layer(middleware::from_fn(respond))
        .layer(cors)
        .merge(
            admin::routes()
                .layer(DefaultBodyLimit::max(8192))
                .layer(middleware::from_fn_with_state(app.clone(), gate))
                .layer(middleware::from_fn(respond)),
        )
        .with_state(app)
}

fn origin(key: &str) -> std::result::Result<String, vercel_runtime::Error> {
    let value = env::var(key)?;
    let url = reqwest::Url::parse(&value).map_err(|_| "Invalid HTTPS origin")?;
    if url.scheme() != "https" || url.origin().ascii_serialization() != value {
        return Err("Expected a canonical HTTPS origin without a trailing slash".into());
    }
    Ok(value)
}
async fn migrate(db: &PgPool) -> std::result::Result<(), vercel_runtime::Error> {
    // A role named velox would otherwise change the default schema after the
    // first migration and create a second SQLx history on the next run.
    let mut connection = db.acquire().await?;
    sqlx::query("SET search_path TO public")
        .execute(&mut *connection)
        .await?;
    sqlx::migrate!().run(&mut *connection).await?;
    Ok(())
}

async fn serve_vercel(app: Router) -> std::result::Result<(), vercel_runtime::Error> {
    if env::args().nth(1).as_deref() == Some("check-hosting") {
        use tower::ServiceExt;
        let path = match env::var("VELOX_EXPECTED_MODE")?.as_str() {
            "maintenance" => "/health",
            "connected" => "/ready",
            _ => return Err("Invalid deployment mode".into()),
        };
        let response = app
            .oneshot(Request::get(path).body(axum::body::Body::empty())?)
            .await?;
        if response.status() != StatusCode::OK {
            return Err("API preflight failed".into());
        }
        return Ok(());
    }
    vercel_runtime::run(
        tower::ServiceBuilder::new()
            .layer(vercel_runtime::axum::VercelLayer::new())
            .service(app),
    )
    .await
}

#[tokio::main]
async fn main() -> std::result::Result<(), vercel_runtime::Error> {
    tracing_subscriber::fmt()
        .with_max_level(tracing::Level::INFO)
        .without_time()
        .with_target(false)
        .init();
    let vercel = env::var("VERCEL").as_deref() == Ok("1");
    if !vercel && env::args().nth(1).as_deref() == Some("check-hosting") {
        return Err("Missing Vercel environment".into());
    }
    if vercel && env::var("VELOX_MAINTENANCE").as_deref() == Ok("1") {
        return serve_vercel(maintenance()).await;
    }
    let mut settings = PgConnectOptions::from_str(&env::var("DATABASE_URL")?)
        .map_err(|_| "Invalid PostgreSQL configuration")?
        .statement_cache_capacity(0)
        .disable_statement_logging();
    if vercel || !matches!(settings.get_host(), "127.0.0.1" | "localhost" | "::1") {
        settings = settings.ssl_mode(PgSslMode::VerifyFull);
    }
    let db = PgPoolOptions::new()
        .max_connections(4)
        .acquire_timeout(Duration::from_secs(3))
        .idle_timeout(Duration::from_secs(30))
        .connect_lazy_with(settings);
    if env::args().nth(1).as_deref() == Some("migrate") {
        migrate(&db).await?;
        return Ok(());
    }
    if env::args().nth(1).as_deref() == Some("cleanup") {
        sqlx::raw_sql(include_str!("../maintenance/cleanup.sql"))
            .execute(&db)
            .await?;
        return Ok(());
    }
    if env::args().nth(1).as_deref() == Some("erase-accounts") {
        return account::erase_pending(
            &db,
            &origin("SUPABASE_URL")?,
            &env::var("SUPABASE_SECRET_KEY")?,
        )
        .await;
    }
    let feeds = conditions::catalog(include_str!("../conditions/catalog.json"));
    if env::args().nth(1).as_deref() == Some("refresh-conditions") {
        return conditions::refresh(&db, &feeds?).await;
    }
    let public = origin("SITE_ORIGIN")?;
    let staff = env::var_os("ADMIN_ORIGIN")
        .filter(|v| !v.is_empty())
        .map(|_| origin("ADMIN_ORIGIN"))
        .transpose()?;
    if staff.as_ref() == Some(&public) {
        return Err("A separate staff origin is required".into());
    }
    let app = router(App {
        feeds: feeds.unwrap_or_default(),
        db,
        admin_origin: staff.map(|v| v.parse()).transpose()?,
        vercel,
        origin: public.parse()?,
        auth: auth::Supabase::new(
            origin("SUPABASE_URL")?,
            env::var("SUPABASE_PUBLISHABLE_KEY")?,
        )?,
    });
    if vercel {
        return serve_vercel(app).await;
    }
    let listener = tokio::net::TcpListener::bind((
        "127.0.0.1",
        env::var("PORT").unwrap_or("3100".into()).parse::<u16>()?,
    ))
    .await?;
    axum::serve(listener, app).await?;
    Ok(())
}
#[cfg(test)]
mod tests;
#[cfg(all(test, feature = "postgres-tests"))]
mod tests_admin;
