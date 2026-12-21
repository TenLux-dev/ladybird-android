/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Загрузка APK обновления и передача его системному установщику.
 *
 * Проверяем SHA-256: файл из сети без проверки подменять нельзя, тем более что ставим его от имени
 * пользователя. Установку подтверждает сам пользователь — Android не даёт ставить APK молча.
 */
object UpdateInstaller {
    private const val TAG = "LadybirdUpdate"

    // Скачанное обновление, ожидающее разрешения «Установка неизвестных приложений».
    private var pendingApk: File? = null
    private var pendingActivity: Activity? = null

    /** Вызывается из onResume: после выдачи разрешения установку можно продолжить. */
    fun retryIfReady(activity: Activity) {
        val file = pendingApk ?: return
        if (!file.exists()) {
            pendingApk = null
            return
        }
        if (!canInstallPackages(activity))
            return
        pendingApk = null
        pendingActivity = null
        install(activity, file)
    }

    private fun canInstallPackages(activity: Activity): Boolean = try {
        activity.packageManager.canRequestPackageInstalls()
    } catch (error: Exception) {
        true
    }

    fun downloadAndInstall(activity: Activity, update: UpdateChecker.UpdateInfo) {
        // Окно прогресса появляется сразу: 190 МБ качаются не мгновенно, а молчащее приложение
        // выглядит зависшим — пользователь закрывает его вместе с загрузкой.
        val progress = LucentDialogs.progress(
            activity,
            activity.getString(R.string.update_available_title, update.versionName),
            activity.getString(R.string.update_downloading),
        )
        Thread({
            try {
                val file = download(activity, update) { percent ->
                    progress?.update(percent, activity.getString(R.string.update_downloading_percent, percent))
                }
                if (!update.sha256.isEmpty()) {
                    progress?.update(-1, activity.getString(R.string.update_verifying))
                    val actual = UpdateChecker.sha256OfFile(file)
                    if (!actual.equals(update.sha256, ignoreCase = true)) {
                        Log.e(TAG, "SHA-256 mismatch: expected ${update.sha256}, got $actual")
                        file.delete()
                        progress?.dismiss()
                        notify(activity, activity.getString(R.string.update_corrupted))
                        return@Thread
                    }
                }
                activity.runOnUiThread {
                    progress?.dismiss()
                    install(activity, file)
                }
            } catch (error: Exception) {
                Log.e(TAG, "could not download the update: $error")
                progress?.dismiss()
                notify(activity, activity.getString(R.string.update_download_failed, error.message ?: error.toString()))
            }
        }, "update-download").start()
    }

    private fun download(activity: Activity, update: UpdateChecker.UpdateInfo, onProgress: ((Int) -> Unit)? = null): File {
        val url = URL(update.url)
        val isLocal = url.host == "127.0.0.1" || url.host == "localhost"
        require(isLocal || url.protocol == "https") { "updates are downloaded over HTTPS only" }

        val dir = File(activity.filesDir, "updates").apply { mkdirs() }
        val target = File(dir, "ladybird-${update.versionName}-arm64.apk")
        val temp = File(dir, "ladybird-download.tmp")

        // Уже скачано и хэш совпал — не тянем те же 190 МБ второй раз.
        if (target.exists() && target.length() > 0 && update.sha256.isNotEmpty() &&
            UpdateChecker.sha256OfFile(target).equals(update.sha256, ignoreCase = true)
        ) {
            onProgress?.invoke(100)
            return target
        }

        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        try {
            require(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            val total = connection.contentLengthLong
            var received = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0)
                            break
                        output.write(buffer, 0, read)
                        received += read
                        if (total > 0 && onProgress != null) {
                            val percent = ((received * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress.invoke(percent)
                            }
                        }
                    }
                }
            }
            if (total > 0 && received != total)
                throw java.io.IOException("incomplete download: $received of $total bytes")
        } finally {
            connection.disconnect()
        }
        if (target.exists())
            target.delete()
        check(temp.renameTo(target)) { "could not save the update file" }
        onProgress?.invoke(100)
        return target
    }

    private fun install(activity: Activity, file: File) {
        if (!canInstallPackages(activity)) {
            // Android требует явно разрешить установку APK из этого приложения — ведём пользователя туда.
            pendingApk = file
            pendingActivity = activity
            try {
                val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(Uri.parse("package:${activity.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activity.startActivity(intent)
                notify(activity, activity.getString(R.string.update_allow_install))
            } catch (error: Exception) {
                notify(activity, activity.getString(R.string.update_allow_install_settings))
            }
            return
        }
        try {
            val uri: Uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (error: Exception) {
            Log.e(TAG, "installer is unavailable: $error")
            notify(activity, activity.getString(R.string.update_installer_failed, error.message ?: error.toString()))
        }
    }

    private fun notify(activity: Activity, message: String) {
        activity.runOnUiThread {
            android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
