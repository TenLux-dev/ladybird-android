# 060-QA-PLAN — план QA для 0.6 (стартовая MVP-1 + «Эфир»/радио + Q2 + 0.5.10)

**Дата:** 29.12.2026 · q4-qa · для `0.6.0-test` bundle (`Limes-060-bundle-test.apk`, 95 844 360 Б, sha `9c0e4a90…`, ветка `feat/060-bundle` @ `fe8ddbbb2709`) и следующих сборок 0.6 (engine-радио, SAF/локальные, виджет 2×1 = 1b).
**Состав 0.6.0-test:** 0.5.10 (vc58) + Q2 (default ON) + стартовая MVP-1 (`StartPageView`/`StartLayout`, 3 экрана, edit-режим) + «Эфир» — интернет-радио core-1a (10 пресетов, `RadioPlayer` на `android.media.MediaPlayer`, FGS `mediaPlayback`, платформенные MediaSession+MediaStyle, wakelock `Puskach:playback`). **AAC в этом bundle ещё НЕ играет** (MediaPlayer не тянет AAC-потоки: `GenericSource: source has no track!`) — только MP3 (5/10). Engine-путь (`<audio>` LibWeb) — PoC: 10/10 (MP3+AAC) — в prod ещё не влит.
**Железо:** Moto G60s (ZY22DZVLMC, 120 Гц, Mali-G76), Tecno KL7 (Mali-G57; **у владельца — 0.6.0-test**; трогать только коротким окном/по согласованию). Moto — короткими окнами (координация с msaa/q4-jit).

## 0. Гейты (stop-ship, если не выполнено)
| # | Гейт | Критерий |
|---|---|---|
| G1 | Краши | **0 FATAL/ANR** (crash-буфер 0, ANR 0) во всех сценариях; не падает `uiautomator`-обвязка? (системный краш ui-automation не в счёт) |
| G2 | 13 стр | **744 pass / 0 fail, crash 0** (`qa-055/picks_qa.py tests <label>`, 8091+reverse) — Moto и Tecno |
| G3 | x500 | Moto: median **≥104** (цель ≤105.1), **FENCE чист** (timeouts 0, fallbacks 0, create/gpu_wait_failures 0); `webgl3d.html?n=500` (8097+reverse) |
| G4 | Стартовая | default (центр: search+top_sites+clock+точки), 3 экрана свайпами, edit (drag/↑↓/×/undo), каталог, rotate, приватный (a11y: скрыты top_sites/note, только search+clock), egg-хвост: `lastSeen=58` → обычный hint «Введите адрес или запрос» (не «Помогите…») |
| G5 | «Эфир» MP3 | **5/5 MP3-станций PLAYING** (Radio Paradise Main, BBC World Service, Classic FM, Европа Плюс, Русское Радио), время до PLAYING ≤9 с; pause/resume/stop; переключение без двойного звука; одна сессия/уведомление |
| G6 | «Эфир» AAC | текущий bundle: 5/5 AAC — **ожидаемо fail** (не блокер 0.6.0-test, но должно быть честно в notes); engine-путь: **10/10 PLAYING** (5 MP3 + 5 AAC) |
| G7 | Ресурсы | wakelock только при PLAYING (снят на pause/stop/error); FGS-уведомление/канал; нет утечек сервиса/сокетов/сессий после стопа |
| G8 | APK delta | bundle 95 844 360 vs 0.5.10 95 676 951 = **+167 409 Б (+0.18%)**; vs 0.5.9 95 648 527 = +195 833; без новых зависимостей (Media3/ExoPlayer нет — MediaPlayer платформенный) |
| G9 | Батарея/нагрев | известные цифры (ниже) — не хуже; радио-фон — отдельным замером (см. §4) |

## 1. Матрица «Эфира» (радио)
Легенда: `MP` = путь MediaPlayer (текущий «Эфир», core-1a); `EN` = путь движка `<audio>` (PoC/будущий engine-radio); проверять оба, где применимо. Инструменты: UI-тапы по OCR/`uiautomator`; `dumpsys media_session` (state, одна ли сессия, media button session), `dumpsys audio` (`AudioPlaybackConfiguration … state:started`, count), `dumpsys notification` (id 4101/4102, канал, без дублей), `dumpsys power` (wakelock), `dumpsys activity services` (FGS), `logcat` (тег `Puskach`, `LadybirdMedia`, `FATAL`), `dumpsys telecom`/реальный звонок, airplane mode (`cmd connectivity airplane-mode enable/disable`).

