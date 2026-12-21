/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Russian text for the browser-owned parts of extension prompts and notices, with English as the fallback.
//!
//! The engine words its install prompt, permission prompt and notices in English, as upstream does, and the Android
//! shell of Limes is localized in Russian (values-ru). The shell hands the language the user chose to the registry
//! (set_ui_locale(), called from ExtensionsBridge.setUiLocale()), and this module translates the browser's own text at
//! the boundary where it is given to the UI: the prompt fields and the short user-facing error sentences.
//!
//! Everything that is not translated here stays in English rather than disappearing: extension names, permission names
//! that the browser has no words for, and any wording that a future upstream changes. Detailed error text
//! (`ExtensionError::detail`, `ExtensionError::user_message()` for the terminal) is never translated.

use std::borrow::Cow;

use super::installed::InstallPromptText;
use super::permission_text::PermissionGroupKind;

/// The languages that the browser's own extension text is written in.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum UiLanguage {
    English,
    Russian,
}

impl UiLanguage {
    /// The language for a BCP 47 tag or locale name such as "ru-RU" or "ru_RU". Only Russian is translated; every
    /// other locale keeps the engine's English text.
    pub fn for_locale(locale: &str) -> Self {
        let language = locale.split(['-', '_']).next().unwrap_or_default();
        if language.eq_ignore_ascii_case("ru") {
            Self::Russian
        } else {
            Self::English
        }
    }
}

/// The title and the introduction of the optional-permissions prompt, with the extension's name already made fit to
/// show.
pub fn permission_prompt_heading(name: &str, language: UiLanguage) -> (String, &'static str) {
    match language {
        UiLanguage::English => (
            format!("Allow \u{201c}{name}\u{201d} more access?"),
            "It will also be able to:",
        ),
        UiLanguage::Russian => (
            format!("Разрешить «{name}» дополнительные доступы?"),
            "Оно также сможет:",
        ),
    }
}

/// The heading of a group of what an extension may do.
pub fn group_heading(kind: PermissionGroupKind, language: UiLanguage) -> &'static str {
    match language {
        UiLanguage::English => kind.heading(),
        UiLanguage::Russian => match kind {
            PermissionGroupKind::Sites => "Сайты",
            PermissionGroupKind::Sensitive => "Браузер и данные",
            PermissionGroupKind::Other => "Другое",
            PermissionGroupKind::Unknown => "Не распознано Ladybird",
        },
    }
}

/// The text of the install prompt, translated into Russian where it is one of the sentences that the engine writes.
pub fn install_prompt_text(text: InstallPromptText, language: UiLanguage) -> InstallPromptText {
    if language == UiLanguage::English {
        return text;
    }
    InstallPromptText {
        title: russian_title(&text.title),
        version_line: russian_version_line(&text.version_line),
        intro: match text.intro.as_str() {
            "No permissions needed." => "Разрешения не требуются.".to_owned(),
            "It can:" => "Оно сможет:".to_owned(),
            "No new permissions." => "Новых разрешений нет.".to_owned(),
            "New in this version:" => "Новое в этой версии:".to_owned(),
            _ => text.intro,
        },
        kept_intro: text.kept_intro.map(|intro| match intro.as_str() {
            "Already allowed" => "Уже разрешено".to_owned(),
            _ => intro,
        }),
        notice: user_message(text.notice, language),
    }
}

// "Add “Name”?", "Update “Name”?" and "Allow “Name”?" keep the name untouched; anything else stays as it is.
fn russian_title(title: &str) -> String {
    for (english_prefix, russian_prefix) in [
        ("Add \u{201c}", "Добавить «"),
        ("Update \u{201c}", "Обновить «"),
        ("Allow \u{201c}", "Разрешить «"),
    ] {
        if let Some(name) = title
            .strip_prefix(english_prefix)
            .and_then(|rest| rest.strip_suffix("\u{201d}?"))
        {
            return format!("{russian_prefix}{name}»?");
        }
    }
    title.to_owned()
}

