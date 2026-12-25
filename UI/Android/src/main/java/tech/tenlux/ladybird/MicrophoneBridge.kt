package tech.tenlux.ladybird

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/**
 * Системное разрешение на микрофон для движка (WebView::MicrophoneAuthorizer).
 * Движок спрашивает его до того, как сайт начнёт захват звука.
 */
object MicrophoneBridge {
    private var activity: Activity? = null
    private var appContext: Context? = null

    fun attach(activity: Activity) {
        this.activity = activity
        this.appContext = activity.applicationContext
        nativeRegister()
    }

    /** 0 NotDetermined, 1 Authorized, 2 Denied. */
    fun authorization(): Int {
        val context = appContext ?: return 0
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return if (granted) 1 else 0
    }

    fun requestAuthorization(requestId: Long) {
        val activity = activity ?: run {
            nativeAuthorization(requestId, 0)
            return
        }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            nativeAuthorization(requestId, 1)
            return
        }
        if (activity is LadybirdActivity) {
            activity.requestMicrophonePermission(requestId)
        } else {
            nativeAuthorization(requestId, 0)
        }
    }

    /** Ответ системного диалога: вызывается из LadybirdActivity. */
    fun deliver(requestId: Long, granted: Boolean) {
        nativeAuthorization(requestId, if (granted) 1 else 2)
    }

    fun openAppSettings() {
        val context = appContext ?: return
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private external fun nativeRegister()
    private external fun nativeAuthorization(requestId: Long, authorization: Int)
}
