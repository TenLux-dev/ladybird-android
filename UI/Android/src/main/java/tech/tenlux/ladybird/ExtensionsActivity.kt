/*
 * Copyright (c) 2026-present, the TenLux developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/**
 * 0.4.3 (lb225): управление расширениями WebExtensions.
 *
 * Список, вкл/выкл, удаление и установка XPI идут через [ExtensionsBridge] (JNI к
 * WebView::Application::extension_registry()). Движок сам присылает промпты установки,
 * опциональных разрешений и notice — [ExtensionsBridge.onEvent] доставляет их сюда.
 * Иконки/описания читаются из установленных XPI в userdata/Ladybird/Extensions/Installed.
 */
class ExtensionsActivity : Activity() {
    private lateinit var listContainer: LinearLayout
    private var devSwitch: Switch? = null
    private var syncingDevSwitch = false
    private val palette by lazy { ThemeHelper.palette(this) }

    private var installDialog: AlertDialog? = null
    private var permissionDialog: AlertDialog? = null
    private var installPromptRequestId: Long = -1
    private var permissionPromptRequestId: Long = -1
    private var initialEventType: String? = null
    private var initialEventRequestId: Long = -1
    private var initialEventPayload: String? = null

    // B2 (lb245): extension update check against addons.mozilla.org (AMO API v5).
    private var updateStatusView: TextView? = null
    private val availableUpdates = HashMap<String, AvailableUpdate>()
    private var updateCheckInProgress = false
    private var updatingExtensionId: String? = null
    private var lastAutoCheckAt = 0L

    private data class ManifestInfo(val description: String, val icon: Bitmap?, val guid: String = "")

    private data class AvailableUpdate(val version: String, val url: String)

