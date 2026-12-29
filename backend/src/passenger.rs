use super::*;
use sqlx::types::Json as DbJson;
use std::collections::HashSet;

pub fn routes() -> Router<App> {
    Router::new()
        .route("/v1/passenger/sessions", post(start))
        .route("/v1/passenger/sessions/current", get(current))
        .route("/v1/passenger/sessions/{id}", get(status).delete(close))
        .route("/v1/passenger/sessions/{id}/invitations", post(invite))
        .route("/v1/passenger/sessions/{id}/guests/{guest}", post(admit))
        .route("/v1/passenger/sessions/{id}/songs/{song}", post(receipt))
        .route("/v1/passenger/invitations/{token}", get(inspect))
        .route("/v1/passenger/invitations/{token}/join", post(join))
        .route("/v1/passenger/requests/{request}", get(review))
        .route("/v1/passenger/requests/{request}/songs", post(request_song))
}

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
struct Track {
    id: String,
    title: String,
    artist: String,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Start {
    panel_name: String,
    tracks: Vec<Track>,
}
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Decision {
    status: String,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Add {
    id: Uuid,
    track_id: String,
}

fn label(id: Uuid) -> String {
    format!("Guest {}", &id.simple().to_string()[..6])
}
fn status_name(approved: bool) -> &'static str {
    if approved { "approved" } else { "pending" }
}
fn anonymous(headers: &HeaderMap) -> Result<()> {
    if headers.contains_key(header::AUTHORIZATION) {
        return Err(Failure::Forbidden);
    }
    Ok(())
}
fn binding(headers: &HeaderMap) -> Result<Vec<u8>> {
    anonymous(headers)?;
    let mut values = headers
        .get_all(header::COOKIE)
        .iter()
        .filter_map(|h| h.to_str().ok())
        .flat_map(|line| line.split(';'))
        .filter_map(|pair| pair.trim().strip_prefix("__Host-velox_guest="));
    match (values.next(), values.next()) {
        (Some(value), None) if value.len() == 43 && safe_id(value) => Ok(hash(value)),
        _ => Err(Failure::Gone),
    }
}
async fn start(
    State(app): State<App>,
    headers: HeaderMap,
    Json(input): Json<Start>,
) -> Result<impl IntoResponse> {
    let mut ids = HashSet::new();
    if !clean(&input.panel_name, 64)
        || !(1..=250).contains(&input.tracks.len())
        || input.tracks.iter().any(|t| {
            !safe_id(&t.id)
                || !(1..=64).contains(&t.id.len())
                || !ids.insert(&t.id)
                || !clean(&t.title, 160)
                || !clean(&t.artist, 160)
        })
    {
        return Err(Failure::Invalid);
    }
    let (mut tx, device, driver) = auth::device(&app, &headers).await?;
    usage::charge(&mut tx, driver, "passenger").await?;
    sqlx::query("DELETE FROM velox.sessions WHERE device=$1 AND expires_at<=clock_timestamp()")
        .bind(device)
        .execute(&mut *tx)
        .await?;
    let (id, expires): (Uuid, DateTime<Utc>) = sqlx::query_as(
        "INSERT INTO velox.sessions(device,name,tracks,expires_at)
        SELECT id,$2,$3,LEAST(expires_at,clock_timestamp()+interval '4 hours') FROM velox.devices
        WHERE id=$1 AND expires_at>clock_timestamp() RETURNING id,expires_at",
    )
    .bind(device)
    .bind(input.panel_name)
    .bind(DbJson(input.tracks))
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((
        StatusCode::CREATED,
        Json(json!({"sessionId":id,"expiresAt":expires})),
    ))
}
// A host may have lost the response to start(). Keep closure possible during a pause.
async fn current(State(app): State<App>, headers: HeaderMap) -> Result<Json<Value>> {
    let (mut tx, device, _) = auth::device(&app, &headers).await?;
    let (id, expires): (Uuid, DateTime<Utc>) = sqlx::query_as(
        "SELECT id,expires_at FROM velox.sessions
         WHERE device=$1 AND expires_at>clock_timestamp()",
    )
    .bind(device)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(Json(json!({"sessionId":id,"expiresAt":expires})))
}
async fn host(app: &App, headers: &HeaderMap, id: Uuid) -> Result<(Tx<'static>, DateTime<Utc>)> {
    let (mut tx, device, _) = auth::device(app, headers).await?;
    let expiry = sqlx::query_scalar(
        "SELECT expires_at FROM velox.sessions WHERE id=$1 AND device=$2
        AND expires_at>clock_timestamp() FOR SHARE",
    )
    .bind(id)
    .bind(device)
    .fetch_one(&mut *tx)
    .await?;
    Ok((tx, expiry))
}
async fn active(tx: &mut Tx<'_>) -> Result<()> {
    let paused: bool = sqlx::query_scalar("SELECT paused FROM velox.host_policy")
        .fetch_one(&mut **tx)
        .await?;
    if paused {
        return Err(Failure::Limited);
    }
    Ok(())
}
async fn close(
    State(app): State<App>,
    Path(id): Path<Uuid>,
    headers: HeaderMap,
) -> Result<StatusCode> {
    let (mut tx, device, _) = auth::device(&app, &headers).await?;
    sqlx::query("DELETE FROM velox.sessions WHERE id=$1 AND device=$2 RETURNING 1")
        .bind(id)
        .bind(device)
        .fetch_one(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
async fn invite(
    State(app): State<App>,
    Path(id): Path<Uuid>,
    headers: HeaderMap,
) -> Result<impl IntoResponse> {
    let (mut tx, expiry) = host(&app, &headers, id).await?;
    active(&mut tx).await?;
    reserve(&mut tx, &format!("invite:{id}"), 12, false).await?;
    let invitation = secret();
    let expires: DateTime<Utc> = sqlx::query_scalar(
        "INSERT INTO velox.invitations(token,session,expires_at)
        VALUES($1,$2,LEAST($3,clock_timestamp()+interval '2 minutes')) RETURNING expires_at",
    )
    .bind(hash(&invitation))
    .bind(id)
    .bind(expiry)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((
        StatusCode::CREATED,
        Json(json!({"token":invitation,"expiresAt":expires})),
    ))
}
async fn inspect(
    State(app): State<App>,
    Path(raw): Path<String>,
    headers: HeaderMap,
) -> Result<Json<Value>> {
    anonymous(&headers)?;
    let (name, expires): (String, DateTime<Utc>) = sqlx::query_as(
        "SELECT s.name,i.expires_at FROM velox.invitations i
        JOIN velox.sessions s ON s.id=i.session JOIN velox.devices d ON d.id=s.device
        JOIN velox.accounts a ON a.id=d.driver
        WHERE i.token=$1 AND LEAST(i.expires_at,s.expires_at,d.expires_at)>clock_timestamp()
        AND EXISTS(SELECT 1 FROM velox.host_policy WHERE NOT paused)",
    )
    .bind(token(&raw)?)
    .fetch_one(&app.db)
    .await?;
    Ok(Json(json!({"panelName":name,"expiresAt":expires})))
}
async fn join(
    State(app): State<App>,
    Path(raw): Path<String>,
    headers: HeaderMap,
) -> Result<impl IntoResponse> {
    anonymous(&headers)?;
    let invitation = token(&raw)?;
    let binding = secret();
    let mut tx = app.db.begin().await?;
    active(&mut tx).await?;
    let id: Uuid = sqlx::query_scalar(
        "WITH consumed AS (
        DELETE FROM velox.invitations WHERE token=$1 AND expires_at>clock_timestamp()
        RETURNING session,expires_at)
        INSERT INTO velox.guests(session,binding,admit_until)
        SELECT s.id,$2,c.expires_at FROM consumed c JOIN velox.sessions s ON s.id=c.session
        JOIN velox.devices d ON d.id=s.device JOIN velox.accounts a ON a.id=d.driver
        WHERE LEAST(c.expires_at,s.expires_at,d.expires_at)>clock_timestamp() RETURNING id",
    )
    .bind(invitation)
    .bind(hash(&binding))
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    let cookie = format!(
        "__Host-velox_guest={binding}; HttpOnly; Secure; SameSite=Strict; Path=/; Max-Age=14400"
    );
    Ok((
        StatusCode::ACCEPTED,
        [(header::SET_COOKIE, cookie)],
        Json(json!({"requestId":id})),
    ))
}
async fn admit(
    State(app): State<App>,
    Path((id, guest)): Path<(Uuid, Uuid)>,
    headers: HeaderMap,
    Json(decision): Json<Decision>,
) -> Result<StatusCode> {
    let (mut tx, _) = host(&app, &headers, id).await?;
    let statement = match decision.status.as_str() {
        "approved" => {
            active(&mut tx).await?;
            "UPDATE velox.guests SET approved=true WHERE id=$1 AND session=$2 AND admit_until>clock_timestamp() RETURNING 1"
        }
        "revoked" => "DELETE FROM velox.guests WHERE id=$1 AND session=$2 RETURNING 1",
        _ => return Err(Failure::Invalid),
    };
    sqlx::query(statement)
        .bind(guest)
        .bind(id)
        .fetch_one(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(sqlx::FromRow)]
struct Guest {
    approved: bool,
    expires: DateTime<Utc>,
    tracks: DbJson<Vec<Track>>,
    session: Uuid,
}
async fn guest(app: &App, headers: &HeaderMap, id: Uuid) -> Result<(Tx<'static>, Guest)> {
    let cookie = binding(headers)?;
    let mut tx = app.db.begin().await?;
    active(&mut tx).await?;
    // Lock each ancestor explicitly in cascade order. A guest poll must never
    // hold a child row while waiting for its closing session or revoked device.
    let session: Uuid = sqlx::query_scalar(
        "SELECT s.id FROM velox.devices d JOIN velox.accounts a ON a.id=d.driver
         JOIN velox.sessions s ON s.device=d.id JOIN velox.guests g ON g.session=s.id
         WHERE g.id=$1 AND g.binding=$2 AND d.expires_at>clock_timestamp() FOR SHARE OF d",
    )
    .bind(id)
    .bind(&cookie)
    .fetch_one(&mut *tx)
    .await?;
    sqlx::query(
        "SELECT id FROM velox.sessions WHERE id=$1 AND expires_at>clock_timestamp() FOR SHARE",
    )
    .bind(session)
    .fetch_one(&mut *tx)
    .await?;
    let row=sqlx::query_as("SELECT g.approved,g.session,
        CASE WHEN g.approved THEN s.expires_at ELSE g.admit_until END AS expires,
        CASE WHEN g.approved THEN s.tracks ELSE '[]'::jsonb END AS tracks
        FROM velox.guests g JOIN velox.sessions s ON s.id=g.session
        WHERE g.id=$1 AND g.binding=$2 AND g.session=$3 AND (g.approved OR g.admit_until>clock_timestamp())
        AND s.expires_at>clock_timestamp() FOR SHARE OF g")
        .bind(id).bind(cookie).bind(session).fetch_one(&mut *tx).await?;
    Ok((tx, row))
}
#[derive(Serialize, sqlx::FromRow)]
#[serde(rename_all = "camelCase")]
struct Song {
    id: Uuid,
    track_id: String,
    status: String,
}
async fn songs(tx: &mut Tx<'_>, session: Uuid, guest: Option<Uuid>) -> Result<Vec<Song>> {
    Ok(sqlx::query_as("SELECT r.id,r.track_id,r.status FROM velox.songs r JOIN velox.guests g ON r.guest=g.id
        WHERE g.session=$1 AND g.approved AND ($2::uuid IS NULL OR g.id=$2) ORDER BY r.submitted_at,r.id")
        .bind(session).bind(guest).fetch_all(&mut **tx).await?)
}
async fn review(
    State(app): State<App>,
    Path(id): Path<Uuid>,
    headers: HeaderMap,
) -> Result<Json<Value>> {
    let (mut tx, visitor) = guest(&app, &headers, id).await?;
    let requests = songs(&mut tx, visitor.session, Some(id)).await?;
    tx.commit().await?;
    Ok(Json(
        json!({"status":status_name(visitor.approved),"label":label(id),"expiresAt":visitor.expires,
        "tracks":visitor.tracks.0,"requests":requests}),
    ))
}
async fn status(
    State(app): State<App>,
    Path(id): Path<Uuid>,
    headers: HeaderMap,
) -> Result<Json<Value>> {
    let (mut tx, expires) = host(&app, &headers, id).await?;
    active(&mut tx).await?;
    let rows: Vec<(Uuid, bool)> = sqlx::query_as(
        "SELECT id,approved FROM velox.guests
        WHERE session=$1 AND (approved OR admit_until>clock_timestamp()) ORDER BY admit_until",
    )
    .bind(id)
    .fetch_all(&mut *tx)
    .await?;
    let guests=rows.into_iter().map(|(id,approved)| json!({"requestId":id,"label":label(id),"status":status_name(approved)})).collect::<Vec<_>>();
    let requests = songs(&mut tx, id, None).await?;
    tx.commit().await?;
    Ok(Json(
        json!({"guests":guests,"requests":requests,"expiresAt":expires}),
    ))
}
async fn request_song(
    State(app): State<App>,
    Path(id): Path<Uuid>,
    headers: HeaderMap,
    Json(song): Json<Add>,
) -> Result<impl IntoResponse> {
    let (mut tx, visitor) = guest(&app, &headers, id).await?;
    if !visitor.approved {
        return Err(Failure::Forbidden);
    }
    if song.id.is_nil() || !visitor.tracks.0.iter().any(|t| t.id == song.track_id) {
        return Err(Failure::Conflict);
    }
    let inserted = sqlx::query(
        "INSERT INTO velox.songs(id,guest,track_id) VALUES($1,$2,$3) ON CONFLICT DO NOTHING",
    )
    .bind(song.id)
    .bind(id)
    .bind(&song.track_id)
    .execute(&mut *tx)
    .await?;
    if inserted.rows_affected() == 1 {
        reserve(&mut tx, &format!("songs:{id}"), 10, false).await?;
        reserve(&mut tx, &format!("queue:{}", visitor.session), 500, true).await?;
    }
    let current: Song = sqlx::query_as(
        "SELECT id,track_id,status FROM velox.songs
        WHERE id=$1 AND guest=$2 AND track_id=$3",
    )
    .bind(song.id)
    .bind(id)
    .bind(song.track_id)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or(Failure::Conflict)?;
    tx.commit().await?;
    Ok((StatusCode::ACCEPTED, Json(current)))
}
async fn receipt(
    State(app): State<App>,
    Path((id, song)): Path<(Uuid, Uuid)>,
    headers: HeaderMap,
    Json(decision): Json<Decision>,
) -> Result<StatusCode> {
    if !matches!(decision.status.as_str(), "queued" | "unavailable") {
        return Err(Failure::Invalid);
    }
    let (mut tx, _) = host(&app, &headers, id).await?;
    active(&mut tx).await?;
    sqlx::query("UPDATE velox.songs r SET status=$3 FROM velox.guests g WHERE r.guest=g.id
        AND g.approved AND g.session=$1 AND r.id=$2 AND (r.status='pending' OR r.status=$3) RETURNING 1")
        .bind(id).bind(song).bind(decision.status).fetch_one(&mut *tx).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
