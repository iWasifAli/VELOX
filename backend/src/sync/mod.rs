use super::*;
use sqlx::types::Json as DbJson;

mod documents;

const CATEGORIES: [&str; 6] = [
    "appearance",
    "controls",
    "scenes",
    "places",
    "summaries",
    "tracks",
];
const MIB: i64 = 1_048_576;
const DAILY_WRITES: i32 = 6000;

pub fn routes() -> Router<App> {
    Router::new()
        .route("/v1/sync", get(info).post(change))
        .route("/v1/sync/revisions", get(revisions))
        .route("/v1/sync/consent", post(consent))
        .route("/v1/sync/pull", post(pull))
}

// A panel can notice a change without discovering grants or reading any
// values. Keep this read out of the account creation and write-lock path.
async fn revisions(State(app): State<App>, headers: HeaderMap) -> Result<Json<Value>> {
    let (mut tx, device, owner) = auth::device(&app, &headers).await?;
    set_owner(&mut tx, owner).await?;
    let rows: Vec<(String, i64)> = sqlx::query_as(
        "SELECT r.category, r.revision FROM velox.sync_records r
         JOIN velox.sync_permissions p ON p.driver=r.driver AND p.category=r.category
         JOIN velox.devices d ON d.id=p.device AND d.driver=p.driver
         WHERE r.driver=$1 AND p.device=$2 AND p.enabled AND d.expires_at>statement_timestamp()
           AND r.category IN ('appearance','controls') AND r.record_id='default'",
    )
    .bind(owner)
    .bind(device)
    .fetch_all(&mut *tx)
    .await?;
    tx.commit().await?;
    let mut result = json!({});
    for (category, revision) in rows {
        result[category] = json!(revision.to_string());
    }
    Ok(Json(result))
}

#[derive(sqlx::FromRow)]
struct Setting {
    category: String,
    enabled_panels: i64,
    revision: Option<i64>,
    value: Value,
    alternatives: DbJson<Vec<Value>>,
}

fn check_settings(category: &str, value: &Value, alternatives: &[Value]) -> Result<()> {
    for copy in std::iter::once(value).chain(alternatives) {
        documents::validate(category, "default", copy).map_err(|_| Failure::Unavailable)?;
    }
    Ok(())
}

