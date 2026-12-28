# SHIFT-OPT-RESULT — E2-opt: scroll-shift без полного копира истории и полного блита (v2 / v3a)

**Дата:** 27.12.2026, 21:05–21:45 VLAT (ночная смена) · **Исполнитель:** q4-jit-dev · **Ветка:** `feat/vc53-scroll-shift` в `/root/lb-scrollshift` (база `6882f6edda0` E2 fix2) · **Устройство:** только **Moto G60s** (смоук/корректность/счётчики); **Tecno не трогал** (у владельца; замер скорости — в следующее окно).
**Moto — тестовый телефон (новое правило владельца, 21:50; см. `MOTO-TEST-RULE.md`):** между тестами **не откатываем** на 0.5.5 — Moto оставлена на тестовом APK **`Limes-057-vc53-shiftopt.apk` (v3a, 0.5.7/vc53, sha `9e01ab16…`)**, флаги чистые (только `gpu-compositor-active`), timeout 60000, stayon false, unlocked. Owner-state 0.5.5 vc45 ya.ru — только Tecno. (Ранее в ходе ночи Moto после прогонов кратко возвращалась на 0.5.5 — отменено новым правилом.)

**Коммиты (поверх `6882f6edda0`):**
| коммит | что |
|---|---|
| `2651887f068` | **v2:** предыдущий кадр = `sk_sp<SkImage>`-снимок **предыдущего page-стора** (Skia GPU snapshot, без пиксельной копии); history-RenderTarget, копир store→history и `flush` **удалены**; shift-блит только по строкам, не покрытым band; реверс → отрицательный `shiftPx` (band сверху); fallback'и `gap`/`dir` убраны; guard смены контекста; same-store (src=1) — COW-копия (старый путь) |
| `3d6691fc3a7` | **fix:** `prev_surface = *store` (`RefPtr(T&)` берёт ref); `adopt_ref` адоптит (без ref) → dangling store → SIGSEGV (см. §2) |
| `b1447461bfa` | **v3:** sub-pixel (`shift_px==0`) кадры — zero-shift fast path: блит prev без изменений + painter в пустой клип + дробь в `residual`; в fallback-лог добавлены `pv/sz/ctx/ps` |
| `4a387364fb7` | **v3a (финальный):** zero-shift fast path **за отдельным флагом `shift-zero.flag`** (по умолчанию OFF → поведение v2b: sub-pixel = полный кадр). A/B-локализация после артефакта на скрине v3 (§4) |

**APK (все vc53/0.5.7, JIT ON, собраны в lb-msaa; lb-msaa возвращён `feat/057-candidate` clean):**
- v2b: `Limes-057-vc53-shiftopt.apk` sha256 `774fc88a89fd50a886542b0d3032f0c272aa938131f3a7084f93fb28b3d53653` (заменён следующими сборками; коммит `3d6691fc3a7`)
- v3: sha `d748e9f0961364f4eb28eb09ac152b96dde5b351f4d44e1403679cf7e907595c` (`b1447461bfa`)
- **v3a (текущий):** `Limes-057-vc53-shiftopt.apk`, 95 603 075 Б, sha256 **`9e01ab166f58c85224d62cb3382794fb68af4daf03183fd9a85d2f6f0dedd24f`** (`4a387364fb7`); патч `shiftopt/e2-opt.patch` (367 строк).

---

## 0. TL;DR

