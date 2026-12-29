use super::*;

pub fn routes() -> Router<App> {
    Router::new()
        .route("/v1/auth/pairing", post(issue))
        .route("/v1/auth/pairing/{token}", get(inspect))
        .route("/v1/auth/pairing/{token}/approve", post(approve))
        .route("/v1/auth/pairing/{token}/exchange", post(exchange))
        .route("/v1/devices", get(list).post(register))
        .route("/v1/devices/{id}", delete(revoke))
}

#[derive(Clone)]
pub struct Supabase {
    client: reqwest::Client,
    origin: String,
    key: String,
}

pub fn bearer(headers: &HeaderMap) -> Result<&str> {
    if headers.get_all(header::AUTHORIZATION).iter().count() != 1 {
        return Err(Failure::Unauthorized);
    }
    headers
        .get(header::AUTHORIZATION)
        .and_then(|s| s.to_str().ok())
        .and_then(|s| s.strip_prefix("Bearer "))
        .filter(|s| s.len() <= 8192)
        .ok_or(Failure::Unauthorized)
}

#[derive(Deserialize)]
struct Claims {
    sub: Uuid,
    iss: String,
    exp: i64,
    role: String,
    aud: String,
    session_id: Uuid,
    aal: Option<String>,
    amr: Option<Vec<Value>>,
}
#[derive(Deserialize)]
struct User {
    id: Uuid,
    aud: String,
    role: String,
    email_confirmed_at: DateTime<Utc>,
    email: Option<String>,
    is_anonymous: bool,
}

const FORWARD_SKEW_SECONDS: i64 = 5;

fn recent_otp(methods: &[Value], now: i64) -> bool {
    methods.iter().any(|method| {
        method["method"] == "otp"
            && method["timestamp"]
                .as_i64()
                .is_some_and(|at| (now - 600..=now + FORWARD_SKEW_SECONDS).contains(&at))
    })
}

#[test]
fn owner_actions_require_recent_otp_proof() {
    let valid = json!({"method":"otp","timestamp":500});
    let refresh = json!({"method":"token_refresh","timestamp":1100});
    assert!(recent_otp(&[valid.clone(), refresh.clone()], 1100));
    assert!(!recent_otp(&[valid.clone(), refresh], 1101));
    assert!(recent_otp(std::slice::from_ref(&valid), 495));
    assert!(!recent_otp(&[valid], 494));
    assert!(!recent_otp(&[], 1000));
}

impl Supabase {
    pub fn new(origin: String, key: String) -> std::result::Result<Self, vercel_runtime::Error> {
        if !key.starts_with("sb_publishable_") {
            return Err("A Supabase publishable key is required".into());
        }
        Ok(Self {
            origin,
            key,
            client: reqwest::Client::builder()
                .timeout(Duration::from_secs(4))
                .redirect(reqwest::redirect::Policy::none())
                .build()?,
        })
    }
    pub async fn driver(&self, headers: &HeaderMap) -> Result<Uuid> {
        Ok(self.verify(bearer(headers)?).await?.0.sub)
    }
    pub async fn owner(&self, headers: &HeaderMap) -> Result<(Uuid, Uuid, String)> {
        if !headers.contains_key(header::ORIGIN) {
            return Err(Failure::Forbidden);
        }
        let (claims, user) = self.verify(bearer(headers)?).await?;
        if !recent_otp(
            claims.amr.as_deref().unwrap_or_default(),
            Utc::now().timestamp(),
        ) {
            return Err(Failure::Forbidden);
        }
        Ok((
            claims.sub,
            claims.session_id,
            user.email
                .filter(|v| clean(v, 320))
                .ok_or(Failure::Unauthorized)?,
        ))
    }
    async fn verify(&self, access: &str) -> Result<(Claims, User)> {
        let mut parts = access.split('.');
        let (Some(h), Some(p), Some(sig), None) =
            (parts.next(), parts.next(), parts.next(), parts.next())
        else {
            return Err(Failure::Unauthorized);
        };
        if [h, p, sig].iter().any(|s| s.is_empty() || !safe_id(s)) {
            return Err(Failure::Unauthorized);
        }
        // Claims restrict what we forward. Authentication requires the project to verify
        // this exact bearer online, including the active Supabase session.
        let claims: Claims = serde_json::from_slice(
            &URL_SAFE_NO_PAD
                .decode(p)
                .map_err(|_| Failure::Unauthorized)?,
        )
        .map_err(|_| Failure::Unauthorized)?;
        if claims.iss != format!("{}/auth/v1", self.origin)
            || claims.aud != "authenticated"
            || claims.role != "authenticated"
            || claims.session_id.is_nil()
            || claims.exp <= Utc::now().timestamp()
        {
            return Err(Failure::Unauthorized);
        }
        let response = self
            .client
            .get(format!("{}/auth/v1/user", self.origin))
            .header("apikey", &self.key)
            .bearer_auth(access)
            .send()
            .await
            .map_err(|_| Failure::Unavailable)?;
        match response.status().as_u16() {
            200 => (),
            401 | 403 => return Err(Failure::Unauthorized),
            429 => return Err(Failure::Limited),
            _ => return Err(Failure::Unavailable),
        }
        let user: User = response.json().await.map_err(|_| Failure::Unauthorized)?;
        if user.id != claims.sub
            || user.is_anonymous
            || user.role != claims.role
            || user.aud != claims.aud
            || user.email_confirmed_at
                > Utc::now() + chrono::TimeDelta::seconds(FORWARD_SKEW_SECONDS)
            || claims.exp <= Utc::now().timestamp()
        {
            return Err(Failure::Unauthorized);
        }
        Ok((claims, user))
    }
}

