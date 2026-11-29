use ebook::journal::{command, Request};
use serde_json::{json, Value};
fn call(state: &str, op: &str, fields: Value, view: &Value, now: &str) -> Value {
    let request: Request = serde_json::from_value(
        json!({"op":op,"fields":fields,"view":view,"now":now,"locale":"ro-RO","dark":false}),
    )
    .unwrap();
    command(state, request).unwrap()
}
#[test]
fn romanian_menu_russian_note_and_single_alarm() {
    let v = json!({});
    let now = "2026-11-29T20:32:05";
    let saved = call(
        "",
        "parse",
        json!({"phrase":"Парикмахерская в понедельник в 13:30"}),
        &v,
        now,
    );
    assert_eq!(saved["lang"], "ro");
    assert_eq!(saved["voice"], "ro");
    assert_eq!(saved["alarms"][0]["due"], "2026-11-30T13:30");
    assert!(saved["html"].as_str().unwrap().contains("Парикмахерская"));
    let state = saved["state"].as_str().unwrap();
    let args = json!({"id":"1","due":"2026-11-30T13:30"});
    let early = call(state, "fire", args.clone(), &v, now);
    assert!(early["signal"].is_null());
    let fired = call(state, "fire", args.clone(), &v, "2026-11-30T13:30:02");
    assert_eq!(fired["signal"]["title"], "Парикмахерская");
    assert_eq!(fired["alarms"], json!([]));
    let duplicate = call(
        fired["state"].as_str().unwrap(),
        "fire",
        args,
        &v,
        "2026-11-30T13:30:15",
    );
    assert!(duplicate["signal"].is_null());
}
#[test]
fn completed_tasks_cancel_alarms_and_user_text_stays_text() {
    let v = json!({});
    let now = "2026-11-29T20:32:05";
    let saved = call(
        "",
        "parse",
        json!({"phrase":"<script>alert(1)</script> завтра утром"}),
        &v,
        now,
    );
    let html = saved["html"].as_str().unwrap();
    assert!(html.contains("&lt;script&gt;"));
    assert!(!html.contains("<script>alert(1)</script>"));
    let done = call(
        saved["state"].as_str().unwrap(),
        "toggle",
        json!({"id":"1"}),
        &v,
        now,
    );
    assert_eq!(done["alarms"], json!([]));
    let restored = call("", "restore", json!({"backup":done["state"]}), &v, now);
    assert_eq!(restored["state"], done["state"]);
}

#[test]
fn dictation_is_initialized_once_and_migrates_on_restore() {
    let request = |locale: &str, op: &str, fields: Value| -> Request {
        serde_json::from_value(json!({
            "op":op, "fields":fields, "now":"2026-11-29T20:32:05", "locale":locale, "dark":false
        }))
        .unwrap()
    };
    let initial = command("", request("ro-MD", "settings", json!({}))).unwrap();
    assert_eq!(initial["lang"], "ro");
    assert_eq!(initial["voice"], "ro");
    let state = initial["state"].as_str().unwrap();
    let switched = command(state, request("de-DE", "show", json!({}))).unwrap();
    assert_eq!(switched["lang"], "de");
    assert_eq!(switched["voice"], "ro");
    let mut legacy: Value = serde_json::from_str(state).unwrap();
    legacy["prefs"]["lang"] = json!("fr");
    legacy["prefs"]["voice"] = json!("auto");
    let backup = legacy.to_string();
    for op in ["show", "restore"] {
        let r = command(
            if op == "show" { &backup } else { "" },
            request("ru-RU", op, json!({"backup":backup})),
        )
        .unwrap();
        assert_eq!(r["lang"], "fr");
        assert_eq!(r["voice"], "ru");
        let migrated: Value = serde_json::from_str(r["state"].as_str().unwrap()).unwrap();
        assert_eq!(migrated["prefs"]["voice"], "ru");
    }
    for voice in ebook::journal::LANGS {
        legacy["prefs"]["voice"] = json!(voice);
        let r = command(&legacy.to_string(), request("ro-MD", "settings", json!({}))).unwrap();
        assert_eq!(r["voice"], voice);
    }
    let unsupported = command("", request("zh-CN", "settings", json!({}))).unwrap();
    assert_eq!(unsupported["voice"], "en");
}
