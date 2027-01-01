use super::*;

pub fn routes() -> Router<App> {
    Router::new()
        .route("/v1/account/settings", get(sync::settings))
        .route("/v1/account/settings/edit", post(sync::edit_setting))
        .route("/v1/account/export", post(export))
        .route("/v1/account", delete(close))
}

#[derive(Deserialize, Serialize, Copy, Clone, Default)]
#[serde(rename_all = "camelCase")]
enum Section {
    #[default]
    Panels,
    PassengerSessions,
    Usage,
    Overrides,
    Permissions,
    Backups,
}

impl Section {
    // Explicit allowlists only. Never export opaque credentials, passenger
    // identities, authorization proofs, staff reviews or mutation receipts.
    fn page(self) -> (&'static str, i64, Option<Self>) {
        use Section::*;
        match self {
            Panels=>("SELECT jsonb_build_object('deviceId',id,'name',name,'expiresAt',expires_at)
                FROM velox.devices WHERE driver=$1 ORDER BY id",100,Some(PassengerSessions)),
            PassengerSessions=>("SELECT jsonb_build_object('deviceId',device,'name',s.name,'tracks',tracks,'expiresAt',s.expires_at)
                FROM velox.sessions s JOIN velox.devices d ON d.id=s.device
                WHERE d.driver=$1 ORDER BY device",4,Some(Usage)),
            Usage=>("SELECT jsonb_build_object('service',service,'dayUtc',day_utc,'daily',daily,'monthly',monthly,'storageMiB',storage)
                FROM velox.usage WHERE driver=$1 ORDER BY service",100,Some(Overrides)),
            Overrides=>("SELECT jsonb_build_object('service',service,'period',period,'allowance',allowance,'expiresAt',expires_at)
                FROM velox.overrides WHERE driver=$1 ORDER BY service",100,Some(Permissions)),
            Permissions=>("SELECT jsonb_build_object('deviceId',device,'category',category,'enabled',enabled,'version',version)
                FROM velox.sync_permissions WHERE driver=$1 ORDER BY category,device",100,Some(Backups)),
            Backups=>("SELECT jsonb_build_object('category',category,'recordId',record_id,'revision',revision,
                'value',value,'alternatives',alternatives)
                FROM velox.sync_records WHERE driver=$1 ORDER BY category,revision",16,None),
        }
    }
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Cursor {
    #[serde(default)]
    section: Section,
    #[serde(default)]
    offset: u32,
    revision: Option<i64>,
}

async fn export(
    State(app): State<App>,
    headers: HeaderMap,
    Json(cursor): Json<Cursor>,
) -> Result<Json<Value>> {
    let (owner, session, email) = app.auth.owner(&headers).await?;
    let mut tx = app.db.begin().await?;
    let allowed: bool = sqlx::query_scalar("SELECT velox.recent_owner($1,$2)")
        .bind(owner)
        .bind(session)
        .fetch_one(&mut *tx)
        .await?;
    if !allowed {
        return Err(Failure::Forbidden);
    }
    reserve(&mut tx, &format!("export:{owner}"), 600, false).await?;
    sqlx::query("SELECT set_config('velox.sync_owner',$1,true)")
        .bind(owner.to_string())
        .execute(&mut *tx)
        .await?;
    let revision: i64 =
        sqlx::query_scalar("SELECT revision FROM velox.sync_accounts WHERE driver=$1 FOR SHARE")
            .bind(owner)
            .fetch_optional(&mut *tx)
            .await?
            .unwrap_or(0);
    if cursor.revision.is_some_and(|r| r != revision) {
        return Err(Failure::Conflict);
    }
    let (select, limit, next) = cursor.section.page();
    let sql = format!("{select} LIMIT $2 OFFSET $3");
    let mut rows: Vec<Value> = sqlx::query_scalar(&sql)
        .bind(owner)
        .bind(limit + 1)
        .bind(i64::from(cursor.offset))
        .fetch_all(&mut *tx)
        .await?;
    let next = if rows.len() > limit as usize {
        rows.pop();
        Some(
            json!({"section":cursor.section,"offset":i64::from(cursor.offset)+limit,"revision":revision}),
        )
    } else {
        next.map(|section| json!({"section":section,"offset":0,"revision":revision}))
    };
    tx.commit().await?;
    Ok(Json(
        json!({"accountId":owner,"email":email,"section":cursor.section,"entries":rows,"next":next}),
    ))
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Confirmation {
    confirmation: String,
}

async fn close(
    State(app): State<App>,
    headers: HeaderMap,
    Json(action): Json<Confirmation>,
) -> Result<StatusCode> {
    if action.confirmation != "DELETE" {
        return Err(Failure::Invalid);
    }
    let (owner, session, _) = app.auth.owner(&headers).await?;
    let mut tx = app.db.begin().await?;
    let closed: bool = sqlx::query_scalar("SELECT velox.close_account($1,$2)")
        .bind(owner)
        .bind(session)
        .fetch_one(&mut *tx)
        .await?;
    if !closed {
        return Err(Failure::Forbidden);
    }
    tx.commit().await?;
    Ok(StatusCode::ACCEPTED)
}

// Only the separate maintenance command receives an Auth Admin credential.
// Retry after a lost reply, but acknowledge only an absent identity in this DB.
pub async fn erase_pending(
    db: &PgPool,
    origin: &str,
    key: &str,
) -> std::result::Result<(), vercel_runtime::Error> {
    if !key.starts_with("sb_secret_") {
        return Err("A separate Supabase secret key is required".into());
    }
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(5))
        .redirect(reqwest::redirect::Policy::none())
        .build()?;
    let owners: Vec<Uuid> =
        sqlx::query_scalar("SELECT driver FROM velox.pending_closures ORDER BY requested_at")
            .fetch_all(db)
            .await?;
    let mut failures = 0;
    for owner in owners {
        let response = client
            .delete(format!("{origin}/auth/v1/admin/users/{owner}"))
            .header("apikey", key)
            .json(&json!({"should_soft_delete":false}))
            .send()
            .await;
        if !response.is_ok_and(|res| matches!(res.status().as_u16(), 200 | 204 | 404)) {
            failures += 1;
            continue;
        }
        let finished: bool = sqlx::query_scalar("SELECT velox.finish_closure($1)")
            .bind(owner)
            .fetch_one(db)
            .await?;
        if !finished {
            failures += 1
        }
    }
    if failures > 0 {
        return Err("Account removal incomplete. Retry the job and check queue age.".into());
    }
    Ok(())
}
