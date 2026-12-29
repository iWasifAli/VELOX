use super::*;

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub(super) struct Proposal {
    pub operation_id: Uuid,
    pub revision: i32,
    pub reason: String,
    pub action: Action,
}

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields, tag = "kind", rename_all = "lowercase")]
pub(super) enum Action {
    Limit {
        service: String,
        next: Limit,
    },
    Override {
        service: String,
        account: Uuid,
        #[serde(deserialize_with = "Option::deserialize")]
        next: Option<Allowance>,
    },
    Pause {
        service: String,
        next: Pause,
    },
    Release {
        next: Release,
    },
}
#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub(super) struct Limit {
    value: i32,
    period: String,
}
#[derive(Deserialize, Serialize, PartialEq, Clone)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub(super) struct Allowance {
    value: i32,
    period: String,
    expires_at: DateTime<Utc>,
}
#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub(super) struct Pause {
    paused: bool,
}
#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub(super) struct Release {
    channel: String,
    version: String,
    min_android: i32,
    percent: i32,
    paused: bool,
}

fn valid_limit(service: &str, period: &str, value: i32) -> bool {
    value >= 0
        && if service == "storage" {
            period == "storage"
        } else {
            matches!(period, "daily" | "monthly")
        }
}

pub(super) async fn scope(tx: &mut Tx<'_>, user: &Staff, proposal: &Proposal) -> Result<Value> {
    use Action::*;
    if user.revision != proposal.revision
        || sqlx::query_scalar::<_, bool>(
            "SELECT EXISTS(SELECT 1 FROM velox.audit WHERE operation=$1)",
        )
        .bind(proposal.operation_id)
        .fetch_one(&mut **tx)
        .await?
    {
        return Err(Failure::Conflict);
    }
    if proposal.operation_id.is_nil()
        || !matches!(
            proposal.reason.as_str(),
            "Capacity planning"
                | "Approved account request"
                | "Quota correction"
                | "Scheduled maintenance"
                | "Incident response"
                | "Compatibility review"
                | "Release validation"
        )
    {
        return Err(Failure::Invalid);
    }
    let key = match &proposal.action {
        Release { .. } if user.releases => "release",
        Limit { service, .. } | Override { service, .. } | Pause { service, .. }
            if user.services =>
        {
            if !matches!(
                service.as_str(),
                "passenger" | "weather" | "traffic" | "storage"
            ) {
                return Err(Failure::Invalid);
            }
            service.as_str()
        }
        _ => return Err(Failure::Forbidden),
    };
    let mut target = None;
    let (before, after, affected) = match &proposal.action {
        Limit { next, .. } => {
            if !valid_limit(key, &next.period, next.value) {
                return Err(Failure::Invalid);
            }
            let policy = usage::policies(tx).await?;
            let current = &policy[key];
            let affected=sqlx::query_scalar::<_,i64>(
                "SELECT count(*) FROM velox.accounts a WHERE NOT EXISTS(
                    SELECT 1 FROM velox.overrides o WHERE o.driver=a.id AND o.service=$1 AND o.expires_at>now())")
                .bind(key).fetch_one(&mut **tx).await?;
            (
                json!({"value":current["value"],"period":current["period"]}),
                json!(next),
                affected,
            )
        }
        Pause { next, .. } => {
            let policy = usage::policies(tx).await?;
            (
                json!({"paused":policy[key]["paused"]}),
                json!(next),
                count(tx).await?,
            )
        }
        Override {
            account: id, next, ..
        } => {
            let now = Utc::now();
            if next
                .as_ref()
                .is_some_and(|v| !valid_limit(key, &v.period, v.value) || v.expires_at <= now)
            {
                return Err(Failure::Invalid);
            }
            account(tx, *id).await?;
            target = Some(*id);
            let current = usage::usage(tx, *id, now).await?;
            let prior: Option<Allowance> = serde_json::from_value(current[key]["override"].clone())
                .map_err(|_| Failure::Unavailable)?;
            // PostgreSQL stores microseconds, regardless of RFC 3339 spelling.
            let mut proposed = next.clone();
            if let Some(value) = &mut proposed {
                value.expires_at =
                    DateTime::from_timestamp_micros(value.expires_at.timestamp_micros())
                        .ok_or(Failure::Invalid)?;
            }
            if prior == proposed {
                return Err(Failure::Invalid);
            }
            (current[key]["override"].clone(), json!(proposed), 1)
        }
        Release { next } => {
            if !matches!(next.channel.as_str(), "managed" | "private")
                || !(0..=100).contains(&next.percent)
                || !(9..=99).contains(&next.min_android)
            {
                return Err(Failure::Invalid);
            }
            let prior: Value = sqlx::query_scalar(
                "SELECT jsonb_build_object('channel',channel,'version',version,
                'percent',percent,'minAndroid',min_android,'paused',paused) FROM velox.channels
                WHERE channel=$1 AND version=$2",
            )
            .bind(&next.channel)
            .bind(&next.version)
            .fetch_optional(&mut **tx)
            .await?
            .ok_or(Failure::Conflict)?;
            (prior, json!(next), count(tx).await?)
        }
    };
    if before == after {
        return Err(Failure::Invalid);
    }
    Ok(
        json!({"actor":user.actor,"operationId":proposal.operation_id,"reason":proposal.reason,
        "service":key,"account":target,"before":before,"after":after,"affected":affected}),
    )
}

pub(super) async fn apply(tx: &mut Tx<'_>, action: &Action) -> Result<()> {
    let result = match action {
        Action::Limit { service, next } => {
            sqlx::query("UPDATE velox.policies SET allowance=$2,period=$3 WHERE service=$1")
                .bind(service)
                .bind(next.value)
                .bind(&next.period)
                .execute(&mut **tx)
                .await?
        }
        Action::Pause { service, next } => {
            sqlx::query("UPDATE velox.policies SET paused=$2 WHERE service=$1")
                .bind(service)
                .bind(next.paused)
                .execute(&mut **tx)
                .await?
        }
        Action::Override {
            service,
            account,
            next: Some(next),
        } => {
            sqlx::query(
                "INSERT INTO velox.overrides(driver,service,allowance,period,expires_at)
             SELECT $1,$2,$3,$4,$5 WHERE $5>clock_timestamp()
             ON CONFLICT(driver,service) DO UPDATE SET allowance=$3,period=$4,expires_at=$5",
            )
            .bind(account)
            .bind(service)
            .bind(next.value)
            .bind(&next.period)
            .bind(next.expires_at)
            .execute(&mut **tx)
            .await?
        }
        Action::Override {
            service,
            account,
            next: None,
        } => {
            sqlx::query("DELETE FROM velox.overrides WHERE driver=$1 AND service=$2")
                .bind(account)
                .bind(service)
                .execute(&mut **tx)
                .await?
        }
        Action::Release { next } => {
            sqlx::query(
                "UPDATE velox.channels SET percent=$3,min_android=$4,paused=$5
             WHERE channel=$1 AND version=$2 AND channel IN ('managed','private')",
            )
            .bind(&next.channel)
            .bind(&next.version)
            .bind(next.percent)
            .bind(next.min_android)
            .bind(next.paused)
            .execute(&mut **tx)
            .await?
        }
    };
    if result.rows_affected() != 1 {
        return Err(Failure::Conflict);
    }
    Ok(())
}
