# AI-SEO-LIMES — task-238: тексты для /limes/ RU/EN, README и JSON-LD (0.5.8.1)

**Дата:** 28.12.2026, 18:38–19:05 VLAT · **Автор:** release-writer-057 · **Статус:** тексты **готовы/frozen** (в `release-058/ai-seo/`), переданы site-release; **публикация — после GO lead/владельца** (не опубликовано).

## Что сделано

1. **«Что умеет Limes» / “What Limes can do”** — 10 пунктов (title + 1–2 предложения, plain text, без разметки) — `01-features.{ru,en}.md` + `content.final.json`.
2. **FAQ 7 вопросов** — новые RU/EN Q&A (дословно для видимого FAQ и `FAQPage.mainEntity` 1:1; plain text) — `faq.{ru,en}.json` (источник), `02-faq.{ru,en}.md`; **заменяют текущие 6 вопросов** (старые: «Что такое Limes?», «Чем отличается от Chrome?», «Какие сайты работают?», «Есть ли расширения?», «На каких устройствах…?», «Что нового…?»). Темы старых покрыты: отличия от Chrome/Ladybird — Q1–Q2, сайты/DRM — в «Честных ограничениях», устройства/скачивание — Q3/Q7, новое — на странице «Что нового».
3. **README feature-summary** — `04-readme-feature-summary.en.md` (heading `## What Limes can do`, intro, 10 bullets, links; **без дисклеймера** — он уже в интро README; не дублировать). RU-паритет — `04-readme-feature-summary.ru.md`. В `content.final.json` → `readme {heading,intro,bullets,disclaimer,links}` — для сайта/отдельного блока.
4. **Честные ограничения** — `03-limitations.{ru,en}.md` (6 пунктов: 120 Гц Moto, landscape fps, би-модальность Moto, не-Chrome, WebGPU, hotfix без полного QA).
5. **JSON-LD / meta / размещение** — `05-jsonld-notes.md`: FAQPage = 7 Q&A 1:1; SoftwareApplication.featureList = 10 пунктов `title — text` из content; `sameAs` (+VK), `softwareRequirements` (arm64-v8a), опционально `inLanguage`, `screenshot` (единственный подтверждённый `webgpu-050-preview.png`), стабильный `description`, `keywords`; **без aggregateRating/review**; стабильные meta description (опц.); куда ставить.
6. **`content.final.json`** — готовая замена seed-`content.json` в схеме site-release: `ru/en.features[] {title,text}`, `faq[] {q,a}`, `jsonld.ru/en`, `readme`. FAQ в нём побайтно равен `faq.*.json` (проверено assert).

## Файлы (release-058/ai-seo/)

| Файл | Размер | SHA-256 |
|---|---:|---|
| `content.final.json` | 19 811 Б | `7de35ddedcfde45b6603d8eaf73e7e19879fe6c08ecc6c419e5ae8fba4056d6c` |
| `01-features.ru.md` | 4 181 Б | `72fa7af2fbe0989a16820fe45bbe518d50394802f84a1cddca61c677b9bd89f6` |
| `01-features.en.md` | 2 776 Б | `76d8f275af1fecb094dbd3e963de5fea78d19fce86065767c32c515b268a9521` |
| `faq.ru.json` | 4 283 Б | `7f35a13718d1f637a8bd4611eebf23f99aab9b26e4e85380e02d8353ab91d71b` |
| `faq.en.json` | 3 189 Б | `39846acb70142d95056dd2e08740b2077638469b25b4a3d8b65ac5a92dbb6bfa` |
| `02-faq.ru.md` | 3 625 Б | `013e5f5ac53d0c4677bd15df4d5326c3f4399e8107834ec53fb4c77760af5bc9` |
| `02-faq.en.md` | 2 530 Б | `c71299e641a3bc5d1de9c5fa105762f3b607e15fc9a552337ed19f596d71a391` |
| `03-limitations.ru.md` | 2 555 Б | `5e6dd9186153ae1ff552d8121388c1e45b0ec15988efa2801ff2bac21d9e7415` |
| `03-limitations.en.md` | 1 988 Б | `b6ed6e25a522138768939ae5d043421f4783ac2d0d4875404babea7de0e6d50c` |
| `04-readme-feature-summary.en.md` | 3 415 Б | `351e8c5258a8dfa64323204353a4a18cd75cb2c6ccb716f713367c7119fb9308` |
| `04-readme-feature-summary.ru.md` | 4 852 Б | `14573dc7c39e7d194af216e94719ffc2894e01ea0768822b84a003f0db95e8e2` |
| `05-jsonld-notes.md` | 8 683 Б | `a5e7e7505db4829fb34768b033ca4ca7db1ccf4f3a087dc36d7cc40410bffeaf` |

