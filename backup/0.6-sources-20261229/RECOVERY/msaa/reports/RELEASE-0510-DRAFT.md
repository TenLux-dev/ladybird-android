# RELEASE-0510-DRAFT — 0.5.10: notes/VK готовы (frozen), публикация — site-release (в процессе)

**Статус на 29.12.2026 00:37 VLAT:** 0.5.10 собрана (q4-jit, `RELEASE-0510-BUILD.md`: std `c3d7862a…` 95 676 951 / vc58, izzy `7062dc99…` 95 676 439 / vc1050, commit `ddf598ef20b6`), RC одобрен владельцем; site-release запустила staging/публикацию (task-266). **release-writer: финальные notes и VK-текст готовы/заморожены в 00:35; VK отправляет site-release после live-check; не опубликовано на момент 00:37.** У меня прямого GO-сообщения от lead по 0.5.10 не было — действую по state/письму site-release; публикацию не запускаю.

## Файлы (frozen, 29.12 00:35)

| Файл | Размер | SHA-256 |
|---|---:|---|
| `release-0510/notes-ru.md` | **10 639 Б** | `49bd1dcfe408cd37351da66391e3d70813b7e22cee6cab2dd0408ea336e4c5c1` |
| `release-0510/notes-en.md` | **8 403 Б** | `42c182b795fc8e03d19ba3cd9b23115c1e92a0335a6977f41b0a440a10c276f6` |
| `VK-POST-0510.md` | **2 103 Б** | `a22425f7c4551b8a16aaf274e33d67ccd9252c9b8773843410101dd98a7d5c2d` |
| `vk_post_0510.py` | — | dry-run ok (release-0.5.10 200, latest 0.5.10/vc58/izzy 1050) |

Notes: 5 H2 — `Что нового в 0.5.10` (таблица), `Проверка`, `Ограничения (честно)`, `Сборки и установка`, `Контрольные суммы`; EN — зеркально. VK: 4 абзаца, 1 ссылка (UTM `limes_0510`), 🧩; дата — 29 декабря 2026. Имена: `limes-0.5.10-arm64.apk`, `limes-0.5.10-izzy-arm64.apk`; release-0.5.10, tag v0.5.10, latest 0.5.10/58/1050.

## Что вошло (0.5.10 = 0.5.9 + …)

- **W4 scrollbar-wait-content (default ON)** — scrollbar-only damage у правого края → полный растр; скроллбар не убегает вперёд контента; «воблинг» на Tecno **исправлен**; W4-инвариант 0/0; W4 не сломан при FF ON.
- **FF-флик 5b-3 (default ON; off `ff-fling-off.flag`)** — `exp(-k·dt)` k=1.25/с, k_eff по каденции, quad exp 2.33/vref 10000, carry 0.68, пороги 1500/1500, cap 22000, stop 25. A/B: Moto single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (×3.7); Tecno single 1333→2757–2820 (+107%), repeat 2529→10288 (×4.1); **medium −22%** (Moto 731→571, Tecno 573→448) — намеренно, в коридор FF/Vedalia (586–587/433–504); `scroll-quad-exp.flag`/`scroll-quad-off.flag` — ручки.
- **Raster 1.0 в движении (default)** — 0.75 только `raster-scale.flag=0.75` (`raster-scale-off.flag` — 1.0); S0: 0.75 vs 1.0 без разницы (Moto 8.34/8.33, Tecno 16.77/16.75); пиксель RC vs 0.5.9 mean_abs 0.207, changed 0.13%; визуал RC одобрен владельцем.
- **Пасхалка** — «Помогите, я запер…» / “Help, I am trapped…”, typewriter→hold→backspace; 1× на версию (`last_seen_version_code`), отмена фокусом/вводом/onPause, reduced-motion static; на Moto release APK: 1-й запуск — показана, 2-й — нет; Tecno (данные vc58, lastSeen=58) — не показывалась.
- **0.5.9-база** — #19920 Referer расширения, #20378 HSTS trailing dot; всё из 0.5.8.1/0.5.8.
- **Не входит:** ничего нового сверх перечисленного (diff = W4 + FF + пасхалка + raster + bump).

