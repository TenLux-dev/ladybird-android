# FINAL-RELEASE-058-RESULT — финальная 0.5.8 (std vc55 + izzy vc1047) собрана из интеграционной ветки; смоук Moto ок

**Дата:** 28.12.2026, 10:20–10:34 VLAT · **FINAL_COMMIT `3d93b1bb434814db66085440b8b3e9e7ec4d1b47`** — ветка **`feat/058-final-integration`** (worktree `/root/lb-sb`).
*(Ветка-цепочка: 49005c8fa69 → 3f1bde8c9e6 → 35bbe306fc3 → ce5a57e07b6 → 50c3e0c69fa B3.1 → 88d9d7131c0 B3.4a → d7fc18e42b5 B3.5 → c645e0cf104 candidate16 → **3d93b1bb434** release-bump.)*

## Артефакты (release-058)
| | STD | IZZY |
|---|---|---|
| APK | **`Limes-058-release.apk`** | **`Limes-058-izzy-release.apk`** |
| Размер | **95 648 307 Б** | **95 647 807 Б** |
| sha256 | **`5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f`** | **`175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa`** |
| badging | `versionCode='55' versionName='0.5.8'` | `versionCode='1047' versionName='0.5.8-izzy'` |
| Подпись | TenLux cert SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` | тот же |
| Сборка | `p420-build-release-058.sh` → `build-release-058-final2.log`, gradle rc=0, 110 с | `p421-build-izzy-058.sh` → `build-release-058-izzy2.log`, 108 с |
| Код | `3d93b1bb434` | `3d93b1bb434` (izzy flavor: versionCode 1047, suffix `-izzy`) |

- Старые базовые APK 0.5.8 (от `1c33ffd58a7`, izzy vc1046) сохранены как `Limes-058-base-release.apk` / `Limes-058-base-izzy-release.apk`.
- Тест-кандидат: `Limes-058-candidate16.apk` — 95 648 407 Б, sha256 `34da3b13df837bbfb37e0db6abf7dd173c4f269abec1c834bb6e4bb49aa0d31a`, vc55 / 0.5.8-candidate16, коммит `c645e0cf104` (тот же код, что финал).

## Состав 0.5.8 (финал) — что входит
- База 0.5.7 + **landscape-fix** (`525760ba416` FIFO в landscape, `f1b1c92e358` recreate swapchain) + **inline-clip-local** (`015624cbd6c` в 0.5.7) — как в 0.5.8-base.
- **Скроллбар «Минимал»** (`49005c8fa69`): третий стиль (pill 12 px + канавка 2 px + блик 1 px ВНУТРИ thumb, inset 12; без длинной линии), цикл «Системный → Классический → Минимал», RU/EN, live/persist; Classic не тронут.
- **W2b** (`3f1bde8c9e6`): затухание флинга — wall-time константа 120 (не зависит от скачущего displayRefreshRate: 60↔120 на Tecno); на 120 Гц как раньше, на 60 Гц флинг длиннее. (+diag `QUADPLAN-EXIT`/`RT-DIAG` под `gpu-diag.flag`.)
- **DNS auto-retry** (`35bbe306fc3`, task-218): при SECURE_DNS_DOWN — до 3 авто-перезагрузок (1.5/4/8 с) до заглушки; шторка отложена; probe-ok на заглушке → авто-перезагрузка; CONNECT_FAILED тоже probe; сброс на page-loaded/pause/«Повторить».
- **Автоскрытие адресной панели** (`ce5a57e07b6`): 6 с бездействия → панель уезжает (как от скролла вниз); возврат тапом по странице или скроллом вверх; не прячем при фокусе в URL/IME/трее/меню/попапе/стартовой/загрузке/fullscreen.
- **B3.1** (`18e03c753cd`, cherry-pick → `50c3e0c69fa`): `recursive_mutex` в `DisplayListRasterCache` (21 метод).
- **B3.4a** (`2e414d62621` → `88d9d7131c0`): `flush_batched_blits()` в `SkiaPainter::push_direct_alpha`.
- **B3.5** (`83c2f49bfcd` → `d7fc18e42b5`): AHB stride через `AHardwareBuffer_lockAndGetInfo` в `copy_into_bitmap` (+fallback); `c->clear(SK_ColorBLACK)` перед scale для переиспользуемой scaled-поверхности.
- **Не вошло:** B3.2 LCD-ключи glyph-рана (откачен — регрессия без выигрыша); B3.3 — кода нет (анализ: viewport/DPR не нужны в PlanCacheKey; dpr из окна — отложено); B3.4b (clear old-replay) — отложено/рискованно; 6A-кандидат `painted_frame` — закрыт (RT-DIAG=0 на wiki/tenlux → composited child contexts не вызываются); Moto 120 Гц known issue (быстрый скролл; 60 Гц чисто) и «landscape fps ниже» (quad-plan hybrid отбрасывается по rejected>24) — остаются known.

## Смоук Moto
- **candidate16** (vc55/candidate16, `c645e0cf104`): wiki load mean 213 → 3 быстрых флинга (219.4); tenlux 32.2 → скролл 30.5; поворот в landscape (2460×1080, `SWAPCHAIN: готов 2345x960 … presentMode=2` FIFO) → скролл 22.9→27.0 → назад в портрет 28.6; `auto-hide idle` ×2 в логе; **FATAL=0**. B3.5-регрессий/диагонали/стейл-полос не замечено.
- **Финал STD `Limes-058-release.apk`** (`install -r` поверх candidate16, vc55=vc55 → `versionName=0.5.8`): wiki load 213 → 2 флинга (216.9); `auto-hide idle` (10:32:43.339) → тап → `reveal on page tap` (10:32:52.530); **FATAL=0**.
- **Финал IZZY `Limes-058-izzy-release.apk`** (`install -r`, vc1047 / `0.5.8-izzy`): запуск ok, tenlux mean 32.9, **FATAL=0**; затем возвращён standard (`install -r -d`) → vc55 / 0.5.8.
- QA q4-qa на candidate15: x500 ×3 median 105.1 (3/3 ≥104, fence чист), scroll tenlux ×3 (6/9 good; би-модальность Moto) — `QA-058-CAND15.md`; регрессии не видно.

## Состояние
- **Moto:** финальный **0.5.8** (vc55); флаги только `gpu-compositor-active.flag`; Settings.json удалён (system DNS); stayon off/timeout 60000/accel=1/user=0; tenlux; unlocked.
- **lb-msaa:** `feat/057-candidate` clean (`6a17a57d1ab`).
- **Tecno:** candidate10 (не трогал), Минимал, clean.
- **Ветка `feat/058-final-integration` @`3d93b1bb434`** (в `/root/lb-sb`; исходные `feat/058-bar-idle-autohide` @`ce5a57e07b6`, `feat/058-b3-reliability` @`83c2f49bfcd` в `/root/lb-b2`).

## Для notes / writer (release-writer-057)
- `{{FINAL_COMMIT}}` = `3d93b1bb434814db66085440b8b3e9e7ec4d1b47` (short `3d93b1bb434`)
- STD sha256 `5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f`, 95 648 307 Б (≈91.22 MiB), vc55 / 0.5.8
- IZZY sha256 `175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa`, 95 647 807 Б (≈91.22 MiB), vc1047 / 0.5.8-izzy
- APK: `Limes-058-release.apk`, `Limes-058-izzy-release.apk` (старые base — `…-base-…`).
- Публикация — по команде lead («выпускай»); сайт/notes/VK — writer/site-release.
