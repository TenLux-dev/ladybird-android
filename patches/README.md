# Серия патчей

Порт распространяется как серия `git am`-патчей поверх конкретного коммита апстрима.

## База

**`d43b0f6e43`**, тег Ladybird **2026.50.2**.

```bash
git clone https://github.com/LadybirdBrowser/ladybird.git
cd ladybird
git checkout d43b0f6e43
git am /path/to/ladybird-android/patches/*.patch
```

Проверено: серия из **244 патчей** применяется на `d43b0f6e43` без конфликтов (`git am --keep-cr`
завершается успешно, 244/244). Дерево после `git am` совпадает с деревом `77b79dbb4c0` (ветка
`renderer-v2`: релиз 0.3.5; полный хэш `d415a8abd48ceb60cbbb904717ed0b77ffd61ef5`). Прежние контрольные точки:
после 0.3.4 (0236–0239) — дерево `2e8fa183fb…` (коммит `591e3dbf7ac`); 0.3.4 — дерево
`bb59d8456455008dc2f94d4fae726b378f5b80b1` (коммит `2193899d92`); 0.3.3+B1/B2 — дерево `7b67fab698…`
(коммит `ef4e41163b`); 0.2.11 — дерево `99629287a0…` (коммит `0a28bc08ce`; ветка релиза `release-031`,
`f26366c1d3`); 0.2.10 — `2bef4efb27`, `3e71858616…`; 0.2.9 — `0b5adbd6f7`, `d0171b7af9…`; 0.2.8 —
`afc21aac72`, `b9889ed797…`; 0.2.7 — `57c9164cfe`, `9805ce4223…`; 0.2.6 — `711b3a2c08`, `b8a85b98cf…`;
0.2.5 — `a4d5917a0c`, `e1b9fc2bc5…`; 0.2.4 — `bd6824e955`, `74b2c703…`; 0.2.3 — `a50d0197b0`,
0.2.2 — `8cddf762a5`).

Структура серии:
* `0001`–`0079` — разработка порта от 0.1.x до 0.2.2-VP9 (Android-сборка, сервисы, UI, медиа,
  движок, MediaCodec).
* `0080`–`0084` — то, что вошло в релиз 0.2.2 после VP9-этапа; промежуточные рабочие коммиты
  веток разработки сведены в пять логических патчей: PiP API и MediaSession; композитор (PiP
  video-only + флаш canvas/вложенных поверхностей без презентации); z-order sticky против
  viewport-плоскостей + тесты/стабы для офлайн-прогона Rust; AAC 16-bit PCM; темы AMOLED/Sailor +
  акцент, окно изменений и UI-интеграция PiP/MediaSession.
* `0085`–`0086` — 0.2.3: HEX-поле в «Свой цвет», цветные свотчи в шторке акцента и серифный бренд
  «Ladybird» на стартовой Sailor; бамп версии 0.2.3 (versionCode 15 / izzy 1015).
* `0087` — 0.2.4: rebase на апстрим 2026.50.2 — совмещение апстрим-фикса WebGL `premultipliedAlpha`
  с нашим AHB-стором/PiP в `PaintingSurface` (разрешение конфликтов, дерево = merge-результат
  `release-024`).
* `0088` — 0.2.4: бамп версии 0.2.4 (versionCode 16 / izzy 1016).
* `0089` — 0.2.5: WebGL на Android — `ENABLE_WEBGL` для Android, CPU-путь (`use_cpu_painting_surface=true`),
  ANGLE-дисплей OpenGL ES + EGL device type через системный EGL, `--exclude-libs` для ANGLE-архивов
  в compositorservice (иначе символы ANGLE подменяют системные libEGL/libGLESv2, которые тянет Skia).
* `0090` — 0.2.5: безопасность — tuple origins для `file://` на Android по умолчанию и подтверждение
  перехода на `browser_fallback_url` из `intent://` (диалог с хостом, «Отмена» остаётся на странице).
* `0091` — 0.2.5: бамп версии 0.2.5 (versionCode 17 / izzy 1017).
* `0092` — 0.2.6: WebGL-guard — проверка `eglMakeCurrent` после создания контекста (неудачный контекст
  уничтожается), CPU-fallback-цикл при неаллоцируемом drawing buffer, kill-switch `webgl-off.flag` /
  `LADYBIRD_DISABLE_WEBGL=1` (getContext → null без краша).
