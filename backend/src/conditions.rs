use super::*;
use chrono::TimeDelta;
use std::sync::Arc;

pub type Catalog = Arc<[Feed]>;
const BODY_LIMIT: usize = 48 * 1024;

#[derive(Deserialize, Serialize, Clone, Copy, PartialEq)]
#[serde(rename_all = "lowercase")]
enum Service {
    Weather,
    Traffic,
}

impl Service {
    fn name(self) -> &'static str {
        match self {
            Self::Weather => "weather",
            Self::Traffic => "traffic",
        }
    }
    fn lifetime(self) -> TimeDelta {
        TimeDelta::seconds(match self {
            Self::Weather => 3600,
            Self::Traffic => 300,
        })
    }
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Lookup {
    service: Service,
    region: String,
    edition_digest: String,
    consent: bool,
    request_id: Uuid,
}

fn valid_id(region: &str, digest: &str) -> bool {
    (1..=48).contains(&region.len())
        && !region.starts_with('-')
        && region
            .bytes()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == b'-')
        && digest.len() == 64
        && digest
            .bytes()
            .all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase())
}

// These URLs are fixed by release review. No query, redirect or user input can
// choose a host or supply credentials. The refresh process must also limit egress.
fn public_url(raw: &str) -> bool {
    raw.len() <= 512
        && reqwest::Url::parse(raw).is_ok_and(|url| {
            url.scheme() == "https"
                && url.as_str() == raw
                && url.username().is_empty()
                && url.password().is_none()
                && url.query().is_none()
                && url.fragment().is_none()
                && url.port().is_none()
                && url.domain().is_some_and(|d| {
                    d.contains('.')
                        && !d.ends_with('.')
                        && !d.ends_with(".localhost")
                        && !d.ends_with(".local")
                        && !d.ends_with(".internal")
                        && !d.ends_with(".arpa")
                })
        })
}

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub struct Feed {
    service: Service,
    region: String,
    edition_digest: String,
    bounds: [f64; 4],
    url: String,
    source: String,
    attribution: String,
    rights: String,
    terms: String,
    review: String,
    valid_until: DateTime<Utc>,
}

pub fn catalog(raw: &str) -> std::result::Result<Catalog, &'static str> {
    let feeds: Vec<Feed> = serde_json::from_str(raw).map_err(|_| "Invalid conditions catalog")?;
    let mut seen = std::collections::HashSet::new();
    for feed in &feeds {
        let [w, s, e, n] = feed.bounds;
        if feeds.len() > 64
            || !valid_id(&feed.region, &feed.edition_digest)
            || !(w >= -180. && e <= 180. && s >= -90. && n <= 90. && w < e && s < n)
            || !public_url(&feed.url)
            || !public_url(&feed.terms)
            || feed.rights != "freeRedistribution"
            || !clean(&feed.review, 120)
            || !clean(&feed.source, 80)
            || !clean(&feed.attribution, 240)
            || !seen.insert((feed.service.name(), &feed.region, &feed.edition_digest))
        {
            return Err("Invalid, duplicate or unapproved conditions feed");
        }
    }
    Ok(feeds.into())
}

