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
        val buffer = intent?.getParcelableExtra<android.hardware.HardwareBuffer>("paint_buffer")
        if (buffer != null) {
            val ok = nativePaintIntoHardwareBuffer(buffer)
            android.util.Log.i("CompositorService", "AHB-SHARE: рисование в буфер, ok=$ok")
        }
        if (intent?.action == "clear_present_surface") {
            nativeClearPresentSurface()
            return START_NOT_STICKY
        }
        // WebGPU Q6 A0: zero-copy слой (webgpu-layer.flag) — отдельный SurfaceView, свой swapchain
        // на wgpu-VkDevice; D2-present не затрагивается.
        if (intent?.action == "clear_webgpu_surface") {
            nativeClearWebGpuSurface()
            android.util.Log.i("CompositorService", "WGPU_ZC_LAYER: clear_webgpu_surface")
            return START_NOT_STICKY
        }
        // I5: per-canvas layout (union-rect surface pixels: x,y,w,h per WebGPU canvas, in canvas order).
        if (intent?.action == "webgpu_layout") {
            val rects = intent.getIntArrayExtra("webgpu_rects")
            if (rects != null)
                nativeSetWebGpuLayout(rects)
            return START_NOT_STICKY
        }
        val webgpuSurface = intent?.getParcelableExtra<android.view.Surface>("webgpu_surface")
        if (webgpuSurface != null) {
            val ok = nativeSetWebGpuSurface(webgpuSurface)
            android.util.Log.i("CompositorService", "WGPU_ZC_LAYER: поверхность принята, ok=$ok")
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
    external fun nativeSetWebGpuSurface(surface: android.view.Surface?): Boolean
    external fun nativeClearWebGpuSurface()
    external fun nativeSetWebGpuLayout(rects: IntArray)
    external fun nativeShutdown()
    external fun nativePaintIntoHardwareBuffer(buffer: android.hardware.HardwareBuffer?): Boolean

    companion object {
        init {
            System.loadLibrary("compositorservice")
        }
    }
}