* `0093` — 0.2.6: дев-режим — 5 тапов по «Версия» в настройках открывают тумблеры WebGL и
  GPU-композитора и сброс GPU-флагов (`SettingsActivity`, строки en/ru).
* `0094` — 0.2.6: приватные вкладки — `FLAG_SECURE` при активной приватной вкладке (скриншоты, запись
  экрана и превью в «недавних» скрыты), снимается при выходе из приватного режима.
* `0095` — 0.2.6: download guards (GCh) — подтверждение второй загрузки и предупреждение для
  установщиков + 500 мс защиты кнопки Allow (первая версия, синхронная).
* `0096` — 0.2.6: фикс падения при скачивании — `ALooperEventLoopImplementation::notifier_callback`
  держит `NonnullRefPtr` на `Core::Notifier` на время dispatch (иначе `on_activation` уничтожается
  внутри своего вызова → `VERIFY(may_defer || !called_from_inside_function)` → SIGTRAP).
* `0097` — 0.2.6: download guards — неблокирующие подтверждения (downloadPathFor вызывается на главном
  потоке) и маршрут пути загрузки через Kotlin `downloadPathFor` из `default_path_for_downloaded_file`.
* `0098` — 0.2.6: бамп версии 0.2.6 (versionCode 18 / izzy 1018).
* `0099` — 0.2.7: изоляция-1 (прототип) — per-origin WebContent в отдельных OS-процессах:
  `WebContentServiceAlt1/Alt2` (`:WebContent1/:WebContent2`) в манифесте, `HelperServiceLauncher`
  мапит WebContent1/2 на Alt-классы, `AndroidHelperServices` ротирует имя сервиса WebContent,
  `Application::tab_processes` на Android включает настройку (PerOrigin) вместо
  `PerTabWithoutSiteIsolation`.
* `0100` — 0.2.7: отчёт о выходе Android-хелперов движку (`ProcessManager::report_process_exit`,
  `set_android_helper_pid_observer`, `notify_helper_service_exited`), JNI `nativeNotifyHelperExited`;
  краш-колбэк движка `on_web_content_crashed` → JNI `onProcessDied` → `handlePageProcessDied`;
  для WebContent убрана ложная Kotlin-шторка service_died; `HelperServiceLauncher` stopService.
* `0101` — 0.2.7: фикс bind/unbind context — `bindService`/`unbindService`/`stopService` через один
  applicationContext (HelperServiceLauncher, WebContentService.bindRequestServer/bindImageDecoder,
  WebViewImplementation.bindWebContentService): Android больше не перезапускает старые WebContent.
* `0102` — 0.2.7: пул из 8 WebContent-слотов (Alt3..Alt7, `:WebContent3..:WebContent7`) с выдачей
  свободного слота и освобождением в `notify_helper_service_exited`.
* `0103` — 0.2.7: бамп версии 0.2.7 (versionCode 19 / izzy 1019).
* `0104` — 0.2.8: seccomp-фильтр для WebContent под флагом `files/sandbox-webcontent.flag`
  (`Seccomp.cpp` компилируется на Android, `SandboxAndroidSeccompStubs.cpp`, `RendererSandboxAndroid.cpp`,
  `webcontentservice` += RendererSandboxAndroid.cpp + LibSandbox, `WebContentService.cpp`).
* `0105` — 0.2.8: дев-тумблер «WebContent sandbox (seccomp)» в настройках (SettingsActivity, strings en/ru).
* `0106` — 0.2.8: фикс SIGSYS-краша WebContent после загрузки (на Android tgkill/tkill/rt_sigprocmask
  разрешаются напрямую; `keeps_sigsys_unblocked=false`) + `sandbox-debug.flag`.
* `0107` — 0.2.8: бамп версии 0.2.8 (versionCode 20 / izzy 1020).
* `0108` — 0.2.9: seccomp для WebContent включён по умолчанию (`WebContentService.cpp` применяет
  `RendererSandboxAndroid`, если нет `sandbox-webcontent-off.flag`; дев-тумблер пишет off-флаг).
