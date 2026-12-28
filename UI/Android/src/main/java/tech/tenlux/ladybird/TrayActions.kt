package tech.tenlux.ladybird

import android.content.Context

/**
 * 0.5.10: каталог действий нижнего трея (ActionsTrayView / TrayPaletteView).
 * Портировано из декомпилированного APK 0.5.10 (TrayActions.java).
 */
object TrayActions {
    fun label(context: Context, action: String): String = context.getString(labelRes(action))

    fun paletteLabel(context: Context, action: String): String =
        context.getString(if (action == BrowserPrefs.TRAY_ACTION_NONE) R.string.tray_action_remove else labelRes(action))

    fun trayLabel(context: Context, action: String): String = context.getString(trayLabelRes(action))

    fun labelRes(action: String): Int = when (action) {
        BrowserPrefs.TRAY_ACTION_NEW_TAB -> R.string.tray_action_new_tab
        BrowserPrefs.TRAY_ACTION_NEW_PRIVATE_TAB -> R.string.tray_action_new_private_tab
        BrowserPrefs.TRAY_ACTION_BACK -> R.string.tray_action_back
        BrowserPrefs.TRAY_ACTION_FORWARD -> R.string.tray_action_forward
        BrowserPrefs.TRAY_ACTION_RELOAD -> R.string.tray_action_reload
        BrowserPrefs.TRAY_ACTION_SHARE -> R.string.tray_action_share
        BrowserPrefs.TRAY_ACTION_FIND_IN_PAGE -> R.string.tray_action_find_in_page
        BrowserPrefs.TRAY_ACTION_READER -> R.string.tray_action_reader
        BrowserPrefs.TRAY_ACTION_BOOKMARKS -> R.string.tray_action_bookmarks
        BrowserPrefs.TRAY_ACTION_HISTORY -> R.string.tray_action_history
        BrowserPrefs.TRAY_ACTION_DOWNLOADS -> R.string.tray_action_downloads
        BrowserPrefs.TRAY_ACTION_NONE -> R.string.tray_action_none
        else -> R.string.tray_action_none
    }

    fun trayLabelRes(action: String): Int = when (action) {
        BrowserPrefs.TRAY_ACTION_READER -> R.string.tray_action_reader_short
        BrowserPrefs.TRAY_ACTION_NEW_PRIVATE_TAB -> R.string.tray_action_new_private_tab_short
        BrowserPrefs.TRAY_ACTION_FIND_IN_PAGE -> R.string.tray_action_find_in_page_short
        else -> labelRes(action)
    }

    fun iconRes(action: String): Int = when (action) {
        BrowserPrefs.TRAY_ACTION_NEW_TAB -> R.drawable.ic_plus
        BrowserPrefs.TRAY_ACTION_NEW_PRIVATE_TAB -> R.drawable.ic_incognito
        BrowserPrefs.TRAY_ACTION_BACK -> R.drawable.ic_arrow_back
        BrowserPrefs.TRAY_ACTION_FORWARD -> R.drawable.ic_arrow_forward
        BrowserPrefs.TRAY_ACTION_RELOAD -> R.drawable.ic_reload
        BrowserPrefs.TRAY_ACTION_SHARE -> R.drawable.ic_share
        BrowserPrefs.TRAY_ACTION_FIND_IN_PAGE -> R.drawable.ic_find_in_page
        BrowserPrefs.TRAY_ACTION_READER -> R.drawable.ic_article
        BrowserPrefs.TRAY_ACTION_BOOKMARKS -> R.drawable.ic_bookmarks
        BrowserPrefs.TRAY_ACTION_HISTORY -> R.drawable.ic_history
        BrowserPrefs.TRAY_ACTION_DOWNLOADS -> R.drawable.ic_download
        else -> R.drawable.ic_block
    }
}