- **Цель:** убрать из shift-кадра полный копир истории (store→history+flush, 3.4 Мп) и полный shift-блит (3.4 Мп), из-за которых fix2 стоил 12.9 мс против band-clip 7.9–10.3; уменьшить fallback (реверс — отрицательный сдвиг, без полного кадра).
- **Сделано (v2, `2651887f068`+fix):** history-буфер, копир и flush **удалены полностью**. Предыдущий кадр берётся как Skia-снимок **предыдущего page-стора** (снимок GPU-поверхности — общая текстура, без копии; на Android 6 backing stores, поэтому следующий кадр рисуется обычно в **другой** стор → `src=0`, копии нет; если в тот же — Skia делает COW-копию, старый путь, `src=1`). Shift-блит пишет только строки, которые не перекроет band (`[0, H−|shift|)` / `[|shift|, H)`), затем painter рисует band как в E2. Реверс — `shiftPx<0`, band сверху. Убраны `gap`- и `dir`-fallback'и; добавлен guard смены контекста; fallback = init/нет истории/sticky/delta==0/oversize/размер/контекст.
- **Moto-смоук (v2b):** `shifted` ≥810, **все `src=0`** (0 из 1000+ смен — same-store), реверс — отрицательные `shiftPx` (−55…−173…−1), fallback 120–149 из ~950 (**13–15%**), 0 крашей; скрины drag/after/rev чистые.
- **v3 (zero-shift fast path для sub-pixel кадров):** `shifted` ≥900, fallback **30–59 (3–6%)** — `small`-fallback'и (shift_px==0) ушли; `src=0`, 0 крашей; **но** `moto-v3-after.png` (снят в середине инерции после 2-го флинга) показал артефакты — повторяющиеся полосы (см. §4). В v3a (тот же snapshot-подход; zero-path за `shift-zero.flag`) в первом A/B не воспроизвелось (midfling+after чистые и без zero-path, и с ним). **Повторный frequency-прогон v3a-zero (8 флингов, 16 midfling-скринов, `moto-freq-*.png`) — артефакт ВОСПРОИЗВЁЛСЯ 1 раз: `moto-freq-up2-a.png`** (mean 18.8/std 36.3 против нормы 25–34/45–65; те же повторяющиеся полосы) → **версия «баг zero-path» (stale-band blit), а не tear, подтверждается; `v3a-nozero` (zero OFF) — midfling-скрины чистые.** Поэтому zero-path **не включать**: в v3a он **по умолчанию OFF** (`shift-zero.flag` — только экспериментальный, не для Tecno); основной путь = v2 snapshot + full repaint на sub-pixel (v3a-nozero).
- **Главное не сделано:** **замер на Tecno** (устройство у владельца; только следующее окно). Ожидание: убраны 2 полных операции; остаётся band-paint (как E2) + 1 блит по (H−|shift|) строкам ≈ **band-clip + 1–2 мс → ~9–11 мс** (цель ≤8–10 — на грани; проверить). `src=0` и fallback-доли на Tecno ожидаемы те же (те же 6 сторов в коде).

---

## 1. Что изменено в коде (`Services/Compositor/CompositorState.cpp`, только C++)

**Состояние (`StoreShiftState`):** вместо `sk_sp<SkSurface> history; history_w/h; history_valid` — `RefPtr<Gfx::PaintingSurface> prev_surface; int prev_w, prev_h; bool prev_valid; u64 prev_context_value; bool prev_has_context;`; `pending_history_surface` → `pending_image_surface`.

**begin_painting (Page, самый внешний пейнт, AHB-стор; только при `scroll-shift.flag`):**
1. `pending_image_surface = &surface`.
2. `prev_source = prev_surface->sk_image_snapshot<sk_sp<SkImage>>()` — **снимок предыдущего стора** (если есть prev, размеры совпали; иначе null → fallback). Никакого history и копии.
3. `delta = rust_off − last_painted`; `ok = prev_source && размеры && same_context && rust_off/last валидны && !sticky`; `small_enough = |delta| ≤ maxDelta` (`maxDelta` из `scroll-shift.flag`, 800).
4. `delta != 0 && small_enough` → shift: `save()`; `resetMatrix()`; **клип на строки, получающие сдвинутое** (`[0, H−|shift|)` при `shiftPx>0`, `[|shift|, H)` при `<0`); `drawImage(prev_source, 0, −shiftPx, kNearest, kSrc)`; затем `clipRect(band)` — band `[H−|shift|−2, H]` / `[0, |shift|+4]` (как E2) — painter рисует только band.
5. fallback (полный кадр, без клипа): `ok=0` (init/нет prev/размер/sticky/контекст), `delta==0` (стационарный кадр: scrollbar fade, caret, clamp, смена контента), `|delta|>maxDelta`, а при `shift-zero.flag` OFF — ещё и `shift_px==0` (sub-pixel).
6. `last_painted = rust_off`, `last_delta`, `residual` — как раньше; `residual = total − shiftPx*1000`.

