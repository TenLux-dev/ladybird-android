/**
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor

class LadybirdServiceConnection(
    private val context: android.content.Context,
    private var ipcFd: Int,
    private var resourceDir: String,
    val serviceName: String = "",
    val bindToken: Long = 0L
) :
    ServiceConnection {
    @Volatile
    var boundToService: Boolean = false
    /**
     * B3b: привязка создана и ещё ждёт onServiceConnected; таймаут 8 с не истёк и drop её не отменял.
     * Свежий bind (например, движок поднял WebContent1 при пересоздании активити) нельзя считать
     * «потерянной связью» в reensureBindings, пока он подключается.
     */
    @Volatile
    var awaitingConnection: Boolean = true
    var onDisconnect: () -> Unit = {}
    /** Отменяет таймаут «сервис так и не подключился». */
    var cancelConnectTimeout: () -> Unit = {}
    // Сокет передаётся один раз: повторный onServiceConnected означает, что сервис перезапущен
    // системой, и старый дескриптор уже недействителен.
    private var socketTransferred = false

    /** Отвязываемся от мёртвого сервиса, чтобы Android не перезапускал его без нужды. */
    fun unbindQuietly() {
        try {
            context.unbindService(this)
        } catch (error: Exception) {
            android.util.Log.w("Ladybird", "unbindService: $error")
        }
    }
    private var service: Messenger? = null

    // Значения совпадают с константами LadybirdServiceBase (1 и 2); локальные копии нужны,
    // чтобы не зависеть от top-level констант из другого файла при инкрементальной компиляции.
    private companion object {
        const val MSG_SET_RESOURCE_ROOT_LOCAL = 1
        const val MSG_TRANSFER_SOCKET_LOCAL = 2
    }

    override fun onServiceConnected(className: ComponentName, svc: IBinder) {
        // This is called when the connection with the service has been
        // established, giving us the object we can use to
        // interact with the service.  We are communicating with the
        // service using a Messenger, so here we get a client-side
        // representation of that from the raw IBinder object.
        // Сервис перезапустился после смерти: сокета у нас больше нет — отвязываемся и просим UI
        // предложить перезапуск браузера, иначе отправим мёртвый fd и упадём на fdsan.
        if (socketTransferred) {
            android.util.Log.w("Ladybird", "Сервис перезапущен с устаревшим сокетом, отвязываемся")
            service = null
            boundToService = false
            awaitingConnection = false
            cancelConnectTimeout()
            unbindQuietly()
            onDisconnect()
            return
        }
        service = Messenger(svc)
        // B3b: порядок важен — сначала boundToService=true, потом awaitingConnection=false.
        // isAnyBound на главном потоке всегда видит хотя бы один из флагов живой привязки.
        boundToService = true
        awaitingConnection = false
        cancelConnectTimeout()

        try {            val init = Message.obtain(null, MSG_SET_RESOURCE_ROOT_LOCAL)
            init.data.putString("PATH", resourceDir)
            service!!.send(init)

            // NB: detachFd(), а не close(): запись fd в Message меняет владельца под fdsan, и закрытие
            // ParcelFileDescriptor после send() роняет процесс (exchange_owner_tag). Утечку fd здесь
            // пока не закрываем — см. задачу в tasks/ladybird-android-tech-debt.md.
            val parcel = ParcelFileDescriptor.adoptFd(ipcFd)
            val msg = Message.obtain(null, MSG_TRANSFER_SOCKET_LOCAL)
            msg.data.putParcelable("IPC_SOCKET", parcel)
            service!!.send(msg)
            parcel.detachFd()
            socketTransferred = true
        } catch (error: android.os.RemoteException) {
            // Сервис мог умереть, пока шло подключение (пересоздание активити, kill процесса):
            // не роняем процесс, а считаем соединение потерянным.
            android.util.Log.w("Ladybird", "сервис отвалился при подключении: $error")
            service = null
            boundToService = false
            awaitingConnection = false
            cancelConnectTimeout()
            unbindQuietly()
            onDisconnect()
        }
    }

    override fun onServiceDisconnected(className: ComponentName) {
        // This is called when the connection with the service has been
        // unexpectedly disconnected; that is, its process crashed.
        service = null
        boundToService = false
        awaitingConnection = false
        cancelConnectTimeout()
        unbindQuietly()

        // 112: диагностика — кто именно умирает после Hiber/LMK (WebContent vs Compositor vs RequestServer).
        android.util.Log.i("LBSwap", "onServiceDisconnected: " + className.className + " (process death)")
        // Notify owner that the service is dead
        onDisconnect()
    }
}