### 1.1 Станции (10 пресетов; `assets/radio_presets.json`)
| # | Станция | Кодек | Ожидание MP (0.6.0-test) | Ожидание EN (engine) |
|---|---|---|---|---|
| 0 | Radio Paradise — Main Mix | MP3 | **PLAYING ≤9 с** | PLAYING ≤3 с |
| 1 | Radio Paradise — Main Mix (AAC) | AAC | fail (9 с → ERROR) | **PLAYING** |
| 2 | BBC World Service | MP3 | **PLAYING** | PLAYING |
| 3 | Classic FM UK | MP3 | **PLAYING** | PLAYING |
| 4 | Radio Record — Main | AAC | fail | **PLAYING** |
| 5 | Radio Record — Big Hits | AAC | fail | **PLAYING** |
| 6 | Radio Record — Deep | AAC | fail | **PLAYING** |
| 7 | Европа Плюс | MP3 | **PLAYING** | PLAYING |
| 8 | Русское Радио | MP3 | **PLAYING** | PLAYING |
| 9 | Русское Радио (AAC) | AAC | fail | **PLAYING** |
- Для каждой: tap → статус `Подключение` → `Играет` (время), подсветка активной; `dumpsys audio` started=1; звук реально идёт (AudioPlaybackConfiguration, usage USAGE_MEDIA); 30-секундный прогон топ-3 (MP3) — без обрывов/reconnect; метка `codec · kbps · genre` на экране; скролл списка (10-я станция ниже); 0 FATAL.
- AAC через `MP`: `CONNECTING` → watchdog 9 с → backoff 1/2/4 с ×3 → ERROR; в логах `GenericSource: source has no track!` — **ожидаемое** состояние 0.6.0-test (в notes).

### 1.2 Управление (MP + EN)
| Сценарий | Шаги | Ожидание / критерий |
|---|---|---|
| Play / Pause (UI) | тап станции → «Играть»/«Пауза» в UI | PLAYING(3) → PAUSED(2); `dumpsys audio` started 0; wakelock снят на паузе |
| Media-keys | `input keyevent 127` (PAUSE), `126` (PLAY), `86` (STOP) | PAUSED/PLAYING/STOPPED; media button session = наша |
| Stop | тап «Стоп» (UI) / keyevent 86 | STOPPED; сервис остановлен (records 0), уведомление снято, wakelock снят, started=0 |
| Переключение станций | A(MP3)→B(MP3) на ходу; быстрые 5 переключений подряд | ровно один звук (started=1), старая станция остановлена/release; 0 FATAL; без наложения |
| MP3↔AAC | MP3→AAC→MP3 (MP: AAC уходит в ERROR и останавливает MP3 — проверить, что звук MP3 не продолжается «двойным»); EN: AAC→MP3→AAC | один звук; состояние/статус корректны |
| Автоповтор/реконнект | при обрыве: backoff 1/2/4 с ×3 → ERROR; вернуть сеть → тап → играет | без зависаний/двойного звука; watchdog 9 с |
| Потеря сети/airplane | включить airplane во время PLAYING → ждать 10–20 с; выключить | CONNECTING→ERROR (backoff), звук прекращён, нет бесконечного reconnect-цикла; после возврата сети — play работает |
| Airplane на старте | airplane → тап станции → 9 с → ERROR; сеть обратно → тап | ERROR-статус, 0 FATAL, UI не блокируется |
| Ошибка неверного URL | (при наличии «+ Добавить»/custom) — неверный url → ERROR | без краша, остановка |
| UI-состояния | «Готово — выберите станцию», «Подключение…», «Играет», «Ошибка», «Пауза»; EN-локаль | строки RU/EN корректны; подсветка активной |
| Быстрый двойной тап по станции/кнопке | double-tap play/stop 5× | без двух инстансов MediaPlayer (double sound!), 0 FATAL |
| Поворот/fontScale/320dp | rotate, fontScale 1.5, `wm size 840x1866` | экран не ломается, кнопки доступны; вернуть настройки |

### 1.3 Фон / экран / фокус
| Сценарий | Шаги | Ожидание / критерий |
|---|---|---|
| Home 150 с (экран ON) | играет → `KEYCODE_HOME` → +30/60/90/120/150 с | PLAYING всё время; started=1; wakelock держится; FGS-сервис жив; вернуться → играет; 0 FATAL |
| Локскрин 5 мин | играет → экран выключен 5 мин (локскрин) → wake/unlock | PLAYING(3) на +60/+120/+180/+300 с; `PARTIAL_WAKE_LOCK 'Puskach:playback'` жив; после unlock — играет (MP path: PuskachRadio; EN path: страница + 4101) |
| Локскрин на паузе | pause → экран off 2 мин | wakelock снят, started=0; после unlock — PAUSED |
| Звонок (реальный или `cmd telecom`-звонок на Moto + второй телефон) | играет → входящий → принять → 10 с → положить | аудио-фокус: LOSS_TRANSIENT → **pause** (не играть в ухо); после звонка — resume только если играло; 0 FATAL |
| Duck/другой плеер | играет → запустить другой плеер/навигацию (или `cmd audio`/focus-эмуляция) | CAN_DUCK → pause/duck по политике (AUDIOFOCUS_GAIN → LOSS_TRANSIENT → pause; CAN_DUCK → volume 0.2); после — возврат; один звук |
| Becoming noisy | отключить BT/проводные наушники при игре | ACTION_AUDIO_BECOMING_NOISY → pause (не играть в динамик) |
| Свайп из recents (onTaskRemoved) | playing → смахнуть приложение из recents | сервис остановлен, звук стоп, уведомление снято, wakelock снят |
| Блокировка экрана во время переключения станций | 3 переключения при выключенном экране | один звук, состояние верное |
| Двойной звук (главный риск) | все переключения/MP↔EN/после звонка/после airplane | в `dumpsys audio` не более 1 `AudioPlaybackConfiguration state:started`; нет двух `MediaSession` (PuskachRadio + LadybirdPage одновременно!) — для гибрида A это обязательный гейт |