Сборщики: `_make_faq.py`, `_make_content.py` (детерминированно пересобирают JSON/MD).

## Важные поправки к draft-`content.json` (честность фактов)

- **Dark Reader — убрано.** В наших README/CHANGELOG/QA и заметках Limes он не подтверждён (в памяти он есть только у конкурента Vedalia 0.4.2). В наших источниках подтверждён **uBlock Origin** (AMO, 1.77.x, ставится и блокирует; обновления через AMO). Формулировка: «например, uBlock Origin из addons.mozilla.org». **Если у lead/site-release есть наш тест Dark Reader — верну одной строкой.**
- **ML Kit:** это не «перевод страниц», а **перевод выделенного текста на устройстве (ru↔en; long-press → “Translate selection” / пункт меню)**, и **нужны Google Play Services** (модель не встроена, облачного fallback нет) — так и написано.
- **WebGPU:** не только «A3 hardening» — на Android есть **MSAA 4× (пул 9 из 32 канвасов), depth24plus без stencil, compute**; это **упрощённая реализация, не весь спектр** (тесты на Moto G60s). Формулировка в features — «MSAA 4×, depth24plus, compute — упрощённая реализация, не весь спектр».
- **120 Гц:** в features — только честная оговорка (Moto 120 Гц гонка/обход 60; Tecno 60); цифры fps hotfix (tenlux 57.8–60.4, wiki en oldpath ~50–103, x500 102.3–103.2) — в «Честных ограничениях», не в features, чтобы карточки не были релиз-тяжёлыми.
- **Подтверждено источниками и оставлено:** вкладки (свитчер, превью активной, группы, pinned, поиск, recently closed до 25, инкогнито), закладки (правка/порядок/живой поиск/импорт-экспорт HTML/JSON), история, загрузки (пауза/продолжение/отмена, 1/2/4/Auto, докачка), встроенный адблок (EasyList, фильтр-листы, скриптлеты; Secure DNS AdGuard DNS/HaGeZi Root, kill-switch), расширения signed Mozilla XPI (SAF, enable/disable, попап в нижней панели, AMO), Reader (Mozilla Readability, A−/A+, auto/light/sepia/dark, share, переживает перезапуск), 3 стиля скроллбара, landscape-фикс, DNS-auto-retry (1.5/4/8 с), автоскрытие 6 с, RU/EN, темы AMOLED/Sailor, zoom 50–300%, desktop-site, TenVault.
- **В FAQ Q3:** «Android 11+, arm64-v8a; standard vc56 (апдейтер) / izzy vc1048 (F-Droid); ставится поверх 0.5.8 (vc55/1047), 0.5.7, 0.5.6».
- **Q7:** обновления — встроенный апдейтер 0.5.1 (докачка, зеркала, SHA-256, системный установщик) у standard; izzy — F-Droid; в Google Play не публикуется.
- **Q6:** 120 Гц — Moto G60s гонка (обход 60), Tecno 60; 0.5.8.1 не исправлял; landscape fps ниже.
- **Q5:** встроенный адблок без расширений + Secure DNS-пресеты; uBO тоже работает.
- **Рейтингов/отзывов/агрегатов не добавляли.**

## FAQ — точные вопросы

RU: 1) Limes и Ladybird — одно и то же? 2) Это официальный Ladybird? 3) На каких Android-версиях и архитектурах работает Limes? 4) Какие расширения поддерживаются? 5) Блокирует ли Limes рекламу и трекеры? 6) Почему 120 Гц работают не везде? 7) Где скачать Limes и как приходят обновления?
EN: 1) Are Limes and Ladybird the same thing? 2) Is this an official Ladybird release? 3) Which Android versions and architectures does Limes support? 4) Which extensions are supported? 5) Does Limes block ads and trackers? 6) Why is 120 Hz not available everywhere? 7) Where can I download Limes and how do updates work?

Полные Q&A (дословно) — в `faq.ru.json` / `faq.en.json` и `content.final.json`; длина ответов 150–421 симв., plain text.

## Размещение (согласовано с механикой site-release)

