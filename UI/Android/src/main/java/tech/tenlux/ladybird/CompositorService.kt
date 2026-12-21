/**
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.os.Message

class CompositorService : LadybirdServiceBase("CompositorService") {
    override fun handleServiceSpecificMessage(msg: Message): Boolean {
        return false
    }

    override fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int {
        // UI может передать Surface для zero-copy презентации кадров (Extra в Intent).
        if (intent?.action == "clear_present_surface") {
            nativeClearPresentSurface()
            return START_NOT_STICKY
        }
        val surface = intent?.getParcelableExtra<android.view.Surface>("present_surface")
        if (surface != null) {
            val frameRate = intent.getFloatExtra("present_surface_frame_rate", 0f)
            val ok = nativeSetPresentSurface(surface, frameRate)
            android.util.Log.i("CompositorService", "SWAPCHAIN: поверхность принята, ok=$ok, frame_rate=$frameRate")
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        // Аккуратно отпускаем Vulkan-устройство и swapchain: иначе на выходе процесса
        // драйвер Mali падает на уничтоженном мьютексе.
        runCatching { nativeShutdown() }
        super.onDestroy()
    }

    init {
        nativeInit()
    }

    external fun nativeInit()
    external fun nativeSetPresentSurface(surface: android.view.Surface?, frameRate: Float): Boolean
    external fun nativeClearPresentSurface()
    external fun nativeShutdown()

    companion object {
        init {
            System.loadLibrary("compositorservice")
        }
    }
}
