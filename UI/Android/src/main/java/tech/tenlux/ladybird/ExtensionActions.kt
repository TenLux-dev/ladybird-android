/*
 * Copyright (c) 2026-present, the TenLux developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/**
 * B1 prototype (lb248): toolbar actions of installed WebExtensions for the Android shell.
 *
 * The engine already tracks extension actions (LibWebView/ExtensionActions.{h,cpp}, ExtensionPopup.{h,cpp}):
 * `Extension::action_state(tab_id)` knows the title/badge/enabled state the extension set, and
 * `Application::extension_popup_url(view, id)` resolves the popup URL for this tab — including a popup set with
 * action.setPopup() and the manifest default. Both are exposed to Android by
 * `ExtensionsBridge.actionsJson(viewId)` (native: UI/Android/src/main/cpp/LadybirdActivity.cpp).
 *
 * Only the icon is still taken on the Kotlin side: the toolbar icon is decoded from the installed XPI's manifest
 * (the same BitmapFactory path ExtensionsActivity already uses). The engine's own decoded icon
 * (`ExtensionActionState::icon_rgba` / ExtensionToolbarIcons) would be the next step to drop this duplication.
 */
data class ExtensionAction(
    val extensionId: String,
    val name: String,
    val title: String,
    val popupUrl: String,
    val badge: String,
    val icon: Bitmap?,
)

object ExtensionActions {
    private const val PROFILE_DIR = "userdata/Ladybird"

    /**
     * Popup-capable toolbar buttons for the tab whose native view id is [viewId]. Empty when the tab is private,
     * when no extension has a popup, or when the bridge is unavailable. Ordered by display name.
     */
    fun load(context: Context, viewId: Long): List<ExtensionAction> {
        if (viewId == 0L)
            return emptyList()
        val raw = runCatching { ExtensionsBridge.actionsJson(viewId) }.getOrNull() ?: return emptyList()
        val icons = runCatching { loadIconsById(context) }.getOrDefault(emptyMap())
        val result = ArrayList<ExtensionAction>()
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val url = item.optString("popup_url")
                // Only extension pages: the popup is shown in a shell WebView and must stay inside the extension.
                if (id.isEmpty() || !url.startsWith("moz-extension://")) continue
                val name = item.optString("name").ifEmpty { id }
                val title = item.optString("title").ifEmpty { name }
                result.add(ExtensionAction(id, name, title, url, item.optString("badge"), icons[id]))
            }
        }
        result.sortBy { it.name.lowercase() }
        return result
    }

    // ------------------------------------------------------------------
    // Icons: read manifest.json + action default_icon from the installed XPIs (raster only).
    // ------------------------------------------------------------------

    private fun loadIconsById(context: Context): Map<String, Bitmap> {
        val result = HashMap<String, Bitmap>()
        val base = context.getExternalFilesDir(null) ?: return result
        val dir = File(base, "$PROFILE_DIR/Extensions/Installed")
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".xpi", ignoreCase = true) } ?: return result
        for (file in files) {
            try {
                ZipFile(file).use { zip ->
                    val entry = zip.getEntry("manifest.json") ?: return@use
                    if (entry.size > 2 * 1024 * 1024) return@use
                    val manifest = JSONObject(zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) })
                    val id = manifestExtensionId(manifest) ?: return@use
                    val icon = loadActionIcon(zip, manifest) ?: return@use
                    result[id] = icon
                }
            } catch (_: Throwable) {
                // Broken XPI/zip/manifest: the action still works, just without an icon.
            }
        }
        return result
    }

    /** The extension ID from browser_specific_settings.gecko.id (MV3) or applications.gecko.id (MV2). */
    internal fun manifestExtensionId(manifest: JSONObject): String? {
        val settings = manifest.optJSONObject("browser_specific_settings") ?: manifest.optJSONObject("applications")
        val gecko = settings?.optJSONObject("gecko") ?: return null
        val id = gecko.optString("id").trim()
        return if (id.isEmpty()) null else id
    }

    /** Toolbar icon candidates: the action's own default_icon first (raster, largest), then manifest icons. */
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
        val action = manifest.optJSONObject("browser_action") ?: manifest.optJSONObject("action")
        action?.let { addFrom(it.opt("default_icon")) }
        addFrom(manifest.optJSONObject("icons"))
        return candidates.sortedBy { if (it.endsWith(".svg", ignoreCase = true)) 1 else 0 }
    }

    private fun loadActionIcon(zip: ZipFile, manifest: JSONObject): Bitmap? {
        for (rawPath in iconPaths(manifest)) {
            try {
                if (rawPath.endsWith(".svg", ignoreCase = true)) continue
                val path = rawPath.trimStart('/')
                val entry = zip.getEntry(path) ?: zip.getEntry(path.removePrefix("./")) ?: continue
                if (entry.size > 1024 * 1024) continue
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bitmap != null) return bitmap
            } catch (_: Throwable) {
                // try the next candidate
            }
        }
        return null
    }
}