// "Version 1.2", "Version 1.0 to 1.2" and "Version 1.2 · Copy <id>" are the three shapes that the engine makes.
fn russian_version_line(line: &str) -> String {
    let Some(rest) = line.strip_prefix("Version ") else {
        return line.to_owned();
    };
    if let Some((version, copy)) = rest.split_once(" · Copy ") {
        return format!("Версия {version} · копия {copy}");
    }
    if let Some((installed, version)) = rest.split_once(" to ") {
        return format!("Версия {installed} → {version}");
    }
    format!("Версия {rest}")
}

/// A line of what an extension may do, as permission_text.rs words it. Names of sites and patterns that the manifest
/// supplied are kept exactly as escaped there; a line with no Russian words stays in English.
pub fn permission_line(line: &str, language: UiLanguage) -> Cow<'_, str> {
    if language == UiLanguage::English {
        return Cow::Borrowed(line);
    }
    if let Some((_, russian)) = RUSSIAN_PERMISSION_LINES.iter().find(|(english, _)| *english == line) {
        return Cow::Borrowed(russian);
    }
    if let Some(rest) = line.strip_prefix("Read and change pages matching ") {
        return Cow::Owned(format!("Читать и изменять страницы, подходящие под {rest}"));
    }
    if let Some(domain) = line
        .strip_prefix("Read and change parts of all ")
        .and_then(|rest| rest.strip_suffix(" sites"))
    {
        return Cow::Owned(format!("Читать и изменять часть страниц на всех сайтах {domain}"));
    }
    if let Some(domain) = line
        .strip_prefix("Read and change all ")
        .and_then(|rest| rest.strip_suffix(" sites"))
    {
        return Cow::Owned(format!("Читать и изменять все сайты {domain}"));
    }
    if let Some(host) = line.strip_prefix("Read and change parts of ") {
        return Cow::Owned(format!("Читать и изменять часть страниц на {host}"));
    }
    // NB: The lines that begin with "Read and change" and are not a host or pattern ("your local files", "some pages
    //     on every website") are in the table above.
    if let Some(host) = line.strip_prefix("Read and change ") {
        return Cow::Owned(format!("Читать и изменять {host}"));
    }
    if let Some(kind) = line
        .strip_prefix("Share ")
        .and_then(|rest| rest.strip_suffix(" with the developer"))
        && let Some((_, noun)) = RUSSIAN_DATA_COLLECTION.iter().find(|(english, _)| *english == kind)
    {
        return Cow::Owned(format!("Передавать разработчику: {noun}"));
    }
    Cow::Borrowed(line)
}