pub async fn require_active(tx: &mut Tx<'_>, id: Uuid) -> Result<()> {
    if !sqlx::query_scalar::<_, bool>("SELECT EXISTS(SELECT 1 FROM velox.accounts WHERE id=$1)")
        .bind(id)
        .fetch_one(&mut **tx)
        .await?
    {
        return Err(Failure::Unauthorized);
    }
    Ok(())
}

async fn active(app: &App, headers: &HeaderMap) -> Result<Uuid> {
    let id = app.auth.driver(headers).await?;
    let mut tx = app.db.begin().await?;
    require_active(&mut tx, id).await?;
    tx.commit().await?;
    Ok(id)
}

fn panel_credential(headers: &HeaderMap) -> Result<Vec<u8>> {
    if headers.contains_key(header::ORIGIN) {
        return Err(Failure::Forbidden);
    }
    let access = bearer(headers)?;
    if !access
        .strip_prefix("vpx_")
        .is_some_and(|id| id.len() == 43 && safe_id(id))
    {
        return Err(Failure::Unauthorized);
    }
    Ok(hash(access))
}

// Parse transport credentials before borrowing a connection. Keep the device
// lock until the caller commits so that revocation orders all panel operations.
pub async fn device(app: &App, headers: &HeaderMap) -> Result<(Tx<'static>, Uuid, Uuid)> {
    let digest = panel_credential(headers)?;
    let mut tx = app.db.begin().await?;
    let (id, driver) = sqlx::query_as(
        "SELECT d.id,d.driver FROM velox.devices d JOIN velox.accounts a ON a.id=d.driver
         WHERE d.credential=$1 AND d.expires_at>clock_timestamp() FOR SHARE OF d",
    )
    .bind(digest)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or(Failure::Unauthorized)?;
    Ok((tx, id, driver))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Panel {
    panel_name: String,
}
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Proof {
    proof: String,
}

async fn issue(State(app): State<App>, Json(input): Json<Panel>) -> Result<impl IntoResponse> {
    if !clean(&input.panel_name, 64) {
        return Err(Failure::Invalid);
    }
    let invitation = secret();
    let proof = secret();
    let expiry: DateTime<Utc> = sqlx::query_scalar(
        "INSERT INTO velox.pairings(token,proof,name) VALUES($1,$2,$3) RETURNING expires_at",
    )
    .bind(hash(&invitation))
    .bind(hash(&proof))
    .bind(input.panel_name)
    .fetch_one(&app.db)
    .await?;
    Ok((
        StatusCode::CREATED,
        Json(json!({"token":invitation,"proof":proof,"expiresAt":expiry})),
    ))
}
async fn inspect(
    State(app): State<App>,
    Path(raw): Path<String>,
    headers: HeaderMap,
) -> Result<Json<Value>> {
    let token = token(&raw)?;
    active(&app, &headers).await?;
    let (name, expiry): (String, DateTime<Utc>) = sqlx::query_as(
        "SELECT name,expires_at FROM velox.pairings
        WHERE token=$1 AND driver IS NULL AND expires_at>clock_timestamp()",
    )
    .bind(token)
    .fetch_one(&app.db)
    .await?;
    Ok(Json(json!({"panelName":name,"expiresAt":expiry})))
}
async fn approve(
    State(app): State<App>,
    Path(raw): Path<String>,
    headers: HeaderMap,
) -> Result<StatusCode> {
    let token = token(&raw)?;
    let driver = active(&app, &headers).await?;
    sqlx::query(
        "UPDATE velox.pairings SET driver=$2 WHERE token=$1 AND driver IS NULL
        AND expires_at>clock_timestamp() RETURNING 1",
    )
    .bind(token)
    .bind(driver)
    .fetch_one(&app.db)
    .await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn new_device(tx: &mut Tx<'_>, driver: Uuid, name: String) -> Result<Json<Value>> {
    require_active(tx, driver).await?;
    reserve(tx, &format!("device:{driver}"), 10, false).await?;
    let access = format!("vpx_{}", secret());
    let (id, expiry): (Uuid, DateTime<Utc>) = sqlx::query_as(
        "INSERT INTO velox.devices(driver,name,credential)
        VALUES($1,$2,$3) RETURNING id,expires_at",
    )
    .bind(driver)
    .bind(name)
    .bind(hash(&access))
    .fetch_one(&mut **tx)
    .await?;
    Ok(Json(
        json!({"deviceId":id,"accessToken":access,"expiresAt":expiry}),
    ))
}
async fn exchange(
    State(app): State<App>,
    Path(raw): Path<String>,
    Json(input): Json<Proof>,
) -> Result<(StatusCode, Json<Value>)> {
    let pairing = token(&raw)?;
    let proof = token(&input.proof)?;
    let mut tx = app.db.begin().await?;
    let (driver, name): (Option<Uuid>, String) = sqlx::query_as(
        "SELECT driver,name FROM velox.pairings
        WHERE token=$1 AND proof=$2 AND expires_at>clock_timestamp() FOR UPDATE",
    )
    .bind(pairing)
    .bind(proof)
    .fetch_one(&mut *tx)
    .await?;
    let Some(driver) = driver else {
        return Ok((StatusCode::ACCEPTED, Json(json!({"status":"pending"}))));
    };
    let result = new_device(&mut tx, driver, name).await?;
    sqlx::query(
        "DELETE FROM velox.pairings WHERE token=$1 AND expires_at>clock_timestamp() RETURNING 1",
    )
    .bind(hash(&raw))
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((StatusCode::OK, result))
}
async fn register(
    State(app): State<App>,
    headers: HeaderMap,
    Json(input): Json<Panel>,
) -> Result<(StatusCode, Json<Value>)> {
    if headers.contains_key(header::ORIGIN) {
        return Err(Failure::Forbidden);
    }
    if !clean(&input.panel_name, 64) {
        return Err(Failure::Invalid);
    }
    let driver = active(&app, &headers).await?;
    let mut tx = app.db.begin().await?;
    let result = new_device(&mut tx, driver, input.panel_name).await?;
    tx.commit().await?;
    Ok((StatusCode::CREATED, result))
}
async fn list(State(app): State<App>, headers: HeaderMap) -> Result<Json<Value>> {
    let driver = active(&app, &headers).await?;
    let rows: Vec<(Uuid, String, DateTime<Utc>)> = sqlx::query_as(
        "SELECT id,name,expires_at FROM velox.devices
        WHERE driver=$1 AND expires_at>clock_timestamp() ORDER BY expires_at DESC",
    )
    .bind(driver)
    .fetch_all(&app.db)
    .await?;
    Ok(Json(
        json!({"devices":rows.into_iter().map(|(id,name,expiry)|json!({"deviceId":id,"panelName":name,"expiresAt":expiry})).collect::<Vec<_>>()}),
    ))
}
async fn revoke(
    State(app): State<App>,
    Path(id): Path<Uuid>,
    headers: HeaderMap,
) -> Result<StatusCode> {
    if bearer(&headers)?.starts_with("vpx_") {
        let digest = panel_credential(&headers)?;
        let removed = sqlx::query(
            "DELETE FROM velox.devices d USING velox.accounts a
             WHERE a.id=d.driver AND d.id=$1 AND d.credential=$2 AND d.expires_at>clock_timestamp()",
        ).bind(id).bind(digest).execute(&app.db).await?;
        if removed.rows_affected() != 1 {
            return Err(Failure::Unauthorized);
        }
    } else {
        let driver = active(&app, &headers).await?;
        sqlx::query("DELETE FROM velox.devices WHERE id=$1 AND driver=$2 RETURNING 1")
            .bind(id)
            .bind(driver)
            .fetch_one(&app.db)
            .await?;
    }
    Ok(StatusCode::NO_CONTENT)
}

// Staff sign-in is the only flow that can mint a staff cookie. Never persist an
// upstream password, TOTP, bearer or refresh token.
impl Supabase {
    async fn staff_post(&self, path: &str, access: Option<&str>, body: Value) -> Result<Value> {
        let mut request = self
            .client
            .post(format!("{}/auth/v1/{path}", self.origin))
            .header("apikey", &self.key)
            .json(&body);
        if let Some(jwt) = access {
            request = request.bearer_auth(jwt);
        }
        let response = request.send().await.map_err(|_| Failure::Unavailable)?;
        match response.status().as_u16() {
            200 => response.json().await.map_err(|_| Failure::Unauthorized),
            429 => Err(Failure::Limited),
            400..=499 => Err(Failure::Unauthorized),
            _ => Err(Failure::Unavailable),
        }
    }

    pub async fn staff(
        &self,
        db: &PgPool,
        email: &str,
        password: &str,
        code: &str,
    ) -> Result<(Uuid, i64, Uuid)> {
        let first = self
            .staff_post(
                "token?grant_type=password",
                None,
                json!({"email":email, "password":password}),
            )
            .await?;
        let actor: Uuid = first["user"]["id"]
            .as_str()
            .and_then(|value| value.parse().ok())
            .ok_or(Failure::Unauthorized)?;
        // Do not challenge or reveal factor enrollment for an ordinary driver.
        // This query releases its connection before any further provider calls.
        let grant: Uuid = sqlx::query_scalar("SELECT grant_id FROM velox.staff WHERE id=$1")
            .bind(actor)
            .fetch_optional(db)
            .await?
            .ok_or(Failure::Unauthorized)?;
        let initial = first["access_token"]
            .as_str()
            .ok_or(Failure::Unauthorized)?;
        let factor: Uuid = first["user"]["factors"]
            .as_array()
            .and_then(|items| {
                items
                    .iter()
                    .find(|f| f["factor_type"] == "totp" && f["status"] == "verified")
            })
            .and_then(|f| f["id"].as_str())
            .and_then(|id| id.parse().ok())
            .ok_or(Failure::Unauthorized)?;
        let challenge = self
            .staff_post(
                &format!("factors/{factor}/challenge"),
                Some(initial),
                json!({}),
            )
            .await?;
        let response = self.staff_post(&format!("factors/{factor}/verify"),Some(initial),
            json!({"challenge_id":challenge["id"].as_str().ok_or(Failure::Unauthorized)?, "code":code})).await?;
        let (claims, _) = self
            .verify(
                response["access_token"]
                    .as_str()
                    .ok_or(Failure::Unauthorized)?,
            )
            .await?;
        if claims.aal.as_deref() != Some("aal2") || actor != claims.sub {
            return Err(Failure::Unauthorized);
        }
        Ok((actor, claims.exp, grant))
    }
}