    private data class Ext(
        val id: String,
        val name: String,
        val version: String,
        val enabled: Boolean,
        val loaded: Boolean,
        val loadError: String?,
        val canReview: Boolean,
        val updatePending: Boolean,
        val removed: Boolean,
        val removalPending: Boolean,
        val description: String = "",
        val icon: Bitmap? = null,
        val guid: String = "",
    )

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        super.onCreate(savedInstanceState)
        ExtensionsBridge.setUiLocale(appLocaleTag())
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }
        root.addView(buildTopBar())
        root.addView(
            Button(this).apply {
                text = getString(R.string.extensions_install_from_file)
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setOnClickListener { pickXpi() }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(dp(16), dp(4), dp(16), dp(4)) }
            },
        )
        root.addView(buildUpdateRow())
        root.addView(buildCatalogCard())
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(2), dp(12), dp(16))
        }
        scroll.addView(listContainer)
        root.addView(scroll)
        root.addView(buildDevSection())
        setContentView(root)
        if (intent?.hasExtra(EXTRA_EVENT_TYPE) == true) {
            initialEventType = intent.getStringExtra(EXTRA_EVENT_TYPE)
            initialEventRequestId = intent.getLongExtra(EXTRA_EVENT_REQUEST_ID, -1)
            initialEventPayload = intent.getStringExtra(EXTRA_EVENT_PAYLOAD)
        }
    }

    override fun onResume() {
        super.onResume()
        ExtensionsBridge.setUiLocale(appLocaleTag())
        ExtensionsBridge.setListener { type, requestId, payload -> handleEvent(type, requestId, payload) }
        syncDevSwitch()
        refreshList()
        val initialType = initialEventType
        if (initialType != null) {
            val payload = initialEventPayload ?: "{}"
            val requestId = initialEventRequestId
            initialEventType = null
            initialEventPayload = null
            handleEvent(initialType, requestId, payload)
        }
    }

    override fun onPause() {
        ExtensionsBridge.setListener(null)
        super.onPause()
    }

    override fun onDestroy() {
        if (installPromptRequestId != -1L) {
            ExtensionsBridge.answerInstall(installPromptRequestId, false)
            installPromptRequestId = -1
        }
        if (permissionPromptRequestId != -1L) {
            ExtensionsBridge.answerPermission(permissionPromptRequestId, false)
            permissionPromptRequestId = -1
        }
        installDialog?.dismiss()
        permissionDialog?.dismiss()
        installDialog = null
        permissionDialog = null
        cleanupPendingFiles()
        super.onDestroy()
    }

    /** Copies of picked XPI files are only needed until the engine has answered/installed. */
    private fun cleanupPendingFiles() {
        val dir = File(filesDir, "extensions-pending")
        dir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    /** Язык интерфейса после LocaleHelper.wrap(), например "ru-RU": им движок пишет промпты и уведомления о расширениях. */
    private fun appLocaleTag(): String = resources.configuration.locales[0].toLanguageTag()

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(16), dp(8))
            setBackgroundColor(palette.bg)
        }
        bar.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                setColorFilter(palette.text)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                alpha = 0.9f
                contentDescription = getString(R.string.extensions_back)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener { finish() }
            },
        )
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.settings_extensions)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
        )
        return bar
    }

    /** 0.4.3: каталог AMO + короткая инструкция и предупреждение про формат XPI. */
    private fun buildCatalogCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(palette.surface)
                setStroke(dp(1), palette.line)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(16), dp(4), dp(16), dp(6)) }
        }
        card.addView(
            TextView(this).apply {
                text = getString(R.string.extensions_catalog)
                setTextColor(palette.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(0, dp(6), 0, dp(4))
                setOnClickListener { openInLimesNewTab(CATALOG_URL) }
            },
        )
        card.addView(
            TextView(this).apply {
                text = getString(R.string.extensions_catalog_hint)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, 0, 0, dp(4))
            },
        )
        card.addView(
            TextView(this).apply {
                text = getString(R.string.extensions_catalog_warning)
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, 0, 0, dp(4))
            },
        )
        card.addView(
            TextView(this).apply {
                text = getString(R.string.extensions_ublock_link)
                setTextColor(palette.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, dp(2), 0, dp(6))
                setOnClickListener { openInLimesNewTab(UBLOCK_URL) }
            },
        )
        return card
    }

    /** 0.4.3: dev-режим — разрешить неподписанные XPI (extensions.allow_unsigned, default false). */
    private fun buildDevSection(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(16))
            setBackgroundColor(palette.bg)
        }
        val toggle = Switch(this).apply {
            text = getString(R.string.extensions_dev_unsigned)
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setOnCheckedChangeListener { _, checked ->
                if (syncingDevSwitch)
                    return@setOnCheckedChangeListener
                if (!checked) {
                    ExtensionsBridge.setAllowUnsigned(false)
                    return@setOnCheckedChangeListener
                }
                AlertDialog.Builder(this@ExtensionsActivity)
                    .setTitle(R.string.extensions_dev_unsigned)
                    .setMessage(R.string.extensions_dev_unsigned_warning)
                    .setPositiveButton(android.R.string.ok) { _, _ -> ExtensionsBridge.setAllowUnsigned(true) }
                    .setNegativeButton(R.string.action_cancel) { _, _ -> syncDevSwitch() }
                    .setOnCancelListener { syncDevSwitch() }
                    .show()
            }
        }
        devSwitch = toggle
        box.addView(toggle)
        box.addView(
            TextView(this).apply {
                text = getString(R.string.extensions_dev_unsigned_hint)
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(2), 0, 0)
            },
        )
        return box
    }

    private fun syncDevSwitch() {
        val sw = devSwitch ?: return
        val value = runCatching { ExtensionsBridge.isAllowUnsigned() }.getOrDefault(false)
        syncingDevSwitch = true
        sw.isChecked = value
        syncingDevSwitch = false
    }

    private fun openInLimesNewTab(url: String) {
        try {
            startActivity(
                Intent(this, LadybirdActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse(url)
                    putExtra(LadybirdActivity.EXTRA_OPEN_URL_NEW_TAB, true)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
            )
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.extensions_open_link_failed), Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------------
    // Icons and descriptions: read manifest.json from installed XPIs.
    // ------------------------------------------------------------------

    private fun loadManifests(): Map<String, ManifestInfo> {
        val result = HashMap<String, ManifestInfo>()
        val base = getExternalFilesDir(null) ?: return result
        val dir = File(base, "userdata/Ladybird/Extensions/Installed")
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".xpi", ignoreCase = true) } ?: return result
        for (file in files) {
            try {
                ZipFile(file).use { zip ->
                    val entry = zip.getEntry("manifest.json") ?: return@use
                    if (entry.size > 2 * 1024 * 1024) return@use
                    val manifest = JSONObject(zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) })
                    val name = manifest.optString("name")
                    val version = manifest.optString("version")
                    if (name.isEmpty()) return@use
                    val description = manifestDescription(zip, manifest)
                    val icon = loadIcon(zip, manifest)
                    result["$name|$version"] = ManifestInfo(description, icon, manifestGuid(manifest))
                }
            } catch (_: Throwable) {
                // Broken XPI/zip/manifest: just fall back to no icon/description for this entry.
            }
        }
        return result
    }

    private fun manifestDescription(zip: ZipFile, manifest: JSONObject): String {
        return try {
            val raw = when (val value = manifest.opt("description")) {
                is String -> value
                is JSONObject -> {
                    // The language of the interface first, then the extension's default locale, then English.
                    val defaultLocale = manifest.optString("default_locale")
                    listOf(appLocaleTag(), defaultLocale, "en", "en-US")
                        .map { value.optString(it) }
                        .firstOrNull { it.isNotEmpty() } ?: ""
                }
                else -> ""
            }
            resolveManifestString(zip, manifest, raw)
        } catch (_: Throwable) {
            ""
        }
    }

    /** Resolves __MSG_key__ placeholders from _locales/<locale>/messages.json (e.g. uBlock Origin's description). */
    private fun resolveManifestString(zip: ZipFile, manifest: JSONObject, raw: String): String {
        val match = Regex("^__MSG_(.+)__$").matchEntire(raw) ?: return raw
        val key = match.groupValues[1]
        // The interface language first (ru-RU -> ru), then the extension's default locale, then English.
        val defaultLocale = manifest.optString("default_locale").ifEmpty { "en" }
        val language = resources.configuration.locales[0].language
        val candidates = listOfNotNull(
            appLocaleTag(),
            language.takeIf { it.isNotEmpty() && it != "und" },
            defaultLocale,
            "en",
        ).distinct()
        val entry = candidates.firstNotNullOfOrNull { locale ->
            zip.getEntry("_locales/$locale/messages.json") ?: zip.getEntry("_locales/${locale.lowercase()}/messages.json")
        }
        if (entry != null && entry.size <= 2 * 1024 * 1024) {
            val messages = JSONObject(zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) })
            for (candidate in messages.keys()) {
                if (candidate.equals(key, ignoreCase = true)) {
                    val message = messages.optJSONObject(candidate)?.optString("message")
                    if (!message.isNullOrEmpty())
                        return message
                }
            }
        }
        return key
    }

    /** Icon paths in preference order: raster icons first (largest), then the toolbar/action default_icon. */
    private fun iconPaths(manifest: JSONObject): List<String> {
        val candidates = ArrayList<String>()
        fun addFrom(value: Any?) {
            when (value) {
                is String -> if (value.isNotEmpty()) candidates.add(value)
                is JSONObject -> {
                    val keys = value.keys().asSequence().toList().sortedByDescending { it.toIntOrNull() ?: -1 }
                    for (key in keys) {
                        val path = value.optString(key)
                        if (path.isNotEmpty()) candidates.add(path)
                    }
                }
            }
        }
        addFrom(manifest.optJSONObject("icons"))
        val action = manifest.optJSONObject("browser_action")
            ?: manifest.optJSONObject("action")
            ?: manifest.optJSONObject("page_action")
        if (action != null)
            addFrom(action.opt("default_icon"))
        // SVG entries cannot be decoded by BitmapFactory; try them only after all raster candidates.
        return candidates.sortedBy { if (it.endsWith(".svg", ignoreCase = true)) 1 else 0 }
    }

    private fun loadIcon(zip: ZipFile, manifest: JSONObject): Bitmap? {
        for (rawPath in iconPaths(manifest)) {
            try {
                if (rawPath.endsWith(".svg", ignoreCase = true))
                    continue
                val path = rawPath.trimStart('/')
                val entry = zip.getEntry(path) ?: zip.getEntry(path.removePrefix("./")) ?: continue
                if (entry.size > 1024 * 1024)
                    continue
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bitmap != null)
                    return bitmap
            } catch (_: Throwable) {
                // try the next candidate
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // List
    // ------------------------------------------------------------------

    private fun refreshList() {
        if (!::listContainer.isInitialized)
            return
        val manifests = runCatching { loadManifests() }.getOrDefault(emptyMap())
        val items = runCatching { parseInstalled(manifests) }.getOrElse { e ->
            android.util.Log.w("LadybirdExt", "installedJson failed: $e")
            emptyList()
        }
        listContainer.removeAllViews()
        if (items.isEmpty()) {
            listContainer.addView(
                TextView(this).apply {
                    text = getString(R.string.extensions_empty)
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setPadding(dp(8), dp(12), dp(8), dp(8))
                },
            )
            return
        }
        var updateApplied = false
        for (ext in items) {
            val update = availableUpdates[ext.id]
            if (update != null && !ExtensionUpdates.isNewer(update.version, ext.version)) {
                availableUpdates.remove(ext.id)
                updateApplied = true
            }
        }
        if (updateApplied && availableUpdates.isEmpty() && updatingExtensionId == null)
            setUpdateStatus(getString(R.string.extensions_updates_none), false)
        for (ext in items)
            listContainer.addView(buildRow(ext))
        maybeAutoCheckUpdates(items)
    }

    private fun parseInstalled(manifests: Map<String, ManifestInfo>): List<Ext> {
        val raw = ExtensionsBridge.installedJson() ?: return emptyList()
        val array = JSONArray(raw)
        val result = ArrayList<Ext>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val name = o.optString("name")
            val version = o.optString("version")
            val info = manifests["$name|$version"]
            result.add(
                Ext(
                    id = o.optString("id"),
                    name = name,
                    version = version,
                    enabled = o.optBoolean("enabled"),
                    loaded = o.optBoolean("loaded"),
                    loadError = if (o.has("load_error") && !o.isNull("load_error")) o.optString("load_error") else null,
                    canReview = o.optBoolean("can_review"),
                    updatePending = o.optBoolean("update_pending"),
                    removed = o.optBoolean("removed"),
                    removalPending = o.optBoolean("removal_pending"),
                    description = info?.description ?: "",
                    icon = info?.icon,
                    guid = info?.guid ?: "",
                ),
            )
        }
        return result
    }

    private fun buildRow(ext: Ext): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(palette.surface)
                setStroke(dp(1), palette.line)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(4), 0, dp(6)) }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconSize = dp(48)
        val iconView: View = if (ext.icon != null) {
            ImageView(this).apply {
                setImageDrawable(BitmapDrawable(resources, ext.icon))
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply { setMargins(0, 0, dp(12), 0) }
            }
        } else {
            TextView(this).apply {
                text = ext.name.trim().take(1).uppercase().ifEmpty { "?" }
                gravity = Gravity.CENTER
                setTextColor(palette.onAccent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.accent)
                }
                layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply { setMargins(0, 0, dp(12), 0) }
            }
        }
        head.addView(iconView)
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titles.addView(
            TextView(this).apply {
                text = if (ext.version.isEmpty()) ext.name else "${ext.name} ${ext.version}"
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
        )
        if (ext.description.isNotEmpty()) {
            titles.addView(
                TextView(this).apply {
                    text = ext.description
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 3
                    setPadding(0, dp(2), 0, 0)
                },
            )
        }
        val status = StringBuilder()
        status.append(getString(if (ext.enabled) R.string.extensions_enabled else R.string.extensions_disabled))
        if (ext.enabled)
            status.append(" · ").append(getString(if (ext.loaded) R.string.extensions_loaded else R.string.extensions_not_loaded))
        if (ext.updatePending)
            status.append(" · ").append(getString(R.string.extensions_update_pending))
        availableUpdates[ext.id]?.let { update ->
            status.append(" · ").append(getString(R.string.extensions_update_available, update.version))
        }
        if (ext.removalPending || ext.removed)
            status.append(" · ").append(getString(R.string.extensions_removal_pending))
        if (!ext.loadError.isNullOrEmpty())
            status.append("\n").append(getString(R.string.extensions_load_error, ext.loadError))
        titles.addView(
            TextView(this).apply {
                text = status.toString()
                setTextColor(if (!ext.loadError.isNullOrEmpty()) 0xFFD05050.toInt() else palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, dp(2), 0, 0)
            },
        )
        head.addView(titles)
        card.addView(head)
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        val toggle = Switch(this).apply {
            isChecked = ext.enabled
            text = getString(if (ext.enabled) R.string.extensions_enabled else R.string.extensions_disabled)
            setTextColor(palette.text)
            setOnCheckedChangeListener { _, checked ->
                android.util.Log.i("LadybirdExt", "setEnabled ${ext.id} = $checked")
                ExtensionsBridge.setEnabled(ext.id, checked)
                refreshList()
            }
        }
        controls.addView(toggle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (ext.canReview) {
            controls.addView(
                Button(this).apply {
                    text = getString(R.string.extensions_review)
                    isAllCaps = false
                    setOnClickListener { ExtensionsBridge.review(ext.id) }
                },
            )
        }
        availableUpdates[ext.id]?.let { update ->
            controls.addView(
                Button(this).apply {
                    text = getString(R.string.extensions_update_button)
                    isAllCaps = false
                    isEnabled = updatingExtensionId == null
                    setOnClickListener { downloadUpdate(ext, update) }
                },
            )
        }
        controls.addView(
            Button(this).apply {
                text = getString(R.string.extensions_remove)
                isAllCaps = false
                setOnClickListener { confirmRemove(ext) }
            },
        )
        card.addView(controls)
        return card
    }


    // ------------------------------------------------------------------
    // B2 (lb245): extension update check (addons.mozilla.org, AMO API v5)
    //
    // Engine exposes can_review/review and update_pending, but no network
    // update check: installing an XPI over an installed extension only
    // happens when the user picks a file by hand. This adds the missing
    // discovery step: on opening the screen (throttled) and via the
    // "Check for updates" button, ask AMO for the current version of each
    // installed add-on (by its manifest GUID). When a newer version exists
    // the row shows "Update available: X" + an Update button; that button
    // downloads the Mozilla-signed XPI and hands it to the engine's normal
    // install prompt (signature is verified again by the engine, the user
    // still confirms "Update ...?" and the engine reloads the extension).
    // ------------------------------------------------------------------

    private fun buildUpdateRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(0), dp(16), dp(4))
        }
        row.addView(
            Button(this).apply {
                text = getString(R.string.extensions_check_updates)
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setOnClickListener { checkForUpdates() }
            },
        )
        updateStatusView = TextView(this).apply {
            setTextColor(palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), 0, 0, 0)
            visibility = View.GONE
        }
        row.addView(updateStatusView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun setUpdateStatus(text: String, error: Boolean) {
        val view = updateStatusView ?: return
        view.text = text
        view.setTextColor(if (error) 0xFFD05050.toInt() else palette.dim)
        view.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Automatic check when the screen opens / resumes; throttled to once a minute. */
    private fun maybeAutoCheckUpdates(items: List<Ext>) {
        if (items.isEmpty() || updateCheckInProgress || updatingExtensionId != null)
            return
        val now = System.currentTimeMillis()
        if (lastAutoCheckAt != 0L && now - lastAutoCheckAt < 60_000L)
            return
        checkForUpdates()
    }

    private fun checkForUpdates() {
        if (updateCheckInProgress || updatingExtensionId != null)
            return
        val manifests = runCatching { loadManifests() }.getOrDefault(emptyMap())
        val items = runCatching { parseInstalled(manifests) }.getOrDefault(emptyList())
        // Only add-ons that name an AMO-style GUID can be looked up on addons.mozilla.org.
        val targets = items.filter { ext ->
            ext.enabled && (ext.guid.isNotEmpty() || ext.id.contains('@'))
        }.map { ext -> Pair(ext, ext.guid.ifEmpty { ext.id }) }
        updateCheckInProgress = true
        lastAutoCheckAt = System.currentTimeMillis()
        setUpdateStatus(getString(R.string.extensions_checking_updates), false)
        Thread({
            val found = HashMap<String, AvailableUpdate>()
            var anyResolved = false
            var anyFailed = false
            for ((ext, guid) in targets) {
                when (val lookup = fetchAmoUpdate(guid)) {
                    is ExtensionUpdates.Lookup -> when (lookup.status) {
                        ExtensionUpdates.Lookup.Status.FOUND -> {
                            anyResolved = true
                            if (ExtensionUpdates.isNewer(lookup.version, ext.version))
                                found[ext.id] = AvailableUpdate(lookup.version, lookup.url)
                        }
                        ExtensionUpdates.Lookup.Status.NOT_FOUND -> {
                            // Not an add-on hosted on AMO (self-distributed / developer XPI): nothing to update from AMO.
                        }
                        ExtensionUpdates.Lookup.Status.FAILED -> anyFailed = true
                    }
                    else -> anyFailed = true
                }
            }
            runOnUiThread {
                updateCheckInProgress = false
                if (isFinishing || isDestroyed)
                    return@runOnUiThread
                availableUpdates.clear()
                availableUpdates.putAll(found)
                val text = when {
                    found.isNotEmpty() -> getString(R.string.extensions_updates_found, found.size)
                    anyFailed && !anyResolved -> getString(R.string.extensions_updates_failed)
                    else -> getString(R.string.extensions_updates_none)
                }
                setUpdateStatus(text, anyFailed && !anyResolved)
                refreshList()
            }
        }, "extensions-update-check").start()
    }

    /** GUID дополнения из manifest.json (MV2 browser_specific_settings/applications.gecko.id). */
    private fun manifestGuid(manifest: JSONObject): String {
        val settings = manifest.optJSONObject("browser_specific_settings")
            ?: manifest.optJSONObject("applications")
        return settings?.optJSONObject("gecko")?.optString("id")?.trim().orEmpty()
    }

    /**
     * Разбирает ответ AMO API v5: current_version.version + current_version.file.url.
     * URL файла — подписанный Mozilla XPI, который движок проверит ещё раз при установке.
     */
    private fun parseAmoResponse(body: String): ExtensionUpdates.Lookup {
        return try {
            val root = JSONObject(body)
            val current = root.optJSONObject("current_version")
                ?: return ExtensionUpdates.Lookup(ExtensionUpdates.Lookup.Status.FAILED)
            val version = current.optString("version")
            val url = current.optJSONObject("file")?.optString("url") ?: ""
            if (version.isEmpty() || url.isEmpty())
                ExtensionUpdates.Lookup(ExtensionUpdates.Lookup.Status.FAILED)
            else
                ExtensionUpdates.Lookup(ExtensionUpdates.Lookup.Status.FOUND, version, url)
        } catch (_: Throwable) {
            ExtensionUpdates.Lookup(ExtensionUpdates.Lookup.Status.FAILED)
        }
    }

    /** GET the AMO API v5 add-on card; returns Lookup (FOUND / NOT_FOUND / FAILED). */
    private fun fetchAmoUpdate(guid: String): Any {
        var conn: HttpURLConnection? = null
        try {
            conn = URL(ExtensionUpdates.amoUrl(guid)).openConnection() as HttpURLConnection
            conn.connectTimeout = 12_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Limes-Android-Extensions/0.4.5")
            val code = conn.responseCode
            if (code == 404)
                return ExtensionUpdates.Lookup(ExtensionUpdates.Lookup.Status.NOT_FOUND)
            if (code != 200)
                return ExtensionUpdates.Lookup(ExtensionUpdates.Lookup.Status.FAILED)
            val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return parseAmoResponse(body)
        } catch (_: Throwable) {
            return ExtensionUpdates.Lookup(ExtensionUpdates.Lookup.Status.FAILED)
        } finally {
            conn?.disconnect()
        }
    }

    /** Download the signed XPI from AMO (following redirects) and open the engine's update prompt. */
    private fun downloadUpdate(ext: Ext, update: AvailableUpdate) {
        if (updatingExtensionId != null)
            return
        updatingExtensionId = ext.id
        setUpdateStatus(getString(R.string.extensions_update_downloading, update.version), false)
        refreshList()
        Thread({
            val dir = File(filesDir, "extensions-pending").apply { mkdirs() }
            dir.listFiles()?.forEach { runCatching { it.delete() } }
            val target = File(dir, "update-${System.currentTimeMillis()}.xpi")
            val ok = downloadFile(update.url, target)
            runOnUiThread {
                updatingExtensionId = null
                if (isFinishing || isDestroyed)
                    return@runOnUiThread
                if (!ok || target.length() <= 0L) {
                    runCatching { target.delete() }
                    setUpdateStatus(getString(R.string.extensions_update_download_failed), true)
                    refreshList()
                    return@runOnUiThread
                }
                android.util.Log.i("LadybirdExt", "update ${ext.id} ${ext.version} -> ${update.version}: ${target.absolutePath} (${target.length()} bytes)")
                val started = ExtensionsBridge.install(target.absolutePath)
                if (!started) {
                    runCatching { target.delete() }
                    setUpdateStatus(getString(R.string.extensions_update_download_failed), true)
                } else {
                    // The engine now raises install_prompt (is_update=true, signed by Mozilla); its
                    // answer reloads the extension (ReloadNow) and "changed" refreshes this list.
                    setUpdateStatus("", false)
                }
                refreshList()
            }
        }, "extensions-update-download").start()
    }

    private fun downloadFile(urlString: String, target: File): Boolean {
        try {
            var current = URL(urlString)
            var redirects = 0
            while (redirects <= 8) {
                val conn = current.openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 30_000
                    conn.instanceFollowRedirects = false
                    conn.setRequestProperty("User-Agent", "Limes-Android-Extensions/0.4.5")
                    conn.setRequestProperty("Accept", "application/x-xpinstall, application/octet-stream, */*")
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val location = conn.getHeaderField("Location") ?: return false
                        current = URL(current, location)
                        redirects++
                        continue
                    }
                    if (code != 200)
                        return false
                    conn.inputStream.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                    return target.length() > 0L
                } finally {
                    conn.disconnect()
                }
            }
        } catch (_: Throwable) {
            // fall through to false
        }
        return false
    }

    private fun confirmRemove(ext: Ext) {
        AlertDialog.Builder(this)
            .setTitle(R.string.extensions_remove_confirm_title)
            .setMessage(getString(R.string.extensions_remove_confirm_text, ext.name))
            .setPositiveButton(R.string.extensions_remove) { _, _ ->
                android.util.Log.i("LadybirdExt", "remove ${ext.id}")
                ExtensionsBridge.remove(ext.id)
                refreshList()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun pickXpi() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/x-xpinstall", "application/zip", "application/octet-stream"),
            )
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_INSTALL)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.extensions_install_failed), Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Activity result for ACTION_OPEN_DOCUMENT")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_INSTALL || resultCode != RESULT_OK)
            return
        val uri = data?.data ?: return
        copyXpiAndInstall(uri)
    }

    private fun copyXpiAndInstall(uri: Uri) {
        val dir = File(filesDir, "extensions-pending")
        dir.mkdirs()
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val target = File(dir, "pending-${System.currentTimeMillis()}.xpi")
        Thread({
            val copied = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                } ?: error("no stream")
                target.length()
            }.getOrNull()
            runOnUiThread {
                if (copied == null || copied <= 0) {
                    Toast.makeText(this, getString(R.string.extensions_install_failed), Toast.LENGTH_SHORT).show()
                    cleanupPendingFiles()
                    return@runOnUiThread
                }
                android.util.Log.i("LadybirdExt", "install ${target.absolutePath} ($copied bytes)")
                val started = ExtensionsBridge.install(target.absolutePath)
                if (!started) {
                    Toast.makeText(this, getString(R.string.extensions_install_failed), Toast.LENGTH_SHORT).show()
                    cleanupPendingFiles()
                }
            }
        }, "extensions-copy").start()
    }

    private fun handleEvent(type: String, requestId: Long, payload: String) {
        when (type) {
            "changed" -> refreshList()
            "notice" -> {
                cleanupPendingFiles()
                syncDevSwitch()
                showNotice(payload)
            }
            "install_prompt" -> showInstallPrompt(JSONObject(payload), requestId)
            "permission_prompt" -> showPermissionPrompt(JSONObject(payload), requestId)
            "permission_prompt_closed" -> {
                if (requestId == permissionPromptRequestId) {
                    permissionPromptRequestId = -1
                    permissionDialog?.dismiss()
                    permissionDialog = null
                }
            }
        }
    }

    private fun appendGroups(sb: StringBuilder, groups: JSONArray?) {
        if (groups == null)
            return
        for (i in 0 until groups.length()) {
            val group = groups.optJSONObject(i) ?: continue
            val heading = group.optString("heading")
            if (heading.isNotEmpty())
                sb.append("\n").append(heading).append("\n")
            val lines = group.optJSONArray("lines")
            if (lines != null) {
                for (j in 0 until lines.length())
                    sb.append("• ").append(lines.optString(j)).append("\n")
            }
        }
    }

    private fun showInstallPrompt(o: JSONObject, requestId: Long) {
        val sb = StringBuilder()
        val versionLine = o.optString("version_line")
        val intro = o.optString("intro")
        if (versionLine.isNotEmpty())
            sb.append(versionLine).append("\n\n")
        if (intro.isNotEmpty())
            sb.append(intro).append("\n")
        appendGroups(sb, o.optJSONArray("groups"))
        val keptIntro = o.optString("kept_intro")
        val keptGroups = o.optJSONArray("kept_groups")
        if (keptIntro.isNotEmpty() || (keptGroups != null && keptGroups.length() > 0)) {
            sb.append("\n").append(keptIntro).append("\n")
            appendGroups(sb, keptGroups)
        }
        val notice = o.optString("notice")
        if (notice.isNotEmpty())
            sb.append("\n").append(notice)

        installDialog?.dismiss()
        installPromptRequestId = requestId
        val builder = AlertDialog.Builder(this)
            .setTitle(o.optString("title", getString(R.string.settings_extensions)))
            .setMessage(sb.toString().trim())
            .setCancelable(true)
            .setPositiveButton(R.string.extensions_install_button) { _, _ ->
                installPromptRequestId = -1
                ExtensionsBridge.answerInstall(requestId, true)
                cleanupPendingFiles()
                refreshList()
            }
            .setNegativeButton(R.string.action_cancel) { _, _ ->
                installPromptRequestId = -1
                ExtensionsBridge.answerInstall(requestId, false)
                cleanupPendingFiles()
            }
        builder.setOnCancelListener {
            if (installPromptRequestId == requestId) {
                installPromptRequestId = -1
                ExtensionsBridge.answerInstall(requestId, false)
                cleanupPendingFiles()
            }
        }
        installDialog = builder.show()
    }

    private fun showPermissionPrompt(o: JSONObject, requestId: Long) {
        val sb = StringBuilder()
        val intro = o.optString("intro")
        if (intro.isNotEmpty())
            sb.append(intro).append("\n")
        appendGroups(sb, o.optJSONArray("groups"))

        permissionDialog?.dismiss()
        permissionPromptRequestId = requestId
        val builder = AlertDialog.Builder(this)
            .setTitle(o.optString("title", getString(R.string.settings_extensions)))
            .setMessage(sb.toString().trim())
            .setCancelable(true)
            .setPositiveButton(R.string.extensions_allow_button) { _, _ ->
                permissionPromptRequestId = -1
                ExtensionsBridge.answerPermission(requestId, true)
            }
            .setNegativeButton(R.string.extensions_deny_button) { _, _ ->
                permissionPromptRequestId = -1
                ExtensionsBridge.answerPermission(requestId, false)
            }
        builder.setOnCancelListener {
            if (permissionPromptRequestId == requestId) {
                permissionPromptRequestId = -1
                ExtensionsBridge.answerPermission(requestId, false)
            }
        }
        permissionDialog = builder.show()
    }

    private fun showNotice(payload: String) {
        val o = runCatching { JSONObject(payload) }.getOrNull() ?: return
        val title = localizedNotice(o.optString("title"))
        val text = localizedNotice(o.optString("text"))
        AlertDialog.Builder(this)
            .setTitle(title.ifEmpty { getString(R.string.settings_extensions) })
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /**
     * Заголовки и тексты notice пишет C++-слой движка (LibWebView/Application.cpp) по-английски; в русском интерфейсе
     * переводим их здесь. Короткие сообщения об ошибках из Rust приходят уже переведёнными, незнакомые строки
     * остаются английскими.
     */
    private fun localizedNotice(value: String): String {
        if (resources.configuration.locales[0].language != "ru")
            return value
        return noticeRu[value] ?: value
    }

    companion object {
        private const val REQUEST_INSTALL = 4401
        const val EXTRA_EVENT_TYPE = "ext_event_type"
        const val EXTRA_EVENT_REQUEST_ID = "ext_event_request_id"
        const val EXTRA_EVENT_PAYLOAD = "ext_event_payload"
        const val CATALOG_URL = "https://addons.mozilla.org/ru/firefox/extensions/"
        const val UBLOCK_URL = "https://addons.mozilla.org/ru/firefox/addon/ublock-origin/"

        // Фиксированные уведомления и короткие ошибки LibWebView/Application.cpp (зеркало ui_localization.rs).
        private val noticeRu = mapOf(
            "Couldn’t install extension" to "Не удалось установить расширение",
            "Extension installed" to "Расширение установлено",
            "Extension updated" to "Расширение обновлено",
            "Extension installed, but it couldn’t start" to "Расширение установлено, но не смогло запуститься",
            "Couldn’t save changes" to "Не удалось сохранить изменения",
            "Couldn’t start extension" to "Не удалось запустить расширение",
            "Couldn’t remove extension" to "Не удалось удалить расширение",
            "The folder copy couldn’t be replaced. The extension may run after a restart. To retry now, open about:extensions." to "Не удалось заменить копию из папки. Расширение может заработать после перезапуска. Чтобы повторить сейчас, откройте about:extensions.",
            "The new version starts when Ladybird restarts." to "Новая версия начнёт работать после перезапуска Ladybird.",
            "Try again." to "Попробуйте ещё раз.",
            "Some files couldn’t be deleted." to "Некоторые файлы не удалось удалить.",
            "The existing copy couldn’t be replaced." to "Не удалось заменить существующую копию.",
        )
    }
}