**end_painting:** после `adopt_own(painter)` и снятия клипа — **никакого копира/flush**; только `prev_surface = *store` (`RefPtr(T&)` — берёт настоящий ref; store остаётся жив даже при resize), `prev_w/h`, `prev_context_value = m_painting_context_ids.last().value()`. Если `shift-zero.flag` ON и `shift_px==0`: блит prev без сдвига по всему стору + `clipRect(empty)` для painter'а + `residual = total` (0.5px-дробь переносится на следующий сдвиг) — экономит полный кадр на sub-pixel шагах; **по умолчанию (без флага) — как в v2b: полный кадр**.

**Что осталось от старого:** `band-clip-bench.flag` (E2-minimal) — без изменений; `scroll-shift.flag` OFF по умолчанию (весь блок под `shift_state.enabled`); `renderer-v2-off`/H1 не трогал. Флаги читаются один раз на процесс (`flag_read`), `shift-zero.flag` — так же (`shift_zero_fast_enabled`, static).

---

## 2. Найденный и исправленный баг (важно для ревью)

Первый билд v2 (`2651887f068`) на Moto **упал**: SIGSEGV в `:Compositor`, `Gfx::PaintingSurface::android_hardware_buffer_surface()+20`, ANR следом (`shiftopt/moto-v2-crash.txt`, `moto-v2-logcat.txt`; скрины v2 — один и тот же кадр 367818 Б). Причина: `shift_state.prev_surface = adopt_ref(*store)` — в AK `adopt_ref(T&)` **адоптит** существующий ref (не инкрементит), поэтому при следующем `end_painting` `RefPtr` делал `unref` чужого стора → refcount уходил в минус/dangling, следующий `begin_painting` получал освобождённый `surface`. **Фикс `3d6691fc3a7`:** `prev_surface = *store` (`RefPtr(T&)` — `ref()`); других `adopt_ref/release_nonnull/leak_ref` в патче нет (проверено; msaa также грепал). После фикса — 3 прогона на Moto без крашей.

---

## 3. Moto-смоук (tenlux release-0.5.5, fresh launch; флаги `scroll-shift.flag=800`+`perf-stats`+`gpu-diag`; сценарий: drag → 2 флинга вверх → 2 флинга вниз; скрипт `shiftopt/moto-shiftopt.ps1`)

| прогон | сборка | shifted (max в логе) | fallback (max в логе) | `src=1` | `zero=1` | краши | скрины |
|---|---|---:|---:|---:|---:|---:|---|
| v2b | `3d6691fc3a7` (`774fc88a…`) | ≥810 | 120–149 (13–15%) | 0 | — | 0 | drag/after/rev — чисто |
| v3 | `b1447461bfa` (`d748e9f0…`) | ≥900 | **30–59 (3–6%)** | 0 | 3 (300/330/750) | 0 | drag — чисто; **after — артефакты** (§4); rev — чисто |
| v3a nozero (без `shift-zero.flag`, = v2-семантика) | `4a387364fb7` (`9e01ab16…`) | ≥840 | 120–149 | 0 | 0 | 0 | midfling/after/drag/rev — чисто |
| v3a zero (`touch shift-zero.flag`) | `4a387364fb7` | ≥960 | **30–60** | 0 | 4 (270/750/960+…) | 0 | midfling/after — чисто |

Детали v3a-zero: `shifted=270 shiftPx=0 delta=779мкс zero=1`; `shifted=750 shiftPx=0 delta=−385мкс zero=1`; `shifted=960 shiftPx=0 delta=−416мкс zero=1`. v3a-nozero: `fallback=120 delta=−404мкс ok=1 small=1` (sub-pixel → полный кадр, как v2b).

