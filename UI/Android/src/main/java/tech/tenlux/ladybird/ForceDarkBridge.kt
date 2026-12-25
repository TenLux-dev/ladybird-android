package tech.tenlux.ladybird

/**
 * B9c: мост к движковому force-dark (LibWebView Settings: content.enableForceDark + content.forceDarkPerHost).
 *
 * Движок уже умеет принудительно затемнять светлые сайты: при включённом force-dark LibWeb отдаёт
 * странице тёмную prefers-color-scheme (Page::preferred_color_scheme), пропускает страницы с уже
 * тёмным фоном или объявленной тёмной color-scheme и красит остальные paint-time фильтром
 * LibCompositing/Rust (force_dark.rs), который не трогает фото-размерные картинки. Здесь мы только
 * меняем эти настройки в живом процессе — без перезапуска: set_content_settings() рассылает
 * content_settings_changed() всем вкладкам, и каждая получает новые параметры до следующей
 * отрисовки; новые вкладки — с первого кадра. Никакого CSS-фильтра/invert или JS-инъекций здесь нет.
 */
object ForceDarkBridge {
    /**
     * Применяет глобальный default и переопределения host → on/off к работающему движку.
     * Возвращает false, если движок ещё не инициализирован (тогда значения применятся из
     * Settings.json при следующем старте). Вызывать только с main-потока.
     */
    fun apply(globalEnabled: Boolean, overrides: Map<String, Boolean>): Boolean {
        val entries = overrides.entries.toList()
        val hosts = Array(entries.size) { entries[it].key }
        val values = BooleanArray(entries.size) { entries[it].value }
        return nativeApply(globalEnabled, hosts, values)
    }

    private external fun nativeApply(globalEnabled: Boolean, hosts: Array<String>, values: BooleanArray): Boolean

    init {
        try {
            System.loadLibrary("Ladybird")
        } catch (_: Throwable) {
        }
    }
}
