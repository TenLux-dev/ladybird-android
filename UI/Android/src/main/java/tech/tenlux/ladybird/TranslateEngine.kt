/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * B7: on-device translation engine — a thin wrapper around ML Kit Translate (ru <-> en).
 *
 * Design constraints from the owner decision:
 *  - local/on-device only: page text is sent to ML Kit on the phone, never to our servers;
 *    there is no cloud provider and no API key in v1;
 *  - language packs are downloaded ONCE over Wi-Fi (via Google Play services) and then
 *    translate works fully offline (roaming);
 *  - Google Play services is required for ML Kit (dynamite module + model delivery). If it
 *    is missing we surface a clear error instead of crashing; there is no silent fallback.
 *
 * ML Kit model quirk: a downloaded model is keyed by the TARGET language. To translate
 * ru -> en we need the English model; to translate en -> ru we need the Russian model.
 * Both are managed on the "Page translation" screen.
 *
 * All model states live in this process-wide singleton so a download started from the
 * translation overlay keeps going when the overlay closes, and the language-pack screen
 * reflects it on the next open. Callbacks/listeners are delivered on the main thread.
 */
object TranslateEngine {
    private const val TAG = "LadybirdTranslate"

    val LANGS = listOf(TranslateText.LANG_RU, TranslateText.LANG_EN)

    enum class Phase { UNKNOWN, CHECKING, NOT_DOWNLOADED, DOWNLOADING, DOWNLOADED, ERROR }

    enum class Failure { GMS_MISSING, WIFI_REQUIRED, MODEL_NOT_DOWNLOADED, NETWORK, STORAGE, GENERIC }

    data class Status(val phase: Phase, val failure: Failure? = null)

    data class Outcome(
        val ok: Boolean,
        val text: String = "",
        val failure: Failure? = null,
        val detail: String? = null,
    )

    private val statuses = ConcurrentHashMap<String, Status>()
    private val listeners = CopyOnWriteArrayList<(String, Status) -> Unit>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    // --- sequential download queue ("Скачать оба (Wi‑Fi)") --------------------------------
    // ML Kit fetches one pack at a time; the queue lives in this process-wide singleton so the
    // chain survives closing the overlay/screen. Only touched on the main thread: public
    // methods are called from UI callbacks and publish() delivers listeners via mainHandler.
    private val downloadQueue = ArrayList<String>() // packs waiting to start, in order
    private var queueActive: String? = null // pack the queue is downloading right now
    private var queueRunning = false
    private var queueContext: Context? = null

    private val queueListener: (String, Status) -> Unit = { lang, status ->
        if (queueRunning && queueActive == lang) {
            when (status.phase) {
                Phase.DOWNLOADED -> {
                    // Current pack is done: move on to the next one in the queue (if any).
                    queueActive = null
                    runNextInQueue()
                }
                Phase.ERROR -> {
                    // Stop the chain on the first failure; the failed pack shows the reason and
                    // the primary button recomputes what is still missing for the retry.
                    Log.i(TAG, "sequential download stopped: $lang failed")
                    downloadQueue.clear()
                    queueActive = null
                    queueRunning = false
                    queueContext = null
                }
                else -> {}
            }
        }
    }

    init {
        // Registered before any UI listener so the next pack starts as soon as the current one finishes.
        listeners.add(queueListener)
    }

    // --- listeners ----------------------------------------------------------------------