**Причины fallback (v3a, по флагам в логе):**
- init: `fallback=1..4` — `ok=0` (pv/sz/ctx/ps = 0 по очереди: нет prev → нет снапшота → rust/last ещё не валидны).
- `delta=0` (стационарный кадр): `fallback=5,30,60,90` (`ok=1 small=1 pv=1 sz=1 ctx=1 ps=1`, off==last) — **осознанно полный кадр** (контент мог измениться без скролла: загрузка/анимация/clamp).
- **`sz=0`** (размер prev-стора ≠ текущего): `fallback=30/60 ok=0 pv=1 sz=0 ctx=1 ps=0` у v3a-zero и `fallback=4/60` у v3a-nozero — **транзиентный случай**: в цепочку попал page-пейнт другого размера (напр., новый аллокат стора при resize/инициализации) → prev_w/h не совпали → fallback; после него prev обновляется → ok. (`pv=1 sz=0` — честно видно в логе; не «смена контекста»: ctx=1.)
- `shift_px==0` при выключенном zero-path: `fallback=120 delta=−404мкс ok=1 small=1` (v3a-nozero) — исчезает с `shift-zero.flag`.
- `gap`/`dir`-fallback'ов больше нет: реверс идёт отрицательными `shiftPx` (v2b: −55,−25,−13,−5,−3,−2,−173,−45,−113,−6,−3,−1; v3a-nozero: −83,−44,−21,−8,−4,−1,−1, −73,−34,−8,−4,−2,−3; v3a-zero: −385… и т.д.).
- `src=1` (same-store → COW-копия) не встретился ни разу (0 во всех прогонах).

**Прочее:** `SCROLL-SHIFT-RUST` в diag.log — n до ~1050 (публикация каждый кадр, fix2 работает); `HYBRID`/`QUADPLAN` без изменений. Moto-перф (не показателен): `FRAME-COST(compositor)` p50 ~2.1–2.5 мс (idle/скролл), 17–18 мс (load), p95 2.7–7 мс — OFF/ON/реверс одинаково. 0 FATAL/ANR в v2b/v3/v3a.

**Независимая проверка msaa-dev (по артефактам `shiftopt/`):** подтвердил цифры/логи: v3 — shifted 900, 33 src-строки все `src=0`, shiftPx pos 19/neg 11 (max +487, min −90), fallback-строк 6, zero=1 в 300/330/750, 0 крашей; v3a-nozero — shifted 840, src=0 31/31, pos 18/neg 13 (max 83/min −83), fallback-строк 9; v3a-zero — shifted 960, src=0 35/35, pos 18/neg 13 (max 258/min −164), zero=1 в 120/270/750/960, fallback-строк 7; только причины fallback: init, `pv=1 sz=0 ctx=1 ps=0` (транзиентный размер prev-стора → безопасный полный fallback), `ok=1 delta=0/small`; других нет. По `moto-v3-after.png` (mean 15.6/std 27.8): многократные повторы prev-контента → **больше похоже на zero-path stale-band blit, чем на tear**; рекомендации: zero OFF по умолчанию (сделано), frequency-тест (сделан, §4 — артефакт воспроизведён 1/16), Tecno-замер — главное оставшееся.

---

## 4. Корректность скринов: инцидент `moto-v3-after.png` и A/B v3a

- `moto-v3-after.png` (v3, `b1447461bfa`, снят через ~0.4–2.8 с после 2-го флинга, **в середине инерции**; в логе в этот момент шли shift-кадры 510–570) — **артефакты**: повторяющиеся фрагменты текста/строк («pixcheck 12/12 · 16/16 · 32/32;» несколько раз, горизонтальные линии), ghost. `moto-v3-drag.png` (после медленного драга) — чистый; `moto-v3-rev.png` — чистый.
- **v3a A/B** (тот же snapshot-подход; zero-path вынесен за `shift-zero.flag`; скрипт теперь снимает **midfling** скрин через ~420 мс после старта 1-го флинга и after):
  - `v3a-nozero`: `midfling` и `after` — **чисто** (текст/таблицы/цвета корректны, ghost/швов нет);
  - `v3a-zero`: `midfling` и `after` — **чисто** (zero=1 работал: shiftPx=0 при delta −385/−416/+779 мкс).
