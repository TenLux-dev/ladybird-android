/*
 * 187: JNI-мост для экрана «Песочница на виду» — снимок процессов движка (какие вкладки/URL
 * держит каждый WebContent). Только чтение ProcessManager/ProcessSnapshot; вызывать с main-потока
 * (там живёт event loop ProcessManager).
 */

package tech.tenlux.ladybird

object SandboxBridge {
    init {
        System.loadLibrary("Ladybird")
    }

    /**
     * JSON-массив от WebView::process_snapshots(): pid (синтетический), type, isPrivate, serviceName
     * (имя слота из AndroidHelperServices), title, siteUrl, pageUrl, tabs[{title,url}], frames[{url}].
     */
    external fun nativeSnapshotJson(): String

    /**
     * 188: задать путь к общей статистике песочницы (внутренний filesDir) и очистить в sandbox-stats.bin
     * слоты умерших процессов прошлой сессии. Вызывать в UI-процессе до initNativeCode.
     */
    external fun nativeInitStats(filesDir: String)
}
