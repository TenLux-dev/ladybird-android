# Сводка аудитов 0.6: стартовая (task-259) и «Пускач» (task-260)

**Дата:** 29.12.2026 ~01:05 VLAT. **Источники:** Gemini (Google AI Mode, оба пака; ответы `_gemini_startpage_answer.txt` 17 КБ, `_gemini_media_answer.txt` 17 КБ), GigaChat Cloud (`GCH4-060-STARTPAGE-AUDIT.md` 52 КБ, `GCH4-060-MEDIA-AUDIT.md` 54 КБ; AI Studio упал 504 на медиа), наши факты из кода 0.5.10 (`ddf598ef20b6`). **Аудиты read-only, код не меняли.**

## 1. Стартовая — консенсус

**Вердикт обоих:** не переписывать с нуля, а обернуть существующий `StartPageView`: сохранить контракты и данные, заменить внутренности на ViewPager2 + RecyclerView-сетку.

**Оставляем (критично):**
- `onSearch`, `refresh(visitStore)`, `searchFieldForEgg()` (не-null EditText), `hideKeyboard()`, `clearSearchFocus()`, id **`start_search`** — иначе сломается пасхалка (`PlaceholderEgg` пишет в оба поля; `lastSeen` не трогать миграциями layout!).
- `ThemeHelper`/`Palette`, `SailorDotsDrawable`/`SailorPaperDrawable` (перенести на корень, все 3 страницы — непрозрачный base: урок «прозрачный padding показывал соседнюю вкладку»), `VisitStore`/`BookmarksStore`/`RecentlyClosedStore` (read-only источники).
- `onBack` 4 ветки + новый шаг 0: если edit-mode/открыт каталог — сначала выйти из edit, не уходить со стартовой; `saveSession`, `setSystemVisibility` guard только для активной вкладки, `onConfigurationChanged` (configChanges; egg cancel), приватный режим.

**Pager:** `androidx.viewpager2:viewpager2:1.1.0` + views-only adapter (не FragmentStateAdapter), `offscreenPageLimit=1`, `initialItem=1`; свои точки снизу (bottom 14dp + nav insets, ~40 строк, `contentDescription` «Страница N из 3» + announce onPageSelected); edge-зона 24–32dp под системный back-gesture; виджеты страниц строить onPageSelected (на старте — центр + пустые контейнеры 0/2, не 3 экрана виджетов); горизонталь pager и вертикаль сетки ортогональны.

**Сетка:** RecyclerView + `GridLayoutManager(2)` + `SpanSizeLookup`: 1×1→span1; 2×1→span2; 2×2→span2 + двойная высота (row-span API нет). Drag — только за ручку (`ItemTouchHelper`, `isLongPressDragEnabled=false`, `startDrag` с handle `ACTION_DOWN`, `requestDisallowInterceptTouchEvent`, не на краю 24–32dp); **между страницами в MVP-1 не таскать** (кнопка «на экран ←/→» или «+» на нужном экране; cross-page — потом/по слову). ↑/↓ — свои accessibility actions + announce «позиция N из M»; × скрыта у search; «+» каталог для MVP: top_sites, clock, note (search залочен, всегда page1); пустая страница — заглушка «+ Добавить виджет»; undo — снапшот 1 уровня (кнопка «Отменить»; drag-undo — позже); карусели/вложенные горизонтальные свайпы не в MVP.

**Данные:** `start_layout.json` v1 `{version:1,pages:[{items:[{id,type,span,params,order}]}]}` — **решаем: файл `filesDir/start_layout.json`, атомарно tmp+rename (как в спеке task-241; ~15 строк)**; SharedPreferences — запасной, если сроки. Валидация никогда не крашит: version>1 → default; неизвестный type → skip; span clamp; order → порядок; search ровно один (нет → принудительно на page1); битый JSON → бэкап corrupt + default; приватный — **не писать** (в памяти/дефолт). Плитки/«недавно» не удалять — остаются модулями/источниками; при первом запуске миграция с `isMinimalStartPage` (минимальная стартовая → соответствующая раскладка), но миграция **не трогает** `lastSeenVersionCode`.