## QA / факты (из `RELEASE-0510-BUILD.md`; отдельного `QA-0510-FINAL` файла нет)

- Release APK (Moto): install `-r` поверх 0.5.9 vc57 → vc58/0.5.10; **13 стр 744 pass / 0 fail, crash 0**; **x500 ×3 104.2/104.3/104.2 → median 104.2 ≥104**, FENCE чист; tenlux **8.34 / p95 15.89 / fps 112.0**; wiki **8.36**, но **в этом прогоне remote-вики поймала load-столл** (p95 58.71, max 495.9, jank 27.7%; на RC wiki 8.34/p95 16.69/jank 7.2% — не регресс); RC x500 106.1/104.2/105.2 → 105.2; FF-ON ретест x500 105.3/104.2/103.6 → 104.2; W4-инвариант 0/0; пиксель/ghost 0.207/0.13%; izzy vc1050 → launch tenlux OK; **0 FATAL/ANR**.
- Known/оговорки в notes: 120 Гц Moto-гонка (обход 60) — остаётся; landscape fps ниже (20→8) — остаётся; «воблинг» — исправлен (W4); medium −22% — намеренно; x500 шумный; Q1 42.2/p4 75.3–74.8 — из 0.5.8, не менялись; не-Chrome; WebGPU упрощённый; отдельного полного QA-вердикта на 0.5.10 нет.

## Что осталось

1. site-release: заменить notes в staging/canon на frozen (10 639 / 8 403), пересобрать/validate/Chrome → deploy/GitHub/mirror/docs/IndexNow → live-check.
2. VK: `python release-058/vk_post_0510.py --send` после live-check (делает site-release) → post_id/readback → записать в state.
3. Если q4-qa пришлёт отдельный QA-0510-FINAL — вписать; если появятся новые факты — обновить notes (sha изменятся).

## Источники

`RELEASE-0510-BUILD.md`, `RELEASE-0510-RC.md`, `059-FF-FLING.md`, `059-W4-SCROLLBAR-FIX.md`, `059-PLACEHOLDER-EGG.md`, `release-0510/notes-{ru,en}.md` (q4-jit base), `state.md`; `Get-FileHash`/`aapt2` (release-writer, 00:27–00:30: sha/размеры/badging совпали).

## Обновление 00:39 — QA-0510-FINAL OK/GO; frozen notes v2

- **QA-0510-FINAL.md (q4-qa, Moto) — OK/GO:** x500 ×3 104.6/101.1/104.0 → **median 104.0** (FENCE чист); tenlux ×3 (9 reps) **9/9 good** (8.33–8.35, p95 8.68–16.71, jank 4.0–10.5%); wiki fast-scroll ru 3/3 + en 2/3 (+1 промах флинга; p95 8.53–16.58, без load-столлов); 13 стр **744/0**; пасхалка ✓ (после pm clear; на восстановленной вкладке не показывается — by design); izzy vc1050 ✓; 0 FATAL/ANR. Self-QA q4-jit подтверждён (104.2; 744/0; tenlux 8.34/15.89).
- **Frozen notes v2 (00:39):** elease-0510/notes-ru.md — **11 093 Б** sha **`a508461555b8d8b3e22879db02696fd7278e2929446c0a29c943f31d5f0908f0`**; 
otes-en.md — **8 803 Б** sha **`166a2192d9bf1b7684bfe924702ddd38b520800ebfea4f63b61c5d664d539186`**. Изменено: «Отдельного полного QA-вердикта нет» убрано; добавлена строка независимого QA OK/GO (в «Как мерили» и «Ограничениях»). VK-POST-0510.md без изменений (22425f7…).
- Передано site-release (00:39) для пересборки release-0.5.10/public-notes/docs → deploy → live-check → VK.
