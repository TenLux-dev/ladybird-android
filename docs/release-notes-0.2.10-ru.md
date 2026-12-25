# Ladybird для Android 0.2.10

Скорость 2D-анимаций: CSS-анимации с opacity стали в 2.5 раза быстрее. Ядро остаётся на апстриме 2026.50.2. APK 224 МБ.

Что изменилось
- **Opacity-only слои больше не открывают offscreen saveLayer.** Если слой — одна заливка прямоугольника или скруглённого прямоугольника, а меняется только opacity (типичные CSS-анимации и переходы), прозрачность вливается прямо в цвет отрисовки. На Moto G60s 600 анимированных блоков (CSS `@keyframes transform` + `opacity: .85`): **57–60 FPS вместо 22–24**, у страницы с одним opacity на родителе и без opacity — те же ~58–60. Без opacity-слоя композитор больше не упирается в 86% ядра.
- **Меньше работы главного потока WebContent.** Когда у существующих элементов меняются только `transform`/`opacity` (rAF-анимации, `will-change`), запись display-list переиспользуется, а не пересобирается каждый кадр. На тесте 600 блоков CPU WebContent упал на ~33% (204% → 137%), FPS вырос с ~15 до ~19–20.
- **Без изменений:** 2D canvas (~23 FPS), лёгкие 3D WebGL (~51 FPS на 150 кубах против 59 у Chrome), видео/звук (MediaCodec/AAudio), изоляция сайтов из 0.2.7 и seccomp для WebContent по умолчанию из 0.2.9.
- **Честно:** это подготовка к 0.3. Retained-raster композитора в релиз не вошёл (нестабильно компилировался и не давал эффекта на rAF-кейсе); GPU-canvas, GPU-WebGL zero-copy, composited-слои/анимации и полная песочница (isolatedProcess + Landlock) — впереди.
- Под капотом: `DisplayListPlayerSkia::push_layer` больше не делает saveLayer для «простого» opacity-слоя — Rust-replay помечает одиночную заливку прямоугольника (`run_records_are_single_rect_fill`) и передаёт alpha через `push_direct_alpha`; `fill_rect`/`fill_rect_with_rounded_corners` умножают её на цвет, `pop()` восстанавливает произведение по уровням canvas. Сложные случаи (несколько команд, текст, clip, blend, filter, backdrop, mask, фон-группа, canvas/video) идут старым путём через saveLayer. Плюс `RowPaintChange::VISUAL_CONTEXT_VALUES` — value-only изменения transform/opacity не будят запись display-list.
- Проверено на Moto G60s (signed 0.2.10): cssanim 600 — 57–60 FPS, cssop — 60, rAF divs — 19.7, canvas — 22.6; mixed-страница (transform + opacity 0↔1 + текст/цвет), opacity+текст (fallback saveLayer), cross-origin swap `:WebContent1`, Википедия, example.com; крашей нет.

Известные ограничения
- Canvas/DOM-анимации всё ещё медленнее Chromium: rAF-`style.transform` 600 блоков — ~20 FPS (упирается в WebContent), 2D canvas 1500 дуг — ~23 FPS. Это лечится GPU-canvas и composited-слоями в 0.3; retained-raster в этот релиз не вошёл.
- Тяжёлые 3D-сцены медленнее Chrome (WebGL пока идёт через ANGLE с readback в CPU): на Moto x150 — 51 против 59, x500 — 28 против 59; на Tecno — заметно медленнее из-за readback; GPU-WebGL zero-copy — в 0.3.
- Песочница — как в 0.2.9: seccomp для WebContent по умолчанию + процессная изоляция сайтов; без Landlock/isolatedProcess (один UID, файлы по путям) — в 0.3.
- Изоляция сайтов процессная: пул из 8 WebContent-процессов; при >8 одновременных origin'ов — откат к однопроцессному поведению.
- На Motorola системная область приложения в ландшафте всё ещё уже экрана (2345 из 2460 px); низ страницы на 151 px уходит под нижний бар — запланировано на 0.2.11/0.3.
- Загрузки — как в 0.2.9 (папка Download + системные «Загрузки»), без менеджера с паузой/докачкой; DRM/Widevine нет; запись видео с камеры не реализована.
- APK 224 МБ, уменьшение размера — после 0.3; arm64, Android 11+.

Артефакты
- ladybird-0.2.10-standard-arm64.apk, 224 МБ, versionCode 22, sha256 a160f05d1cc36548400b772fd53e9361ae43072778c024c162fb8ecf7bfdf48d
- ladybird-0.2.10-izzy-arm64.apk, 224 МБ, versionCode 1022, sha256 0f8833d6bc31b67c7989c73c0d89cd80e3e15961b5bca1b8f1603758635a634f

Android 11+, arm64, подпись TenLux. Исходники: https://github.com/TenLux-dev/ladybird-android