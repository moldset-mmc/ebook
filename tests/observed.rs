use chrono::{NaiveDateTime, NaiveTime};
use ebook::reminder::{parse, Repeat, Routine, Unit};
fn dt(s: &str) -> NaiveDateTime {
    NaiveDateTime::parse_from_str(s, "%Y-%m-%d %H:%M").unwrap()
}
fn now() -> NaiveDateTime {
    dt("2026-11-29 20:32")
}
#[test]
fn seven_reference_examples() {
    let cases = [
        (
            "Напомни купить баклажаны завтра утром",
            "купить баклажаны",
            "2026-11-30 07:30",
            None,
        ),
        (
            "Напомни выключить борщ через 1 час 20 минут",
            "выключить борщ",
            "2026-11-29 21:52",
            None,
        ),
        (
            "День рождения Васи Ветрова 25 августа, повторяй каждый год",
            "День рождения Васи Ветрова",
            "2027-08-25 13:00",
            Some(Unit::Years),
        ),
        (
            "На работу в 7 утра, повторяй каждый будний день",
            "На работу",
            "2026-11-30 07:00",
            Some(Unit::Workdays),
        ),
        (
            "20 марта 2016 года начало сезона Формулы 1, напомни за 1 день",
            "начало сезона Формулы 1",
            "2016-03-19 13:00",
            None,
        ),
        (
            "Напомни заплатить за интернет 20 числа, повторяй каждый месяц",
            "заплатить за интернет",
            "2026-12-20 13:00",
            Some(Unit::Months),
        ),
        (
            "В следующий вторник начать ходить в бассейн",
            "начать ходить в бассейн",
            "2026-12-01 13:00",
            None,
        ),
    ];
    for (p, title, due, repeat) in cases {
        let r = parse(p, now(), &Routine::default()).unwrap();
        assert_eq!(r.title, title, "{p}");
        assert_eq!(r.due, Some(dt(due)), "{p}");
        assert_eq!(r.repeat.map(|r| r.unit), repeat, "{p}");
    }
    let historic = parse(cases[4].0, now(), &Routine::default()).unwrap();
    assert_eq!(historic.event_date.unwrap().to_string(), "2016-03-20");
}
#[test]
fn language_independent_weekdays() {
    for (phrase, title, due) in [
        (
            "Парикмахерская в понедельник в 13:30",
            "Парикмахерская",
            "2026-11-30 13:30",
        ),
        ("la lucru ora 11:00 luni", "la lucru", "2026-11-30 11:00"),
        ("la lucru ora 11:00 marți", "la lucru", "2026-12-01 11:00"),
        ("la lucru ora 11:00 vineri", "la lucru", "2026-12-04 11:00"),
        (
            "Hairdresser on Monday at 1:30 pm",
            "Hairdresser",
            "2026-11-30 13:30",
        ),
        ("Coiffeur lundi à 13h30", "Coiffeur", "2026-11-30 13:30"),
        (
            "Peluquería el lunes a las 13:30",
            "Peluquería",
            "2026-11-30 13:30",
        ),
        (
            "Friseur am Montag um 13:30 Uhr",
            "Friseur",
            "2026-11-30 13:30",
        ),
    ] {
        let r = parse(phrase, now(), &Routine::default()).unwrap();
        assert_eq!((r.title, r.due), (title.into(), Some(dt(due))), "{phrase}");
    }
}
#[test]
fn valid_schedule_only() {
    let r = Routine {
        morning: NaiveTime::from_hms_opt(8, 15, 0).unwrap(),
        ..Routine::default()
    };
    assert_eq!(
        parse("позвонить завтра утром", now(), &r).unwrap().due,
        Some(dt("2026-11-30 08:15"))
    );
    assert!(parse("завтра в 11:00", now(), &r).is_err());
    assert!(parse("проверка 31 февраля", now(), &r).is_err());
    assert!(parse("проверка в 25:30", now(), &r).is_err());
    assert!(parse("проверка завтра в пятницу", now(), &r).is_err());
    assert_eq!(parse("Scrie raportul", now(), &r).unwrap().due, None);
    assert_eq!(
        Repeat {
            count: 1,
            unit: Unit::Workdays
        }
        .advance(dt("2026-12-04 07:00")),
        Some(dt("2026-12-07 07:00"))
    );
}

#[test]
fn spoken_clock_words() {
    for (phrase, title, deadline) in [
        (
            "Peluquería el lunes a la una y media de la tarde",
            "Peluquería",
            "2026-11-30 13:30",
        ),
        (
            "la lucru ora unsprezece luni",
            "la lucru",
            "2026-11-30 11:00",
        ),
    ] {
        let r = parse(phrase, now(), &Routine::default()).unwrap();
        assert_eq!((r.title, r.due), (title.into(), Some(dt(deadline))));
    }
}
