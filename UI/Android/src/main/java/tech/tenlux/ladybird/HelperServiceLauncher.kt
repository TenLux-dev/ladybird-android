/**
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.util.Log
import java.util.concurrent.Executors

/**
 * Поднимает сервисы Ladybird (WebContent, RequestServer, ImageDecoder) отдельными процессами.
 *
 * Через Intent файловый дескриптор передать нельзя («Not allowed to write file descriptors here»),
 * поэтому используем bindService + Messenger. Важно: колбэк привязки выполняем на отдельном
 * executor'е — нативный код запускает сервис синхронно из главного потока и сразу ждёт первый
 * IPC-ответ, поэтому главный поток занят и колбэк на нём выполниться не успеет.
 */
object HelperServiceLauncher {
    /** Вызывается, когда сервисный процесс умер; имя — WebContent/RequestServer/… */
    @Volatile
    var onServiceDied: (String, Long) -> Unit = { _, _ -> }

    private val connectionExecutor = Executors.newSingleThreadExecutor()
    private val connections = mutableListOf<LadybirdServiceConnection>()
    private var lastReensureAtMs = 0L

    /** Занятые имена сервисов (порядок важен — по нему reensureBindings проходит все поднятые хелперы). */
    private val boundNames = mutableListOf<String>()

    /** Свежая привязка для имени: движок (nativeRebindHelper) даёт новый socketpair + ServiceConnection. */
    @JvmStatic
    fun serviceClassForName(name: String): Class<out android.app.Service>? {
        return when (name) {
            "WebContent" -> WebContentService::class.java
            "WebContent1" -> WebContentServiceAlt1::class.java
            "WebContent2" -> WebContentServiceAlt2::class.java
            "WebContent3" -> WebContentServiceAlt3::class.java
            "WebContent4" -> WebContentServiceAlt4::class.java
            "WebContent5" -> WebContentServiceAlt5::class.java
            "WebContent6" -> WebContentServiceAlt6::class.java
            "WebContent7" -> WebContentServiceAlt7::class.java
            "WebContent8" -> WebContentServiceAlt8::class.java
            "WebContent9" -> WebContentServiceAlt9::class.java
            "WebContent10" -> WebContentServiceAlt10::class.java
            "WebContent11" -> WebContentServiceAlt11::class.java
            "WebContent12" -> WebContentServiceAlt12::class.java
            "WebContent13" -> WebContentServiceAlt13::class.java
            "WebContent14" -> WebContentServiceAlt14::class.java
            "WebContent15" -> WebContentServiceAlt15::class.java
            "RequestServer" -> RequestServerService::class.java
            "ImageDecoder" -> ImageDecoderService::class.java
            "Compositor" -> CompositorService::class.java
            "MediaServer" -> MediaServerService::class.java
            "AudioServer" -> AudioServerService::class.java
            "CameraServer" -> CameraServerService::class.java
            else -> null
        }
    }

