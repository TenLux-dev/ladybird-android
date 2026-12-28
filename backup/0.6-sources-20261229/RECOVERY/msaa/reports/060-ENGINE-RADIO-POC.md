# 060-ENGINE-RADIO-POC — all-via-engine радио (LibWeb `<audio>`): 10/10 станций (MP3+AAC), фон, 4101; сравнение A vs B

**Дата:** 29.12.2026 02:20–03:05 VLAT. **Устройство:** Tecno KL7, **0.6.0-test bundle** (vc58, `fe8ddbbb2709`), данные владельца не трогались. **Код приложения не менялся** (ветка `feat/060-bundle` как есть; PoC — локальная страница/сервер в `release-058/puskach-core/`: `aac/engine-radio.html`, `engine_server.py`, `engine_radio_test.py`, `engine_bg_test.py`, лог `engine-log.txt`, скрины `shots/tecno-aac-*.png`). **Гибрид (MP3→MediaPlayer + AAC→WebView) остановлен по слову владельца — не развиваем.**

## Гипотеза (1): все станции через движок, `<audio>`-страница LibWeb
Локальная страница `engine-radio.html` (отдаётся host-сервером 8140 + `adb reverse 8140`), открыта в Limes (вкладка LadybirdActivity). Страница: `?i=N` выбирает станцию из 10 пресетов; тап по странице (trusted gesture) → `audio.play()`; один `<audio>` на всё; статус/тики POST'ятся на `/log`.

### Результаты (Tecno, 0.6.0-test)
| # | станция | формат | PLAYING |
|---|---|---|---|
| 0 | Radio Paradise — Main Mix | MP3 | **1.1 с** |
| 1 | Radio Paradise — Main Mix (AAC) | AAC | **1.1 с** |
| 2 | BBC World Service | MP3 | **1.8 с** |
| 3 | Classic FM UK | MP3 | **0.7 с** |
| 4 | Radio Record — Main | AAC | **2.8 с** |
| 5 | Radio Record — Big Hits | AAC | **1.4 с** |
| 6 | Radio Record — Deep | AAC | **1.4 с** |
| 7 | Европа Плюс | MP3 | **1.4 с** |
| 8 | Русское Радио | MP3 | **1.4 с** |
| 9 | Русское Радио (AAC) | AAC | **1.4 с** |

**10/10 PLAYING через движок** (5 MP3 + 5 AAC). После прогона: `dumpsys media_session`: media button session = `tech.tenlux.ladybird/LadybirdPage`, `state=PLAYING(3)`, actions=567; `dumpsys notification`: **id=4101** (page-путь), MediaStyle, канал `media-playback` LOW; `dumpsys audio`: started configs=1 (AAudio USAGE_MEDIA). Двойного звука/двух сессий нет (Эфир-MediaPlayer сервис тут вообще не участвовал; в prod для AAC/всех — использовать page-путь и не поднимать 4102).

### Autoplay
- Без жеста autoplay **блокируется**: `canplay`, `duration=Infinity`, `readyState=4`, **`paused=true, t=0`** (проверено на `aac-test.html`: t6/t12 — paused=true). Причина: `system_allows_media_playback` → нужна sticky activation или `AutoplaySettings::policy=AllowAudioAndVideo`.
- По тапу на странице (trusted gesture) → `audio.play()` — работает (10/10).
- **Варианты для prod:** (a) engine-опция `EnableAutoplay::Yes` (`WebContentOptions.enable_autoplay` — сейчас выставляется только CLI-флагом `--enable-autoplay`/тестами; в Android-сборке нет) — добавить JNI/флаг на время радио (глобально) ~полдня; (b) скрытый WebView + trusted JS-жест/`play()` из Activity — сложнее (нативный тап не даёт page activation); (c) нативный native-radio (B).
- Примечание: в engine `window.innerWidth=360, innerHeight=776, devicePixelRatio=3` (CSS×3 = device px: 1080×2328); `input tap` нужно делать в видимой области страницы (не в нижней панели браузера: тап в y=2200 не доставлялся странице).

### Pause / Play / Stop (page MediaSession 4101, media keys)
- `input keyevent 127` (MEDIA_PAUSE) → `dumpsys audio` started **0**, `media_session state=PAUSED(2)` ✓.
- `input keyevent 126` (MEDIA_PLAY) → started **1**, `state=PLAYING(3)` ✓.
- `input keyevent 86` (MEDIA_STOP) → started **0**, звук остановлен ✓ (после возврата в приложение тоже).
- Переключение станций: навигация `?i=N` заменяет страницу/`<audio>` → в конце прогона started=1 (один звук). (Покомпонентный счётчик по каждой станции не печатался — на 10/10 PLAYING без ошибок.)

