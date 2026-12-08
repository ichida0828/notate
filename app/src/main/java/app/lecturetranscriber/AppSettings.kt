package app.lecturetranscriber

import android.content.Context

/** 言語とスレッド数の設定（SharedPreferences）。 */
object AppSettings {
    private const val PREFS = "settings"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_THREADS = "threads"
    private const val LANG_AUTO = "auto"

    /** スレッド数の既定: min(4, CPU コア数)。 */
    fun defaultThreads(cores: Int): Int = minOf(4, cores).coerceAtLeast(1)

    /** 保存された言語コード（"ja" / "en"）。自動判定は null。既定は日本語。 */
    fun language(context: Context): String? {
        val v = prefs(context).getString(KEY_LANGUAGE, "ja")
        return if (v == null || v == LANG_AUTO) null else v
    }

    fun setLanguage(context: Context, code: String?) {
        prefs(context).edit().putString(KEY_LANGUAGE, code ?: LANG_AUTO).apply()
    }

    fun threads(context: Context): Int =
        prefs(context).getInt(KEY_THREADS, defaultThreads(Runtime.getRuntime().availableProcessors()))

    fun setThreads(context: Context, n: Int) {
        prefs(context).edit().putInt(KEY_THREADS, n.coerceIn(1, 8)).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