    @JvmStatic
    fun bind(context: Context, serviceName: String, ipcFd: Int, resourceDir: String, bindToken: Long) {
        val serviceClass = serviceClassForName(serviceName)
        if (serviceClass == null) {
            Log.e("Ladybird", "Неизвестный сервис: $serviceName")
            return
        }
        if (boundNames.none { it == serviceName })
            boundNames.add(serviceName)

        // NB: bind и unbind должны идти через ОДИН Context — иначе unbindService бросает
        // «Service not registered», binding остаётся в ActivityManager и Android перезапускает
        // «упавший» сервис (0.2.7: из-за этого висели лишние WebContent-процессы).
        // 085/wc1-crash: BIND_IMPORTANT — helper-процесс с движком (:WebContent1..7) так же важен,
        // как вызывающий UI: система держит его вне фонового cgroup. Иначе setThreadPriority(-2)
        // (у framework QueuedWork «queued-work-looper», у HandlerThread они поднимаются на старте)
        // падает с EPERM/SecurityException в late-launch alt-процессе. Основной :WebContent
        // переживает это только потому, что его сервис поднимается в foreground-cgroup.
        val appContext = context.applicationContext
        val connector = LadybirdServiceConnection(appContext, ipcFd, resourceDir, serviceName, bindToken)
        connector.onDisconnect = {
            Log.e("Ladybird", "Сервис $serviceName завершился")
            // 0.2.7: Android пытается перезапустить «упавший» WebContent-сервис; штатно вышедший при
            // swap процесс нам не нужен — останавливаем сервис, чтобы не копить лишние WebContent-процессы.
            if (serviceName.startsWith("WebContent")) {
                try {
                    val stopped = appContext.stopService(Intent(appContext, serviceClass))
                    Log.i("Ladybird", "stopService($serviceName)=$stopped")
                } catch (error: Exception) {
                    Log.w("Ladybird", "stopService($serviceName): $error")
                }
            }
            // 0.2.7: передаём сырое имя сервиса — LadybirdActivity сообщит движку о выходе хелпера
            // (ProcessManager), а для UI нормализует WebContent1/2 → "WebContent".
            // Токен привязки — чтобы отчёт о выходе старого экземпляра синглтон-сервиса не
            // привязался к pid нового экземпляра, уже зарегистрированного после очередного bind.
            onServiceDied(serviceName, bindToken)
        }

        appContext.bindService(
            Intent(appContext, serviceClass),
            Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT,
            connectionExecutor,
            connector
        )
        connections.add(connector)

        // Если сервис не поднялся (например, система не дала процесс), вкладка осталась бы пустой
        // навсегда — через 8 секунд сообщаем о сбое тем же путём, что и при смерти сервиса.
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val timeout = Runnable {
            if (!connector.boundToService) {
                // B3b: привязка больше не «в процессе подключения» — после таймаута reensureBindings
                // может считать её потерянной и пересобрать (если процесс так и не подключился).
                connector.awaitingConnection = false
                Log.e("Ladybird", "Сервис $serviceName не подключился за 8 секунд")
                onServiceDied(serviceName, bindToken)
            }
        }
        connector.cancelConnectTimeout = { mainHandler.removeCallbacks(timeout) }
        mainHandler.postDelayed(timeout, 8_000)
    }

    /**
     * 114: есть ли живая привязка для имени (после Hiber часть connections отвалилась).
     * B3b: ещё подключающаяся привязка тоже считается живой — иначе onResume сразу после свежего
     * bind (движок поднял WebContent1 при пересоздании активити) рвёт её и получает ложный таймаут.
     */
    @JvmStatic
    fun isAnyBound(serviceName: String): Boolean =
        connections.any { it.serviceName == serviceName && (it.boundToService || it.awaitingConnection) }

    /** 114: отвязываем и выкидываем устаревшие ServiceConnection для имени (после onServiceDisconnected они невалидны). */
    private fun dropConnectionsFor(serviceName: String, context: Context) {
        val stale = connections.filter { it.serviceName == serviceName }
        for (conn in stale) {
            // B3b: снимаем таймаут и гасим признак подключения до unbind. Иначе отброшенная
            // привязка через 8 с присылает onServiceDied и движок считает упавшей живую вкладку.
            conn.cancelConnectTimeout()
            conn.awaitingConnection = false
            try {
                conn.unbindQuietly()
            } catch (_: Throwable) {
            }
        }
        // onServiceDisconnected уже обнуляет boundToService; убираем из списка, чтобы не копить мусор.
        connections.removeAll { it.serviceName == serviceName }
    }

    /**
     * lb232: reconcile stale ServiceConnections after returning from background.
     * Live and still-connecting bindings are kept (B3b). A connection which has really gone away is
     * dropped and its name is forgotten. We deliberately do NOT call nativeRebindHelper here:
     * rebinding a dead engine helper from resume used to spawn an unattached Android service
     * (orphan WebContent1 after a transient extension slot exited). A helper is only ever created by
     * the engine's normal Process::spawn path, which also owns its transport; real process loss is
     * recovered by the existing engine crash/reload/restart path.
     */
    @JvmStatic
    fun reensureBindings(activity: LadybirdActivity) {
        val now = System.currentTimeMillis()
        if (now - lastReensureAtMs < 10_000L)
            return
        lastReensureAtMs = now
        val appContext = activity.applicationContext
        for (name in boundNames.toList()) {
            try {
                if (isAnyBound(name))
                    continue
                Log.i("Ladybird", "reensureBindings: привязка " + name + " уже неактивна — освобождаю, новый процесс не создаю")
                dropConnectionsFor(name, appContext)
                boundNames.remove(name)
            } catch (_: Throwable) {
            }
        }
    }
}
