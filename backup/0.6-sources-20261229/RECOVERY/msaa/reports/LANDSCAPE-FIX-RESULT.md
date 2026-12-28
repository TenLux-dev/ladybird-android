# LANDSCAPE-FIX-RESULT — landscape починен: auto-FIFO в landscape (причина: vendor shared-continuous images=1 показывает только первый кадр после поворота) + recreate при mismatch/SUBOPTIMAL · 0.5.8 / vc55 подтверждено владельцем

**Дата:** 28.12.2026, 07:40–08:35 VLAT · Ветка `feat/058-landscape` (worktree `/root/lb-landscape`), от release-кода `94538cd152c` (= candidate-6-код `015624cbd6c`).

## Итог (подтверждено владельцем на физическом экране Tecno KL7)
- **Причина:** на Tecno/Mali-G57 presentMode auto = vendor **SHARED_CONTINUOUS_REFRESH (1000111001), images=1**. После поворота (новый swapchain 2328×1008) физический экран показывает только **первый** кадр, дальнейшие present не видны (картинка «застыла»), хотя внутренний рендер/скролл работают: `ScrollIdentify on fling` → `RASTER-AUTO scaled/full-res`, screencap меняется (meandiff 77 / changed_frac 0.63 после свайпов владельца).
- **Лечит:** `VK_PRESENT_MODE_FIFO_KHR` (presentMode=2, images=10) **в landscape**. E1 (`rotate-recreate-off.flag`, без нашего extra recreate) — не помог (владелец: «точно так же»). E2 (`present-mode.flag`=FIFO) — владелец: «да теперь работает». E3 (`swapchain-images=2`) не понадобился.
- **Фикс в коде:** при создании swapchain, если окно landscape (`ANativeWindow_getWidth > getHeight`) → `present_mode = VK_PRESENT_MODE_FIFO_KHR` (+ лог `SWAPCHAIN: landscape (окно 2328x1008) → presentMode=FIFO вместо 1000111001`); портрет — как раньше (vendor 1000111001/60fps, images=1).
- Плюс сохранён **recreate-фикс** (`f1b1c92e358`): в `with_shared_swapchain_surface` (кадровый поток) сверка `ANativeWindow_getWidth/Height` с extent swapchain; при mismatch или после `VK_SUBOPTIMAL_KHR` (acquire/present) → recreate swapchain на том же окне через pending-путь (ANativeWindow_acquire; guard по размеру; A/B `rotate-recreate-off.flag`). На Tecno при повороте приходит и request (`поверхность принята`) → создаётся новый swapchain (уже FIFO), затем наш чек делает ещё один recreate на тот же размер (лишний, безвредный); в портрете аналогично. Recreate-чек остаётся страховкой на случай, если request не придёт / extent разойдётся.

## Коммиты (ветка `feat/058-landscape`)
- `f1b1c92e358` — recreate swapchain при mismatch окна и extent / SUBOPTIMAL (`rotate-recreate-off.flag`).
- **`525760ba416`** — landscape → FIFO presentMode (`landscape_fifo_patch.py`).

## APK
- Тест (первый, без auto-FIFO): `Limes-058-landscape.apk` — vc54 / 0.5.8-candidate7, sha `016cd6dda427d0d3396e08e0ca1f0d91e12d1295d89a8b69004aaeee13b4bb1c` (на Moto проверен; на Tecno — E1/E2 на нём).
- **Финал (auto-FIFO): `release-058/Limes-058-landscape-fifo.apk`** — 95 635 195 Б, sha256 `cc56f1cbd9a351d450bd98d6ee4cdb994be307e6c27d0605aa5184f8d57ad476`, **versionCode 55 / versionName 0.5.8-candidate8** (сборка p413, `build-landscape-fifo.log`, 6m00s). Флаги не нужны (только `gpu-compositor-active.flag`) — проверено владельцем.

## Проверка на Tecno (vc55, без флагов; wiki, `Limes-058-landscape-fifo.apk`)
- Логи: portrait → `presentMode auto → 1000111001`, `готов, 1080x2328, images=1`; `user_rotation 1` → `поверхность принята` → `SWAPCHAIN: landscape (окно 2328x1008) → presentMode=FIFO вместо 1000111001` → `готов, 2328x1008, images=10, presentMode=2` → `rotate → пересоздаём` (снова FIFO/2) → `готов, 2328x1008, images=10, presentMode=2`.
- **Владелец (физический экран, vc55 без флагов): «да, работает»** — картинка в landscape и свайп двигают контент.
- Циклы поворотов 2 полных (portrait→landscape→portrait ×2, +3-й): каждый раз портрет `1080x2328, images=1, presentMode=1000111001`, landscape `2328x1008, images=10, presentMode=2` — стабильно; screencap: portrait mean 220/220/167, landscape 219/210 (контент есть); свайпы: screencap меняется (meandiff 27.26/14.3% в landscape; 25.76/19.8% в E1).
- Плавность: портрет — флинг `LBSwap fps ≈ 110–114` (ref mode 120) — не просела; landscape — флинг в замере `fps 20.1 → 8.3` (экран 60 Гц, короткий флинг сразу после поворота; не оптимизировал — владелец говорит «работает»).
- Логи: `f-land-logcat.txt`, `cyc-*-logcat.txt`, `cyc-*.png`, `e1l-*`, `e2-*`.

## Moto G60s — факты
- Контроль (candidate-6, без фикса): поворот `user_rotation 0→1` → приходит `SWAPCHAIN: поверхность принята, ok=true` → новый swapchain `2345x960` → screencap landscape 2460×1080 mean 169 — корректный контент (`ctl-landscape.png`). На Moto поворот и так присылает новый ANativeWindow и работает (presentMode там по умолчанию FIFO=2, images=5).
- С фиксом (`Limes-058-landscape.apk`, vc54): portrait 199 → landscape 2460×1080 mean 169 (`land-landscape.png`) → portrait 199; без регрессий (лишний recreate по SUBOPTIMAL виден в логах, безвреден).

## Состояние
- **Tecno:** `Limes-058-landscape-fifo.apk` **vc55 / 0.5.8-candidate8**, флаги — только `gpu-compositor-active.flag`, unlocked, приложение на wiki (портрет), accelerometer_rotation=1, user_rotation=0, stayon=7/timeout=1800000 — не трогал. **Оставлено vc55 — владелец может пользоваться.**
- **Moto:** std 0.5.7 (vc53) после izzy-смоука (q4-jit), clean — не трогал.
- `lb-msaa` возвращён на `feat/057-candidate` clean; ветка `feat/058-landscape` @`525760ba416` (не мержена); `/root/lb-landscape` worktree остаётся.
- Для финального 0.5.8: код = `94538cd152c` (0.5.8-код/candidate-6) + `f1b1c92e358` + `525760ba416`, versionName 0.5.8 / vc55 (или как решит lead/q4-jit).
