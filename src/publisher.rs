/// Names come from the application locale. The publisher identity is shared by all locales.
pub const NAME: &str = env!("CARGO_PKG_AUTHORS");
pub const WEBSITE: &str = env!("CARGO_PKG_HOMEPAGE");
pub const VERSION: &str = env!("CARGO_PKG_VERSION");

pub struct PublisherLabels {
    pub about: &'static str,
    pub publisher: &'static str,
    pub website: &'static str,
    pub version: &'static str,
}

pub fn labels(language_tag: &str) -> PublisherLabels {
    let parts = match language_tag
        .split(['-', '_'])
        .next()
        .unwrap_or("")
        .to_ascii_lowercase()
        .as_str()
    {
        "ru" => ["О приложении", "Издатель", "Сайт издателя", "Версия"],
        "ro" => [
            "Despre aplicație",
            "Editor",
            "Site-ul editorului",
            "Versiune",
        ],
        "fr" => ["À propos", "Éditeur", "Site de l’éditeur", "Version"],
        "es" => ["Acerca de", "Editor", "Sitio web del editor", "Versión"],
        "de" => [
            "Über die App",
            "Herausgeber",
            "Website des Herausgebers",
            "Version",
        ],
        _ => ["About", "Publisher", "Publisher website", "Version"],
    };
    PublisherLabels {
        about: parts[0],
        publisher: parts[1],
        website: parts[2],
        version: parts[3],
    }
}

pub struct LogoPair {
    pub light: &'static str,
    pub dark: &'static str,
}

pub const MASTER: LogoPair = LogoPair {
    light: include_str!("../assets/brand/EVECTUM_Original_Master_On_Light_Transparent.svg"),
    dark: include_str!("../assets/brand/EVECTUM_Original_Master_On_Dark_Transparent.svg"),
};
pub const SIGNATURE: LogoPair = LogoPair {
    light: include_str!("../assets/brand/EVECTUM_Original_Signature_On_Light_Transparent.svg"),
    dark: include_str!("../assets/brand/EVECTUM_Original_Signature_On_Dark_Transparent.svg"),
};

fn css_image(svg: &str) -> String {
    let mut data = String::from("url(\"data:image/svg+xml,");
    for byte in svg.bytes() {
        if byte.is_ascii_alphanumeric() || b"-._~".contains(&byte) {
            data.push(char::from(byte));
        } else {
            use std::fmt::Write;
            write!(&mut data, "%{byte:02X}").expect("string formatting");
        }
    }
    data.push_str("\")");
    data
}

/// A standalone publisher page with embedded, verifiable original vector files.
pub fn about_page(language: &str, theme: &str) -> String {
    let locale = match language.split(['-', '_']).next().unwrap_or("") {
        lang @ ("ru" | "ro" | "en" | "fr" | "es" | "de") => lang,
        _ => "en",
    };
    let theme = match theme {
        "dark" | "light" => theme,
        _ => "auto",
    };
    let labels = labels(locale);
    let images = format!(
        "<style>:root{{--light-logo:{};--dark-logo:{};--light-signature:{};--dark-signature:{}}}</style>",
        css_image(MASTER.light), css_image(MASTER.dark), css_image(SIGNATURE.light), css_image(SIGNATURE.dark)
    );
    include_str!("../ui/about.html")
        .replace("</head>", &(images + "</head>"))
        .replace("@LANG@", locale)
        .replace("@THEME@", theme)
        .replace("@ABOUT@", labels.about)
        .replace("@PUBLISHER@", labels.publisher)
        .replace("@SITE@", labels.website)
        .replace("@VERSION_LABEL@", labels.version)
        .replace("@VERSION@", VERSION)
        .replace("@HOME@", WEBSITE)
}
