# Limes WebGPU demos

Живые страницы для проверки WebGPU-слоя **Limes 0.5.0** (Android, arm64). Открывать в Limes 0.5.0; слой включается автоматически при `canvas.getContext("webgpu")` — без флагов и без `data-webgpu`.

Онлайн-версия: https://tenlux.tech/limes/demos/webgpu/

| Страница | Что проверяет |
|---|---|
| `webgpu-i5-test.html` | Текстурный 3D-куб: vertex/index buffers, uniform, bind group (uniform + texture_2d + sampler), depth24plus, `drawIndexed`, readback (`mapAsync`), resize; авто-режим без флагов |
| `webgpu-i5-two-test.html` | Два plain-канваса / два контекста / две текстуры в одном union-слое 1350×750 |
| `webgpu-i6-test.html` | `device.lost` + `destroy()`, error scopes для wgpu-валидации, `mappedAtCreation`, `writeBuffer(offset,size)`, `loadOp`/`storeOp`, blend/cull/triangle-strip |
| `webgpu-i5-errors-test.html` | WGSL-диагностики (`getCompilationInfo`), `push/popErrorScope`, `onSubmittedWorkDone`, reject `mapAsync(WRITE)` |
| `webgpu-i4-test.html` | Текстурный куб + readback + resize (I4) |
| `webgpu-i3-test.html` | Куб из буферов/uniform (I3) |
| `webgpu-i2-test.html` | Треугольник из JS (I2) |
| `webgpu-idl-test.html` | `navigator.gpu` → adapter → device → queue, `getContext("webgpu")` (I1) |

## Требования
- Limes 0.5.0 (vc40 / 0.5.0-izzy vc1036), Android 11+ (arm64).
- 120 Гц дисплей — для максимального fps; на 60 Гц будет 60.
- Скриншоты/постеры: `poster-cube.png`, `poster-two-canvases.png`.

## Ограничения WebGPU в 0.5.0
Это экспериментальное подмножество (I1–I6), не полный WebGPU: один union-слой до 8 канвасов; `rgba8unorm` + `depth24plus`; без MSAA/resolve, compute, storage-биндингов, нескольких bind group; `mapAsync(WRITE)` и запись в READ-mapped нет; `device.lost` резолвится только на `destroy()`; ошибки вне error scope не идут в `onuncapturederror`. Подробнее — `release-050/release-050-notes.ru.md` и отчёты `WEBGPU-Q6-IDL-I*-RESULT`.

Проверено на Moto G60s (Mali-G76 MC4): авто-куб 106–123 fps, два канваса 90–103 fps; 0 крашей.