- `/limes/` RU/EN: `#features` («Что умеет Limes» / “What Limes can do”, 10 карточек h3) — **после «Что нового в 0.5.8.1» и перед «Ограничения»/“Known limitations”** (так делает `apply_ai_seo.py`); FAQ — внизу, заменить 6→7; «Честные ограничения» — рекомендуется коротким H2 **перед FAQ** (после «Ссылки»), не дублировать дисклеймер; решить lead/site-release (если не хотят второй H2 — можно не ставить, 120 Гц/landscape уже в FAQ №6).
- README: `## What Limes can do` — после вводного блока с релизными ссылками, **перед `## Why Limes is different`**; дисклеймер не дублировать (уже в интро); `## What works` не трогать.
- JSON-LD: см. `05-jsonld-notes.md` (обязательное — FAQPage 1:1 и featureList 10; рекомендуемое — inLanguage/screenshot/description/keywords; без рейтингов).

## Источники (прочитаны)

`README.md` (docs-staging-0581: «Why Limes is different», «What works», Reader, ML Kit, табы/закладки/загрузки), `CHANGELOG.md` (0.4.2 extensions/uBO, 0.4.5 ML Kit/Reader, 0.4.4 bookmarks, 0.5.5 DNS presets, 0.5.6 UX, 0.5.8/0.5.8.1), product page live 0.5.8.1 RU/EN (JSON-LD, FAQ, meta), `DESIGN-tenlux-ui.md` (Copy/Accessibility/дисклеймер), `RELEASE-0581-DRAFT.md`, `RELEASE-058-DRAFT.md`, `QA-058-CAND15.md`, `FINAL-RELEASE-058-RESULT.md`, `TECNO-60HZ-AB-059.md`, `CANDIDATE2-SMOKE-059.md`, `059-AB-058-VS-0-Q4.md`, `RELEASE-0581-VERIFY-059.md`, `state.md` (Dark Reader = Vedalia, не наш).

## Открытые вопросы / что решить

1. **Dark Reader** — подтвердить/отклонить (см. выше); сейчас тексты только про uBO.
2. **Meta/title:** оставить релизный title или стабильный; стабильные description — в `05-jsonld-notes.md` (опционально).
3. **«Честные ограничения»** — отдельный H2 перед FAQ (рекомендуем) или без отдельного блока.
4. Публикация — после GO lead/владельца; site-release: пересобрать/валидировать/Chrome/JSON-LD 1:1/live-check; отчёт `SITE-STAGING-*`/`RELEASE-0581-PUBLISH` дополнить AI-SEO.

## Следующий шаг

site-release: взять `content.final.json` (заменить seed `content.json`), `apply_ai_seo.py` → `build/validate` → Chrome 390/1440 → `check_live_aiseo`; при желании — доп. поля JSON-LD из `05-jsonld-notes.md`. Тексты заморожены (эти sha — финальные, если не будет правок по Dark Reader/ограничениям).

---

## site-release: вёрстка, staging, проверки, публикация (28.12.2026, 18:39–19:03 VLAT) — ВЫПОЛНЕНО

**Статус: ОПУБЛИКОВАНО** (GO lead 18:48). Взяты **`content.final.json`** (FROZEN, sha `7de35dde…`) + `03-limitations.{ru,en}.md`; решения lead/writer применены: Dark Reader нет, ML Kit = перевод выделенного текста ru↔en (GMS), WebGPU упрощённый, 120 Гц честно, «Честные ограничения» — отдельный H2 перед FAQ (**да**), meta/title не тронуты. Полный отчёт по вёрстке/проверкам/деплою — **`SITE-STAGING-AISEO.md`** (этот файл — тексты + дополнение site-release).

