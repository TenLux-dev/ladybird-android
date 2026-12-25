/**
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Service
import android.content.Intent
import android.util.Log
import android.os.ParcelFileDescriptor
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

const val MSG_SET_RESOURCE_ROOT = 1
const val MSG_TRANSFER_SOCKET = 2

abstract class LadybirdServiceBase(protected val TAG: String) : Service() {
    // Поток, в котором живёт нативный сервис и исполняется JS страницы, обязан иметь
    // стек не меньше 8 МиБ (JS::VM::MINIMUM_THREAD_STACK_SIZE), иначе рекурсивные скрипты
    // падают с RangeError: Call stack size limit exceeded.
    private val threadPool = Executors.newCachedThreadPool { runnable ->
        Thread(null, runnable, "ladybird-service", NATIVE_THREAD_STACK_SIZE)
    }
    protected lateinit var resourceDir: String
    private val timerService = TimerExecutorService()

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "Creating Service")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "Start command received")
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onBind(p0: Intent?): IBinder? {
        // FIXME: Check the intent to make sure it's legit
        return Messenger(IncomingHandler(WeakReference(this))).binder
    }


    private fun handleTransferSockets(msg: Message) {
        val ipcSocket = msg.data.getParcelable<ParcelFileDescriptor>("IPC_SOCKET")
        if (ipcSocket == null) {
            Log.e(TAG, "IPC: сообщение без сокета, игнорируем")
            return
        }
        if (!::resourceDir.isInitialized) {
            // Сокет приходит только после PATH; если порядок нарушен — закрываем fd и не падаем.
            Log.e(TAG, "IPC: сокет пришёл до пути ресурсов, закрываем")
            ipcSocket.close()
            return
        }
        createThread(ipcSocket)
    }

    private fun handleSetResourceRoot(msg: Message) {
        val path = msg.data.getString("PATH")
        if (path.isNullOrEmpty()) {
            Log.e(TAG, "IPC: пустой путь ресурсов, игнорируем")
            return
        }
        if (::resourceDir.isInitialized) {
            // Повторный bindService в тот же живой процесс — нормальная ситуация на Android
            // (переиспользование MediaServerService при swap). Путь уже установлен, нативные
            // синглтоны инициализированы один раз; сокет обслуживается существующим сервисом.
            Log.i(TAG, "IPC: путь ресурсов уже установлен, используем существующий")
            return
        }
        resourceDir = path
        // 188: путь к общей статистике нарушений песочницы (внутренний filesDir) — до инициализации движка
        // и установки seccomp в этом сервисном процессе. Метод есть в каждом service-*.so (LadybirdServiceBaseJNI.cpp).
        try {
            nativeSetSandboxStatsDir(filesDir.absolutePath)
        } catch (_: Throwable) {
        }
        initNativeCode(resourceDir, TAG, timerService)
    }

    private fun createThread(ipcSocket: ParcelFileDescriptor) {
        threadPool.execute {
            nativeThreadLoop(ipcSocket.detachFd())
        }
    }

    private external fun nativeThreadLoop(ipcSocket: Int)
    private external fun initNativeCode(resourceDir: String, tagName: String, timerService: TimerExecutorService);
    /** 188: каталог файла sandbox-stats.bin (внутренний filesDir приложения), вызывать до initNativeCode. */
    private external fun nativeSetSandboxStatsDir(path: String)

    abstract fun handleServiceSpecificMessage(msg: Message): Boolean

    companion object {
        /** 16 МиБ: с запасом к минимальным 8 МиБ, которые требует JS-движок. */
        private const val NATIVE_THREAD_STACK_SIZE = 16L * 1024 * 1024

        class IncomingHandler(private val service: WeakReference<LadybirdServiceBase>) :
            Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    MSG_TRANSFER_SOCKET -> service.get()?.handleTransferSockets(msg)
                        ?: super.handleMessage(msg)

                    MSG_SET_RESOURCE_ROOT -> service.get()?.handleSetResourceRoot(msg)
                        ?: super.handleMessage(msg)

                    else -> {
                        val ret = service.get()?.handleServiceSpecificMessage(msg)
                        if (ret == null || !ret) {
                            Log.w("LadybirdIPC", "IPC: неизвестное сообщение what=${msg.what}")
                            super.handleMessage(msg)
                        }
                    }
                }
            }
        }
    }
}