### 1.4 Сессия / уведомления / FGS / wakelock
| Проверка | Ожидание |
|---|---|
| MediaSession | ровно одна активная: `PuskachRadio` (MP path) **или** `LadybirdPage` (EN path); `dumpsys media_session`: media button session = наша; state=3 PLAYING; actions=567; нет двух одновременно (гибрид — риск) |
| Уведомление | ровно одно: **id 4102** (MP path, MediaStyle, канал `radio-playback`, «Эфир — воспроизведение») **или** **id 4101** (EN path, канал `media-playback`); без дублей; кнопки play/pause/stop работают; после stop — уведомление исчезает |
| FGS | `dumpsys activity services tech.tenlux.ladybird` → `RadioPlaybackService` `isForeground=true`, `foregroundServiceType=mediaPlayback` (MP path); при EN path — соответствующий keepalive/FGS (проверить, что сервис не убит в фоне 150 с); START_NOT_STICKY — без автостарта после kill; нет `ForegroundServiceDidNotStartInTime`/ANR |
| Wakelock | `dumpsys power`: `PARTIAL_WAKE_LOCK 'Puskach:playback'` есть только при PLAYING; на pause/stop/error — снят; после 150 с фона/5 мин локскрина — держится; нет утечки после stop (0 wakelocks на пакет) |
| Канал/звук | канал уведомления `radio-playback` важность/звук не мешают; audio usage USAGE_MEDIA, CONTENT_TYPE_MUSIC; нет звука при STARTING/timeout |
| 0 FATAL/ANR | crash-буфер 0 (tech.tenlux), ANR 0; `logcat` без `ForegroundService…`/SecurityException |
| RECORD/прочие разрешения | нет лишних (только FOREGROUND_SERVICE_MEDIA_PLAYBACK, WAKE_LOCK, INTERNET, FOREGROUND_SERVICE) |

### 1.5 PiP / SAF-локальные / виджет 2×1 (1b) — план на будущее (в 0.6.0-test их нет — проверить отсутствие/наличие и отметить)
| Тема | Сценарии | Ожидание |
|---|---|---|
| **PiP** | (если PiP есть для видео/страниц) — PiP-видео + радио; вход/выход PiP; PiP + локскрин; PiP + Home 150 с | один звук (фокус: один из источников на паузе/duck); нет второй MediaSession от PiP; нет краша/ANR; PiP-окно закрывается; возврат в приложение — состояние сохранено |
| **SAF-локальные** (1b) | «+ Добавить»→ SAF-пикер → локальный MP3 → играет; AAC/local; отмена пикера; не-аудио; persist-permission после перезапуска; play/pause/stop/switch с локальным | играет локальный файл; permission сохраняется; отмена — без изменений; не-аудио — отказ/ошибка; 0 FATAL; список станций + локальные не дублируются |
| **Виджет 2×1** (1b) | добавить виджет; play/pause/next/stop с виджета; состояние синхронно с плеером; после перезапуска/стопа | refresh по broadcast (не таймер); кнопки работают; нет двойного звука; 0 FATAL |