- **Frequency-прогон v3a-zero (8 флингов, 16 midfling-скринов, `moto-freq-*.png`, `moto-shiftopt-freq.ps1`):** shifted ≥1440, fallback 150–179, zero-строк 5, crash 0; **`moto-freq-up2-a.png` — АРТЕФАКТ ВОСПРОИЗВЁЛСЯ** (mean 18.8/std 36.3 против нормы 25–34/45–65; те же повторяющиеся полосы «не ломается); connect 3 → 5 c… cargo test LibDNS — 193» 4–5 раз). Остальные 15 midfling-скринов + `moto-freq-final.png` — нормальные (mean 25.6–33.5/std 44.8–59.6; `up4-a` mean 73.3/std 93.6 — светлый участок, не артефакт). **Вывод: артефакт — баг zero-shift fast path (stale-band blit), НЕ tear**; msaa независимо пришёл к той же гипотезе (по v3-after: многократные повторы — не одна граница кадра). `v3a-nozero` (zero OFF) — midfling-скрины чистые (31/31 src=0, 0 крашей); v2b — 3/3 чистые. **→ `shift-zero.flag` НЕ включать** (в v3a по умолчанию OFF); zero-path считать экспериментальным/сломанным до фикса (вероятно, ошибка в переносе residual/offset при блите без сдвига). Основной оптимизированный путь для Tecno = **v3a-nozero** (snapshot prev store, без zero-path).
- **Независимое подтверждение msaa-dev по freq-артефактам:** из 18 скринов аномальный ровно один — `moto-freq-up2-a.png` (mean 18.8/std 36.6), остальные 17 в норме (mean 25–34/std 45–65); лог: shiftedMax=1440, fallback-строк 10, zero=1 ×5, FATAL/ANR 0, crash 0 Б → zero-path баг подтверждён, дефолт OFF (v3a-nozero) — правильно; Tecno-замер ≤8–10 мс остаётся главным (у владельца).
- Остальное: `src=0` всегда → снимок всегда другого стора (копий нет); negative shift на реверсе визуально проверен (rev-скрины чистые); sticky/fixed на tenlux не встречаются (fallback sticky не проверен на устройстве); resize/rotate и clamp/overscroll — **не проверялись** (см. §6).

---

## 5. Ожидаемый эффект на Tecno и что мерить в следующее окно