**Темы:** вынести `Palette` + drawable в widget-surface токены (cardBg/cardBorder/accent/…), без смены вида в MVP-1; фон всех 3 страниц непрозрачный (base color темы); Neumorphism/Velvet/AMOLED — позже через маппинг токенов; никаких blur/теней/scanlines в MVP-1.

**Перф:** правило №1 не строить 3 экрана на старте; №2 `refresh` не `removeAllViews` каждый показ — кэш frequent/recent + diff; №3 `BitmapFactory.decodeFile` favicon'ок — в фон + LruCache; замерить cold start (elapsedRealtime onCreate→первый кадр showStartPage; force-stop ×5, первые 2 прогрев) до и после; S0-базлайн.

**Гейты MVP-1:** 390×844, 320dp, fontScale 1.3–1.5 (overflowX 0 — unit span/шрифты), 48dp (ручки/×/+/↑↓/точки), TalkBack (страницы/edit/↑↓/×), поворот, перезапуск (layout restore; egg не повторяется без смены versionCode), приватный (не пишет), 0 FATAL; unit-тесты ~12–14 (валидация/миграции/атомарность/приватный/span/а11y/egg-versionCode/pager view-count); 13 стр — QA-осмотр стартовой; x500 не трогать.

**Первый день:** ветка `feat/059-startpage-mvp` от `ddf598ef20b6` → S0 baseline старта → токены/фон → pager (центр page1, пустые 0/2, announce) → search-lock → 2-span сетка+ItemTouchHelper → edit-mode → start_layout → egg-контракты → гейты.

## 2. «Пускач» — консенсус

**Вердикт обоих:** веб-медиа-стек **не трогать**; для MVP-1a — `android.media.MediaPlayer` за интерфейсом; отдельный foreground-сервис `mediaPlayback`; платформенные MediaSession/MediaStyle без новых зависимостей.

**Не трогать:** `AudioServerService`/`MediaServerService` (процессы :AudioServer/:MediaServer, движковые веб-медиа), `MediaSessionBridge`, `MediaActionReceiver` (page-путь, уведомление 4101), `MediaSessionBackendAndroid`/JNI, LibWeb media (HTMLMediaElement/MediaWebAudio — MVP-2 «сайт в фоне» отдельно), LibMedia/FFmpeg.
**Можно копировать паттерны:** создание `android.media.session.MediaSession`, канал LOW, `Notification.MediaStyle`, `dispatchMediaKey`/pendingIntent IMMUTABLE, `BrowserKeepAliveService` (runCatching startForeground 5с, START_NOT_STICKY, LOW-канал, only-foreground gate) — но **отдельный** сервис.

