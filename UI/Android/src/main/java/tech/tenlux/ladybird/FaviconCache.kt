/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import java.util.concurrent.Executors

/**
 * 0.6: фавиконки стартовой — декод в фоне + LruCache (главный поток не читает и не декодирует файлы).
 * Ключ — путь к PNG; попадание в кэш отдаётся синхронно, промах — фоном с колбэком на main.
 */
object FaviconCache {
    private const val TAG = "LBSwap"
    private const val MAX_KIB = 6 * 1024

    private val cache = object : LruCache<String, Bitmap>(MAX_KIB) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "limes-favicon").apply { isDaemon = true }
    }

    fun cached(path: String?): Bitmap? {
        if (path.isNullOrEmpty()) return null
        val hit = cache.get(path) ?: return null
        return if (hit.isRecycled) null else hit
    }

    /** Если картинки нет в кэше — декодирует в фоне и вызовет onReady на главном потоке. */
    fun load(path: String?, onReady: (Bitmap) -> Unit) {
        if (path.isNullOrEmpty()) return
        val hit = cached(path)
        if (hit != null) {
            onReady(hit)
            return
        }
        executor.execute {
            val bitmap = try {
                BitmapFactory.decodeFile(path)
            } catch (error: Exception) {
                Log.w(TAG, "favicon: декод не удался ($path): ${error.message}")
                null
            }
            if (bitmap != null) {
                cache.put(path, bitmap)
                main.post { onReady(bitmap) }
            }
        }
    }
}
