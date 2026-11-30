use crate::reminder::{self, Repeat, Routine};
use chrono::{Datelike, Duration, NaiveDate, NaiveDateTime, NaiveTime, Timelike};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::BTreeMap;

#[derive(Serialize, Deserialize, Clone)]
pub struct Entry {
    pub id: u32,
    pub title: String,
    pub notes: String,
    pub due: Option<NaiveDateTime>,
    pub repeat: Option<Repeat>,
    pub done: bool,
    pub color: u8,
    pub spoken: Option<bool>,
    pub original: String,
    pub fired: Option<NaiveDateTime>,
}
#[derive(Serialize, Deserialize, Clone)]
#[serde(default)]
pub struct Prefs {
    pub lang: String,
    pub voice: String,
    pub theme: String,
    pub auto_add: bool,
    pub vibrate: bool,
    pub melody: String,
    pub speak: bool,
    pub times: [NaiveTime; 4],
}
impl Default for Prefs {
    fn default() -> Self {
        let r = Routine::default();
        Self {
            lang: "auto".into(),
            voice: String::new(),
            theme: "auto".into(),
            auto_add: true,
            vibrate: true,
            melody: String::new(),
            speak: false,
            times: [r.morning, r.noon, r.evening, r.night],
        }
    }
}
#[derive(Serialize, Deserialize, Default)]
pub struct Journal {
    #[serde(default)]
    pub audio_revision: u8,
    pub next_id: u32,
    pub entries: Vec<Entry>,
    pub prefs: Prefs,
}
#[derive(Serialize, Deserialize, Clone, Default)]
#[serde(default)]
pub struct View {
    pub page: String,
    pub day: String,
    pub filter: String,
    pub id: u32,
    pub draft: String,
}
#[derive(Deserialize)]
pub struct Request {
    pub op: String,
    pub now: NaiveDateTime,
    pub locale: String,
    pub dark: bool,
    #[serde(default)]
    pub view: View,
    #[serde(default)]
    pub fields: BTreeMap<String, String>,
}
impl Request {
    pub fn field(&self, key: &str) -> &str {
        self.fields.get(key).map(String::as_str).unwrap_or("")
    }
}
pub const LANGS: [&str; 6] = ["ru", "ro", "en", "fr", "es", "de"];
pub fn lang(s: &str) -> &str {
    let base = s.split(['-', '_']).next().unwrap_or("");
    if LANGS.contains(&base) {
        base
    } else {
        "en"
    }
}
pub fn fmt_date(d: NaiveDate) -> String {
    d.format("%Y-%m-%d").to_string()
}
pub fn fmt_time(d: NaiveDateTime) -> String {
    d.format("%Y-%m-%dT%H:%M").to_string()
}
fn alarm_time(due: NaiveDateTime) -> String {
    if due.second() == 0 && due.nanosecond() == 0 {
        fmt_time(due)
    } else {
        due.format("%Y-%m-%dT%H:%M:%S%.f").to_string()
    }
}
fn date(s: &str) -> Option<NaiveDate> {
    NaiveDate::parse_from_str(s, "%Y-%m-%d").ok()
}
fn time(s: &str) -> Option<NaiveTime> {
    NaiveTime::parse_from_str(s, "%H:%M").ok()
}
pub fn command(raw: &str, req: Request) -> Result<Value, String> {
    let mut j = if raw.is_empty() {
        Journal::default()
    } else {
        serde_json::from_str(raw).map_err(|_| "data")?
    };
    let mut v = req.view.clone();
    if v.page.is_empty() {
        v.page = "home".into()
    }
    let selected = date(&v.day).unwrap_or(req.now.date());
    v.day = fmt_date(selected);
    let before = serde_json::to_string(&j).map_err(|_| "data")?;
    migrate_audio(&mut j);
    let mut signal = Value::Null;
    let mut feedback = "";
    let mut draft = None;
    match req.op.as_str() {
        "show" => {}
        "home" | "all" | "settings" | "about" | "capture" => {
            v.page = req.op.clone();
            v.draft.clear();
        }
        "today" => {
            v.day = fmt_date(req.now.date());
            v.page = "home".into();
        }
        "day" => {
            v.day = fmt_date(date(req.field("day")).ok_or("date")?);
            v.page = "home".into();
        }
        "filter" => {
            v.filter = req.field("color").into();
            v.page = "all".into();
        }
        "month" => {
            let shift = req
                .field("delta")
                .parse::<i32>()
                .map_err(|_| "date")?
                .clamp(-1, 1);
            let index = selected.year() * 12 + selected.month0() as i32 + shift;
            v.day = fmt_date(
                NaiveDate::from_ymd_opt(index.div_euclid(12), index.rem_euclid(12) as u32 + 1, 1)
                    .ok_or("date")?,
            );
        }
        "edit" => {
            v.page = "edit".into();
            v.id = req.field("id").parse::<u32>().unwrap_or(0);
            v.draft.clear();
        }
        "parse" => {
            v.draft = req.field("phrase").trim().to_string();
            let p = &j.prefs.times;
            let routine = Routine {
                morning: p[0],
                noon: p[1],
                evening: p[2],
                night: p[3],
            };
            match reminder::parse(&v.draft, req.now, &routine) {
                Ok(r) => {
                    let e = Entry {
                        id: 0,
                        title: r.title,
                        notes: r.event_date.map(|d| fmt_date(d)).unwrap_or_default(),
                        due: r.due,
                        repeat: r.repeat,
                        done: false,
                        color: 0,
                        spoken: None,
                        original: v.draft.clone(),
                        fired: None,
                    };
                    if j.prefs.auto_add && e.due.is_some() {
                        v.day = fmt_date(e.due.unwrap().date());
                        add(&mut j, e)?;
                        v.page = "home".into();
                        v.draft.clear();
                        feedback = "saved";
                    } else {
                        v.id = 0;
                        v.page = "edit".into();
                        draft = Some(e);
                    }
                }
                Err(_) => {
                    v.page = "capture".into();
                    feedback = "clarify";
                }
            }
        }
        "save" => {
            let title = req.field("title").trim();
            if title.is_empty() {
                return Err("title".into());
            }
            let day = req.field("date");
            let clock = req.field("time");
            let due = if day.is_empty() && clock.is_empty() {
                None
            } else {
                Some(
                    date(day)
                        .ok_or("date")?
                        .and_time(time(clock).ok_or("time")?),
                )
            };
            let unit = req.field("repeat");
            let repeat = if unit.is_empty() {
                None
            } else {
                if due.is_none() {
                    return Err("date".into());
                }
                let count = req
                    .field("count")
                    .parse::<u32>()
                    .ok()
                    .filter(|v| (1..=10000).contains(v))
                    .ok_or("repeat")?;
                Some(Repeat {
                    count,
                    unit: serde_json::from_value(json!(unit)).map_err(|_| "repeat")?,
                })
            };
            let old = j.entries.iter().find(|t| t.id == v.id);
            let entry = Entry {
                id: v.id,
                title: title.into(),
                notes: req.field("notes").into(),
                due,
                repeat,
                done: req.field("done") == "on",
                color: req.field("color").parse::<u8>().unwrap_or(0).min(6),
                spoken: Some(req.field("spoken") == "on")
                    .filter(|value| *value != j.prefs.speak),
                original: old
                    .map(|e| e.original.clone())
                    .unwrap_or_else(|| v.draft.clone()),
                fired: old
                    .filter(|e| e.due == due && e.done == (req.field("done") == "on"))
                    .and_then(|e| e.fired),
            };
            if v.id == 0 {
                add(&mut j, entry)?;
            } else {
                *entry_mut(&mut j, v.id)? = entry;
            }
            v.draft.clear();
            v.page = if let Some(d) = due {
                v.day = fmt_date(d.date());
                "home"
            } else {
                "all"
            }
            .into();
            feedback = "saved";
        }
        "toggle" => {
            let id = req.field("id").parse::<u32>().map_err(|_| "id")?;
            let e = entry_mut(&mut j, id)?;
            e.done = !e.done;
            if !e.done {
                e.fired = None
            }
        }
        "delete" => {
            let id = v.id;
            entry_mut(&mut j, id)?;
            j.entries.retain(|e| e.id != id);
            v.page = "home".into();
            v.id = 0;
        }
        "postpone" => {
            let id = v.id;
            let e = entry_mut(&mut j, id)?;
            let n = req.field("minutes").parse::<i64>().map_err(|_| "time")?;
            if ![15, 60, 1440].contains(&n) {
                return Err("time".into());
            }
            let base = e.due.unwrap_or(req.now).max(req.now);
            e.due = base.checked_add_signed(Duration::minutes(n));
            e.fired = None;
            e.done = false;
        }
        "prefs" => {
            let locale = req.field("lang");
            let voice = req.field("voice");
            let theme = req.field("theme");
            if !(locale == "auto" || LANGS.contains(&locale))
                || !LANGS.contains(&voice)
                || !["auto", "light", "dark"].contains(&theme)
            {
                return Err("settings".into());
            }
            let mut times = j.prefs.times;
            for (i, t) in times.iter_mut().enumerate() {
                *t = time(req.field(&format!("t{i}"))).ok_or("time")?;
            }
            j.prefs = Prefs {
                lang: locale.into(),
                voice: voice.into(),
                theme: theme.into(),
                auto_add: req.field("auto_add") == "on",
                speak: req.field("speak") == "on",
                vibrate: req.field("vibrate") == "on",
                melody: j.prefs.melody,
                times,
            };
        }
        "melody" => {
            let uri = req.field("uri");
            if !uri.is_empty() && !uri.starts_with("content://") { return Err("melody".into()); }
            j.prefs.melody = uri.into();
        }
        "fire" => {
            let id = req.field("id").parse::<u32>().map_err(|_| "id")?;
            if let Some(e) = j
                .entries
                .iter_mut()
                .find(|e| e.id == id && !e.done && e.due.is_some() && e.due != e.fired)
            {
                let due = e.due.unwrap();
                if due <= req.now && req.field("due") == alarm_time(due) {
                    signal = json!({"id":id,"title":e.title,"spoken":e.spoken.unwrap_or(j.prefs.speak),"melody":j.prefs.melody,"vibrate":j.prefs.vibrate});
                    e.fired = Some(due);
                    if let Some(r) = e.repeat {
                        let mut n = r.advance(due);
                        while n.is_some_and(|t| t <= req.now) {
                            n = n.and_then(|t| r.advance(t));
                        }
                        e.due = n;
                    }
                }
            }
        }
        "restore" => {
            let b: Journal = serde_json::from_str(req.field("backup")).map_err(|_| "data")?;
            let mut ids = std::collections::HashSet::new();
            if b.entries.len() > 50_000
                || b.entries.iter().any(|e| {
                    e.id == 0
                        || !ids.insert(e.id)
                        || e.title.trim().is_empty()
                        || e.repeat.is_some_and(|r| !(1..=10000).contains(&r.count))
                })
            {
                return Err("data".into());
            }
            j = b;
            migrate_audio(&mut j);
            j.next_id = j
                .next_id
                .max(j.entries.iter().map(|e| e.id).max().unwrap_or(0));
            v.page = "home".into();
        }
        _ => return Err("command".into()),
    }
    if !LANGS.contains(&j.prefs.voice.as_str()) {
        j.prefs.voice = lang(&req.locale).into();
    }
    let language = lang(if j.prefs.lang == "auto" {
        &req.locale
    } else {
        &j.prefs.lang
    });
    let dark = match j.prefs.theme.as_str() {
        "dark" => true,
        "light" => false,
        _ => req.dark,
    };
    let alarms = j
        .entries
        .iter()
        .filter(|e| !e.done && e.due.is_some() && e.due != e.fired)
        .map(|e| json!({"id":e.id,"due":alarm_time(e.due.unwrap())}))
        .collect::<Vec<_>>();
    let saved = serde_json::to_string(&j).map_err(|_| "data")?;
    let html = if req.op == "fire" {
        String::new()
    } else {
        crate::screen::render(&j, &v, language, dark, req.now, draft.as_ref(), feedback)
    };
    Ok(
        json!({"html":html,"view":v,"state":if before!=saved{Some(saved)}else{None},"alarms":alarms,"signal":signal,"lang":language,"voice":j.prefs.voice,"prefs":j.prefs,"dark":dark}),
    )
}
fn migrate_audio(j: &mut Journal) {
    if j.audio_revision == 0 {
        for entry in &mut j.entries {
            if entry.spoken == Some(j.prefs.speak) {
                entry.spoken = None;
            }
        }
        j.audio_revision = 1;
    }
}
fn add(j: &mut Journal, mut e: Entry) -> Result<(), String> {
    j.next_id = j.next_id.checked_add(1).ok_or("limit")?;
    e.id = j.next_id;
    j.entries.push(e);
    Ok(())
}
fn entry_mut(j: &mut Journal, id: u32) -> Result<&mut Entry, String> {
    j.entries
        .iter_mut()
        .find(|e| e.id == id)
        .ok_or_else(|| "id".into())
}