## 2. Регрессия (0.5.10 + Q2 + стартовая) — на каждой сборке 0.6
| Блок | Проверка | Критерий |
|---|---|---|
| **13 стр** | `picks_qa.py tests <label>` (qa-055/server 8091 + reverse) | **744/0, crash 0** (r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37) |
| **x500** | `x500_*.py` ×2–3 (webgl3d.html?n=500, 8097+reverse) | median ≥104 (≤105.1), FENCE: timeouts 0/fallbacks 0/create_failures 0; 0 крашей |
| **scroll каденция** | tenlux ×3, wiki fast-scroll ru/en (scroll_probe, local wiki-copy/tenlux) | tenlux: good-медианы 8.33–8.42, p95 ≤~17 (slow 33 не вернулись), wiki 6/6 good; только как регресс-контроль (C2/FF-флип не менять) |
| **Стартовая** | default (центр), свайпы (стр.3 «Здесь пока пусто · + Добавить виджет», стр.0 «Заметка…»), edit (`Изменить`: Сбросить/Готово, Поиск, Топ-сайты, Часы, Добавить виджет), каталог (6 пунктов), добавить «Заметка 2x2» → `start_layout saved`, × → «Виджет убран»/`saved`, undo «ВЕРНУТЬ» (на Moto работает), rotate, Back из edit | всё как 060-STARTPAGE-MVP1; 0 FATAL |
| **Egg-хвост** | `lastSeen=58` → на стартовой обычный hint «Введите адрес или запрос», «Помогите…» нет; после `pm clear` — сценка 1 раз (если проверяем с нуля) | нет ложной сценки; `PLACEHOLDER-EGG` в логе отсутствует при lastSeen=58; (после pm clear — показана один раз) |
| **Приватный режим** | свитчер → Инкогнито → новая приватная вкладка | a11y dump: центр — только search+clock (top_sites скрыт), стр.0 — «В приватном режиме личные виджеты скрыты», edit — только «Поиск»; 0 FATAL |
| **Q2 default** | 13 стр / x500 / визуально (страницы) | без регрессий vs 0.5.10 (Q2 — JIT-сорт; x500 ≥104) |
| **0 FATAL/ANR** | на всех блоках | 0 |
| **Install/upgrade** | `install -r` поверх 0.5.10 (данные сохранены) → `versionName 0.6.0-test`, vc58; запуск без сброса | данные/настройки/вкладки на месте; 0 FATAL |

## 3. APK delta / battery / заметки
- **APK:** bundle `Limes-060-bundle-test.apk` **95 844 360 Б**, sha `9c0e4a90d39a107cfb708835a60981192df376a566ef3f5de49196d5fb73eb1b` (vc58 / `0.6.0-test`, `fe8ddbbb2709`); 0.5.10 = 95 676 951 Б → **+167 409 Б (+0.18%)**; 0.5.9 = 95 648 527 → +195 833; 0.5.8.1 = 95 648 527. Новых зависимостей нет (MediaPlayer платформенный, ViewPager2/RecyclerView уже были; assets radio_presets.json ~2 КБ).
- **Батарея/нагрев (уже снято, для notes/«Честных ограничений»):** 120 vs 60 Гц, 10+10 мин, локальная wiki-copy, unplugged:
  - Tecno: −2% / 100 мА·ч в обоих; батарея 34.6→38.5 (120) vs 38.5→37.3 (60); CPU/GPU 40.0→53.9 vs 47.1→46.2; SKIN 36.9→44.7 vs 42.8→40.7; яркость 16.
  - Moto: −2% / 101 мА·ч в обоих; батарея 31.8→35.2 vs 35.7→35.4; CPU/GPU 40.3→50.0 vs 44.0→44.5; SKIN 37.0→45.0 vs 41.0→41.0; яркость 53; Wi-Fi ADB unplugged.
  - Оговорки: 10-мин окно; шаг счётчика 1–2%/50.64 мА·ч (Moto — ровно 2 шага); 60-фаза стартует тёплой; один прогон/режим; яркость разная; радио-фон (30 мин play) — НЕ измерялся (добавить в следующий battery-блок: 30 мин радио в фоне vs 30 мин простоя, wakelock/FGS-audio).
  - Moto 120 Гц known issue (порча при быстром скролле) — сохраняется; 60 Гц — обход; 0.5.10/0.6 не фиксят (см. `060-MOTO120-FOLLOWUP.md`).

## 4. Порядок и таймбокс (на сборку)
1. install -r (2 мин) → version/0 FATAL. 2. 13 стр (70 с) → 744/0. 3. x500 ×2–3 (2 мин). 4. Стартовая: default/свайпы/edit/каталог/добавить/удалить/undo/rotate (+ egg-хвост, приватный) (5–7 мин). 5. «Эфир»: MP3-5 (1–2 мин) / AAC-5 (ожидаемо fail ~1 мин) / pause-play-stop / switch×2 / MediaSession+notification+wakelock+FGS (3–5 мин); фон 150 с / локскрин 5 мин / звонок / airplane (по 2–5 мин каждый — по возможности, приоритет: локскрин 5 мин, airplane). 6. 0 FATAL/ANR, чистка флагов, вернуть устройство clean. 7. Отчёт `060-QA-BUNDLE-REGRESS.md` / `060-QA-RADIO-*.md`.
**Артефакты:** `qa-055/tests-<label>.json`+logcat'и; `release-058/dirty-moto-regress/bundle060/`; скрины `sp-*`, радио-`radio-*.png`; dumpsys-логи `radio-*.txt`.