**Что на live (`/limes/` RU/EN, только 2 страницы; release-0.5.8.1/APK/latest/changelog/notes/sitemap/root не тронуты):**
- `/limes/` — 66 651 Б, sha `7b9763970fc707eea4db5639cdbc40875d80f03bc579af9d76fd0148b397864d`; `/limes/en/` — 56 150 Б, sha `4c0ac8a07f93755ac01bef1227b4d88420f01828439c462810ec8ea773ed02ef` (было 57 850 `721fb356…` / 50 812 `7b69b19d…`).
- **`<section id="features">`** «Что умеет Limes» / “What Limes can do” — 10 карточек `.card` (h3+p) после «Что нового» и перед «Ограничения»; scoped CSS → 2 колонки на десктопе (5×2), 1 на мобиле.
- **FAQ 6 → 7** (старые удалены): новые вопросы 1–7 из `faq.{ru,en}.json`; видимый FAQ == `FAQPage.mainEntity` == `content.final.json` (проверено парсером).
- **`<section id="honest-limits">`** «Честные ограничения» / “Honest limitations” — 6 пунктов из `03-limitations.*.md` перед FAQ (120 Гц Moto, landscape fps/воблинг, би-модальность Moto, не-Chrome, упрощённый WebGPU+Q1/p4, hotfix без полного QA).
- **JSON-LD:** SoftwareApplication — `name` Limes, `alternateName` без версии, `sameAs` (+VK), `softwareRequirements` arm64-v8a, **`inLanguage`, `screenshot`, стабильный `description`, `keywords`** (доп. поля из `jsonld.*` применены), `featureList` = 10 `title — text`; FAQPage 7 Q&A 1:1; Organization без изменений; **без** aggregateRating/review. `<title>`/meta description/canonical не изменены.
- **Chrome 390×844 / 1440×900:** 8/8 overflowX 0; product: H2 7, cards 22, scrollH 12 716/12 365 (390), 6 701/6 585 (1440); скриншоты `ai-seo/shot-aiseo-*.png` проверены визуально.
- **`validate_ai_seo.py` → OK**; baseline-diff: changed 2, added 0, removed 0, unchanged 246.
- **deploy:** `deploy_aiseo.sh` → бэкап `~/backups/pre-aiseo-20261228-184835.tgz`; 2 файла; remote sha == staging; остальное == live-0.5.8.1.
- **mirror:** `cafa50a` (ladybird-site main) — product RU/EN + root/en; **docs:** `07942c31aab` (ladybird-android main) — README 193 094 → **196 510** (`41006f87…`): `## What Limes can do` (intro + 10 bullets + links) перед `## Why Limes is different`, дисклеймер не дублирован; только README.
- **`check_live_aiseo.py` → `LIVE LIMES 0.5.8.1 AI-SEO CHECK OK (84 checks; + mirror/docs; release pages untouched)`**; **IndexNow** 2 URL → api 200 / yandex 200.
- **Откат:** live — `~/backups/pre-aiseo-20261228-184835.tgz`; mirror — `git revert cafa50a`; docs — `git revert 07942c31aab`. Инциденты (CRLF-базлайн sitemap, зависание GCM при push → PAT-пуш, правки check_live) — в `SITE-STAGING-AISEO.md` §6.

## Статус staging (19:12 VLAT)

- **lead (19:09) подтвердил:** `content.final.json` — финальный; **Dark Reader не включаем** (только uBlock Origin); ML Kit / WebGPU / 120 Гц — как в текстах; **«Честные ограничения» отдельным H2 перед FAQ — да**; **meta/title — не трогаем**.
- site-release обновила `apply_ai_seo.py` (читает `content.final.json` + `03-limitations.{ru,en}.md`, вставляет `#features` перед «Ограничения»/“Known limitations”, «Честные ограничения»/“Honest limitations” — перед FAQ, CSS: сетка фич 2 колонки на десктопе / 1 на мобиле), пересобрала staging:
  - `site/limes/index.html` — 54 550 Б; `site/limes/en/index.html` — 55 451 Б (только 2 product-страницы изменены; release-страницы/APK/sitemap не тронуты);
  - **Dark Reader в staging отсутствует**; features: 10 карточек, H2 «Что умеет Limes» / “What Limes can do”; **FAQ 7: visible == FAQPage == content.final.json**; **honest-limits: 6 пунктов**, H2 «Честные ограничения» / “Honest limitations”;
  - `SoftwareApplication`: name `Limes`, alternateName без версии, sameAs (android + site + VK `tenlux.tech`), requirements `Android 11+ (API 30+), arm64-v8a`, **featureList 10**; `offers/price/fileSize/datePublished/license/downloadUrl` — как было;
  - **Chrome 8/8: overflowX 0** (product RU/EN 390 и 1440; release-страницы не сломаны: 390/1440 overflowX 0); `validate_ai_seo.py` → **AI-SEO STAGING VALIDATION OK**.
- **Публикация** — после GO lead/владельца (на момент 19:12 не опубликовано; live = 0.5.8.1 без AI-SEO-блоков). Дальше — deploy/IndexNow/check_live aiseo за site-release + lead GO; отчёт site-release (`SITE-STAGING-*`/`RELEASE-0581-PUBLISH`) дополнить AI-SEO.