* `0109` — 0.2.9: бамп версии 0.2.9 (versionCode 21 / izzy 1021).
* `0110` — 0.2.10: переиспользование display-list при transform/opacity-only изменениях
  (`RowPaintChange::VISUAL_CONTEXT_VALUES`; value-only изменения не будят запись; WebContent CPU −33%).
* `0111` — 0.2.10: direct-alpha fast path для opacity-only слоёв (`run_records_are_single_rect_fill`,
  `push_direct_alpha`, alpha в `fill_rect`/`fill_rect_with_rounded_corners`; CSS-анимации 23→57–60 FPS).
* `0112` — 0.2.10: бамп версии 0.2.10 (versionCode 22 / izzy 1022).
* `0113` — 0.2.11: хайп-пакет — тёмная тема для сайтов (Force Dark), Global Privacy Control (GPC),
  автозапуск видео и звука (EngineSettings.kt + SettingsActivity + строки; ключи Settings.json).
* `0114` — 0.2.11: бамп версии 0.2.11 (versionCode 23 / izzy 1023).
* `0115`–`0215` — разработка после 0.2.11 (101 коммит): renderer v2 (RasterQuad, clip, 120 Гц,
  GPU-композитор, vsync/framecost), 0.3.0–0.3.3 (права сайтов, Secure DNS/DoT/DoH, сессии и вкладки,
  загрузки, пароли M1–M4, W^X/seccomp, Feedback, JNI rebind, MediaServer rebind) и фиксы B1/B2
  (AudioServer переживает rebind и уход старого контроллера, grace-таймеры 15 с для MediaServer и
  AudioServer). Серия воспроизводит дерево `ef4e41163b` (0.3.3 + B1/B2).
* `0216`–`0235` — 0.3.4 (20 коммитов): DVFS dev-рычаги и DVFS-DIAG, выход RequestServer (B4), 4
  backing stores и split-affinity, dev-статистика IMGDECODE, async-декод картинок, shared Lagom-библиотеки
  (PoC-1/Stage 2), leaf-библиотеки/visibility LibWeb/ICU trim (Stage 3), B3 и B3b, батч rounded-rect
  блитов, 6 backing stores (120 fps), dev WC-FRAMECOST и бамп 0.3.4 (versionCode 28 / izzy 1024).
  Серия воспроизводит дерево `2193899d92` (`bb59d84564…`).
* `0236`–`0239` — после 0.3.4 (4 коммита): adblock fix (RU list id collision; EasyPrivacy + AdGuard
  Russian/Annoyances/Cookie lists; миграция настроек на старте), параметризация JS eval timeout и
  loadHtml JNI, Reader mode (Readability.js + reader page), Sandbox in view screen (dev options:
  процессы, seccomp/W^X статус, kill demo). Серия воспроизводит дерево `591e3dbf7ac` (`2e8fa183fb…`).
* `0240`–`0244` — 0.3.5 (5 коммитов): общая статистика нарушений песочницы (mmap `sandbox-stats.bin`, 24 слота,
  32-записный ring, `sandbox-count.flag`), счётчики и журнал в «Песочнице на виду», сохранение и доводка
  режима чтения (SessionStore, Settings, Habr-метаданные), собственная BSD-2-Clause библиотека скриплетов
  `##+js(...)` (22 скриплета, 13 алиасов, 98,65% правил), release-коммит 0.3.5 (versionCode 29 / izzy 1025;
  дисклеймер в «О браузере»: «Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser
  Initiative.»). Серия воспроизводит дерево `77b79dbb4c0` (`d415a8abd4…`).

## Что в серии

Патчи идут в порядке разработки: сначала Android-сборка движка (CMake/NDK/vcpkg/Rust, JNI,
сервисные процессы), затем свой цикл событий и правки под сервисы, ввод и тач, UI (вкладки,
адресная строка, меню, настройки, стартовая страница), браузерные функции (попапы, сессия,
скачивания, внешние схемы, поиск по странице, контекстное меню, эмодзи), медиа (MediaServer/
AudioServer, AAudio, собственный клиент MediaCodec, полный экран), локализация, режим «версия для
ПК», обновления и исправления движка, найденные при портировании.

Полное описание архитектуры — `docs/architecture.md`. Ограничения — в README.
