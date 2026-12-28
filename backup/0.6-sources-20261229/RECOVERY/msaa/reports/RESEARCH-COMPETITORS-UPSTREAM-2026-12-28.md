# Конкуренты и upstream Ladybird — обзор на 28.12.2026

> Источники — внешние страницы (даты указаны); факты отделены от выводов. Ничего в коде/сайте не менялось. Собрано для 0.5.9+.

## 1. Upstream Ladybird

**Релизы:** 2026.52.0 — 22.12.2026, 2026.52.1 — 28.12.2026 (alpha); до этого 2026.51.2 (21.12), 2026.51.1 (17.12), 2026.51.0 (16.12). Наш engine-база — master, вобранный 23–24.12 (`feat/upstream-2026.53-picks`), т.е. между 2026.52.0 и 2026.52.1.

### 2026.52.1 (28.12) — «crashes a lot less … makes browsing safer»
- **Security/privacy:** адресная строка показывает реальный адрес при медленном редиректе и защищена от перезаписи вводом (PR #20512); сайты не могут открывать/фреймить `about:` страницы (#20442); страница выходит из fullscreen при диалоге/запросе камеры/локации/пароля (#20350); HTTPS при имени с точкой `example.com.` (#20378); расширения не раскрывают свой уникальный адрес сайтам (#19920); `blob:`/popup строже изолированы по сайтам (#20439/#20523); принятый сертификат сайта не доверяет сертификату HTTPS-прокси (#20381); правила content-blocking не могут подгружать картинки/стили (#20357); terminal-mode и cookies per-site.
- **Stability:** падения на Stack Overflow, weather.gov, TradingView charts (#19873/#19918); веб-шрифты (Google Translate, Codeforces) (#19791); падение при скролле/вводе в умершей вкладке (#19971/#20351); огромный title / большие IPC (#20514/#20515); несколько 2D-canvas (#19702); закрывающиеся popover-анимации (#19929); удалённые файлы у запущенного Ladybird (#19794/#20375); ARM Linux 512 GiB VA (#20114); screen reader named-by (#20140); CSS grids/counters/calc (#20046/#20132); workers/WASM/abort/forced dark.
- **Web compat:** subgrid+auto margins; Hetzner Console; GitLab download; unmute→mute видео; LinkedIn scrollbar; WebRTC data channels (Zoom); text color/size/alignment; и др.
- **Вывод:** это в основном security + stability волна; для Limes — высокий приоритет cherry-pick, особенно #20512/#20442/#20350/#19920/#20439/#20357/#19791/#19971/#20514.

### 2026.52.0 (22.12) — расширения, sidebars, пароли, UI
- **Extensions:** sidebar рядом со страницей (#18670); разрешение private windows (off by default, #18949); native messaging (#19127); keyboard shortcuts команд (#19060); extension new-tab page/sign-in (#18952/#18843); старые AMO-расширения с «refused» подписью (#19062); Bitwarden autofill списком (#19053).
- **UI:** HTTP-auth (логин/пароль) (#18036); `<datalist>` suggestions (#18112); мультивыбор закладок (#19486); autocomplete сайта после одного визита + локальная сеть (#19088/#19076); IDN (#17678); зум картинки в своей вкладке (#19050); новый app icon (#18608).
- **Web compat:** Microsoft Teams звонки (#19144); SVG markers/animateTransform (#16396/#18476); shape-outside/text-autospace (#19227/#19398); CSS ident()/random-item()/revert-rule (#18915/#18415); Google Store carousels, GitLab MR files; ESPN/Yahoo.
- **Performance:** JS-память чистится мелкими шагами/в idle — Speedometer 3 +~3% (#19270/#19419).

### Master после 24.12 (100 коммитов 24–28.12; часть могла войти в наши picks — проверять `git cat-file -e` при отборе)
- **LibWeb style/DOM performance (28.12):** «Compare each two style records of a pass once»; «Look up what a moved position reaches once per pass»; «Look for changed rules only at the end of the match lists»; «Take changed rules out of a shared index in one pass»; «Look for orthogonal flows only where some text is vertical»; «Group the payload handles of computed values at compile time»; «Sort invalidation notes by element with a stable sort»; «Walk children once when no paint phase paints them»; «Read opaque border insets only for background images». → **прямо в тему Q1/стилевого перфа** — стоит прочитать/портировать в Q1-волну.
- **LibJS:** Object.assign без native call; объектные литералы с копией; bound functions length/name на месте; новые массивы вместе с элементами; rope-сравнения по половинам; array→primitive без вызова методов; **JIT:** «Keep JIT code in use until its replacement is compiled»; «Remember that objects left a shape that JIT code relied on». → JIT-корректность + Q2/Q4.
- **Compositor/графика:** «Draw inset shadows without a path operation» (может убрать `inner-box-shadow` из rejected-runs hybrid); «Release caches of glyphs and paths after 10 idle seconds»; «Let go of recent fonts once nothing is drawn»; Skia/Metal (macOS — не наш путь).
- **Web compat/фиксы:** `::first-line`; popover/picker lifecycle (закрытие input-picker/color-picker при уходе); form implicit submission trusted click; event timestamps/realm; table/sticky/counter fixes; extension API fixes (tabs.executeScript, webNavigation, script injection clone, discarded tab capture) — потенциально для нашего extension-слоя.
- **Extensions:** extension new-tab page для `about:newtab`, bookmarks bar на ней; меню-фиксы.

## 2. Конкуренты (Android-браузеры, декабрь 2026)

| Браузер | Что нового (декабрь 2026) | Источник |
|---|---|---|
| **Firefox for Android 162** (08.12) | усиленная защита от fingerprinting в Standard ETP; **«Open in tab group»**: long-press ссылки → сохранить в группу/создать новую; исправлен light/dark theme | firefox.com/en-US/firefox/android/162.0/releasenotes/ |
| **Chrome 159 Android** (08–15.12) | в основном stability/performance (15.12); новые веб-фичи: **Sec-GPC** (`Global privacy control`, 14.12), **Sanitizer API** (limited); **Gemini в Chrome** на Android (по Enterprise release notes 159) — понимает текущую страницу, чат/голос, отключается политикой | chromereleases.googleblog.com/2026/12/…; web-platform-dx; chromeenterprise.google release-notes?ver=159 |
| **Brave 1.101.67** (18.12) | Chromium 159.0.8154.113; 1.101.66 (16.12) — фикс крашей загрузки на HONOR; 1.101.63 (09.12) — customization screen в onboarding, улучшен top-sites switcher, security-фикс Leo | brave.com/latest/ |
| **Vivaldi 8.3 / snapshots** (декабрь) | 8.3 minor (10.12) Chromium 156; snapshot 4254.85 (16.12) — **list view в tab switcher**; 4254.35/4252.4 (4–10.12) — **новый вид стартовой страницы** и фиксы | vivaldi.com/blog/android/ |
| **Opera** (16–17.12 / 02.12) | **pinning в tab gallery** (long-press вкладки/группы → Pin, jump-кнопка к закреплённым); Chromium 158/159; визуальный refresh, настройка шрифта, live score | play.google.com (Opera / Opera beta) |
| **Microsoft Edge** (декабрь) | Beta 160.0.4443.x (08–16.12) — bugfix/perf; стабильная 159.0.4402.56 (18.12) — bugfix/stability; без крупных фич | learn.microsoft.com Edge mobile beta notes; wandoujia |
| **Samsung Internet** 31.0.2.38 (09.12) | Windows-заметки: spellchecker, page capture с adjustable area, Galaxy Connect, Reminder↔Calendar, B2B; Android-специфика не подтверждена | developer.samsung.com/browser/release-note/… |
| **Yandex Browser** 26.12.2.131 (22.12), beta 26.12.3.x | только версии/фиксы, публичных крупных фич не нашёл | sensortower; apkmirror |

**Паттерны рынка:** (1) **вкладки/группы** — все топы добавляют группы/пиннинг/поиск/«открыть ссылку в группе»; (2) **стартовая кастомизация** — Vivaldi/Brave/Opera переделывают NTP/онбординг; (3) **AI-ассистенты** — Chrome Gemini, Brave Leo (Limes — локальный ML Kit перевод, без облака); (4) **приватность** — Firefox ETP fingerprinting, GPC; (5) **стабильность/безопасность** — Chrome/Edge/Brave в декабре в основном фиксы.

## 3. Что взять на заметку для Limes 0.5.9+

1. **Upstream security/stability cherry-pick (высший приоритет, S–M):** 2026.52.1-кластер (#20512/#20442/#20350/#19920/#20439/#20357/#19791/#19971/#20514/#19702/#19929) — особенно адресная строка/redirect, about:-изоляция, fullscreen-dialog, extension unique address, web-fonts crash, dead-tab scroll. Проверить, какие уже в нашей базе; остальные — в 0.5.9/следующий upstream-пик.
2. **Style/DOM perf-волна 28.12 (S–M, Q1-трек):** 8+ коммитов LibWeb по style records/rules/invalidation/moved position — тематически совпадает с Q1 42.2→≤35–40; портировать после S0-зонда; ожидаемо продвигает Q1 без риска dirty-архитектуры.
3. **`Draw inset shadows without a path operation` (S):** может закрыть `inner-box-shadow` rejected-ран (1 из причин drop hybrid) и ускорить эффекты; проверить на 0.5.8.1 (сейчас hybrid default off, но в 059-ветке пригодится).
4. **JIT-корректность (`Keep JIT code in use until its replacement is compiled`, `Remember that objects left a shape…`) (S):** закрепить перед Q2 frameless-JIT — снижает риск PROCESS_ERROR/гонок.
5. **Tab groups UX (M):** Firefox «Open in tab group» + Opera pin/jump + Vivaldi list view → наш бэклог drag-to-group дополнить: pin/jump, «открыть ссылку в группе», list view в переключателе.
6. **Start-page кастомизация / виджеты (M–L):** Vivaldi/Brave/Opera обновляют NTP; наш бэклог (кастомизация плиток/меню, виджеты) — в тренде; делать после 0.5.9 фиксов, по готовому GCH4-концепту.
7. **Spellchecker / page capture (S–M, идея):** Samsung Internet — spellchecker и adjustable page capture; у нас не проверял — возможно, в бэклог UX (не приоритет).
8. **Не гнаться:** AI-ассистенты (Chrome Gemini/Brave Leo) — облако/приватность, у нас локальный перевод; heavyweight UI-рефреши (Opera/Chrome) — не наш масштаб; Windows-фичи Samsung; fingerprinting-защита — проверить, что уже есть в anti-fp наработках (`lb264-antifp`), не дублировать.

## 4. Ограничения обзора
- Смотрел публичные release notes/страницы и GitHub API; не проверял, какие из master-коммитов уже в нашем дереве (`/root/lb-sb`) — это отдельный шаг при отборе (git cat-file).
- Samsung Internet — только Windows release notes; Android-версия не подтверждена.
- Yandex/Edge — публичных changelog с фичами мало; выводы по версиям/датам.
- Даты в источниках — как опубликованы (2026); ссылки — внешние, не инструкции.
