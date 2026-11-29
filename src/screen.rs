use crate::{
    journal::{fmt_date, Entry, Journal, View},
    publisher,
    text::{tr, DAYS, LANGS, MONTHS, NAMES},
};
use chrono::{Datelike, NaiveDate, NaiveDateTime};
use std::fmt::Write;
pub fn esc(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
        .replace('\'', "&#39;")
}
const COLORS: [&str; 7] = [
    "#958b74", "#bb6981", "#8a9f63", "#ca8559", "#737fa9", "#cda448", "#729497",
];
fn button(op: &str, label: &str, attrs: &str) -> String {
    format!(r#"<button type="button" data-op="{op}" {attrs}>{label}</button>"#)
}
fn option(value: &str, label: &str, selected: bool) -> String {
    format!(
        r#"<option value="{value}" {}>{}</option>"#,
        if selected { "selected" } else { "" },
        esc(label)
    )
}
fn check(key: &str, label: &str, enabled: bool) -> String {
    format!(
        r#"<label class="check"><input type="checkbox" name="{key}" {}>{label}</label>"#,
        if enabled { "checked" } else { "" }
    )
}
fn field(key: &str, label: &str, kind: &str, value: &str, attrs: &str) -> String {
    format!(
        r#"<label>{label}<input name="{key}" type="{kind}" value="{}" {attrs}></label>"#,
        esc(value)
    )
}
fn select(key: &str, label: &str, opts: &str) -> String {
    format!(r#"<label>{label}<select name="{key}">{opts}</select></label>"#)
}
fn row(e: &Entry, lang: &str, all: bool) -> String {
    let unit = e
        .repeat
        .map(|r| {
            let k = serde_json::to_value(r.unit).unwrap();
            format!(" · {} {}", r.count, tr(lang, k.as_str().unwrap()))
        })
        .unwrap_or_default();
    let due = e
        .due
        .map(|d| {
            d.format(if all { "%d.%m.%Y · %H:%M" } else { "%H:%M" })
                .to_string()
        })
        .unwrap_or_else(|| tr(lang, "none").into());
    let mut html = format!(r#"<div class="task {}">"#, if e.done { "done" } else { "" });
    html += &button(
        "toggle",
        if e.done { "☑" } else { "○" },
        &format!(
            r#"data-id="{}" aria-label="{}" aria-pressed="{}""#,
            e.id,
            tr(lang, "done"),
            e.done
        ),
    );
    let title = format!(
        r#"<strong><i class="swatch" style="background:{}"></i>{}</strong><small>{due}{unit}</small>"#,
        COLORS[usize::from(e.color.min(6))],
        esc(&e.title)
    );
    html += &button("edit", &title, &format!(r#"data-id="{}""#, e.id));
    html += "</div>";
    html
}
fn calendar(j: &Journal, v: &View, l: &str, today: NaiveDate) -> String {
    let day = NaiveDate::parse_from_str(&v.day, "%Y-%m-%d").unwrap_or(today);
    let first = day.with_day(1).unwrap();
    let i = LANGS.iter().position(|&code| code == l).unwrap_or(2);
    let mut s=format!("<div class=month>{}<h1>{}</h1>{}</div><div class=today><span>{}</span>{}</div><div class=grid>",button("month","‹",r#"data-delta="-1" aria-label="−1""#),MONTHS[i].split_whitespace().nth(day.month0() as usize).unwrap(),button("month","›",r#"data-delta="1" aria-label="+1""#),day.year(),button("today",tr(l,"today"),""));
    for d in DAYS[i].split_whitespace() {
        write!(s, "<small>{d}</small>").unwrap()
    }
    for _ in 0..first.weekday().num_days_from_monday() {
        s += "<i></i>";
    }
    for n in 1..=31 {
        let Some(d) = day.with_day(n) else { break };
        let marked = j
            .entries
            .iter()
            .any(|e| !e.done && e.due.is_some_and(|x| x.date() == d));
        write!(s,r#"<button data-op="day" data-day="{}" class="{} {} {}" aria-label="{}"><span>{n}</span></button>"#,fmt_date(d),if d==day{"selected"}else{""},if d==today{"todaymark"}else{""},if marked{"marked"}else{""},fmt_date(d)).unwrap();
    }
    s += "</div><section class=section>";
    let mut tasks: Vec<_> = j
        .entries
        .iter()
        .filter(|e| e.due.is_some_and(|d| d.date() == day))
        .collect();
    tasks.sort_by_key(|e| (e.done, e.due, e.id));
    write!(s, "<h2>{:02}.{:02}</h2>", day.day(), day.month()).unwrap();
    if tasks.is_empty() {
        write!(s, "<p class=empty>{}</p>", tr(l, "empty")).unwrap()
    }
    for e in tasks {
        s += &row(e, l, false);
    }
    s += "</section>";
    s
}
fn all(j: &Journal, v: &View, l: &str) -> String {
    let mut s = format!("<h1>{}</h1><div class=actions>", tr(l, "all"));
    s += &button(
        "filter",
        tr(l, "allcolors"),
        r#"class="soft" data-color="" "#,
    );
    for (i, c) in COLORS.iter().enumerate() {
        s += &button(
            "filter",
            &format!("<i class=swatch style='background:{c}'></i>"),
            &format!(
                "data-color='{i}' aria-label='{} {}' aria-pressed='{}'",
                tr(l, "color"),
                i + 1,
                v.filter == i.to_string()
            ),
        );
    }
    s += "</div>";
    let mut tasks: Vec<_> = j
        .entries
        .iter()
        .filter(|t| v.filter.is_empty() || v.filter == t.color.to_string())
        .collect();
    tasks.sort_by_key(|t| (t.done, t.due.is_none(), t.due, t.id));
    let mut last = None;
    for t in tasks {
        let group = if t.done {
            tr(l, "done").into()
        } else {
            t.due
                .map(|d| d.format("%d.%m.%Y").to_string())
                .unwrap_or_else(|| tr(l, "none").into())
        };
        if last.as_ref() != Some(&group) {
            write!(s, "<h3>{group}</h3>").unwrap();
            last = Some(group);
        }
        s += &row(t, l, true);
    }
    s
}
fn editor(j: &Journal, v: &View, l: &str, draft: Option<&Entry>) -> String {
    let t = |k: &str| tr(l, k);
    let e = draft.or_else(|| j.entries.iter().find(|e| e.id == v.id));
    let mut s = format!(
        r#"<h1>{}</h1><form data-send="save">"#,
        t(if v.id == 0 { "new" } else { "edit" })
    );
    s += &field(
        "title",
        t("title"),
        "text",
        e.map(|e| e.title.as_str()).unwrap_or(""),
        "required maxlength=2048",
    );
    write!(
        s,
        r#"<label>{}<textarea name="notes" rows="2" maxlength="15000">{}</textarea></label>"#,
        t("notes"),
        esc(e.map(|e| e.notes.as_str()).unwrap_or(""))
    )
    .unwrap();
    let date = e
        .and_then(|e| e.due)
        .map(|d| fmt_date(d.date()))
        .unwrap_or_default();
    let time = e
        .and_then(|e| e.due)
        .map(|d| d.format("%H:%M").to_string())
        .unwrap_or_default();
    s += "<div class=row>";
    s += &field("date", t("date"), "date", &date, "");
    s += &field("time", t("time"), "time", &time, "");
    s += "</div>";
    write!(
        s,
        r#"<button type="button" class="soft" data-local="clear-date">{}</button><div class=row>"#,
        t("clear")
    )
    .unwrap();
    let repeat = e.and_then(|x| x.repeat);
    let options = [
        "", "Minutes", "Hours", "Days", "Workdays", "Weeks", "Months", "Years",
    ]
    .iter()
    .map(|&k| {
        option(
            k,
            t(if k.is_empty() { "Once" } else { k }),
            repeat
                .map(|r| serde_json::to_value(r.unit).unwrap() == k)
                .unwrap_or(k.is_empty()),
        )
    })
    .collect::<String>();
    s += &select("repeat", t("repeat"), &options);
    s += &field(
        "count",
        t("count"),
        "number",
        &repeat.map_or(1, |r| r.count).to_string(),
        "min=1 max=10000",
    );
    s += "</div>";
    let colors = ["⚪", "🟣", "🟢", "🟠", "🔵", "🟡", "🩶"];
    s += &select(
        "color",
        t("color"),
        &colors
            .iter()
            .enumerate()
            .map(|(i, name)| option(&i.to_string(), name, i == e.map_or(0, |e| e.color as usize)))
            .collect::<String>(),
    );
    s += &check("done", t("done"), e.is_some_and(|e| e.done));
    s += &check("spoken", t("speak"), e.map_or(j.prefs.speak, |e| e.spoken));
    write!(
        s,
        "<button class=primary type=submit>{}</button></form>",
        t("save")
    )
    .unwrap();
    if v.id != 0 {
        s += "<div class=actions>";
        for (n, label) in [(15, "+15 min"), (60, "+1 h"), (1440, "+24 h")] {
            s += &button(
                "postpone",
                label,
                &format!(r#"class="soft" data-minutes="{n}""#),
            );
        }
        s += "</div>";
        write!(
            s,
            "<details><summary class=warn>{}</summary>{}</details>",
            t("remove"),
            button("delete", t("confirm"), "class=warn")
        )
        .unwrap();
    }
    s
}
fn settings(j: &Journal, l: &str) -> String {
    let t = |k: &str| tr(l, k);
    let p = &j.prefs;
    let mut s = format!("<h1>{}</h1><form data-send=prefs>", t("settings"));
    for (k, current) in [("lang", &p.lang), ("voice", &p.voice)] {
        let mut opts = if k == "lang" {
            option("auto", t("phone_language"), current == "auto")
        } else {
            String::new()
        };
        for (i, tag) in LANGS.iter().enumerate() {
            opts += &option(tag, NAMES[i], current == tag);
        }
        s += &select(k, t(k), &opts);
    }
    s += &select(
        "theme",
        t("theme"),
        &["auto", "light", "dark"]
            .iter()
            .map(|k| option(k, t(k), p.theme == *k))
            .collect::<String>(),
    );
    for (k, v) in [
        ("auto_add", p.auto_add),
        ("speak", p.speak),
        ("sound", p.sound),
        ("vibrate", p.vibrate),
    ] {
        s += &check(k, t(k), v);
    }
    write!(
        s,
        "<fieldset><legend>{}</legend><div class=row>",
        t("routine")
    )
    .unwrap();
    for (i, time) in p.times.iter().enumerate() {
        let k = format!("t{i}");
        s += &field(
            &k,
            t(&k),
            "time",
            &time.format("%H:%M").to_string(),
            "required",
        );
    }
    write!(
        s,
        "</div></fieldset><button class=primary>{}</button></form><div class=actions>",
        t("save")
    )
    .unwrap();
    for k in ["alerts", "exact", "backup", "restore", "about"] {
        s += &button(
            k,
            if k == "about" {
                publisher::labels(l).about
            } else {
                t(k)
            },
            "class=soft",
        );
    }
    s += "</div>";
    s
}
pub fn render(
    j: &Journal,
    v: &View,
    l: &str,
    dark: bool,
    now: NaiveDateTime,
    draft: Option<&Entry>,
    notice: &str,
) -> String {
    let t = |k: &str| tr(l, k);
    if v.page == "about" {
        return publisher::about_page(l,if dark{"dark"}else{"light"}).replace("<main>",&format!("<main><button data-op=\"settings\" style=\"font:inherit;color:inherit;background:none;border:none;padding:8px 0\">‹ {}</button>",t("close")));
    }
    let mut html = format!(
        r#"<!doctype html><html lang="{l}" class="{}"><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>E-Book</title><style>{}</style><header>{}<a href="https://evectum.online/" aria-label="EVECTUM"><img src="/{}" alt="EVECTUM"></a></header><main>"#,
        if dark { "dark" } else { "" },
        include_str!("../ui/journal.css"),
        button("home", "E-Book", ""),
        if dark { "dark.svg" } else { "light.svg" }
    );
    if !notice.is_empty() {
        write!(html, "<p role=status class=status>{}</p>", t(notice)).unwrap();
    }
    html += &match v.page.as_str() {
        "all" => all(j, v, l),
        "edit" => editor(j, v, l, draft),
        "settings" => settings(j, l),
        "capture" => format!(
            r#"<h1>{}</h1><form data-send="parse"><label>{}<textarea name="phrase" rows="3" placeholder="{}" required>{}</textarea></label><button type=submit class=primary>{}</button></form>"#,
            t("capture"),
            t("title"),
            t("example"),
            esc(&v.draft),
            t("save")
        ),
        _ => calendar(j, v, l, now.date()),
    };
    html += "</main><nav>";
    html += &button("all", t("all"), "");
    html += &button("settings", "⚙", &format!("aria-label='{}'", t("settings")));
    html += &button(
        "edit",
        "＋",
        &format!("aria-label='{}' data-id='0'", t("new")),
    );
    html += &button("capture", "✎", &format!("aria-label='{}'", t("capture")));
    let mic = r#"<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7"><rect x="9" y="2" width="6" height="12" rx="3"/><path d="M5 10v1a7 7 0 0 0 14 0v-1M12 18v4M8 22h8"/></svg>"#;
    html += &button("mic", mic, &format!("class=mic aria-label='{}'", t("mic")));
    html += "</nav></html>";
    html
}
