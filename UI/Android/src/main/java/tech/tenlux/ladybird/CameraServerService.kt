/**
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.os.Message

class CameraServerService : LadybirdServiceBase("CameraServerService") {
    override fun handleServiceSpecificMessage(msg: Message): Boolean {
        return false
    }

    override fun onCreate() {
        super.onCreate()
        // Список камер движку (enumerateDevices/getUserMedia) отдаёт CameraServer.
    }

    companion object {
        init {
            System.loadLibrary("cameraserverservice")
        }
    }
}