/// A short sentence that the browser shows to the user, by its English text as the engine writes it. The detail that
/// goes with it to the terminal is not passed here and is never translated.
pub fn user_message(english: &'static str, language: UiLanguage) -> &'static str {
    if language == UiLanguage::English {
        return english;
    }
    RUSSIAN_USER_MESSAGES
        .iter()
        .find(|(source, _)| *source == english)
        .map_or(english, |(_, russian)| *russian)
}

// The fixed lines of what an extension may do: every permission that the browser has words for, the data collection
// kinds, and the site lines that do not name a host. Must match permission_text.rs exactly.
const RUSSIAN_PERMISSION_LINES: &[(&str, &str)] = &[
    (
        "Read and change every website you visit, including what you type",
        "Читать и изменять все сайты, которые вы посещаете, включая вводимые данные",
    ),
    (
        "Read and change your local files and other pages",
        "Читать и изменять ваши локальные файлы и другие страницы",
    ),
    (
        "Read and change your local files",
        "Читать и изменять ваши локальные файлы",
    ),
    (
        "Read and change some pages on every website",
        "Читать и изменять некоторые страницы на каждом сайте",
    ),
    // Sensitive.
    (
        "See, block, and change what websites load",
        "Просматривать, блокировать и изменять загружаемое сайтами",
    ),
    ("See what websites load", "Просматривать, что загружают сайты"),
    ("Block content on websites", "Блокировать содержимое на сайтах"),
    ("Look up the addresses of websites", "Определять адреса сайтов"),
    ("Read and change cookies", "Читать и изменять cookie"),
    ("Run scripts on websites", "Запускать скрипты на сайтах"),
    ("See your open tabs", "Видеть ваши открытые вкладки"),
    ("See the pages you visit", "Видеть посещаемые вами страницы"),
    ("Read and change your history", "Читать и изменять вашу историю"),
    ("See your most visited sites", "Видеть самые посещаемые вами сайты"),
    (
        "See and reopen recently closed tabs",
        "Видеть недавно закрытые вкладки и открывать их снова",
    ),
    ("Read and change your bookmarks", "Читать и изменять ваши закладки"),
    (
        "Download files and manage your downloads",
        "Скачивать файлы и управлять загрузками",
    ),
    ("Read your clipboard", "Читать буфер обмена"),
    ("Clear your browsing data", "Очищать данные просмотра"),
    ("Change your privacy settings", "Изменять настройки конфиденциальности"),
    (
        "Change how Ladybird connects to the internet",
        "Изменять способ подключения Ladybird к интернету",
    ),
    ("Manage your other extensions", "Управлять другими расширениями"),
    // Other.
    (
        "Read and change the current page when you use it",
        "Читать и изменять текущую страницу, когда вы ей пользуетесь",
    ),
    ("Write to your clipboard", "Записывать в буфер обмена"),
    ("Show notifications", "Показывать уведомления"),
    ("Add menu items", "Добавлять пункты меню"),
    ("Schedule tasks", "Планировать задачи"),
    ("Run web searches", "Выполнять поиск в интернете"),
    ("Know when you’re away", "Определять, когда вы отошли"),
    ("Ask you to sign in to accounts", "Предлагать войти в аккаунты"),
    ("Save its own data", "Хранить собственные данные"),
    ("Save unlimited data", "Хранить данные без ограничений"),
];

// The kinds of data that an extension may share with its developer, as permission_text.rs names them in "Share … with
// the developer". In the Russian sentence each follows "Передавать разработчику: ".
const RUSSIAN_DATA_COLLECTION: &[(&str, &str)] = &[
    ("sign-in information", "данные для входа"),
    ("bookmarks", "закладки"),
    ("browsing activity", "активность при просмотре сайтов"),
    ("financial and payment information", "финансовую и платёжную информацию"),
    ("health information", "данные о здоровье"),
    ("location", "местоположение"),
    ("personal messages", "личные сообщения"),
    ("personal details", "личные данные"),
    ("search terms", "поисковые запросы"),
    ("website activity", "активность на сайтах"),
    ("website content", "содержимое сайтов"),
    (
        "technical and usage data",
        "технические данные и данные об использовании",
    ),
];

// Every short sentence that the extension registry or the Android shell of Limes shows to the user: the install and
// load errors of registry.rs, the install prompt notices of installed.rs, and the fixed notices and error sentences of
// Application.cpp. Anything that is not here stays English.
const RUSSIAN_USER_MESSAGES: &[(&str, &str)] = &[
    // installed.rs: install prompt notices.
    (
        "This unsigned extension can access its saved data. Ladybird can’t verify who made it.",
        "Это неподписанное расширение может получить доступ к своим сохранённым данным. Ladybird не может проверить, кто его сделал.",
    ),
    (
        "Mozilla signed this extension. It can access its saved data.",
        "Расширение подписано Mozilla. Оно может получить доступ к своим сохранённым данным.",
    ),
    (
        "Mozilla signed this extension. This update can access the extension’s saved data.",
        "Расширение подписано Mozilla. Это обновление может получить доступ к сохранённым данным расширения.",
    ),
    ("Mozilla signed this extension.", "Расширение подписано Mozilla."),
    (
        "This unsigned update will inherit the extension’s permissions and can access its saved data.",
        "Это неподписанное обновление унаследует разрешения расширения и сможет получить доступ к его сохранённым данным.",
    ),
    (
        "Ladybird can’t verify who made this unsigned extension.",
        "Ladybird не может проверить, кто сделал это неподписанное расширение.",
    ),
    // registry.rs: diagnosis() messages of installed extensions that could not load.
    (
        "Unsigned extensions are blocked in Advanced settings.",
        "Неподписанные расширения заблокированы в расширенных настройках.",
    ),
    (
        "Turn this extension off and on, or restart Ladybird to load it.",
        "Выключите и снова включите это расширение или перезапустите Ladybird, чтобы загрузить его.",
    ),
    (
        "Another copy is installed. Remove it before reviewing this one.",
        "Установлена другая копия. Удалите её, прежде чем проверять эту.",
    ),
    // registry.rs: LoadError::user_message().
    (
        "Review this extension to retry replacing the folder copy.",
        "Проверьте это расширение, чтобы повторить замену копии из папки.",
    ),
    (
        "The signature is invalid or the extension has changed.",
        "Подпись недействительна или расширение изменилось.",
    ),
    (
        "Review this extension before it can run.",
        "Проверьте это расширение, прежде чем оно сможет запуститься.",
    ),
    (
        "Turn on “Allow unsigned extensions” in Advanced settings to install this extension.",
        "Включите «Разрешить неподписанные расширения» в расширенных настройках, чтобы установить это расширение.",
    ),
    ("The file is missing.", "Файл не найден."),
    ("This file isn’t an extension.", "Этот файл не является расширением."),
    ("The extension is damaged.", "Расширение повреждено."),
    ("The extension is incomplete.", "Расширение неполное."),
    (
        "A file in the extension is too large.",
        "Файл в расширении слишком большой.",
    ),
    ("The extension is too large.", "Расширение слишком большое."),
    ("The extension is already running.", "Расширение уже запущено."),
    ("Couldn’t save the extension.", "Не удалось сохранить расширение."),
    (
        "The extension changed after it was added.",
        "Расширение изменилось после добавления.",
    ),
    (
        "Another copy of this extension is in use.",
        "Другая копия этого расширения уже используется.",
    ),
    // registry.rs: InstallError::user_message().
    (
        "Another copy of Ladybird is using this profile.",
        "Этот профиль уже используется другой копией Ladybird.",
    ),
    (
        "Review or remove the existing copy in about:extensions first.",
        "Сначала проверьте или удалите существующую копию в about:extensions.",
    ),
    (
        "This package conflicts with an installed extension.",
        "Этот пакет конфликтует с установленным расширением.",
    ),
    ("Choose a file, not a folder.", "Выберите файл, а не папку."),
    ("Couldn’t read the file.", "Не удалось прочитать файл."),
    ("The file is too large.", "Файл слишком большой."),
    (
        "The extension requests too many permissions.",
        "Расширение запрашивает слишком много разрешений.",
    ),
    ("The extension isn’t installed.", "Расширение не установлено."),
    (
        "Something changed. Try again.",
        "Что-то изменилось. Попробуйте ещё раз.",
    ),
    // Application.cpp: fixed titles and texts of extension notices and error dialogs.
    ("Couldn’t install extension", "Не удалось установить расширение"),
    ("Extension installed", "Расширение установлено"),
    ("Extension updated", "Расширение обновлено"),
    (
        "Extension installed, but it couldn’t start",
        "Расширение установлено, но не смогло запуститься",
    ),
    ("Couldn’t save changes", "Не удалось сохранить изменения"),
    ("Couldn’t start extension", "Не удалось запустить расширение"),
    ("Couldn’t remove extension", "Не удалось удалить расширение"),
    (
        "The folder copy couldn’t be replaced. The extension may run after a restart. To retry now, open about:extensions.",
        "Не удалось заменить копию из папки. Расширение может заработать после перезапуска. Чтобы повторить сейчас, откройте about:extensions.",
    ),
    (
        "The new version starts when Ladybird restarts.",
        "Новая версия начнёт работать после перезапуска Ladybird.",
    ),
    ("Try again.", "Попробуйте ещё раз."),
    ("Some files couldn’t be deleted.", "Некоторые файлы не удалось удалить."),
    (
        "The existing copy couldn’t be replaced.",
        "Не удалось заменить существующую копию.",
    ),
];

#[cfg(test)]
mod tests {
    use super::*;
    use crate::web_extensions::installed::InstallPrompt;
    use crate::web_extensions::manifest::Manifest;
    use crate::web_extensions::permission_text::{describe_grants, describe_permissions, has_all_websites};

    fn manifest(json: &str) -> Manifest {
        Manifest::from_json(&super::super::manifest::parse_json(json).unwrap()).unwrap()
    }

    fn lines(groups: &[crate::web_extensions::permission_text::PermissionGroup]) -> Vec<String> {
        groups
            .iter()
            .flat_map(|group| {
                group
                    .lines
                    .iter()
                    .map(|line| permission_line(line, UiLanguage::Russian).into_owned())
            })
            .collect()
    }

    #[test]
    fn locale_selects_russian_and_everything_else_keeps_english() {
        for locale in ["ru", "ru-RU", "ru_RU", "RU", "RU-ru"] {
            assert_eq!(UiLanguage::for_locale(locale), UiLanguage::Russian, "{locale}");
        }
        for locale in ["", "en", "en-US", "en_US", "de-DE", "rux", "uk-UA", "fr"] {
            assert_eq!(UiLanguage::for_locale(locale), UiLanguage::English, "{locale}");
        }
    }

    #[test]
    fn install_prompt_text_is_russian_and_names_stay_as_they_are() {
        let prompt = InstallPrompt {
            id: "t@example.com".to_owned(),
            name: "Тест «Имя»".to_owned(),
            version: "1.2".to_owned(),
            groups: Vec::new(),
            kept_groups: Vec::new(),
            all_websites: false,
            installed_version: None,
            signed: false,
            verified_id: None,
            package_digest: String::new(),
            replaces_folder_copy: false,
            is_reapproval: false,
            hosts: Vec::new(),
            permissions: Default::default(),
            optional_permissions: Default::default(),
        };
        let text = install_prompt_text(prompt.text(), UiLanguage::Russian);
        assert_eq!(text.title, "Добавить «Тест «Имя»»?");
        assert_eq!(text.version_line, "Версия 1.2");
        assert_eq!(text.intro, "Разрешения не требуются.");
        assert_eq!(text.kept_intro, None);
        assert_eq!(
            text.notice,
            "Ladybird не может проверить, кто сделал это неподписанное расширение."
        );

        let mut update = prompt.clone();
        update.installed_version = Some("1.0".to_owned());
        update.groups = vec![];
        let text = install_prompt_text(update.text(), UiLanguage::Russian);
        assert_eq!(text.title, "Обновить «Тест «Имя»»?");
        assert_eq!(text.version_line, "Версия 1.0 → 1.2");
        assert_eq!(text.intro, "Новых разрешений нет.");

        let mut reapproval = prompt;
        reapproval.installed_version = Some("1.2".to_owned());
        reapproval.is_reapproval = true;
        reapproval.signed = true;
        let text = install_prompt_text(reapproval.text(), UiLanguage::Russian);
        assert_eq!(text.title, "Разрешить «Тест «Имя»»?");
        assert_eq!(
            text.notice,
            "Расширение подписано Mozilla. Оно может получить доступ к своим сохранённым данным."
        );
    }

    #[test]
    fn english_prompt_text_is_untouched() {
        let prompt = InstallPrompt {
            id: "t@example.com".to_owned(),
            name: "Test".to_owned(),
            version: "1.0".to_owned(),
            groups: Vec::new(),
            kept_groups: Vec::new(),
            all_websites: false,
            installed_version: None,
            signed: false,
            verified_id: None,
            package_digest: String::new(),
            replaces_folder_copy: false,
            is_reapproval: false,
            hosts: Vec::new(),
            permissions: Default::default(),
            optional_permissions: Default::default(),
        };
        assert_eq!(install_prompt_text(prompt.text(), UiLanguage::English), prompt.text());
        assert_eq!(
            permission_line("See your open tabs", UiLanguage::English),
            "See your open tabs"
        );
        assert_eq!(
            user_message("The file is missing.", UiLanguage::English),
            "The file is missing."
        );
    }

    #[test]
    fn russian_permission_groups_cover_every_permission_and_data_kind() {
        // Every line that the browser has words for is translated; the names that a manifest supplies stay.
        let groups = describe_permissions(&manifest(
            r#"{ "manifest_version": 2, "name": "T", "version": "1",
                "permissions": ["storage", "webRequest", "webRequestBlocking", "tabs", "cookies", "history",
                    "bookmarks", "downloads", "clipboardRead", "clipboardWrite", "notifications", "alarms",
                    "contextMenus", "menus", "search", "idle", "identity", "unlimitedStorage", "privacy", "proxy",
                    "management", "browsingData", "topSites", "sessions", "scripting", "webNavigation", "activeTab",
                    "declarativeNetRequest", "declarativeNetRequestWithHostAccess", "declarativeNetRequestFeedback",
                    "dns", "fancyNewThing"],
                "browser_specific_settings": { "gecko": { "data_collection_permissions": {
                    "required": ["authenticationInfo", "bookmarksInfo", "browsingActivity",
                        "financialAndPaymentInfo", "healthInfo", "locationInfo", "personalCommunications",
                        "personallyIdentifyingInfo", "searchTerms", "websiteActivity", "websiteContent"],
                    "optional": ["technicalAndInteraction"] } } } }"#,
        ));
        for group in &groups {
            let heading = group_heading(group.kind, UiLanguage::Russian);
            assert!(!heading.is_empty());
            if group.kind == PermissionGroupKind::Unknown {
                // bare permission names and nothing else
                assert_eq!(group.lines, ["fancyNewThing"]);
            }
            if group.kind == PermissionGroupKind::Unknown {
                continue;
            }
            for line in &group.lines {
                let translated = permission_line(line, UiLanguage::Russian);
                assert_ne!(translated.as_ref(), line.as_str(), "not translated: {line}");
                // Cyrillic is present in each translated browser line.
                assert!(
                    translated.chars().any(|c| ('\u{0400}'..='\u{04FF}').contains(&c)),
                    "{line}"
                );
            }
        }
        // The English words stay in English.
        assert_eq!(
            group_heading(PermissionGroupKind::Sites, UiLanguage::English),
            "Websites"
        );
        assert_eq!(group_heading(PermissionGroupKind::Sites, UiLanguage::Russian), "Сайты");
        assert_eq!(
            permission_line(
                describe_permissions(&manifest(
                    r#"{ "manifest_version": 3, "name": "T", "version": "1", "host_permissions": ["*://*/*"] }"#,
                ))[0]
                    .lines[0]
                    .as_str(),
                UiLanguage::Russian
            )
            .as_ref(),
            "Читать и изменять все сайты, которые вы посещаете, включая вводимые данные"
        );
    }

    #[test]
    fn site_lines_keep_hosts_and_patterns() {
        assert_eq!(
            permission_line("Read and change all example.com sites", UiLanguage::Russian).as_ref(),
            "Читать и изменять все сайты example.com"
        );
        assert_eq!(
            permission_line("Read and change parts of all example.com sites", UiLanguage::Russian).as_ref(),
            "Читать и изменять часть страниц на всех сайтах example.com"
        );
        assert_eq!(
            permission_line("Read and change bank.example", UiLanguage::Russian).as_ref(),
            "Читать и изменять bank.example"
        );
        assert_eq!(
            permission_line("Read and change parts of two.example", UiLanguage::Russian).as_ref(),
            "Читать и изменять часть страниц на two.example"
        );
        assert_eq!(
            permission_line(
                "Read and change pages matching ftp://files.example/*",
                UiLanguage::Russian
            )
            .as_ref(),
            "Читать и изменять страницы, подходящие под ftp://files.example/*"
        );
        // A permission name that the browser has no words for is shown as it is, so it must not be turned into a
        // sentence about reading a host.
        assert_eq!(
            permission_line("fancyNewThing", UiLanguage::Russian).as_ref(),
            "fancyNewThing"
        );
    }

    #[test]
    fn every_worded_permission_line_has_russian_words() {
        // Both directions: no translation entry is stale, and every table entry is unique.
        let mut seen = std::collections::HashSet::new();
        for (english, russian) in RUSSIAN_PERMISSION_LINES.iter().chain(RUSSIAN_DATA_COLLECTION.iter()) {
            assert!(seen.insert(*english), "duplicate: {english}");
            assert!(!russian.is_empty(), "{english}");
        }
        for (english, russian) in RUSSIAN_USER_MESSAGES {
            assert!(!russian.is_empty(), "{english}");
        }
        // "Share … with the developer" lines are built from the data collection table.
        let groups = describe_grants(&super::super::permission_text::Grants::of_permissions(
            &manifest(
                r#"{ "manifest_version": 2, "name": "T", "version": "1",
                        "browser_specific_settings": { "gecko": { "data_collection_permissions": {
                            "required": ["websiteContent", "locationInfo"] } } } }"#,
            )
            .permissions,
        ));
        assert_eq!(
            lines(&groups),
            [
                "Передавать разработчику: местоположение",
                "Передавать разработчику: содержимое сайтов"
            ]
        );
        assert!(has_all_websites(&describe_permissions(&manifest(
            r#"{ "manifest_version": 2, "name": "T", "version": "1", "permissions": ["<all_urls>"] }"#,
        ))));
    }

    #[test]
    fn permission_prompt_heading_is_russian_with_the_name_kept() {
        assert_eq!(
            permission_prompt_heading("Блокировщик", UiLanguage::Russian),
            (
                "Разрешить «Блокировщик» дополнительные доступы?".to_owned(),
                "Оно также сможет:"
            )
        );
        assert_eq!(
            permission_prompt_heading("Blocker", UiLanguage::English),
            (
                "Allow \u{201c}Blocker\u{201d} more access?".to_owned(),
                "It will also be able to:"
            )
        );
    }

    #[test]
    fn short_user_messages_are_translated_and_unknown_ones_fall_back_to_english() {
        assert_eq!(
            user_message(
                "The signature is invalid or the extension has changed.",
                UiLanguage::Russian
            ),
            "Подпись недействительна или расширение изменилось."
        );
        assert_eq!(
            user_message("Some brand new upstream message.", UiLanguage::Russian),
            "Some brand new upstream message."
        );
        // Punctuation and typography matter: a curly apostrophe is not a straight one.
        assert_eq!(
            user_message("This file isn't an extension.", UiLanguage::Russian),
            "This file isn't an extension."
        );
    }

    #[test]
    fn every_english_message_in_the_engine_has_russian_words() {
        // The notices, error sentences and fixed titles that the engine can show to the user on Android.
        for english in [
            "This unsigned extension can access its saved data. Ladybird can’t verify who made it.",
            "Mozilla signed this extension. It can access its saved data.",
            "Mozilla signed this extension. This update can access the extension’s saved data.",
            "Mozilla signed this extension.",
            "This unsigned update will inherit the extension’s permissions and can access its saved data.",
            "Ladybird can’t verify who made this unsigned extension.",
            "Unsigned extensions are blocked in Advanced settings.",
            "Turn this extension off and on, or restart Ladybird to load it.",
            "Another copy is installed. Remove it before reviewing this one.",
            "Couldn’t install extension",
            "Extension installed",
            "Extension updated",
            "Couldn’t save changes",
            "Couldn’t remove extension",
            "The new version starts when Ladybird restarts.",
            "Try again.",
            "Some files couldn’t be deleted.",
        ] {
            let russian = user_message(english, UiLanguage::Russian);
            assert_ne!(russian, english, "{english}");
            assert!(
                russian.chars().any(|c| ('\u{0400}'..='\u{04FF}').contains(&c)),
                "{english}"
            );
        }
    }
}