// Browser sessions may review these two portable records. Never grant a web
// client a panel registration or read private journal data on this route.
pub(super) async fn settings(State(app): State<App>, headers: HeaderMap) -> Result<Json<Value>> {
    let owner = app.auth.driver(&headers).await?;
    let mut tx = app.db.begin().await?;
    set_owner(&mut tx, owner).await?;
    // Check active ownership, live grants and retained copies in one snapshot.
    // A missing record differs from a deletion, which has a revision.
    let rows = sqlx::query_as::<_, Setting>(
        "SELECT c.category, r.revision, coalesce(r.value,'null'::jsonb) AS value,
                coalesce(r.alternatives,'[]'::jsonb) AS alternatives,
                (SELECT count(*) FROM velox.sync_permissions p
                 JOIN velox.devices d ON d.id=p.device AND d.driver=p.driver
                 WHERE p.driver=a.id AND p.category=c.category AND p.enabled
                   AND d.expires_at>statement_timestamp()) AS enabled_panels
         FROM velox.accounts a CROSS JOIN (VALUES ('appearance'),('controls')) AS c(category)
         LEFT JOIN velox.sync_records r
           ON r.driver=a.id AND r.category=c.category AND r.record_id='default'
         WHERE a.id=$1",
    )
    .bind(owner)
    .fetch_all(&mut *tx)
    .await?;
    if rows.is_empty() {
        return Err(Failure::Unauthorized);
    }
    let mut response = json!({"accountId": owner});
    for row in rows {
        check_settings(&row.category, &row.value, &row.alternatives)?;
        response[&row.category] = json!({
            "enabledPanels": row.enabled_panels,
            "revision": row.revision.map(|revision| revision.to_string()),
            "value": row.value,
            "alternatives": row.alternatives,
        });
    }
    tx.commit().await?;
    Ok(Json(response))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub(super) struct EditSetting {
    expected_account_id: Uuid,
    category: String,
    revision: String,
    resolve: bool,
    value: Value,
}

// Browser edits are online compare-and-set operations. Never enroll a panel,
// mint a device receipt or reuse a session after switching drivers.
pub(super) async fn edit_setting(
    State(app): State<App>,
    headers: HeaderMap,
    Json(edit): Json<EditSetting>,
) -> Result<Json<Value>> {
    if !headers.contains_key(header::ORIGIN) {
        return Err(Failure::Forbidden);
    }
    let owner = app.auth.driver(&headers).await?;
    if edit.expected_account_id != owner {
        return Err(Failure::Forbidden);
    }
    let revision = edit.revision.parse::<i64>().map_err(|_| Failure::Invalid)?;
    if revision <= 0
        || revision.to_string() != edit.revision
        || !matches!(edit.category.as_str(), "appearance" | "controls")
        || (!edit.resolve && edit.value.is_null())
    {
        return Err(Failure::Invalid);
    }
    documents::validate(&edit.category, "default", &edit.value)?;

    let mut tx = app.db.begin().await?;
    set_owner(&mut tx, owner).await?;
    // Match the panel lock order to serialize revocation. The browser never
    // assumes a device identity. Consent may change while we wait.
    let (device, version): (Uuid, i64) = sqlx::query_as(
        "SELECT d.id, p.version FROM velox.devices d
         JOIN velox.sync_permissions p ON p.device=d.id AND p.driver=d.driver
         WHERE d.driver=$1 AND p.category=$2 AND p.enabled AND d.expires_at>clock_timestamp()
         ORDER BY p.version DESC LIMIT 1 FOR SHARE OF d",
    )
    .bind(owner)
    .bind(&edit.category)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or(Failure::Forbidden)?;
    let mut session = Account::lock(tx, owner).await?;
    session
        .require_consent(device, &edit.category, version)
        .await?;
    let mut record = session.record(&edit.category, "default").await?;
    if revision != record.revision
        || (!edit.resolve && (record.value.is_null() || !record.alternatives.is_empty()))
    {
        return Err(Failure::Conflict);
    }
    check_settings(&edit.category, &record.value, &record.alternatives)?;
    let prior = record.bytes;
    if record.apply(revision, &edit.value, edit.resolve)? {
        session.reserve_write().await?;
        session
            .save(
                &edit.category,
                &mut record,
                prior,
                edit.resolve,
                edit.value.is_null(),
            )
            .await?;
    }
    let active: bool = sqlx::query_scalar(
        "SELECT EXISTS(SELECT FROM velox.devices d JOIN velox.accounts a ON a.id=d.driver
            WHERE d.id=$1 AND d.driver=$2 AND d.expires_at>clock_timestamp())",
    )
    .bind(device)
    .bind(owner)
    .fetch_one(&mut *session.tx)
    .await?;
    if !active {
        return Err(Failure::Forbidden);
    }
    session.tx.commit().await?;
    Ok(Json(json!({"revision":record.revision.to_string()})))
}

async fn set_owner(tx: &mut Tx<'_>, owner: Uuid) -> Result<()> {
    sqlx::query("SELECT set_config('velox.sync_owner',$1,true)")
        .bind(owner.to_string())
        .execute(&mut **tx)
        .await?;
    Ok(())
}

#[derive(Serialize, sqlx::FromRow, Default)]
struct Permission {
    enabled: bool,
    version: i64,
}

// The device row's shared lock serializes revocation. The account row's
// exclusive lock then orders every device's consent, cursor and quota changes.
struct Account {
    tx: Tx<'static>,
    owner: Uuid,
    revision: i64,
    used: i64,
    limit: i64,
    paused: bool,
}
impl Account {
    fn write_subject(&self) -> String {
        format!("sync:{}", self.owner)
    }