**Плеер:** `android.media.MediaPlayer` (0 КБ, ~3–4 ч; MP3/AAC/OGG/FLAC/WAV, HTTPS/redirect/ICY) за `RadioPlayer`/`AudioEngine` интерфейсом; один инстанс, release на switch/error/timeout; watchdog prepare 8–10 с; reconnect backoff 1/2/4 с ×3 → stop + error; на MTK `onCompletion` при обрыве = реконнект; Media3 (+2.2–3.5 МБ, HLS) — потом за тем же интерфейсом; LibMedia — нет.
**FGS:** `<uses-permission FOREGROUND_SERVICE_MEDIA_PLAYBACK/>` (**сейчас нет**; есть только FOREGROUND_SERVICE_SPECIAL_USE — не хватит), `RadioPlaybackService` в основном процессе, `foregroundServiceType="mediaPlayback"`, exported=false; отдельный notification id (4102) и канал `radio-playback` LOW; MediaStyle platform, compact(0,1,2), actions prev/play-pause/next/stop; POST_NOTIFICATIONS 33+ runtime; `startForeground` в 5 с; остановка — stopForeground(REMOVE). `BrowserKeepAliveService` (specialUse) не трогать; два FGS разных типов ок.
**Audio focus:** AUDIOFOCUS_GAIN, USAGE_MEDIA/CONTENT_TYPE_MUSIC; LOSS → pause+abandon; LOSS_TRANSIENT → pause, resume только если играло (без autoplay старта); CAN_DUCK → volume 0.2; becoming noisy → pause; проверить звонки/Moto+Tecno; гарнитуру маршрутизирует активная MediaSession (setActive while playing).
**Пресеты:** `assets/radio_presets.json` (10 из radio-stations.json), пользовательские — `filesDir/puskach_user_stations.json` atomic; https-only в 1a (cleartext не открывать); «+ Добавить»: валидация URL + probe GET (не HEAD) Range 0–1023, Icy-MetaData:1, 5–10 с в worker; без HLS (.m3u8 отклонять), без ICY-парсера (название = preset), без записи; логотипы — только встроенные иконки/монограммы (не чужие лого); last station, без autoplay.
**Локальные:** ACTION_OPEN_DOCUMENT audio/*, EXTRA_ALLOW_MULTIPLE, takePersistableUriPermission; MediaMetadataRetriever в worker; очередь до ~100; revoke → remove без краша; seek/прогресс — минимально (в 1a не обещать UI seek; после).
**Виджет:** MVP-1b — `AppWidgetProvider` + RemoteViews (не Glance), text-only, обновление по broadcast state-change (не таймер), клики через PendingIntent/action; 1×1 icon+play. В 1a — плеер/настройки; виджет после task-259 или отдельно.
**Состояния:** idle→connecting→buffering→playing/paused→error/stopped; backoff; pause при потере сети; wakelock только playing (release pause/stop); свайп из recents = stop; без автостарта/reconnect после убийства; resume из уведомления через activity (не фоновый startService 31+).
**Гейты:** 10 станций ≤3–5 с/звук 30 с на Moto + Tecno 3; pause/resume; switch×10 без утечек (лог 1 инстанс); lockscreen 5 мин + wakelock count; реальный звонок/другой плеер; airplane → error→backoff→stop без краша; SAF 4 формата + relaunch + revoke; 0 FATAL; APK delta ≤0 (MediaPlayer); page-мост 4101 не сломан; 48dp/TalkBack; 13 стр — осмотр.
**Порядок 1–2 дня:** verify 0 (targetSdk 35?/build.gradle; полный grep LibMedia/AppWidget) → манифест+permission → RadioActionReceiver → RadioPlaybackService+RadioPlayer → состояния/фокус → пресеты/валидация → SAF → unit ~10 → D1 device S0 (10 станций, pause/resume/switch/lockscreen/звонок/airplane) → D2 (SAF, APK delta, page-регресс, 13 стр, отчёт).

**Расхождения/решения:**
- Хранилище layout: Gemini — JSON-файл; GigaChat — SharedPreferences. **Решено: `start_layout.json` (tmp+rename)**, как в спеке; SharedPreferences — только если сроки.
- Undo: Gemini 5–10; GigaChat 1 уровень. **Решено: 1 уровень в MVP-1** (кнопка «Отменить»; drag-undo позже).
- Каталог «+»: 3 типа (top_sites/clock/note; search залочен), не 8; «недавно»/плитки не удалять (модули/источники).
- Виджет: AppWidgetProvider RemoteViews (не Glance), text-only; 1a — без виджета (1b после стартовой).
- 1440 — не число гейта (вопрос владельцу, если нужно).

## 3. Что делаем дальше (предложение)
1. **Q2 merge-prep** (30 мин, q4-jit): убрать `debug.q2.discard`, frameless ON default, rebuild, Test262 full (57 с), быстрый device-гейт → в 0.6-ветку.
2. **Стартовая MVP-1** (task-259, msaa) — по плану §1, ветка `feat/059-startpage-mvp`.
3. **«Пускач» MVP-1a** (task-260, q4-jit после Q2 или второй dev) — по плану §2, ветка `feat/059-puskach`.
4. После обоих — Velvet + Neumorphism Light (task-251), пасхалка 0.6 («Без паники»), затем Q2 full / опционально.
