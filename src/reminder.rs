use chrono::{Datelike, Duration, Months, NaiveDate, NaiveDateTime, NaiveTime, Timelike, Weekday};
use regex::{Captures, Regex, RegexBuilder};
use serde::{Deserialize, Serialize};
use std::sync::LazyLock;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum Unit {
    Minutes,
    Hours,
    Days,
    Workdays,
    Weeks,
    Months,
    Years,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Repeat {
    pub count: u32,
    pub unit: Unit,
}

impl Repeat {
    pub fn advance(self, time: NaiveDateTime) -> Option<NaiveDateTime> {
        if self.count == 0 || self.count > 10000 {
            return None;
        }
        let n = i64::from(self.count);
        match self.unit {
            Unit::Minutes => time.checked_add_signed(Duration::minutes(n)),
            Unit::Hours => time.checked_add_signed(Duration::hours(n)),
            Unit::Days => time.checked_add_signed(Duration::days(n)),
            Unit::Weeks => time.checked_add_signed(Duration::weeks(n)),
            Unit::Months => time.checked_add_months(Months::new(self.count)),
            Unit::Years => time.checked_add_months(Months::new(self.count * 12)),
            Unit::Workdays => {
                let mut next = time;
                for _ in 0..n {
                    loop {
                        next = next.checked_add_signed(Duration::days(1))?;
                        if !matches!(next.weekday(), Weekday::Sat | Weekday::Sun) {
                            break;
                        }
                    }
                }
                Some(next)
            }
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Reminder {
    pub title: String,
    pub due: Option<NaiveDateTime>,
    pub repeat: Option<Repeat>,
    pub event_date: Option<NaiveDate>,
}
#[derive(Clone)]
pub struct Routine {
    pub morning: NaiveTime,
    pub noon: NaiveTime,
    pub evening: NaiveTime,
    pub night: NaiveTime,
}
impl Default for Routine {
    fn default() -> Self {
        let at = |h, m| NaiveTime::from_hms_opt(h, m, 0).unwrap();
        Self {
            morning: at(7, 30),
            noon: at(13, 0),
            evening: at(19, 0),
            night: at(0, 30),
        }
    }
}
#[derive(Debug, PartialEq)]
pub enum ParseError {
    EmptyTitle,
    InvalidDate,
    InvalidTime,
    ConflictingDates,
    InvalidInterval,
}

fn re(pattern: &str) -> Regex {
    RegexBuilder::new(pattern)
        .case_insensitive(true)
        .build()
        .expect("static expression")
}
fn take<T>(input: &mut String, pattern: &Regex, f: impl FnOnce(&Captures<'_>) -> T) -> Option<T> {
    let c = pattern.captures(input)?;
    let found = c.get(0)?;
    let (start, end) = (found.start(), found.end());
    let result = f(&c);
    input.replace_range(start..end, " ");
    Some(result)
}
static WEEKDAYS: [&str; 7] = [
    "понедельник|luni|monday|lundi|lunes|montag",
    "вторник|marți|marţi|marti|tuesday|mardi|martes|dienstag",
    "среду|среда|miercuri|wednesday|mercredi|miércoles|miercoles|mittwoch",
    "четверг|joi|thursday|jeudi|jueves|donnerstag",
    "пятницу|пятница|vineri|friday|vendredi|viernes|freitag",
    "субботу|суббота|sâmbătă|sambata|saturday|samedi|sábado|sabado|samstag",
    "воскресенье|duminică|duminica|sunday|dimanche|domingo|sonntag",
];
static WEEKDAY: LazyLock<Regex> = LazyLock::new(|| {
    re(&format!(
        r"\b(?:(?:в следующий|в следующую|во|в|next|on|le|el|am|nächsten|pe)\s+)?({})\b",
        WEEKDAYS.join("|")
    ))
});
static MONTHS: [&str; 12] = [
    "января|январь|ianuarie|january|janvier|enero|januar",
    "февраля|февраль|februarie|february|février|febrero|februar",
    "марта|март|martie|march|mars|marzo|märz",
    "апреля|апрель|aprilie|april|avril|abril",
    "мая|май|mai|may|mayo",
    "июня|июнь|iunie|june|juin|junio|juni",
    "июля|июль|iulie|july|juillet|julio|juli",
    "августа|август|august|août|agosto",
    "сентября|сентябрь|septembrie|september|septembre|septiembre",
    "октября|октябрь|octombrie|october|octobre|octubre|oktober",
    "ноября|ноябрь|noiembrie|november|novembre|noviembre",
    "декабря|декабрь|decembrie|december|décembre|diciembre|dezember",
];
static NAMED_DATE: LazyLock<Regex> = LazyLock::new(|| {
    re(&format!(
        r"\b(\d{{1,2}})\.?\s+(?:de\s+)?({})(?:\s+(?:de\s+)?(\d{{4}})(?:\s+года)?)?\b",
        MONTHS.join("|")
    ))
});
static MONTH_DAY: LazyLock<Regex> = LazyLock::new(|| re(r"\b(\d{1,2})\s+числа\b"));
static DAY_WORD: LazyLock<Regex> = LazyLock::new(|| {
    re(
        r"\b(послезавтра|poimâine|poimaine|the day after tomorrow|après-demain|pasado mañana|übermorgen|завтра|mâine|maine|tomorrow|demain|mañana|morgen|сегодня|astăzi|azi|today|aujourd’hui|aujourd'hui|hoy|heute)\b",
    )
});
static PERIOD: LazyLock<Regex> = LazyLock::new(|| {
    re(
        r"\b(утром|утра|dimineața|dimineaţa|dimineata|in the morning|du matin|le matin|por la mañana|morgens|в обед|днём|дня|la prânz|at noon|à midi|al mediodía|mittags|вечером|вечера|seara|in the evening|du soir|le soir|de la tarde|abends|ночью|ночи|noaptea|at night|la nuit|de la noche|nachts)\b",
    )
});
static CLOCK: LazyLock<Regex> = LazyLock::new(|| {
    re(
        r"\b(?:(?:в|во|к|la ora|ora|la|at|à|a las|um)\s+)?(\d{1,2})(?:\s*[:.h]\s*(\d{2}))(?:\s*(a\.?m\.?|p\.?m\.?))?(?:\s+Uhr)?\b",
    )
});
static HOUR: LazyLock<Regex> = LazyLock::new(|| {
    re(r"\b(?:в|к|la ora|ora|la|at|à|a las|um)\s+(\d{1,2})(?:\s*(a\.?m\.?|p\.?m\.?))?(?:\s+Uhr)?\b")
});
// Speech services may spell out the hour even when the requested minute is exact.
const HOURS: [&str; 12] = [
    "один|час|unu|una|one|une|una|eins|ein",
    "два|две|două|doi|two|deux|dos|zwei",
    "три|trei|three|trois|tres|drei",
    "четыре|patru|four|quatre|cuatro|vier",
    "пять|cinci|five|cinq|cinco|fünf",
    "шесть|șase|six|seis|sechs",
    "семь|șapte|seven|sept|siete|sieben",
    "восемь|opt|eight|huit|ocho|acht",
    "девять|nouă|nine|neuf|nueve|neun",
    "десять|zece|ten|dix|diez|zehn",
    "одиннадцать|unsprezece|eleven|onze|once|elf",
    "двенадцать|doisprezece|douăsprezece|twelve|douze|doce|zwölf",
];
static SPOKEN_CLOCK: LazyLock<Regex> = LazyLock::new(|| {
    re(&format!(
        r"\b(?:в|la ora|ora|at|à|a la|a las|um)\s+({})(?:\s+(?:heures?|uhr))?(?:\s+(с половиной|și jumătate|et demie|y media|thirty|с четвертью|și un sfert|et quart|y cuarto|fifteen))?\b",
        HOURS.join("|")
    ))
});
static REPEAT: LazyLock<Regex> = LazyLock::new(|| {
    re(
        r"(?i)\b(?:повторяй\s+|повторять\s+|repetă\s+|repeat\s+|répéter\s+|repetir\s+|wiederhole\s+)?(?:каждые|каждую|каждое|каждый|каждую|fiecare|every|chaque|cada|jeden|jede|alle)\s+(?:(\d+)\s+)?(будний день|рабочий день|zi lucrătoare|weekday|jour ouvré|día laborable|werktag|минут[а-я]*|minute[s]?|minut[eo]s?|minuten|час[а-я]*|ore|oră|hours?|heures?|horas?|stunden?|день|дня|дней|zile|zi|days?|jours?|días?|tage?|недел[а-я]*|săptămână|weeks?|semaine|semana|woche|месяц[а-я]*|lună|months?|mois|mes|monate?|год[а-я]*|лет|an|years?|ans?|año|jahre?)\b",
    )
});
static REMIND: LazyLock<Regex> = LazyLock::new(|| {
    re(
        r"^\s*(?:напомни(?: мне)?|amintește-mi să|aminteşte-mi să|remind me to|rappelle-moi de|recuérdame|erinnere mich an)\b\s*",
    )
});
static OFFSET: LazyLock<Regex> =
    LazyLock::new(|| re(r"\bнапомни\s+за\s+(\d+)\s+(день|дня|дней|час[а-я]*|минут[а-я]*)\b"));
static IN_TIME: LazyLock<Regex> = LazyLock::new(|| {
    re(
        r"\b(?:через|peste|in|dans|en)\s+(\d+)\s*(час[а-я]*|ore|oră|hours?|heures?|horas?|stunden?|минут[а-я]*|minute[s]?|minutos?|minuten|день|дня|дней|zile|days?|jours?|días?|tage?)(?:\s+(?:и\s+|and\s+|și\s+|et\s+|y\s+|und\s+)?(\d+)\s*(?:минут[а-я]*|minutes?|minutos?|minuten))?\b",
    )
});
fn index_of(s: &str, list: &[&str]) -> usize {
    list.iter()
        .position(|group| group.split('|').any(|w| w == s.to_lowercase()))
        .expect("matched token")
}
fn unit(s: &str) -> Unit {
    let s = s.to_lowercase();
    if [
        "будний",
        "рабочий",
        "lucrătoare",
        "weekday",
        "ouvré",
        "laborable",
        "werktag",
    ]
    .iter()
    .any(|t| s.contains(t))
    {
        Unit::Workdays
    } else if s.starts_with("минут") || s.starts_with("minut") {
        Unit::Minutes
    } else if ["час", "oră", "ore", "hour", "heure", "hora", "stund"]
        .iter()
        .any(|t| s.starts_with(t))
    {
        Unit::Hours
    } else if ["недел", "săptăm", "week", "semaine", "semana", "woche"]
        .iter()
        .any(|t| s.starts_with(t))
    {
        Unit::Weeks
    } else if ["месяц", "lună", "month", "mois", "mes", "monat"]
        .iter()
        .any(|t| s.starts_with(t))
    {
        Unit::Months
    } else if ["год", "лет", "an", "year", "año", "jahr"]
        .iter()
        .any(|t| s.starts_with(t))
    {
        Unit::Years
    } else {
        Unit::Days
    }
}
fn period_time(s: &str, r: &Routine) -> NaiveTime {
    match s.to_lowercase().as_str() {
        "утром" | "утра" | "dimineața" | "dimineaţa" | "dimineata" | "in the morning"
        | "du matin" | "le matin" | "por la mañana" | "morgens" => r.morning,
        "вечером" | "вечера" | "seara" | "in the evening" | "du soir" | "le soir"
        | "de la tarde" | "abends" => r.evening,
        "ночью" | "ночи" | "noaptea" | "at night" | "la nuit" | "de la noche" | "nachts" => {
            r.night
        }
        _ => r.noon,
    }
}
fn next_monthday(
    today: NaiveDate,
    day: u32,
    month: Option<u32>,
    year: Option<i32>,
) -> Option<NaiveDate> {
    if let Some(y) = year {
        return NaiveDate::from_ymd_opt(y, month?, day);
    }
    let first = today.with_day(1)?;
    for offset in 0..=48 {
        let m = first.checked_add_months(Months::new(offset))?;
        if month.is_none() || month == Some(m.month()) {
            if let Some(date) = m.with_day(day) {
                if date >= today {
                    return Some(date);
                }
            }
        }
    }
    None
}
pub fn parse(text: &str, now: NaiveDateTime, routine: &Routine) -> Result<Reminder, ParseError> {
    let mut phrase = REMIND.replace(text.trim(), "").to_string();
    let repeat = take(&mut phrase, &REPEAT, |c| Repeat {
        count: c
            .get(1)
            .map_or(Some(1), |n| n.as_str().parse().ok())
            .unwrap_or(0),
        unit: unit(&c[2]),
    });
    if repeat.is_some_and(|r| r.count == 0 || r.count > 10000) {
        return Err(ParseError::InvalidInterval);
    }
    let lead = take(&mut phrase, &OFFSET, |c| {
        (c[1].parse::<i64>().ok(), unit(&c[2]))
    });
    let relative = take(&mut phrase, &IN_TIME, |c| {
        (
            c[1].parse::<u32>().ok(),
            unit(&c[2]),
            c.get(3)
                .and_then(|m| m.as_str().parse::<i64>().ok())
                .unwrap_or(0),
        )
    });
    let period = take(&mut phrase, &PERIOD, |c| c[1].to_owned());
    let clock = take(&mut phrase, &CLOCK, |c| {
        (
            c[1].parse::<u32>().unwrap(),
            c[2].parse::<u32>().unwrap(),
            c.get(3).map(|m| m.as_str().to_lowercase()),
        )
    })
    .or_else(|| {
        take(&mut phrase, &HOUR, |c| {
            (
                c[1].parse::<u32>().unwrap(),
                0,
                c.get(2).map(|m| m.as_str().to_lowercase()),
            )
        })
    });
    let clock = clock.or_else(|| {
        take(&mut phrase, &SPOKEN_CLOCK, |c| {
            let h = index_of(&c[1], &HOURS) as u32 + 1;
            let extra = c.get(2).map(|m| m.as_str().to_lowercase());
            let minutes = match extra.as_deref() {
                None => 0,
                Some("с четвертью" | "și un sfert" | "et quart" | "y cuarto" | "fifteen") => {
                    15
                }
                _ => 30,
            };
            (h, minutes, None)
        })
    });
    let mut minutes = period.as_deref().map(|p| period_time(p, routine));
    if let Some((mut h, m, meridiem)) = clock {
        if meridiem.is_some() && !(1..=12).contains(&h) {
            return Err(ParseError::InvalidTime);
        }
        if let Some(ap) = meridiem {
            h = h % 12 + if ap.starts_with('p') { 12 } else { 0 };
        } else if h < 12
            && period.as_ref().is_some_and(|p| {
                matches!(
                    p.to_lowercase().as_str(),
                    "вечера" | "вечером" | "дня" | "du soir" | "de la tarde" | "seara" | "abends"
                )
            })
        {
            h += 12;
        }
        minutes = Some(NaiveTime::from_hms_opt(h, m, 0).ok_or(ParseError::InvalidTime)?);
    }
    let today = now.date();
    let mut dates = Vec::new();
    if let Some((day, mon, year)) = take(&mut phrase, &NAMED_DATE, |c| {
        (
            c[1].parse::<u32>().unwrap(),
            index_of(&c[2], &MONTHS) as u32 + 1,
            c.get(3).map(|s| s.as_str().parse::<i32>().unwrap()),
        )
    }) {
        dates.push(next_monthday(today, day, Some(mon), year).ok_or(ParseError::InvalidDate)?);
    }
    if let Some(day) = take(&mut phrase, &MONTH_DAY, |c| c[1].parse::<u32>().unwrap()) {
        dates.push(next_monthday(today, day, None, None).ok_or(ParseError::InvalidDate)?);
    }
    if let Some(word) = take(&mut phrase, &DAY_WORD, |c| c[1].to_lowercase()) {
        let delta = match word.as_str() {
            "послезавтра"
            | "poimâine"
            | "poimaine"
            | "the day after tomorrow"
            | "après-demain"
            | "pasado mañana"
            | "übermorgen" => 2,
            "завтра" | "mâine" | "maine" | "tomorrow" | "demain" | "mañana" | "morgen" => 1,
            _ => 0,
        };
        dates.push(
            today
                .checked_add_signed(Duration::days(delta))
                .ok_or(ParseError::InvalidDate)?,
        );
    }
    if let Some(w) = take(&mut phrase, &WEEKDAY, |c| index_of(&c[1], &WEEKDAYS)) {
        let mut days = (w as i64 - i64::from(today.weekday().num_days_from_monday())).rem_euclid(7);
        if days == 0 && minutes.unwrap_or(routine.noon) <= now.time() {
            days = 7;
        }
        dates.push(
            today
                .checked_add_signed(Duration::days(days))
                .ok_or(ParseError::InvalidDate)?,
        );
    }
    if dates.len() > 1 || relative.is_some() && (!dates.is_empty() || minutes.is_some()) {
        return Err(ParseError::ConflictingDates);
    }
    let mut due = if let Some((count, u, extra)) = relative {
        let n = count.ok_or(ParseError::InvalidInterval)?;
        let time = Repeat { count: n, unit: u }
            .advance(now.with_second(0).unwrap().with_nanosecond(0).unwrap())
            .ok_or(ParseError::InvalidInterval)?;
        Some(
            time.checked_add_signed(
                Duration::try_minutes(extra).ok_or(ParseError::InvalidInterval)?,
            )
            .ok_or(ParseError::InvalidInterval)?,
        )
    } else if let Some(d) = dates.pop() {
        Some(d.and_time(minutes.unwrap_or(routine.noon)))
    } else if minutes.is_some() || repeat.is_some() {
        let t = today.and_time(minutes.unwrap_or(routine.noon));
        Some(if t <= now {
            t.checked_add_signed(Duration::days(1))
                .ok_or(ParseError::InvalidDate)?
        } else {
            t
        })
    } else {
        None
    };
    if let (
        Some(t),
        Some(Repeat {
            unit: Unit::Workdays,
            ..
        }),
    ) = (due, repeat)
    {
        if matches!(t.weekday(), Weekday::Sat | Weekday::Sun) {
            due = Repeat {
                count: 1,
                unit: Unit::Workdays,
            }
            .advance(t);
        }
    }
    let mut event_date = None;
    if let Some((n, u)) = lead {
        let n = n.ok_or(ParseError::InvalidInterval)?;
        let delta = match u {
            Unit::Days => Duration::try_days(n),
            Unit::Hours => Duration::try_hours(n),
            _ => Duration::try_minutes(n),
        }
        .ok_or(ParseError::InvalidInterval)?;
        let at = due.ok_or(ParseError::InvalidDate)?;
        event_date = Some(at.date());
        due = Some(
            at.checked_sub_signed(delta)
                .ok_or(ParseError::InvalidDate)?,
        );
    }
    let title = phrase
        .trim_matches(|c: char| c.is_whitespace() || ",.;:!?–—".contains(c))
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ");
    if title.is_empty() {
        return Err(ParseError::EmptyTitle);
    }
    Ok(Reminder {
        title,
        due,
        repeat,
        event_date,
    })
}
