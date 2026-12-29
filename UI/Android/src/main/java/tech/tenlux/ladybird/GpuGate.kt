package tech.tenlux.ladybird

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.util.Log
import java.io.File

/**
 * 0.5.10 GpuGate: один раз за процесс пишет имя GL/Vulkan-рендерера в files/gpu-renderer.txt.
 * Нужен rv2off G57-гейту (Rust renderer_v2_enabled читает gpu-renderer.txt): на Mali-G57
 * renderer v2 OFF (старый replay), на Mali-G76 (Moto G60s) — ON.
 *
 * Адаптация под 0.6 rebuild: у нашего rv2off-гейта уже есть писатель в C++
 * (Services/Compositor/AndroidHardwareBufferSurface.cpp::Swapchain::create — имя Vulkan-устройства).
 * Поэтому GpuGate НЕ перетирает уже готовый непустой gpu-renderer.txt: он срабатывает только
 * как ранний fallback (до создания swapchain, в ThemeHelper.wrap → attachBaseContext) или когда
 * C++-писатель не отработал (CPU-режим / композитор не стартовал). Значение с того же устройства
 * совпадает по классу GPU (Mali-G76 MC4 / Mali-G57 MC2), так что классификация гейта не меняется.
 *
 * Тест-хук 0.5.10: gpu-gate-fake.txt — если файл есть, его содержимое пишется в gpu-renderer.txt
 * вместо пробы (можно на Moto сымитировать Mali-G57 и проверить rv2off-гейт).
 */
object GpuGate {
    private const val TAG = "GPU-GATE"
    private var done = false

    fun writeRenderer(context: Context) {
        if (done)
            return
        synchronized(this) {
            if (done)
                return
            try {
                val dir = context.getExternalFilesDir(null) ?: context.filesDir
                val target = File(dir, "gpu-renderer.txt")
                val fake = File(dir, "gpu-gate-fake.txt")
                if (!fake.isFile && target.isFile && target.length() > 0L) {
                    // Уже записано нашим rv2off-гейтом (C++/Vulkan) — не дублируем и не перетираем.
                    Log.i(TAG, "gpu-renderer.txt already written by rv2off gate — skip probe")
                    done = true
                    return
                }
                val text = if (fake.isFile) runCatching { fake.readText() }.getOrNull() else probeGlRenderer()
                val renderer = text?.trim().orEmpty()
                if (renderer.isNotEmpty()) {
                    target.writeText(renderer + "\n")
                    Log.i(
                        TAG,
                        "renderer=\"$renderer\" -> gpu-renderer.txt (mali_g57=${renderer.contains("Mali-G57", ignoreCase = true)}" +
                            (if (fake.isFile) ", fake" else "") + ")",
                    )
                } else {
                    Log.w(TAG, "renderer probe empty — no gpu-renderer.txt (rv2 default)")
                }
                done = true
            } catch (t: Throwable) {
                Log.w(TAG, "probe failed: $t")
                done = true
            }
        }
    }

    /** EGL14 pbuffer 1×1 + GLES20.glGetString(GL_RENDERER); всё чистим в finally. */
    private fun probeGlRenderer(): String? {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY)
                return null
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1))
                return null
            val config = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE,
            )
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, config, 0, 1, numConfig, 0) || numConfig[0] < 1)
                return null
            val cfg = config[0] ?: return null
            context = EGL14.eglCreateContext(
                display, cfg, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
            )
            if (context == EGL14.EGL_NO_CONTEXT)
                return null
            surface = EGL14.eglCreatePbufferSurface(
                display, cfg,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
            )
            if (surface == EGL14.EGL_NO_SURFACE)
                return null
            if (!EGL14.eglMakeCurrent(display, surface, surface, context))
                return null
            return GLES20.glGetString(GLES20.GL_RENDERER)
        } catch (_: Throwable) {
            return null
        } finally {
            try {
                if (context != EGL14.EGL_NO_CONTEXT)
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            } catch (_: Throwable) {
            }
            try {
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            } catch (_: Throwable) {
            }
            try {
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            } catch (_: Throwable) {
            }
            try {
                if (display != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(display)
            } catch (_: Throwable) {
            }
        }
    }
}
