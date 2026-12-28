# QA-058-CAND15 — быстрый смоук `0.5.8-candidate15` (vc55) на Moto: x500 + scroll_probe, дефолт (без флагов)

**Дата:** 28.12.2026 10:18–10:24 VLAT · q4-qa · Moto G60s ZY22DZVLMC. **Tecno не трогала.**
**APK:** `release-058/Limes-058-candidate15.apk` — 95 647 891 Б, sha256 `1b7b57f4f9cfc5c299fa4c2ac2a5e2bae85acbc04701225bf52c7d2423de5673` ✓; **versionCode 55 / versionName 0.5.8-candidate15** (установлен 10:14:20; 0.5.8-интеграция: 0.5.7 + landscape + Минимал + W2b+DNS+auto-hide + B3.1/B3.4a).
**Флаги:** только `gpu-compositor-active.flag` (dirty-quad / shift / gpu-diag / scroll-* НЕ включала); перед x500 — force-stop. Moto: unlocked, stayon=7/timeout=1800000 на время прогонов.
**Артефакты:** `release-058/dirty-moto-regress/candidate15/` — `x500-1..3.log/png`, `x500-results.json`, `x500_cand15.out`, `scroll-cand15-1..3.json`. Скрипт `qa-055/x500_cand15.py`.

## x500 (`http://127.0.0.1:8097/webgl3d.html?n=500`, media-test; LBSwap fps, окно 20 c, n=20 окон)
| серия | прогоны (median fps) | медиана |
|---|---|---:|
| **cand15 default ×3** | **104.8 · 105.1 · 105.1** | **105.1** (mean 105.0; range 104.8–105.1; **3/3 ≥104**) |
| ref: cand6 default (07:45) | 105.0 · 106.1 · 104.2 · 106.2 · 103.3 | 105.0 |
| ref: cand4 default (04:39–04:48, n=9) | 102.0 · 104.6 · 102.6 · 93.1 · 105.0 · 102.2 · 103.4 · 98.8 · 102.7 | 102.6 |
| ref: base vc53 | 105.0 · 102.6 · 104.8 | 104.8 |
| ref: b5 dirty | 105.2 · 104.2 · 105.2 · 106.6 | 105.2 |
| ref: rv2off vc53 | 101.8 · 95.2 · 103.0 | 101.8 |
- **cand15: median 105.1, 3/3 ≥104 ✓** — на уровне cand6 (105.0) и лучших base/b5-dirty (104.8–105.2). fence чист: timeouts 0, fallbacks 0, create_failures 0, gpu_wait_failures 0 (created 3491–3752, gpu_waits 3240–3480); 0 FATAL/сигналов. Температура 32.6 °C.

## scroll_probe tenlux (https://tenlux.tech/limes/release-0.5.5/, reps 3 → 9 reps)
| серия | reps (frames, median, p95, jank15%) | good / slow / mid |
|---|---|---|
| **cand15 default ×3 (9 reps)** | (124, 8.36, 41.84, 31.7) (125, 8.35, 41.71, 33.9) (58, **33.40**, 69.98, 100.0) · (127, 8.35, 41.66, 20.6) (127, 8.34, 41.64, 19.0) (58, **33.43**, 63.21, 100.0) · (123, 8.38, 41.78, 36.1) (104, 8.58, 49.17, 47.6) (90, **16.66**, 58.38, 56.2) | **6 good / 2 slow / 1 mid** |
- good-reps: medians **8.34–8.38** (5) + **8.58** (1); p95 **41.64–49.17**; jank15 **19.0–47.6**; frames 104–127.
- slow (33.40, 33.43) и mid (16.66 — половина 120 Гц) — **би-модальное состояние Moto** в окне 10:20–10:23 (как ночью; у cand6 в 07:45–07:49 было 9/9 good, p95 33–52/jank 16–41; у cand3 7 good/8 slow; b7-base 6/3).
- Сравнение: good-медианы cand15 (8.34–8.38, +8.58) = уровень cand6 (8.34–8.42) / cand4 (8.34–8.42); p95/jank good-reps (41.6–49.2 / 19–48) — как у cand6 (33–52 / 16–41) и b7-base в шумных окнах. **Регрессии cand15 не видно**; в этом окне good-rate 6/9 (2 slow + 1 mid) — состояние устройства, не кандидат.
- **0 FATAL/ANR** на всех прогонах (crash=0, ANR=0).

## Вердикт
**`0.5.8-candidate15` (vc55) на Moto — ок:** **x500 median 105.1 (104.8/105.1/105.1; 3/3 ≥104, fence чист)** — на уровне cand6 105.0, лучше cand4 102.6; **scroll tenlux: 6 good / 2 slow / 1 mid** — good medians 8.34–8.38 (+8.58), p95 41.6–49.2, jank 19–48; slow/mid — би-модальное состояние Moto в этом окне (регрессии не видно; для чистого вердикта по каденции — повторить в «здоровом» окне); **0 FATAL/ANR**; сеть/страницы грузились.
**Moto после (10:23:41):** candidate15 (vc55, 10:14:20) оставлен; флаги сняты → только `gpu-compositor-active.flag`; unlocked (ya.ru), stayon off, timeout 60000, anim 1.0, wifi on, crash 0. Мой http 8097 остановлен, reverse 8097 снят; 8123/8091 не трогала. Moto передана msaa (установка candidate16 / смоук).
