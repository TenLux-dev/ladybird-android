# Как устроен Android-порт

Короткое описание того, как движок Ladybird живёт на Android. Дополняет README.

## Процессы

На десктопе Ladybird запускает отдельные процессы для ролей и передаёт им сокет. Android не
позволяет приложению делать fork/exec, поэтому роли стали **bound-сервисами**, каждый в своём
процессе:

| Роль | Android-сервис | Процесс |
| --- | --- | --- |
| Рендеринг страниц | `WebContentService` | `:WebContent` |
| HTTP | `RequestServerService` | `:RequestServer` |
| Декодирование картинок | `ImageDecoderService` | `:ImageDecoder` |
| Композитинг | `CompositorService` | `:Compositor` |
| Медиа | `MediaServerService` | `:MediaServer` |
| Звук | `AudioServerService` | `:AudioServer` |

UI-процесс вызывает `bindService`, отдаёт сервису сокет через `Messenger` +
`ParcelFileDescriptor`, сервис делает `adopt_fd` и становится IPC-транспортом для движка. На
стороне C++ `Process::spawn_and_connect_to_process` подменён «лончером в процессе приложения»:
создаётся `socketpair(AF_LOCAL, SOCK_STREAM)`, Java-сторона поднимает нужный сервис.

Особенности, на которые легко наступить:

* Колбэки `bindService` приходят в main-поток, а нативная сторона синхронно ждёт первый IPC-ответ —
  поэтому привязка выполняется на отдельном executor.
* Процесс сервиса может умереть в любой момент (`DeadObjectException`, SIGKILL системой).
  Приложение показывает шторку «сервис завершился» с перезапуском, а не висит.
* `ParcelFileDescriptor` под `fdsan`: закрывать можно только свой дескриптор.

## Цикл событий

LibCore ожидает epoll и pipe для пробуждения. На Android реализован
`ALooperEventLoopImplementation`: у каждого потока свой `ALooper`, notifier'ы регистрируются через
`ALooper_addFd`, очередь прокачивается `ALooper_pollOnce`. Таймеры обслуживает Java
`ScheduledExecutorService`; событие таймера обязано нести generation получателя, иначе
`EventReceiver` его молча отбрасывает. В сервисных процессах нет Java-планировщика, поэтому цикл
пользуется коротким таймаутом опроса.

Цикл запоминает поток-владелец: если `pump()` вызовут из чужого потока, в logcat появится
предупреждение — это помогает ловить гонки.

## Отрисовка

Движок рисует кадры в CPU-буферы, Compositor сводит их, UI-процесс получает bitmap и рисует через
`Canvas.drawBitmap` (`--force-cpu-painting`). GPU-путь (ANGLE) — в планах; CPU-путь остаётся
запасным.

## Медиа

* `MediaServer`/`AudioServer` поднимаются по запросу WebContent: он просит транспорт у UI-процесса,
  который запускает нужный сервис и соединяет сокеты.
* `MediaClient::Client` и `Audio::ClientConnection` получают транспортные фабрики.
* Декодеры H.264/H.265/AAC — обёртки над NDK `AMediaCodec`: конфигурация csd-0/csd-1 из avcC/hvcC,
  очередь length-prefixed NAL, конвертация YUV420 в `VideoFrame`. Кодек синхронный: перед выдачей
  нового входного буфера нужно забрать выходные, в том числе на error-путях.
* FFmpeg остаётся запасным вариантом для кодеков, которых может не быть в MediaCodec (VP8/VP9/
  AV1/Opus/FLAC/MP3 и т. д.).
* Звук — бэкенд `PlaybackStreamAAudio`: data-callback на realtime-потоке, control-поток для
  open/start/pause/close, переоткрытие потока при потере устройства.

## Обновления

Без Google Play: приложение раз в 6 часов (и вручную из настроек) запрашивает
`https://tenlux.tech/ladybird/latest.json`, сравнивает `versionCode`, скачивает APK по HTTPS,
проверяет SHA-256 и отдаёт системному установщику. Если установка из приложения не разрешена,
открывает нужный экран настроек и продолжает после возврата. Подробнее — `docs/updates.md`.

## Диагностическая ASan-сборка

`LB_ASAN=1 ./gradlew assembleRelease` добавляет `-fsanitize=address`, отключает mimalloc и делает
APK debuggable. Runtime нужно положить в `UI/Android/src/asan/jniLibs/arm64-v8a/`
(`libclang_rt.asan-aarch64-android.so` из NDK). Сборка собирается, но прогон пока падает на старте
в `initNativeCode` — это известное ограничение, не production-путь.
