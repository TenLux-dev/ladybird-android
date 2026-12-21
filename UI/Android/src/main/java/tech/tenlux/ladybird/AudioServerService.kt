/**
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.os.Message

class AudioServerService : LadybirdServiceBase("AudioServerService") {
    override fun handleServiceSpecificMessage(msg: Message): Boolean {
        return false
    }

    override fun onCreate() {
        super.onCreate()
        // Перечень аудиоустройств нужен движку для enumerateDevices/getUserMedia.
        AudioDevicesBridge.attach(applicationContext)
    }

    companion object {
        init {
            System.loadLibrary("audioserverservice")
        }
    }
}