impl Feed {
    fn key(&self) -> Vec<u8> {
        // A changed URL, review, expiry or map edition cannot reuse a superseded snapshot.
        hash(&json!(self).to_string())
    }
    fn covers(&self, [lon, lat]: [f64; 2]) -> bool {
        let [w, s, e, n] = self.bounds;
        (w..=e).contains(&lon) && (s..=n).contains(&lat)
    }
    fn accepts(&self, row: &Observation, now: DateTime<Utc>) -> bool {
        if self.service != row.service
            || self.region != row.region
            || self.edition_digest != row.edition_digest
            || row.observed_at > now
            || row.observed_at.timestamp_subsec_nanos() != 0
            || row.expires_at.timestamp_subsec_nanos() != 0
            || row.observed_at >= row.expires_at
            || row.expires_at > self.valid_until
            || row.expires_at - row.observed_at > self.service.lifetime()
        {
            return false;
        }
        match (&row.weather, &row.traffic, self.service) {
            (Some(info), None, Service::Weather) => (-100.0..=65.0).contains(&info.temperature_c),
            (None, Some(info), Service::Traffic) => {
                info.incidents.len() <= 128
                    && info.incidents.iter().enumerate().all(|(i, item)| {
                        self.covers(item.from)
                            && self.covers(item.to)
                            && item.from != item.to
                            && item.delay_seconds <= 21600
                            && !info.incidents[..i]
                                .iter()
                                .any(|other| item.from == other.from && item.to == other.to)
                    })
            }
            _ => false,
        }
    }
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "lowercase")]
enum Sky {
    Clear,
    Cloudy,
    Rain,
    Snow,
    Fog,
    Storm,
    Dust,
    Mixed,
}
#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
struct Weather {
    temperature_c: f64,
    condition: Sky,
}
#[derive(Deserialize, Serialize)]
#[serde(rename_all = "lowercase")]
enum Kind {
    Closure,
    Congestion,
    Construction,
    Incident,
}
#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
struct Incident {
    kind: Kind,
    from: [f64; 2],
    to: [f64; 2],
    delay_seconds: u16,
}
#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
struct Traffic {
    incidents: Vec<Incident>,
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Observation {
    service: Service,
    region: String,
    edition_digest: String,
    observed_at: DateTime<Utc>,
    expires_at: DateTime<Utc>,
    #[serde(skip_serializing_if = "Option::is_none")]
    weather: Option<Weather>,
    #[serde(skip_serializing_if = "Option::is_none")]
    traffic: Option<Traffic>,
}

pub async fn lookup(
    State(app): State<App>,
    headers: HeaderMap,
    Json(query): Json<Lookup>,
) -> Result<Json<Value>> {
    if !query.consent {
        return Err(Failure::Forbidden);
    }
    if !valid_id(&query.region, &query.edition_digest)
        || query.request_id.get_version_num() != 4
        || query.request_id.get_variant() != uuid::Variant::RFC4122
    {
        return Err(Failure::Invalid);
    }
    let (mut tx, device, owner) = auth::device(&app, &headers).await?;
    let empty = |status: &str| {
        Ok(Json(
            json!({"service":query.service,"region":query.region,"editionDigest":query.edition_digest,"status":status}),
        ))
    };
    let Some(feed) = app.feeds.iter().find(|f| {
        f.service == query.service
            && f.region == query.region
            && f.edition_digest == query.edition_digest
            && f.valid_until > Utc::now()
    }) else {
        return empty("uncovered");
    };
    let raw: Option<Value> =
        sqlx::query_scalar("SELECT snapshot FROM velox.condition_snapshots WHERE feed=$1")
            .bind(feed.key())
            .fetch_optional(&mut *tx)
            .await?;
    let Some(row) = raw
        .and_then(|raw| serde_json::from_value::<Observation>(raw).ok())
        .filter(|row| feed.accepts(row, Utc::now()))
    else {
        return empty("unavailable");
    };
    if row.expires_at <= Utc::now() {
        return empty("stale");
    }
    // Duplicate commits fail with 409 before any additional quota can be spent.
    sqlx::query("INSERT INTO velox.condition_receipts(device,request_id) VALUES($1,$2)")
        .bind(device)
        .bind(query.request_id)
        .execute(&mut *tx)
        .await?;
    usage::charge(&mut tx, owner, query.service.name()).await?;
    // A quota lock may have delayed delivery. Roll back the charge if freshness was lost.
    if row.expires_at <= Utc::now() {
        return empty("stale");
    }
    let mut result = json!(row);
    result["source"] = json!(feed.source);
    result["attribution"] = json!(feed.attribution);
    result["status"] = json!("available");
    tx.commit().await?;
    Ok(Json(result))
}

pub(super) async fn publish(
    db: &PgPool,
    feed: &Feed,
    raw: Value,
    now: DateTime<Utc>,
) -> Result<()> {
    let row: Observation = serde_json::from_value(raw).map_err(|_| Failure::Invalid)?;
    if !feed.accepts(&row, now) || row.expires_at <= now {
        return Err(Failure::Invalid);
    }
    let changed = sqlx::query(
        "INSERT INTO velox.condition_snapshots AS s(feed,observed_at,snapshot)
         VALUES($1,$2,$3) ON CONFLICT(feed) DO UPDATE
         SET observed_at=excluded.observed_at,snapshot=excluded.snapshot
         WHERE excluded.observed_at>s.observed_at OR excluded.snapshot=s.snapshot",
    )
    .bind(feed.key())
    .bind(row.observed_at)
    .bind(json!(row))
    .execute(db)
    .await?;
    if changed.rows_affected() != 1 {
        return Err(Failure::Conflict);
    }
    Ok(())
}

async fn fetch(client: &reqwest::Client, url: &str) -> Result<Value> {
    let mut response = client
        .get(url)
        .header(header::ACCEPT, "application/json")
        .send()
        .await
        .map_err(|_| Failure::Unavailable)?;
    if response.status() != reqwest::StatusCode::OK
        || response
            .content_length()
            .is_some_and(|len| len > BODY_LIMIT as u64)
    {
        return Err(Failure::Unavailable);
    }
    let mut bytes = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(|_| Failure::Unavailable)? {
        if chunk.len() > BODY_LIMIT - bytes.len() {
            return Err(Failure::Invalid);
        }
        bytes.extend_from_slice(&chunk)
    }
    serde_json::from_slice(&bytes).map_err(|_| Failure::Invalid)
}

// Be conservative with special-purpose prefixes, including transition
// networks that could tunnel an IPv4 destination. Egress ACLs remain required.
fn public_address(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(ip) => {
            !ip.is_private()
                && !ip.is_loopback()
                && !ip.is_link_local()
                && !ip.is_documentation()
                && !matches!(
                    ip.octets(),
                    [0 | 224..=255, ..]
                        | [100, 64..=127, ..]
                        | [192, 0, 0, _]
                        | [192, 88, 99, _]
                        | [198, 18..=19, ..]
                        | [168, 63, 129, 16]
                )
        }
        IpAddr::V6(ip) => {
            matches!(ip.segments()[0], 0x2000..=0x3fff)
                && !matches!(
                    ip.segments(),
                    [0x2001, 0..=0x1ff | 0xdb8, ..] | [0x2002, ..] | [0x3fff, 0..=0x0fff, ..]
                )
        }
    }
}

