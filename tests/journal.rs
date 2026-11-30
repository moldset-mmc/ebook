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

#[test]
fn reminder_modes_and_old_muted_setting() {
    let now="2026-11-29T20:00:00";
    let view=json!({});
    let original=call("","parse",json!({"phrase":"Звонок завтра в 13:30"}),&view,now);
    let mut legacy:Value=serde_json::from_str(original["state"].as_str().unwrap()).unwrap();
    legacy.as_object_mut().unwrap().remove("audio_revision");
    legacy["prefs"]["sound"]=json!(false);
    legacy["entries"][0]["spoken"]=json!(false);
    let mut restored=call("","restore",json!({"backup":legacy.to_string()}),&view,now);
    for speak in ["","on"] {
        let prefs=json!({"theme":"light","voice":"ru","lang":"ro","speak":speak,"auto_add":"on","vibrate":"on",
            "t0":"07:30","t1":"12:30","t2":"19:30","t3":"00:30"});
        let changed=call(restored["state"].as_str().unwrap(),"prefs",prefs,&view,now);
        let next=changed["state"].as_str().unwrap_or(restored["state"].as_str().unwrap());
        let result=call(next,"fire",json!({"id":"1","due":"2026-11-30T13:30"}),&view,"2026-11-30T13:30:01");
        assert!(result["signal"].is_object());
        assert_eq!(result["signal"]["spoken"],speak=="on");
        assert_eq!(result["signal"]["melody"],"");
        assert_eq!(result["signal"]["vibrate"],true);
        if changed["state"].is_string(){restored=changed;}
    }
}

#[test]
fn editor_filters_repeats_postponement_backup_and_removal() {
    let now="2026-11-29T20:00:00";
    let blank=json!({});
    let entry=call("","save",json!({"title":"Test","notes":"Address","date":"2026-11-30","time":"13:30",
        "color":"4","count":"1","repeat":"Days","spoken":"on"}),&blank,now);
    let raw=entry["state"].as_str().unwrap();
    let filtered=call(raw,"filter",json!({"color":"4"}),&json!({"page":"all"}),now);
    assert!(filtered["html"].as_str().unwrap().contains("<strong><i"));
    let postponed=call(raw,"postpone",json!({"minutes":"15"}),&json!({"id":1}),now);
    assert_eq!(postponed["alarms"][0]["due"],"2026-11-30T13:45");
    let res=call(postponed["state"].as_str().unwrap(),"fire",json!({"id":"1","due":"2026-11-30T13:45"}),&blank,"2026-11-30T13:45:03");
    assert_eq!(res["signal"]["spoken"],true);
    assert_eq!(res["alarms"][0]["due"],"2026-12-01T13:45");
    let imported=call("","restore",json!({"backup":res["state"]}),&blank,now);
    assert_eq!(imported["state"],res["state"]);
    let deleted=call(imported["state"].as_str().unwrap(),"delete",json!({}),&json!({"id":1}),now);
    assert_eq!(deleted["alarms"],json!([]));
}

#[test]
fn overdue_snooze_delivers_at_the_scheduled_second() {
    let now = "2026-11-29T16:20:43";
    let item = call("", "parse", json!({"phrase":"Звонок завтра в 10:00"}), &json!({}), now);
    let tomorrow = "2026-11-30T12:40:23";
    let later = call(item["state"].as_str().unwrap(), "postpone", json!({"minutes":"15"}),
                     &json!({"page":"edit","id":1}), tomorrow);
    let alarm = &later["alarms"][0];
    assert_eq!(alarm["due"], "2026-11-30T12:55:23");
    let state = later["state"].as_str().unwrap();
    let args = json!({"id":"1","due":alarm["due"]});
    assert!(call(state, "fire", args.clone(), &json!({}), "2026-11-30T12:55:00")["signal"].is_null());
    assert_eq!(call(state, "fire", args, &json!({}), "2026-11-30T12:55:23")["signal"]["title"], "Звонок");
}