    fun addListener(listener: (String, Status) -> Unit) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: (String, Status) -> Unit) {
        listeners.remove(listener)
    }

    fun status(lang: String): Status = statuses[lang] ?: Status(Phase.UNKNOWN)

    private fun publish(lang: String, status: Status) {
        statuses[lang] = status
        Log.i(TAG, "model $lang -> ${status.phase}${status.failure?.let { " ($it)" } ?: ""}")
        mainHandler.post {
            for (listener in listeners) {
                try {
                    listener(lang, status)
                } catch (t: Throwable) {
                    Log.w(TAG, "model listener failed: ${t.javaClass.simpleName}")
                }
            }
        }
    }

    // --- environment checks -------------------------------------------------------------

    /** Google Play services must be present and usable; ML Kit needs it for models and runtime. */
    fun isGmsAvailable(context: Context): Boolean = try {
        GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(context.applicationContext) == ConnectionResult.SUCCESS
    } catch (t: Throwable) {
        Log.w(TAG, "GMS availability check failed: ${t.javaClass.simpleName}")
        false
    }

    /** True when the active network is unmetered (Wi-Fi/Ethernet) and has internet access. */
    fun isUnmeteredNetwork(context: Context): Boolean = try {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = manager?.activeNetwork
        val capabilities = if (network != null) manager?.getNetworkCapabilities(network) else null
        capabilities != null &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    } catch (t: Throwable) {
        false
    }

    // --- models -------------------------------------------------------------------------

    private fun translateLanguage(lang: String): String =
        if (lang == TranslateText.LANG_RU) TranslateLanguage.RUSSIAN else TranslateLanguage.ENGLISH

    /** ML Kit stores models by TARGET language: ru->en uses English, en->ru uses Russian. */
    private fun modelFor(lang: String): TranslateRemoteModel =
        TranslateRemoteModel.Builder(translateLanguage(lang)).build()

    private fun manager(): RemoteModelManager = RemoteModelManager.getInstance()

    /**
     * Re-reads the downloaded state of both language packs from ML Kit. Safe to call from
     * onStart/onResume: an in-flight download is never overwritten by a stale query.
     */
    fun refresh(context: Context) {
        if (!isGmsAvailable(context)) {
            for (lang in LANGS) {
                if (status(lang).phase != Phase.DOWNLOADING) publish(lang, Status(Phase.NOT_DOWNLOADED))
            }
            return
        }
        for (lang in LANGS) {
            val current = status(lang)
            if (current.phase == Phase.DOWNLOADING) continue
            publish(lang, Status(Phase.CHECKING))
            try {
                manager().isModelDownloaded(modelFor(lang))
                    .addOnSuccessListener { downloaded ->
                        if (status(lang).phase == Phase.DOWNLOADING) return@addOnSuccessListener
                        publish(lang, Status(if (downloaded) Phase.DOWNLOADED else Phase.NOT_DOWNLOADED))
                    }
                    .addOnFailureListener { error ->
                        if (status(lang).phase == Phase.DOWNLOADING) return@addOnFailureListener
                        publish(lang, Status(Phase.ERROR, mapFailure(error)))
                    }
            } catch (t: Throwable) {
                publish(lang, Status(Phase.ERROR, mapFailure(t)))
            }
        }
    }

    /**
     * Fresh asynchronous check for the translation overlay. While a download is already
     * running the cached DOWNLOADING state is returned untouched (the overlay listens for
     * the completion event instead of racing it).
     */
    fun checkModel(context: Context, lang: String, callback: (Status) -> Unit) {
        if (status(lang).phase == Phase.DOWNLOADING) {
            callback(status(lang))
            return
        }
        if (!isGmsAvailable(context)) {
            publish(lang, Status(Phase.NOT_DOWNLOADED))
            callback(status(lang))
            return
        }
        publish(lang, Status(Phase.CHECKING))
        try {
            manager().isModelDownloaded(modelFor(lang))
                .addOnSuccessListener { downloaded ->
                    if (status(lang).phase == Phase.DOWNLOADING) {
                        callback(status(lang))
                        return@addOnSuccessListener
                    }
                    val next = Status(if (downloaded) Phase.DOWNLOADED else Phase.NOT_DOWNLOADED)
                    publish(lang, next)
                    callback(next)
                }
                .addOnFailureListener { error ->
                    val next = Status(Phase.ERROR, mapFailure(error))
                    publish(lang, next)
                    callback(next)
                }
        } catch (t: Throwable) {
            val next = Status(Phase.ERROR, mapFailure(t))
            publish(lang, next)
            callback(next)
        }
    }

    /**
     * Starts downloading the pack for [lang] (target language), Wi-Fi only. Refuses early
     * with an explicit failure when GMS is missing or the device is not on an unmetered
     * network, so the UI can explain what to do instead of showing an endless spinner.
     */
    fun download(context: Context, lang: String) {
        if (!isGmsAvailable(context)) {
            publish(lang, Status(Phase.ERROR, Failure.GMS_MISSING))
            return
        }
        if (!isUnmeteredNetwork(context)) {
            publish(lang, Status(Phase.ERROR, Failure.WIFI_REQUIRED))
            return
        }
        if (status(lang).phase == Phase.DOWNLOADING) return
        Log.i(TAG, "download requested: $lang (target-language pack)")
        publish(lang, Status(Phase.DOWNLOADING))
        try {
            val conditions = DownloadConditions.Builder().requireWifi().build()
            manager().download(modelFor(lang), conditions)
                .addOnSuccessListener {
                    Log.i(TAG, "download finished: $lang")
                    publish(lang, Status(Phase.DOWNLOADED))
                }
                .addOnFailureListener { error ->
                    Log.w(TAG, "download failed: $lang code=${mlKitCode(error)} msg=${error.message}")
                    publish(lang, Status(Phase.ERROR, mapFailure(error)))
                }
        } catch (t: Throwable) {
            Log.w(TAG, "download threw: $lang ${t.javaClass.simpleName}: ${t.message}")
            publish(lang, Status(Phase.ERROR, mapFailure(t)))
        }
    }

    /**
     * Explicit "download both / download the missing pack" action. Downloads [langs] strictly
     * one after another over Wi-Fi (never in parallel), skipping packs that are already on the
     * device or downloading. Nothing here is triggered automatically on install/first run.
     *
     * The Languages screen passes its missing list in [LANGS] order (RU target, then EN
     * target); the translation overlay passes the direction target first so the auto-translate
     * can start as soon as that pack is ready while the other one keeps downloading.
     */
    fun downloadSequentially(context: Context, langs: List<String>) {
        val app = context.applicationContext
        if (!isGmsAvailable(app)) {
            for (lang in langs) if (status(lang).phase != Phase.DOWNLOADED) publish(lang, Status(Phase.ERROR, Failure.GMS_MISSING))
            return
        }
        if (!isUnmeteredNetwork(app)) {
            for (lang in langs) if (status(lang).phase != Phase.DOWNLOADED) publish(lang, Status(Phase.ERROR, Failure.WIFI_REQUIRED))
            return
        }
        for (lang in langs) {
            val phase = status(lang).phase
            if (phase == Phase.DOWNLOADED || phase == Phase.DOWNLOADING || lang == queueActive || downloadQueue.contains(lang)) continue
            downloadQueue.add(lang)
        }
        if (!queueRunning && downloadQueue.isNotEmpty()) {
            queueContext = app
            queueRunning = true
            runNextInQueue()
        }
    }

    /**
     * Starts the next pack from [downloadQueue] (or finishes the chain when it is empty).
     * Called on the main thread only. [queueActive] tracks the pack in flight so the listener
     * can tell which completion belongs to the chain.
     */
    private fun runNextInQueue() {
        val ctx = queueContext
        while (downloadQueue.isNotEmpty()) {
            val next = downloadQueue.removeAt(0)
            if (status(next).phase == Phase.DOWNLOADED) continue
            if (ctx == null) break
            queueActive = next
            download(ctx, next)
            if (status(next).phase == Phase.DOWNLOADING) return
            // Refused before starting (e.g. Wi-Fi dropped or GMS gone): download() already
            // published the error for this pack; stop the chain and leave retry to the user.
            queueActive = null
            break
        }
        downloadQueue.clear()
        queueActive = null
        queueRunning = false
        queueContext = null
    }

    /** Removes a downloaded pack to free storage. Ignored while a download is running. */
    fun delete(context: Context, lang: String) {
        if (status(lang).phase == Phase.DOWNLOADING) return
        publish(lang, Status(Phase.CHECKING))
        try {
            manager().deleteDownloadedModel(modelFor(lang))
                .addOnSuccessListener { publish(lang, Status(Phase.NOT_DOWNLOADED)) }
                .addOnFailureListener { error -> publish(lang, Status(Phase.ERROR, mapFailure(error))) }
        } catch (t: Throwable) {
            publish(lang, Status(Phase.ERROR, mapFailure(t)))
        }
    }

    // --- translation --------------------------------------------------------------------

    /**
     * Translates [text] on-device in [direction]. Long text is chunked (see TranslateText.chunk)
     * and translated chunk by chunk with one ML Kit translator client, which is closed at the
     * end. The callback is invoked exactly once on the main thread.
     *
     * Selected/translated page text is NOT logged: only direction, length and failure codes.
     */
    fun translate(
        context: Context,
        direction: TranslateText.Direction,
        text: String,
        callback: (Outcome) -> Unit,
    ) {
        if (text.isBlank()) {
            callback(Outcome(false, failure = Failure.GENERIC, detail = "empty text"))
            return
        }
        if (!isGmsAvailable(context)) {
            callback(Outcome(false, failure = Failure.GMS_MISSING, detail = "Google Play services unavailable"))
            return
        }
        val chunks = TranslateText.chunk(text)
        Log.i(TAG, "translate ${direction.source}->${direction.target} chars=${text.length} chunks=${chunks.size}")
        val translator = try {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(translateLanguage(direction.source))
                    .setTargetLanguage(translateLanguage(direction.target))
                    .build()
            )
        } catch (t: Throwable) {
            Log.w(TAG, "getClient failed: ${t.javaClass.simpleName}: ${t.message}")
            callback(Outcome(false, failure = mapFailure(t), detail = t.message))
            return
        }
        val translated = ArrayList<String>()
        fun finish(outcome: Outcome) {
            try {
                translator.close()
            } catch (_: Throwable) {
            }
            callback(outcome)
        }
        fun step(index: Int) {
            if (index >= chunks.size) {
                Log.i(TAG, "translate done chars=${text.length} chunks=${chunks.size}")
                finish(Outcome(true, text = TranslateText.joinTranslated(translated)))
                return
            }
            try {
                translator.translate(chunks[index])
                    .addOnSuccessListener { piece ->
                        translated.add(piece)
                        step(index + 1)
                    }
                    .addOnFailureListener { error ->
                        Log.w(TAG, "translate failed chunk=$index code=${mlKitCode(error)} msg=${error.message}")
                        finish(Outcome(false, failure = mapFailure(error), detail = error.message))
                    }
            } catch (t: Throwable) {
                Log.w(TAG, "translate threw chunk=$index ${t.javaClass.simpleName}: ${t.message}")
                finish(Outcome(false, failure = mapFailure(t), detail = t.message))
            }
        }
        step(0)
    }

    // --- failure mapping ----------------------------------------------------------------

    private fun mlKitCode(error: Throwable?): String {
        val mlKit = error as? MlKitException ?: return "-"
        return "${mlKit.errorCode} ${mlKit.message.orEmpty().take(120)}"
    }

    fun mapFailure(error: Throwable?): Failure {
        if (error == null) return Failure.GENERIC
        val mlKit = error as? MlKitException
        if (mlKit != null) {
            return when (mlKit.errorCode) {
                MlKitException.UNAVAILABLE -> Failure.GMS_MISSING
                MlKitException.NETWORK_ISSUE, MlKitException.DEADLINE_EXCEEDED -> Failure.NETWORK
                MlKitException.RESOURCE_EXHAUSTED, MlKitException.NOT_ENOUGH_SPACE -> Failure.STORAGE
                else -> mapFailureText(mlKit.message)
            }
        }
        val text = (error.message ?: "").lowercase()
        if (error is SecurityException) return Failure.GENERIC
        return when {
            text.contains("google play") || text.contains("play services") || text.contains("mlkit") ||
                text.contains("ml kit") || text.contains("dynamite") || text.contains("unavailable") -> Failure.GMS_MISSING
            text.contains("wifi") || text.contains("wi-fi") || text.contains("wi‑fi") -> Failure.WIFI_REQUIRED
            text.contains("network") || text.contains("internet") || text.contains("offline") ||
                text.contains("unable to resolve host") || text.contains("failed to connect") ||
                text.contains("timeout") -> Failure.NETWORK
            text.contains("space") || text.contains("storage") -> Failure.STORAGE
            else -> mapFailureText(text)
        }
    }

    private fun mapFailureText(message: String?): Failure {
        val text = (message ?: "").lowercase()
        return when {
            text.contains("google play") || text.contains("play services") || text.contains("mlkit") ||
                text.contains("ml kit") || text.contains("dynamite") -> Failure.GMS_MISSING
            text.contains("wifi") || text.contains("wi-fi") || text.contains("wi‑fi") -> Failure.WIFI_REQUIRED
            text.contains("not downloaded") || (text.contains("model") && text.contains("download")) ->
                Failure.MODEL_NOT_DOWNLOADED
            text.contains("network") || text.contains("internet") || text.contains("offline") ||
                text.contains("unable to resolve host") || text.contains("failed to connect") ||
                text.contains("timeout") || text.contains("connection") -> Failure.NETWORK
            text.contains("space") || text.contains("storage") -> Failure.STORAGE
            else -> Failure.GENERIC
        }
    }
}
