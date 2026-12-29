use super::*;
use chrono::{Datelike, Days, Months};

// Charge within the operation's transaction. A failed insert or duplicate session rolls back its unit.
pub async fn charge(tx: &mut Tx<'_>, driver: Uuid, service: &str) -> Result<()> {
    sqlx::query("SELECT revision FROM velox.policy_version FOR SHARE")
        .fetch_one(&mut **tx)
        .await?;
    let (max, period): (i32, String) = sqlx::query_as(
        "SELECT coalesce(o.allowance,p.allowance),coalesce(o.period,p.period)
         FROM velox.policies p LEFT JOIN velox.overrides o ON o.service=p.service
         AND o.driver=$1 AND o.expires_at>clock_timestamp()
         WHERE p.service=$2 AND NOT p.paused AND p.period<>'storage'",
    )
    .bind(driver)
    .bind(service)
    .fetch_optional(&mut **tx)
    .await?
    .ok_or(Failure::Limited)?;
    let changed=sqlx::query(
        "INSERT INTO velox.usage AS u(driver,service,day_utc,daily,monthly)
         SELECT $1,$2,(clock_timestamp() AT TIME ZONE 'UTC')::date,1,1 WHERE $3>0
         ON CONFLICT (driver,service) DO UPDATE SET
            day_utc=GREATEST(u.day_utc,excluded.day_utc),
            daily=CASE WHEN u.day_utc>=excluded.day_utc THEN u.daily+1 ELSE 1 END,
            monthly=CASE WHEN date_trunc('month',u.day_utc)>=date_trunc('month',excluded.day_utc)
                         THEN u.monthly+1 ELSE 1 END
         WHERE CASE WHEN $4='daily' THEN u.day_utc<excluded.day_utc OR u.daily<$3
             ELSE date_trunc('month',u.day_utc)<date_trunc('month',excluded.day_utc) OR u.monthly<$3 END")
        .bind(driver).bind(service).bind(max).bind(period).execute(&mut **tx).await?;
    if changed.rows_affected() != 1 {
        return Err(Failure::Limited);
    }
    Ok(())
}

pub fn resets(now: DateTime<Utc>) -> (DateTime<Utc>, DateTime<Utc>) {
    let day = now.date_naive();
    let next_month = day.with_day(1).unwrap() + Months::new(1);
    (
        (day + Days::new(1)).and_hms_opt(0, 0, 0).unwrap().and_utc(),
        next_month.and_hms_opt(0, 0, 0).unwrap().and_utc(),
    )
}

pub async fn policies(tx: &mut Tx<'_>) -> Result<Value> {
    Ok(sqlx::query_scalar(
        "SELECT jsonb_object_agg(service,jsonb_build_object(
        'value',allowance,'period',period,'paused',paused)) FROM velox.policies",
    )
    .fetch_one(&mut **tx)
    .await?)
}

pub async fn usage(tx: &mut Tx<'_>, id: Uuid, now: DateTime<Utc>) -> Result<Value> {
    Ok(sqlx::query_scalar(
        r#"SELECT jsonb_object_agg(p.service,jsonb_build_object(
        'daily',CASE WHEN u.day_utc>=$2 THEN u.daily ELSE 0 END,
        'monthly',CASE WHEN date_trunc('month',u.day_utc)>=date_trunc('month',$2::date)
                    THEN u.monthly ELSE 0 END,
        'storage',coalesce(u.storage,0),
        'override',CASE WHEN o.driver IS NOT NULL THEN jsonb_build_object(
            'value',o.allowance,'period',o.period,'expiresAt',
            to_char(o.expires_at AT TIME ZONE 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"')) END))
        FROM velox.policies p LEFT JOIN velox.usage u ON u.service=p.service AND u.driver=$1
        LEFT JOIN velox.overrides o ON o.service=p.service AND o.driver=$1 AND o.expires_at>$3"#,
    )
    .bind(id)
    .bind(now.date_naive())
    .bind(now)
    .fetch_one(&mut **tx)
    .await?)
}

pub async fn own(State(app): State<App>, headers: HeaderMap) -> Result<Json<Value>> {
    // Online identity verification must never hold a database connection.
    let (mut tx, id) = if auth::bearer(&headers)?.starts_with("vpx_") {
        let (tx, _, driver) = auth::device(&app, &headers).await?;
        (tx, driver)
    } else {
        let driver = app.auth.driver(&headers).await?;
        let mut tx = app.db.begin().await?;
        auth::require_active(&mut tx, driver).await?;
        (tx, driver)
    };
    sqlx::query("SELECT revision FROM velox.policy_version FOR SHARE")
        .fetch_one(&mut *tx)
        .await?;
    let now = Utc::now();
    let (daily, monthly) = resets(now);
    let policy = policies(&mut tx).await?;
    let usage = usage(&mut tx, id, now).await?;
    let mut services = json!({});
    for (key, default) in policy.as_object().ok_or(Failure::Unavailable)? {
        let counts = &usage[key];
        let effective = if counts["override"].is_null() {
            default
        } else {
            &counts["override"]
        };
        let period = effective["period"].as_str().ok_or(Failure::Unavailable)?;
        let used = counts[period].as_i64().ok_or(Failure::Unavailable)?;
        let limit = effective["value"].as_i64().ok_or(Failure::Unavailable)?;
        // Metered storage reserves whole MiB in the staff projection. The driver
        // sees exact usage, including free bytes inside the final allocated MiB.
        let precise = if key == "storage" {
            sqlx::query("SELECT set_config('velox.sync_owner',$1,true)")
                .bind(id.to_string())
                .execute(&mut *tx)
                .await?;
            sqlx::query_scalar::<_, i64>(
                "SELECT used_bytes FROM velox.sync_accounts WHERE driver=$1",
            )
            .bind(id)
            .fetch_optional(&mut *tx)
            .await?
            .map(|bytes| bytes as f64 / 1_048_576.0)
        } else {
            None
        };
        let reset = match period {
            "daily" => Some(daily),
            "monthly" => Some(monthly),
            _ => None,
        };
        let state = if default["paused"] == true {
            "paused"
        } else if precise.unwrap_or(used as f64) >= limit as f64 {
            "exhausted"
        } else {
            "available"
        };
        let unit = match key.as_str() {
            "storage" => "MiB",
            "passenger" => "sessions",
            _ => "requests",
        };
        services[key] = json!({"unit":unit,"used":used,"limit":limit,"remaining":(limit-used).max(0),"period":period,
            "resetAt":reset,"overrideExpiresAt":effective["expiresAt"],"status":state});
        if let Some(amount) = precise.filter(|amount| *amount != used as f64) {
            services[key]["used"] = json!(amount);
            services[key]["remaining"] = json!((limit as f64 - amount).max(0.0));
        }
    }
    tx.commit().await?;
    Ok(Json(json!({"asOf":now,"services":services})))
}