    async fn write_window(&mut self) -> Result<(i32, DateTime<Utc>)> {
        // Use the same transaction timestamp and UTC boundary as reserve().
        Ok(sqlx::query_as(
            "SELECT coalesce(c.used,0), w.resets_at
             FROM (SELECT date_trunc('day',now(),'UTC') + interval '24 hours' AS resets_at) w
             LEFT JOIN velox.counters c ON c.subject=$1 AND c.resets_at=w.resets_at",
        )
        .bind(hash(&self.write_subject()))
        .fetch_one(&mut *self.tx)
        .await?)
    }

    async fn open(app: &App, headers: &HeaderMap) -> Result<(Self, Uuid)> {
        let (mut tx, device, owner) = auth::device(app, headers).await?;
        set_owner(&mut tx, owner).await?;
        Ok((Self::lock(tx, owner).await?, device))
    }

    async fn lock(mut tx: Tx<'static>, owner: Uuid) -> Result<Self> {
        sqlx::query("SELECT revision FROM velox.policy_version FOR SHARE")
            .fetch_one(&mut *tx)
            .await?;
        sqlx::query(
            "INSERT INTO velox.sync_accounts(driver)
            SELECT id FROM velox.accounts WHERE id=$1 ON CONFLICT DO NOTHING",
        )
        .bind(owner)
        .execute(&mut *tx)
        .await?;
        let (revision, used): (i64, i64) = sqlx::query_as(
            "SELECT revision,used_bytes FROM velox.sync_accounts WHERE driver=$1 AND EXISTS (SELECT 1 FROM velox.accounts WHERE id=$1) FOR UPDATE",
        )
        .bind(owner)
        .fetch_optional(&mut *tx)
        .await?.ok_or(Failure::Unauthorized)?;
        let (limit,paused):(i32,bool)=sqlx::query_as(
            "SELECT coalesce(o.allowance,p.allowance),p.paused FROM velox.policies p
            LEFT JOIN velox.overrides o ON o.driver=$1 AND o.service=p.service AND o.expires_at>clock_timestamp()
            WHERE p.service='storage'")
            .bind(owner).fetch_one(&mut *tx).await?;
        Ok(Self {
            tx,
            owner,
            revision,
            used,
            limit: i64::from(limit) * MIB,
            paused,
        })
    }

    async fn permission(&mut self, device: Uuid, category: &str) -> Result<Permission> {
        if !CATEGORIES.contains(&category) {
            return Err(Failure::Invalid);
        }
        Ok(sqlx::query_as(
            "SELECT enabled,version FROM velox.sync_permissions
           WHERE driver=$1 AND category=$2 AND (device=$3 OR device IS NULL)
           ORDER BY device NULLS LAST LIMIT 1",
        )
        .bind(self.owner)
        .bind(category)
        .bind(device)
        .fetch_optional(&mut *self.tx)
        .await?
        .unwrap_or_default())
    }

    async fn require_consent(&mut self, device: Uuid, category: &str, version: i64) -> Result<()> {
        let grant = self.permission(device, category).await?;
        if !grant.enabled || grant.version != version {
            return Err(Failure::Forbidden);
        }
        Ok(())
    }

    async fn reserve_write(&mut self) -> Result<()> {
        let subject = self.write_subject();
        match reserve(&mut self.tx, &subject, DAILY_WRITES, true).await {
            Err(Failure::Limited) => {
                let (_, reset) = self.write_window().await?;
                return Err(Failure::DailyWriteLimit(reset));
            }
            other => other?,
        }
        Ok(())
    }

    async fn record(&mut self, category: &str, id: &str) -> Result<Record> {
        Ok(sqlx::query_as::<_, Record>(
            "SELECT * FROM velox.sync_records
            WHERE driver=$1 AND category=$2 AND record_id=$3",
        )
        .bind(self.owner)
        .bind(category)
        .bind(id)
        .fetch_optional(&mut *self.tx)
        .await?
        .unwrap_or_else(|| Record {
            record_id: id.to_owned(),
            revision: 0,
            value: Value::Null,
            alternatives: DbJson(vec![]),
            bytes: 0,
        }))
    }

    async fn save(
        &mut self,
        category: &str,
        record: &mut Record,
        prior: i64,
        resolve: bool,
        deletion: bool,
    ) -> Result<()> {
        let total = self.used - prior + record.bytes;
        // Enforce exact bytes even when both sizes round up to the same MiB.
        let recovery = (resolve && total <= self.used) || (deletion && total < self.used);
        if (self.paused || total > self.limit) && !recovery {
            return Err(Failure::Limited);
        }
        record.revision = self.advance(total).await?;
        sqlx::query("INSERT INTO velox.sync_records(driver,category,record_id,revision,value,alternatives,bytes)
            VALUES($1,$2,$3,$4,$5,$6,$7) ON CONFLICT(driver,category,record_id)
            DO UPDATE SET revision=excluded.revision,value=excluded.value,alternatives=excluded.alternatives,bytes=excluded.bytes")
            .bind(self.owner).bind(category).bind(&record.record_id).bind(record.revision)
            .bind(&record.value).bind(&record.alternatives).bind(record.bytes)
            .execute(&mut *self.tx).await?;
        Ok(())
    }

    async fn advance(&mut self, bytes: i64) -> Result<i64> {
        if bytes < 0 {
            return Err(Failure::Unavailable);
        }
        if bytes != self.used {
            let mib = |n: i64| i32::try_from((n + MIB - 1) / MIB).map_err(|_| Failure::Limited);
            let changed: bool = sqlx::query_scalar("SELECT velox.change_storage($1,$2,$3)")
                .bind(self.owner)
                .bind(mib(self.used)?)
                .bind(mib(bytes)?)
                .fetch_one(&mut *self.tx)
                .await?;
            if !changed {
                return Err(Failure::Unavailable);
            }
        }
        let revision = sqlx::query_scalar(
            "UPDATE velox.sync_accounts SET used_bytes=$2, revision=revision+1
            WHERE driver=$1 RETURNING revision",
        )
        .bind(self.owner)
        .bind(bytes)
        .fetch_one(&mut *self.tx)
        .await?;
        Ok(revision)
    }
}

async fn info(State(app): State<App>, headers: HeaderMap) -> Result<Json<Value>> {
    let (mut session, device) = Account::open(&app, &headers).await?;
    let mut categories = json!({});
    for category in CATEGORIES {
        categories[category] = json!(session.permission(device, category).await?);
    }
    let (writes, reset) = session.write_window().await?;
    session.tx.commit().await?;
    Ok(Json(
        json!({"accountId":session.owner,"categories":categories,
      "dailyWrites":{"used":writes,"limit":DAILY_WRITES,"resetAtMs":reset.timestamp_millis()},
      "usedBytes":session.used,"limitBytes":session.limit,"paused":session.paused}),
    ))
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Consent {
    category: String,
    version: i64,
    enabled: bool,
    erase: bool,
}
async fn consent(
    State(app): State<App>,
    headers: HeaderMap,
    Json(input): Json<Consent>,
) -> Result<Json<Permission>> {
    let (mut session, device) = Account::open(&app, &headers).await?;
    if input.erase && input.enabled {
        return Err(Failure::Invalid);
    }
    let prior = session.permission(device, &input.category).await?;
    if input.version != prior.version {
        return Err(Failure::Conflict);
    }
    if !input.erase && input.enabled == prior.enabled {
        session.tx.commit().await?;
        return Ok(Json(prior));
    }
    let mut used = session.used;
    if input.erase {
        let removed: i64 = sqlx::query_scalar(
            "WITH removed AS (
           DELETE FROM velox.sync_records WHERE driver=$1 AND category=$2 RETURNING bytes)
           SELECT coalesce(sum(bytes),0)::bigint FROM removed",
        )
        .bind(session.owner)
        .bind(&input.category)
        .fetch_one(&mut *session.tx)
        .await?;
        used -= removed;
        for sql in [
            "DELETE FROM velox.sync_receipts WHERE driver=$1 AND category=$2",
            "DELETE FROM velox.sync_permissions WHERE driver=$1 AND category=$2",
        ] {
            sqlx::query(sql)
                .bind(session.owner)
                .bind(&input.category)
                .execute(&mut *session.tx)
                .await?;
        }
    }
    let version = session.advance(used).await?;
    sqlx::query(
        "INSERT INTO velox.sync_permissions(driver,category,device,enabled,version)
        VALUES($1,$2,$3,$4,$5) ON CONFLICT(driver,category,device)
        DO UPDATE SET enabled=excluded.enabled,version=excluded.version",
    )
    .bind(session.owner)
    .bind(input.category)
    .bind((!input.erase).then_some(device))
    .bind(input.enabled)
    .bind(version)
    .execute(&mut *session.tx)
    .await?;
    session.tx.commit().await?;
    Ok(Json(Permission {
        enabled: input.enabled,
        version,
    }))
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Cursor {
    category: String,
    version: i64,
    cursor: i64,
}

#[derive(sqlx::FromRow, Serialize)]
#[serde(rename_all = "camelCase")]
struct Record {
    record_id: String,
    revision: i64,
    value: Value,
    alternatives: DbJson<Vec<Value>>,
    #[serde(skip)]
    bytes: i64,
}

async fn pull(
    State(app): State<App>,
    headers: HeaderMap,
    Json(input): Json<Cursor>,
) -> Result<Json<Value>> {
    let (mut session, device) = Account::open(&app, &headers).await?;
    session
        .require_consent(device, &input.category, input.version)
        .await?;
    if input.cursor < 0 || input.cursor > session.revision {
        return Err(Failure::Invalid);
    }
    let data = sqlx::query_as::<_, Record>(
        "SELECT * FROM velox.sync_records
        WHERE driver=$1 AND category=$2 AND revision>$3 ORDER BY revision LIMIT 17",
    )
    .bind(session.owner)
    .bind(input.category)
    .bind(input.cursor)
    .fetch_all(&mut *session.tx)
    .await?;
    let mut records = Vec::new();
    let mut cursor = input.cursor;
    let mut more = false;
    let mut size = 0;
    for row in data {
        size += json!(&row).to_string().len() + 1;
        if records.len() == 16 || size > 192 * 1024 {
            more = true;
            break;
        }
        cursor = row.revision;
        records.push(row);
    }
    session.tx.commit().await?;
    Ok(Json(
        json!({"records":records,"nextCursor":cursor,"more":more}),
    ))
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Change {
    category: String,
    version: i64,
    mutation_id: Uuid,
    record_id: String,
    base_revision: i64,
    value: Value,
    resolve: bool,
}

fn result(revision: i64, conflict: bool) -> Json<Value> {
    Json(json!({"status":if conflict{"conflict"}else{"complete"},"revision":revision}))
}

// Only compare validated documents here. Their integers (including Unix
// milliseconds) fit exactly in f64. Clients may spell a coordinate 31 or 31.0.
fn same_document(a: &Value, b: &Value) -> bool {
    match (a, b) {
        (Value::Number(x), Value::Number(y)) => x.as_f64() == y.as_f64(),
        (Value::Object(x), Value::Object(y)) => {
            x.len() == y.len()
                && x.iter()
                    .all(|(key, v)| y.get(key).is_some_and(|w| same_document(v, w)))
        }
        (Value::Array(x), Value::Array(y)) => {
            x.len() == y.len() && x.iter().zip(y).all(|(v, w)| same_document(v, w))
        }
        _ => a == b,
    }
}

impl Record {
    // A stale submission is retained beside the current value, including a
    // tombstone. Only an explicit choice at the latest revision clears variants.
    fn apply(&mut self, base_revision: i64, value: &Value, resolve: bool) -> Result<bool> {
        if base_revision > self.revision || (self.revision == 0 && value.is_null()) {
            return Err(Failure::Conflict);
        }
        let known = std::iter::once(&self.value)
            .chain(self.alternatives.iter())
            .find(|doc| same_document(doc, value));
        if resolve {
            if base_revision != self.revision || self.alternatives.is_empty() {
                return Err(Failure::Conflict);
            }
            // Keep the stored representation so numeric spelling cannot change the quota.
            self.value = known.ok_or(Failure::Conflict)?.clone();
            self.alternatives.clear();
        } else if known.is_some() {
            return Ok(false);
        } else if base_revision == self.revision && self.alternatives.is_empty() {
            self.value = value.clone();
        } else {
            if self.alternatives.len() >= 4 {
                return Err(Failure::Conflict);
            }
            self.alternatives.push(value.clone());
        }
        self.bytes = std::iter::once(&self.value)
            .chain(self.alternatives.iter())
            .filter(|v| !v.is_null())
            .map(|v| v.to_string().len() as i64)
            .sum();
        Ok(true)
    }
}

async fn change(
    State(app): State<App>,
    headers: HeaderMap,
    Json(edit): Json<Change>,
) -> Result<Json<Value>> {
    let (mut session, device) = Account::open(&app, &headers).await?;
    session
        .require_consent(device, &edit.category, edit.version)
        .await?;
    if edit.mutation_id.is_nil() || edit.base_revision < 0 {
        return Err(Failure::Invalid);
    }
    documents::validate(&edit.category, &edit.record_id, &edit.value)?;
    let fingerprint = hash(&json!(&edit).to_string());
    let receipt:Option<(Vec<u8>,i64,bool,Uuid)>=sqlx::query_as(
        "SELECT fingerprint,revision,conflict,device FROM velox.sync_receipts WHERE driver=$1 AND mutation=$2")
        .bind(session.owner).bind(edit.mutation_id).fetch_optional(&mut *session.tx).await?;
    if let Some((prior, rev, conflict, original_device)) = receipt {
        if original_device != device || prior != fingerprint {
            return Err(Failure::Conflict);
        }
        session.tx.commit().await?;
        return Ok(result(rev, conflict));
    }
    session.reserve_write().await?;
    let mut record = session.record(&edit.category, &edit.record_id).await?;
    let prior = record.bytes;
    if record.apply(edit.base_revision, &edit.value, edit.resolve)? {
        session
            .save(
                &edit.category,
                &mut record,
                prior,
                edit.resolve,
                edit.value.is_null(),
            )
            .await?;
    }
    let conflict = !record.alternatives.is_empty();
    sqlx::query("INSERT INTO velox.sync_receipts(driver,device,category,mutation,fingerprint,revision,conflict)
        VALUES($1,$2,$3,$4,$5,$6,$7)")
        .bind(session.owner).bind(device).bind(edit.category).bind(edit.mutation_id)
        .bind(fingerprint).bind(record.revision).bind(conflict).execute(&mut *session.tx).await?;
    session.tx.commit().await?;
    Ok(result(record.revision, conflict))
}

#[test]
fn numeric_equivalence_includes_nested_points_but_preserves_variants() {
    let a = json!({"points":[{"lat":31,"lon":74.0,"at":253402300799999_i64}]});
    let mut b = json!({"points":[{"lat":31.0,"lon":74,"at":253402300799999_i64}]});
    assert!(same_document(&a, &b));
    b["points"][0]["at"] = json!(253402300799998_i64);
    assert!(!same_document(&a, &b));
    assert!(same_document(
        &json!({"meters":24}),
        &json!({"meters":24.0})
    ));
    assert!(!same_document(
        &json!({"meters":24}),
        &json!({"meters":"24"})
    ));
}
