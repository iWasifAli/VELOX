use super::*;

const DOCK: [&str; 8] = [
    "Voice", "Home", "Maps", "Softer", "Louder", "Mute", "Play", "Next",
];

// Keep the original JSON only after checking the complete shape. Device-only
// grants, panel app components and other unrecognized fields are never stored.
fn fields(v: &Value, allowed: &[&str]) -> bool {
    v.as_object()
        .is_some_and(|o| o.keys().all(|k| allowed.contains(&k.as_str())))
}
fn optional(v: &Value, key: &str, valid: impl FnOnce(&Value) -> bool) -> bool {
    v.get(key).is_none_or(|x| !x.is_null() && valid(x))
}
fn theme(v: &Value) -> bool {
    matches!(
        v.as_str(),
        Some("Modern" | "Clean" | "Futuristic" | "Elegant" | "Simple" | "Sport")
    )
}
fn light(v: &Value) -> bool {
    matches!(v.as_str(), Some("System" | "Day" | "Night"))
}
fn brightness(v: &Value) -> bool {
    matches!(v.as_u64(), Some(50 | 70 | 85 | 100))
}
fn name(v: &Value, max: usize, punctuation: &str) -> bool {
    v.as_str().is_some_and(|s| {
        let lower = s.to_ascii_lowercase();
        clean(s, max)
            && s.chars().any(char::is_alphabetic)
            && s.chars()
                .all(|c| c.is_alphanumeric() || punctuation.contains(c))
            && ![
                "sk-",
                "vpx_",
                "bearer ",
                "eyj",
                "api key",
                "token ",
                "password ",
                "pin ",
            ]
            .iter()
            .any(|p| {
                lower.match_indices(p).any(|(at, _)| {
                    !lower[..at]
                        .chars()
                        .next_back()
                        .is_some_and(char::is_alphanumeric)
                })
            })
            && !s
                .split(|c: char| !c.is_ascii_digit())
                .any(|word| word.len() >= 7)
            && !s.split_whitespace().any(|word| {
                word.len() >= 24 && word.is_ascii() && word.chars().any(|c| c.is_ascii_digit())
            })
    })
}
fn time(v: &Value) -> bool {
    v.as_u64().is_some_and(|x| x <= 253_402_300_799_999)
}
fn position(v: &Value) -> bool {
    v["lat"].as_f64().is_some_and(|x| x.abs() <= 90.0)
        && v["lon"].as_f64().is_some_and(|x| x.abs() <= 180.0)
        && time(&v["at"])
}
fn points(v: &Value) -> bool {
    v.as_array().is_some_and(|list| {
        (1..=256).contains(&list.len())
            && list
                .iter()
                .all(|p| fields(p, &["lat", "lon", "at"]) && position(p))
            && list
                .windows(2)
                .all(|p| p[0]["at"].as_u64() <= p[1]["at"].as_u64())
    })
}
fn portable(category: &str, v: &Value) -> bool {
    match category {
        "appearance" => {
            fields(v, &["theme", "light", "brightness", "skipStartupAnimation"])
                && theme(&v["theme"])
                && light(&v["light"])
                && optional(v, "brightness", brightness)
                && optional(v, "skipStartupAnimation", |x| x == true)
        }
        "controls" => {
            fields(v, &["miles", "rightDriver", "order"])
                && v["miles"].is_boolean()
                && v["rightDriver"].is_boolean()
                && v["order"].as_array().is_some_and(|xs| {
                    xs.len() == DOCK.len()
                        && DOCK.iter().all(|key| xs.iter().any(|value| value == key))
                })
        }
        "scenes" => {
            fields(
                v,
                &[
                    "name",
                    "theme",
                    "light",
                    "brightness",
                    "startTrip",
                    "suggestHour",
                ],
            ) && name(&v["name"], 36, " -'(),.#&/%_")
                && v["startTrip"].is_boolean()
                && optional(v, "theme", theme)
                && optional(v, "light", light)
                && optional(v, "brightness", brightness)
                && optional(v, "suggestHour", |x| x.as_u64().is_some_and(|n| n < 24))
                && (v["startTrip"] == true
                    || ["theme", "light", "brightness"]
                        .iter()
                        .any(|k| v.get(k).is_some()))
        }
        "places" => {
            fields(v, &["name", "lat", "lon", "at"])
                && position(v)
                && name(&v["name"], 80, " -'(),.#")
        }
        "summaries" => {
            fields(
                v,
                &["startedAt", "elapsed", "meters", "partial", "favorite"],
            ) && time(&v["startedAt"])
                && v["elapsed"].as_u64().is_some_and(|x| x <= 31_622_400_000)
                && v["meters"]
                    .as_f64()
                    .is_some_and(|x| (0.0..=1_000_000_000.0).contains(&x))
                && v["partial"].is_boolean()
                && v["favorite"].is_boolean()
        }
        "tracks" => fields(v, &["points"]) && points(&v["points"]),
        _ => false,
    }
}
pub(super) fn validate(category: &str, id: &str, value: &Value) -> Result<()> {
    let valid_id = match category {
        "appearance" | "controls" => id == "default",
        _ => Uuid::parse_str(id).is_ok_and(|n| !n.is_nil() && n.to_string() == id),
    };
    if !CATEGORIES.contains(&category)
        || !valid_id
        || (!value.is_null() && (!portable(category, value) || value.to_string().len() > 24 * 1024))
    {
        return Err(Failure::Invalid);
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_explicit_data_shapes_accept_non_secret_records() {
        let id = Uuid::new_v4().to_string();
        for (kind, record, value) in [
            (
                "appearance",
                "default",
                json!({"theme":"Clean","light":"Night","brightness":70}),
            ),
            (
                "controls",
                "default",
                json!({"rightDriver":true,"miles":false,"order":DOCK}),
            ),
            (
                "scenes",
                &id,
                json!({"name":"Evening","theme":"Sport","startTrip":false,"suggestHour":18}),
            ),
            (
                "places",
                &id,
                json!({"name":"Lahore Museum","lat":31.55,"lon":74.31,"at":0}),
            ),
            (
                "summaries",
                &id,
                json!({"startedAt":0,"meters":25.7,"elapsed":1234,"partial":false,"favorite":true}),
            ),
            (
                "tracks",
                &id,
                json!({"points":[{"lat":31.56,"lon":74.31,"at":123}]}),
            ),
        ] {
            assert!(validate(kind, record, &value).is_ok());
            let mut skipped = value.clone();
            skipped["skipStartupAnimation"] = json!(true);
            assert_eq!(
                validate(kind, record, &skipped).is_ok(),
                kind == "appearance"
            );
            for key in [
                "pin",
                "apiKey",
                "accessToken",
                "contact",
                "pairedPhone",
                "uri",
                "permission",
                "extra",
            ] {
                let mut bad = value.clone();
                bad[key] = json!("test-only");
                assert_eq!(validate(kind, record, &bad), Err(Failure::Invalid));
            }
        }
        assert_eq!(
            validate("secrets", &id, &Value::Null),
            Err(Failure::Invalid)
        );
        assert_eq!(
            validate("appearance", &id, &Value::Null),
            Err(Failure::Invalid)
        );
        assert_eq!(
            validate("places", "default", &Value::Null),
            Err(Failure::Invalid)
        );
    }

    #[test]
    fn startup_animation_accepts_only_omission_or_true() {
        let mut value = json!({"theme":"Clean","light":"Day"});
        assert!(portable("appearance", &value));
        value["skipStartupAnimation"] = json!(true);
        assert!(portable("appearance", &value));
        for invalid in [
            json!(false),
            Value::Null,
            json!(1),
            json!("true"),
            json!([]),
            json!({}),
        ] {
            value["skipStartupAnimation"] = invalid;
            assert!(!portable("appearance", &value));
        }
    }

    #[test]
    fn sensitive_label_markers_only_match_at_word_starts() {
        for label in ["Spin Class", "Aspin Hill", "Task-1", "Heyjude", "Tokeniser"] {
            assert!(
                portable("scenes", &json!({"name":label,"startTrip":true})),
                "{label}"
            );
        }
        for label in ["Rain & Fog", "City/Highway", "Charge 80%", "Trip_2"] {
            assert!(portable("scenes", &json!({"name":label,"startTrip":true})));
            assert!(!portable(
                "places",
                &json!({"name":label,"lat":0,"lon":0,"at":1})
            ));
        }
        for label in [
            "vpx_secret",
            "My PIN 1234",
            "Drive-sk-test",
            "East,(eyJhbGci",
            "Bearer demo",
            "Test.password 1",
            "Api key 123",
            "a token xyz",
        ] {
            assert!(
                !portable("scenes", &json!({"name":label,"startTrip":true})),
                "{label}"
            );
        }
    }

    #[test]
    fn rejects_invalid_coordinates_timestamps_nested_extras_and_credentials() {
        for name in [
            "sk-test",
            "vpx_test",
            "Bearer demo",
            "Phone 1234567890",
            "PIN 1234",
            "file:///music",
            "a@b.invalid",
        ] {
            assert!(!portable(
                "places",
                &json!({"name":name,"lat":0,"lon":0,"at":1})
            ));
        }
        for value in [
            json!([]),
            json!([{"lat":91,"lon":0,"at":2}]),
            json!([{"lat":45,"lon":-181,"at":2}]),
            json!([{"lat":45,"lon":80,"at":2,"phone":"demo"}]),
            json!([{"lat":45,"lon":80,"at":2},{"lat":45,"lon":81,"at":1}]),
            json!(vec![json!({"lat":45,"lon":80,"at":2}); 257]),
        ] {
            assert!(!portable("tracks", &json!({"points":value})));
        }
        assert!(!portable(
            "controls",
            &json!({"rightDriver":true,"miles":false,"order":vec!["Voice";8]})
        ));
        assert!(!portable(
            "scenes",
            &json!({"name":"A","startTrip":false,"brightness":60})
        ));
        assert!(!portable(
            "appearance",
            &json!({"theme":"test","light":"Night"})
        ));
    }
}