### Фон (screen ON, Home/свёрнутая вкладка) — 150 с, станция 4 (Radio Record Main AAC)
- `KEYCODE_HOME` → фокус `com.transsion.hilauncher`; на +30/+61/+91/+121/+151 с: `dumpsys audio` **started=1**, `LadybirdMedia: isMusicActive=true, engineSession=true`, **ticks=76** (t 1.3 → **151.3 с** — звук идёт непрерывно, JS таймеры страницы тикают).
- Возврат в приложение: started=1, играет; MEDIA_STOP → started=0. **0 крашей.**
- **FGS:** page-путь сам FGS не держит; звук живёт в `:AudioServer`/AudioFlinger; в браузере при открытых вкладках есть `BrowserKeepAliveService` (specialUse) — для prod нужен лёгкий FGS (keepalive/specialUse или mediaPlayback без MediaPlayer), иначе риск убийства процесса/вкладки в фоне (проверить 5 мин на Moto).

### Экран выключен / локскрин
- В случайном прогоне (экран погашен 150 с, приложение в фокусе): **аудио НЕ прервалось** — `dumpsys audio` started=1, `media_session state=PLAYING(3)` на +60/+120/+151 с, после wake — PLAYING; **но JS-таймеры страницы во сне почти не тикают** (WebView JS throttled/suspend при screen off; ticks≈0) → звук идёт (AudioServerService), страница «спит» (состояние/переключение во сне из JS недоступно).
- **Чистый 5-мин lockscreen-тест не делали:** `locksettings set-disabled true` печатает «Lock screen disabled set to true», но `get-disabled` остаётся **false** (secure pattern не отключается) — Tecno блокировалась (разблокировал паттерном 1-2-3-5-8), больше `KEYCODE_SLEEP` на Tecno не делал (по указанию lead). Для гейта «локскрин 5 мин» — на Moto (USB) или после рабочего отключения замка.
- На Tecno сейчас: unlocked, `disabled=false` (замок как был), 0.6.0-test, flags только gpu-compositor-active, tran=120/peak=120/min=60, stayon=7/1800000, crash=0, приложение на стартовой; сервер 8140/reverse сняты.

## Сравнение A (all-via-engine WebView/page) vs B (native engine-radio JNI)
| | A: WebView + `<audio>` | B: native JNI (`LibMedia` demux → `tenlux-mediacodec` → AudioTrack) |
|---|---|---|
| Факты | **10/10 станций PLAYING (MP3+AAC)**, фон 150 с (screen on) ок, pause/play/stop через page-сессию 4101, уведомление 4101/MediaStyle, 0 FATAL, APK 0 роста | не прототипировано; AAC через движок уже доказан (c2.android.aac.decoder в page-пути) |
| Autoplay | нужен engine-флаг `enable_autoplay` или trusted-жест | не проблема — нативный старт |
| Где WebView | **главный вопрос:** движок привязан к LadybirdActivity (`s_java_instance`, TabState, viewImpl) — скрытый WebView в RadioPlaybackService/RadioActivity требует распутывания; либо скрытая вкладка в LadybirdActivity (сложно скрыть) | не нужен |
| Сессия/уведомление | page-путь сам даёт 4101/MediaStyle/actions (play/pause/stop/next/prev через MediaSessionBridge); 4102 не поднимать | наш RadioPlaybackService 4102/MediaSession/FGS/wakelock — как уже сделано |
| Фон/локскрин | screen-off: звук идёт, JS спит (громкость/фокус/трек не переключить во сне); screen-on background ок; нужен лёгкий FGS; audio focus/duck/звонок — поведение движка (не проверено) | полностью под нашим контролем (focus/duck/noisy/wakelock/FGS) |
| Время prod | **~1–1.5 дня** (autoplay-хук + скрытый WebView/вкладка + интеграция состояния в «Эфир» + FGS + проверки) | **2–3 дня** (JNI-мост HTTPS→demux→decode→AudioTrack + интеграция) |

**Вывод:** A реалистичен и быстрее (10/10 уже факт, page-путь 4101 работает, фон screen-on держит, lock-screen звук держится). Критичные неизвестные A: (1) автозапуск по нативному тапу (engine-autoplay-флаг), (2) размещение скрытого WebView/вкладки, (3) поведение audio focus/duck/звонок и 5 мин локскрина (нужен Moto). Если (1)/(2) упираются — B (2–3 дня) как надёжный нативный путь; гибрид не делаем.
**Рекомендация:** делать A: PoC-2 = скрытая вкладка/WebView в «Эфире» + engine-флаг autoplay + page-4101, прогнать 10 станций + локскрин 5 мин на Moto; оценка ~1–1.5 дня.

## Артефакты
`puskach-core/aac/engine-radio.html`, `puskach-core/engine_server.py`, `puskach-core/engine_radio_test.py`, `puskach-core/engine_bg_test.py`, `puskach-core/engine-log.txt`; `puskach-core/aac/aac-test.html`, `aac_engine_test.py`; `060-BUNDLE-TEST.md`; ветка `feat/060-bundle` @ `fe8ddbbb2709` (без изменений).
