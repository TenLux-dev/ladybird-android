# QA-058-CAND6 — быстрый смоук `0.5.8-candidate-6` (vc53) на Moto: x500 + scroll_probe, дефолт (без флагов)

**Дата:** 28.12.2026 07:43–07:50 VLAT · q4-qa · Moto G60s ZY22DZVLMC (Mali-G76 MC4, 120 Гц, FIFO). **Tecno не трогала.**
**APK:** `release-058/Limes-058-candidate-6.apk` — 95 635 051 Б, sha256 `998bf24892e77abd083a13c7bb97e38e2339d7d17b8bb13ca19e75bbe5728f78` ✓; **versionCode 53 / versionName 0.5.8-candidate**; уже установлен 07:27:06 (candidate-5 + inline-clip fix; в ветке `feat/058-candidate-6` @`015624cbd6c`, без экспериментальных флагов).
**Флаги:** только `gpu-compositor-active.flag` (dirty-quad / shift / gpu-diag / scroll-* НЕ включала); перед x500 — force-stop. Сеть: ping ru.wikipedia.org с телефона ок (181 ms), с ПК wiki/example/tenlux/habr — 200; страницы грузились (tenlux scroll_probe 9/9 good, x500-страница ок).
**Артефакты:** `release-058/dirty-moto-regress/candidate6/` — `x500-1..5.log/png`, `x500-results.json`, `x500_cand6.out`, `scroll-cand6-1..3.json`. Скрипт: `qa-055/x500_cand6.py`.

## x500 (`http://127.0.0.1:8097/webgl3d.html?n=500`, media-test; LBSwap fps, окно 20 c, n=20 окон)
| серия | прогоны (median fps) | медиана |
|---|---|---:|
| **cand6 default ×5** | **105.0 · 106.1 · 104.2 · 106.2 · 103.3** | **105.0** (mean 105.0; range 103.3–106.2; ≥104 — 4/5) |
| ref: cand4 default (04:39–04:48, n=9) | 102.0 · 104.6 · 102.6 · 93.1 · 105.0 · 102.2 · 103.4 · 98.8 · 102.7 | 102.6 |
| ref: cand3 default (02:52) | 106.7 · 103.7 · 103.2 | 103.7 |
| ref: b7 base (01:56) | 105.2 · 93.5 · 103.8 | 103.8 |
| ref: base vc53 (20:34) | 105.0 · 102.6 · 104.8 | 104.8 |
| ref: b5 dirty (00:50) | 105.2 · 104.2 · 105.2 · 106.6 | 105.2 |
| ref: rv2off vc53 (20:31) | 101.8 · 95.2 · 103.0 | 101.8 |
- **cand6: median 105.0, 4/5 прогонов ≥104 — лучший результат среди 0.5.8-кандидатов; ≥104 ✓**; на уровне base vc53 (104.8) / b5-dirty (105.2), выше cand4 (102.6) и b7-base (103.8).
- fence чист во всех 5: timeouts 0, fallbacks 0, create_failures 0, gpu_wait_failures 0 (created 3515–3736, gpu_waits 3240–3480); 0 FATAL/сигналов. Температура 32.2 °C.

## scroll_probe tenlux (https://tenlux.tech/limes/release-0.5.5/, reps 3 → 9 reps)
| серия | reps (frames, median, p95, jank15%) | good/slow |
|---|---|---|
| **cand6 default ×3 (9 reps)** | (127, 8.34, 33.34, 15.9) (127, 8.36, 41.7, 25.4) (127, 8.35, 41.65, 23.0) · (117, 8.42, 52.11, 41.4) (127, 8.35, 41.61, 18.3) (127, 8.38, 41.71, 31.7) · (127, 8.35, 41.65, 21.4) (127, 8.34, 41.65, 20.6) (127, 8.35, 41.67, 23.0) | **9 good / 0 slow** |
- **9/9 good**; median **8.34–8.42** (медиана 8.35), p95 **33.34–52.11** (9/9 в диапазоне 33–52; типично ~41.7), jank15 **15.9–41.4** (5 reps ≤23; 2 — 25.4/31.7; 1 — 41.4), fps ~110–120 (117–127 кадров/3 с).
- Сравнение: cand4 (04:39–04:41) — 9/9 good, medians 8.34–8.42, p95 16.69–16.72 (5) / 25.18 / 41.6–50.0 (3), jank 12.7–19.8 (5) / 22–26 (2) / 42 (1). **Медианы одинаковые (8.34–8.42), good-rate 9/9 у обоих; хвосты p95/jank в этом окне чуть шире (все p95 33–52 vs 16.7 у 5/9 в окне cand4) — как у b7-base/канди в шумных окнах (p95 29–54, jank 14–43); slow-reps 0.**
- **0 FATAL/ANR** на всех прогонах (crash=0, ANR=0).

## Вердикт
**`0.5.8-candidate-6` (vc53) на Moto — ок, регрессий нет:** **x500 median 105.0 (4/5 ≥104)** — лучше cand4 (102.6) и на уровне base 104.8 / b5-dirty 105.2; **scroll_probe tenlux 9/9 good, median 8.34–8.42**, p95 33–52/jank 16–41 (хвосты как у base в этом режиме; slow 0); fence чист; **0 FATAL/ANR**; сеть работала (wiki/tenlux грузились). Сравнение с cand4: x500 102.6 → 105.0 (+2.4), scroll medians те же (8.34–8.42).
**Moto после (07:49:34):** APK **candidate-6** оставлен (vc53/0.5.8-candidate, 07:27:06), не откатывала; флаги: только `gpu-compositor-active.flag`; unlocked (ya.ru), stayon off, timeout 60000, anim 1.0, wifi on, acc=1 rot=0, crash 0. Мой http 8097 остановлен, reverse 8097 снят; reverse 8123/8765 и 8091 не трогала. Moto передана msaa (rotation-тест).