**Было (fix2, Tecno, v2 ON, `scroll-shift.flag=800`, без band-clip-bench):** `gpuWait p50=12.9 мс` (p95 60.5), кадр 13.7, `LBSwap 30–54`, shifted ≥150, fallback 30–59; overhead = копир store→history (3.4 Мп) + flush + полный shift-блит (3.4 Мп) + band-paint.
**Стало (v3a, ожидание):** history-копир + flush убраны; shift-блит — только `H−|shift|` строк (band не пишется дважды); реверс — shift-кадр (раньше — полный кадр 36 мс); sub-pixel — полный кадр (по умолчанию) или zero-shift (с `shift-zero.flag`). Остаётся: band-paint (как E2 band-clip) + 1 блит. E2 band-clip = 7.9–10.3 мс; блит ~3.4 Мп kSrc nearest на G57 ≈ 1–2.5 мс → **ожидаемо ~9–11 мс** (цель ≤8–10 — на грани, может потребоваться ещё оптимизация блита/band'а).
**Методика (Tecno, tenlux, 3 свайпа, как E2):** флаги `perf-stats.flag`, `gpu-sync.flag`, `scroll-shift.flag` = `800` (без `band-clip-bench.flag`! он перекрывает shift); для v3a — без `shift-zero.flag` (v3a-nozero = рекомендуемый дефолт) и отдельно с `shift-zero.flag`; снять `FRAME-COST(gpu-sync) gpuWait p50/p95`, `FRAME-COST(compositor)`, `DVFS-DIAG tick`, `LBSwap fps`, `STORE-SHIFT: shifted/fallback … src=`, скрин после остановки + midfling; сравнить с band-clip (7.9–10.3) и `rv2off` (9.6–10.5). Ожидаемо `src=0` (6 сторов), fallback ~3–6% (v3a-zero) / 13–15% (v3a-nozero), p95 — из `delta==0`/`sz=0`/oversize полных кадров.

---

## 6. Что осталось / риски

1. **Tecno-замер** — главное; без него «≤ band-clip» не подтверждено цифрами (только конструктивно: −2 полных операции).
2. **zero-shift fast path (`shift-zero.flag`) — СЛОМАН:** артефакт воспроизведён в v3a-zero (1/16 midfling-скринов), в v3a-nozero — чисто → **баг zero-path подтверждён, не включать**; в v3a default OFF. Не чинил (ночная задача: главное — убрать копир/блит; zero-path — опция для sub-pixel; при желании — разбирать residual/offset блита без сдвига: вероятно, band/offset или учёт `residual` при `shiftPx==0`). Проверить на Tecno именно **v3a-nozero** (без `shift-zero.flag`), midfling-скрины/видео — на предмет того же артефакта уже без zero-path (в v3a-nozero на Moto чисто, 31/31).
3. **sticky/fixed** — на tenlux нет sticky; fallback по sticky не проверен на устройстве (код: `SpatialData::Sticky` → ok=0 → полный кадр).
4. **resize/rotate/смена контекста** — guard есть (размер/`context_id` → fallback), на устройстве не проверялись; `sz=0`-транзиент в логах видели (fallback, не краш).
5. **clamp/overscroll** — при остановке offset `delta==0` → полный кадр (36 мс); на границе/clamp каждый такой кадр дорогой — возможный остаток p95; можно позже добавить «delta==0 → блит prev + пустой клип» только при подтверждённом отсутствии изменений контента (сейчас небезопасно).
6. **same-store (src=1)** — не встречался (0/1000+); если на Tecno/в иной конфигурации случится — цена как у старого пути (COW-копия), не хуже.
7. **H1/tile-путь** — не трогал (H1 закрыт как negative для 30 мс).
8. Moto-скрипт/сборка: `lb-msaa` возвращён clean; Moto — **на тестовом APK `shiftopt` (v3a), флаги чистые** (новое правило владельца 21:50, `MOTO-TEST-RULE.md`; на 0.5.5 не откатываем).

---

## 7. Артефакты

- Ветка `/root/lb-scrollshift` `feat/vc53-scroll-shift` @`4a387364fb7` (`6882f6edda0` → `2651887f068` → `3d6691fc3a7` → `b1447461bfa` → `4a387364fb7`); патч `release-058/shiftopt/e2-opt.patch` (367 строк), скрипты `apply_shift_opt.py`, `apply_ctx.py`, `apply_v3.py`, `moto-shiftopt.ps1`.
- APK: `release-058/Limes-057-vc53-shiftopt.apk` (v3a, sha256 `9e01ab16…`); лог `release-058/build-vc53-shiftopt.log`.
- Moto: `release-058/shiftopt/moto-v2-*` (краш первого билда), `moto-v2b-*`, `moto-v3-*`, `moto-v3a-nozero-*`, `moto-v3a-zero-*` (`-drag/-midfling/-after/-rev.png`, `-logcat.txt`, `-diag.txt`, `-crash.txt`); скрины `moto-v2b-*-s.png` — уменьшенные копии msaa.
- Связанные: `E2-BANDCLIP-RESULT.md` (fix2 12.9 мс, band-clip 7.9–10.3, rv2off 9.6–10.5), `DIRTY-RASTER-PLAN.md`, `H1-HYBRID-RESULT.md`.
