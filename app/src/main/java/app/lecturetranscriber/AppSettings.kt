package app.lecturetranscriber

import android.content.Context

/** 処理の速さの段階（画面では「省電力・標準・速い」）。内部ではスレッド数に対応づける。 */
enum class SpeedLevel(val label: String) {
    SAVER("省電力"), NORMAL("標準"), FAST("速い")
}

/** 速さの段階をどの処理に使うか。 */
enum class SpeedKind(private val table: IntArray) {
    /** 録音しながらの文字起こし。 */
    LIVE(intArrayOf(1, 2, 4)),

    /** 録音後の文字起こし。 */
    TRANSCRIBE(intArrayOf(2, 4, 6)),

    /** 要約・質問。 */
    SUMMARY(intArrayOf(2, 4, 6));

    /** 段階に対応するスレッド数。端末のコア数を上限にする（最低 1）。 */
    fun threadsFor(level: SpeedLevel, cores: Int): Int = minOf(table[level.ordinal], cores).coerceAtLeast(1)

    /**
     * 保存されているスレッド数に最も近い段階。距離が同じなら省電力側を選ぶ。
     * コア数で丸めた結果が同じ段階どうし（例: 4 コアで標準と速い）は、低いほうを返す。
     */
    fun nearestLevel(threads: Int, cores: Int): SpeedLevel =
        SpeedLevel.entries.minByOrNull { kotlin.math.abs(threadsFor(it, cores) - threads) } ?: SpeedLevel.NORMAL
}

/** 言語とスレッド数の設定（SharedPreferences）。 */
object AppSettings {
    private const val PREFS = "settings"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_THREADS = "threads"
    private const val KEY_LLM_MODEL = "llm_model"
    private const val KEY_LLM_THREADS = "llm_threads"
    private const val KEY_LIVE = "live_transcribe"
    private const val KEY_LIVE_THREADS = "live_threads"
    private const val KEY_SKIP_SILENCE = "skip_silence"
    private const val KEY_ARCHIVED_COURSES = "archived_courses"
    private const val KEY_AUTO_SUMMARY = "auto_summary"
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

    /** 録音しながら文字起こしするか（既定はオン）。 */
    fun liveTranscribe(context: Context): Boolean = prefs(context).getBoolean(KEY_LIVE, true)

    fun setLiveTranscribe(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_LIVE, on).apply()
    }

    /** 録音しながらの文字起こしのスレッド数（既定 2。発熱と電池を抑えるため少なめ）。 */
    fun liveThreads(context: Context): Int = prefs(context).getInt(KEY_LIVE_THREADS, 2).coerceIn(1, 8)

    fun setLiveThreads(context: Context, n: Int) {
        prefs(context).edit().putInt(KEY_LIVE_THREADS, n.coerceIn(1, 8)).apply()
    }

    /** 再生中に無音の区間を飛ばすか（既定はオフ）。 */
    fun skipSilence(context: Context): Boolean = prefs(context).getBoolean(KEY_SKIP_SILENCE, false)

    fun setSkipSilence(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SKIP_SILENCE, on).apply()
    }

    /** 一覧から「しまった」科目名の集合。 */
    fun archivedCourses(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ARCHIVED_COURSES, emptySet())?.toSet() ?: emptySet()

    /** 科目をしまう／元に戻す。 */
    fun setCourseArchived(context: Context, course: String, archived: Boolean) {
        val set = archivedCourses(context).toMutableSet()
        if (archived) set.add(course.trim()) else set.remove(course.trim())
        prefs(context).edit().putStringSet(KEY_ARCHIVED_COURSES, set).apply()
    }

    /** 充電中に、要約のない録音を自動で要約して名前を付けるか（既定はオフ）。 */
    fun autoSummary(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO_SUMMARY, false)

    fun setAutoSummary(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SUMMARY, on).apply()
    }

    /** 選んでいる要約モデル。 */
    fun llmModel(context: Context): LlmModel = LlmModels.byId(prefs(context).getString(KEY_LLM_MODEL, null))

    fun setLlmModel(context: Context, model: LlmModel) {
        prefs(context).edit().putString(KEY_LLM_MODEL, model.id).apply()
    }

    /** 要約モデルのスレッド数。未設定なら文字起こしと同じ。 */
    fun llmThreads(context: Context): Int {
        val v = prefs(context).getInt(KEY_LLM_THREADS, 0)
        return if (v in 1..8) v else threads(context)
    }

    fun setLlmThreads(context: Context, n: Int) {
        prefs(context).edit().putInt(KEY_LLM_THREADS, n.coerceIn(1, 8)).apply()
    }

    /** 速さの段階として見た今の設定（保存値に最も近い段階）。 */
    fun speedLevel(context: Context, kind: SpeedKind): SpeedLevel {
        val threads = when (kind) {
            SpeedKind.LIVE -> liveThreads(context)
            SpeedKind.TRANSCRIBE -> threads(context)
            SpeedKind.SUMMARY -> llmThreads(context)
        }
        val cores = Runtime.getRuntime().availableProcessors()
        // コア数が少ないと「標準」と「速い」が同じスレッド数になる。選んだ段階を覚えておき、数が合えばそれを出す
        val chosen = prefs(context).getString("speed_level_${kind.name}", null)
            ?.let { name -> SpeedLevel.entries.firstOrNull { it.name == name } }
        if (chosen != null && kind.threadsFor(chosen, cores) == threads) return chosen
        return kind.nearestLevel(threads, cores)
    }

    /** 速さの段階を、対応するスレッド数にして保存する（保存のキーは従来のまま）。 */
    fun setSpeedLevel(context: Context, kind: SpeedKind, level: SpeedLevel) {
        val n = kind.threadsFor(level, Runtime.getRuntime().availableProcessors())
        prefs(context).edit().putString("speed_level_${kind.name}", level.name).apply()
        when (kind) {
            SpeedKind.LIVE -> setLiveThreads(context, n)
            SpeedKind.TRANSCRIBE -> setThreads(context, n)
            SpeedKind.SUMMARY -> setLlmThreads(context, n)
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
