package app.lecturetranscriber

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** 1 件の録音の文字起こしの状態。 */
data class JobState(
    val running: Boolean = false,
    val progress: LongProgress? = null,
    /** 今回の実行で追記された本文（再開時は先頭に既存の本文全体が入る）。 */
    val liveText: String = "",
    /** 完了（または中断）のまとめ。 */
    val summary: String? = null,
    val error: String? = null,
    /** 終わるたびに増える（一覧の更新用）。 */
    val finishedSeq: Int = 0,
)

/**
 * 文字起こしの実行を画面から切り離して持つ。プロセス全体の CoroutineScope で動かすので、
 * 画面を離れても処理は続き、戻ると状態（StateFlow）から進捗を見られる。同時に動かせるのは 1 本だけ。
 */
object TranscriptionJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val _states = MutableStateFlow<Map<String, JobState>>(emptyMap())
    val states: StateFlow<Map<String, JobState>> = _states.asStateFlow()

    @Volatile private var runningId: String? = null
    @Volatile private var cancelRequested = false

    fun isRunning(id: String): Boolean = runningId == id

    /** 何かが実行中か。 */
    fun anyRunning(): Boolean = runningId != null

    private fun update(id: String, f: (JobState) -> JobState) {
        _states.update { it + (id to f(it[id] ?: JobState())) }
    }

    /**
     * 文字起こしを始める。別の文字起こし・録音が動いているときは何もせず false を返す。
     * 言語は [AppSettings] の今の値、スレッド数は [threadsOverride] か [AppSettings] の今の値を使う。
     */
    fun start(context: Context, id: String, threadsOverride: Int? = null): Boolean {
        val app = context.applicationContext
        synchronized(lock) {
            val rec = RecordingState.state.value
            if (runningId != null || rec.recording || rec.liveRunning || LlmJobs.anyRunning() || DiarizeJobs.anyRunning()) return false
            runningId = id
            cancelRequested = false
        }
        update(id) { JobState(running = true, finishedSeq = it.finishedSeq) }
        val language = AppSettings.language(app)
        val threads = threadsOverride ?: AppSettings.threads(app)
        val dir = File(RecordingStore.root(app), id)
        scope.launch {
            try {
                val summary = LongTranscriber.run(
                    app, dir, language, threads,
                    cancelled = { cancelRequested },
                    onText = { t -> update(id) { it.copy(liveText = it.liveText + t) } },
                    onProgress = { p -> update(id) { it.copy(progress = p) } },
                )
                update(id) { it.copy(summary = summary) }
            } catch (e: Throwable) {
                update(id) {
                    it.copy(error = "文字起こしに失敗: ${e.message}（途中まで保存済みなら、もう一度押すと続きから再開します）")
                }
            } finally {
                update(id) { it.copy(running = false, finishedSeq = it.finishedSeq + 1) }
                synchronized(lock) { runningId = null }
                // 会議の録音で、最後まで文字起こしできていれば、続けて話者を区別する（中止・失敗のときは session が済みになっていない）
                DiarizeJobs.maybeAutoStart(app, id)
            }
        }
        return true
    }

    /** 中止を頼む。次のブロックの前で止まり、続きから再開できる。 */
    fun cancel(id: String) {
        if (runningId == id) cancelRequested = true
    }
}