struct PublicDns;
impl reqwest::dns::Resolve for PublicDns {
    fn resolve(&self, name: reqwest::dns::Name) -> reqwest::dns::Resolving {
        Box::pin(async move {
            // Supply exactly the addresses checked here to the connector.
            // Reject the entire answer if even one candidate is private.
            let addresses = tokio::net::lookup_host((name.as_str(), 0))
                .await?
                .collect::<Vec<_>>();
            if addresses.is_empty() || addresses.iter().any(|a| !public_address(a.ip())) {
                return Err(std::io::Error::from(std::io::ErrorKind::PermissionDenied).into());
            }
            Ok(Box::new(addresses.into_iter()) as reqwest::dns::Addrs)
        })
    }
}

fn feed_builder() -> reqwest::ClientBuilder {
    reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(5))
        .redirect(reqwest::redirect::Policy::none())
}

fn feed_client() -> std::result::Result<reqwest::Client, reqwest::Error> {
    feed_builder()
        .https_only(true)
        .dns_resolver(Arc::new(PublicDns))
        .build()
}

// This command never runs in response to a panel lookup. Only public, approved,
// edition-wide observations cross the provider boundary.
pub async fn refresh(
    db: &PgPool,
    feeds: &[Feed],
) -> std::result::Result<(), vercel_runtime::Error> {
    let client = feed_client()?;
    let mut failed = 0;
    for feed in feeds {
        if feed.valid_until <= Utc::now() {
            failed += 1;
            continue;
        }
        let paused: bool = sqlx::query_scalar("SELECT paused FROM velox.policies WHERE service=$1")
            .bind(feed.service.name())
            .fetch_one(db)
            .await?;
        if paused {
            continue;
        }
        let outcome = match fetch(&client, &feed.url).await {
            Ok(raw) => publish(db, feed, raw, Utc::now()).await,
            Err(problem) => Err(problem),
        };
        if outcome.is_err() {
            failed += 1
        }
    }
    if failed > 0 {
        return Err(
            "Conditions refresh incomplete. Check coverage, rights and source health.".into(),
        );
    }
    Ok(())
}

#[tokio::test]
async fn condition_worker_accepts_bounded_json_without_following_redirects_or_sending_credentials()
{
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let origin = format!("http://{}", listener.local_addr().unwrap());
    let mock = Router::new()
        .route(
            "/valid",
            get(|headers: HeaderMap| async move {
                assert!(
                    !headers.contains_key(header::AUTHORIZATION)
                        && !headers.contains_key(header::COOKIE)
                );
                Json(json!({"public":true}))
            }),
        )
        .route(
            "/redirect",
            get(|| async { axum::response::Redirect::temporary("/valid") }),
        )
        .route("/long", get(|| async { "a".repeat(BODY_LIMIT + 1) }))
        .route("/text", get(|| async { "invalid" }));
    tokio::spawn(async move { axum::serve(listener, mock).await.unwrap() });
    let restricted = feed_client().unwrap();
    assert!(
        fetch(&restricted, &format!("{origin}/valid"))
            .await
            .is_err()
    );
    // Only the loopback fixture uses cleartext transport.
    let client = feed_builder().build().unwrap();
    assert_eq!(
        fetch(&client, &format!("{origin}/valid")).await.unwrap(),
        json!({"public":true})
    );
    for endpoint in ["redirect", "text", "long", "outage"] {
        assert!(
            fetch(&client, &format!("{origin}/{endpoint}"))
                .await
                .is_err()
        )
    }
}

#[tokio::test]
async fn refresh_resolver_refuses_special_use_and_local_answers() {
    use reqwest::dns::Resolve;
    for ip in [
        "0.0.0.0",
        "127.0.0.1",
        "10.0.1.2",
        "172.20.1.2",
        "192.168.1.1",
        "169.254.169.254",
        "168.63.129.16",
        "100.100.100.200",
        "192.0.0.170",
        "192.0.2.1",
        "192.88.99.1",
        "198.19.0.1",
        "224.0.0.1",
        "255.255.255.255",
        "::",
        "::1",
        "fc00::1",
        "fe80::10",
        "ff00::1",
        "::ffff:127.0.0.1",
        "64:ff9b::1",
        "2001:db8::1",
        "2001:2::1",
        "2002:7f00:1::1",
        "3fff::1",
    ] {
        assert!(!public_address(ip.parse().unwrap()), "{ip}");
    }
    for ip in ["8.8.8.8", "2606:4700:4700::1111"] {
        assert!(public_address(ip.parse().unwrap()));
    }
    assert!(
        PublicDns
            .resolve("localhost".parse().unwrap())
            .await
            .is_err()
    );
}
