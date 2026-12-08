package app.lecturetranscriber

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** 1 件の録音の話者の区別の状態。 */
data class DiarizeState(
    val running: Boolean = false,
    /** 進み具合（0〜99）。まだ分からないときは null。 */
    val percent: Int? = null,
    val status: String = "",
    val error: String? = null,
    /** 終わった（成功・失敗・中止）たびに増える（画面が speakers.json を読み直す合図）。 */
    val finishedSeq: Int = 0,
    /** 直近の実行のまとめ（人数・処理時間）。 */
    val summary: String? = null,
)

private class DiarizeCancelled : Exception()

/**
 * 会議の録音の話者の区別。[TranscriptionJobs] や [LlmJobs] と同じ作りで、画面を離れても続く。
 * 区別するのは文字起こしが終わった録音で、同時に動かせるのは全体で 1 本だけ。文字起こし・言語モデルとは同時に動かさない。
 *
 * 方式: pyannote で発話の区切りを作る → 発話ごとに TitaNet で声の特徴を取る → 録音全体の特徴をまとめて一度にグループ分け。
 * 音声は約 6 分ずつ [WavStream] で読み、全体をメモリに載せない。
 */
object DiarizeJobs {
    private const val TAG = "DiarizeJobs"

    /** 1 回に読む音声の長さ（6 分。float で約 23MB）。 */
    private const val SLICE_SAMPLES = 6 * 60 * AudioUtils.SAMPLE_RATE

    /** 区切りの細かさ（センチ秒）。0.25 秒。 */
    private const val GRID_CS = 25

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val _states = MutableStateFlow<Map<String, DiarizeState>>(emptyMap())
    val states: StateFlow<Map<String, DiarizeState>> = _states.asStateFlow()

    @Volatile private var runningId: String? = null
    @Volatile private var cancelRequested = false

    fun isRunning(id: String): Boolean = runningId == id
    fun anyRunning(): Boolean = runningId != null

    private fun update(id: String, f: (DiarizeState) -> DiarizeState) {
        _states.update { it + (id to f(it[id] ?: DiarizeState())) }
    }

    fun cancel(id: String) {
        if (runningId == id) cancelRequested = true
    }

    /** モデルが入っていれば null、無ければ画面に出す案内。 */
    fun modelMissingMessage(context: Context): String? =
        if (DiarModels.allExist(context)) null else "話者の区別モデルを入れてください（設定の「話者の区別モデル」から）"

    /**
     * 会議の録音で、文字起こしが済んでいて、まだ区別していなければ自動で始める。
     * 種類が会議に変わったとき・文字起こしが終わったときに呼ぶ。モデルが無い・ほかの処理が動いているときは何もしない。
     */
    fun maybeAutoStart(context: Context, id: String) {
        val app = context.applicationContext
        try {
            val dir = File(RecordingStore.root(app), id)
            val info = SessionStore.read(dir) ?: return
            if (!info.isMeeting || !info.transcribed || !info.isFinished) return
            val t = File(dir, RecordingStore.TRANSCRIPT)
            if (!t.isFile || t.length() == 0L) return
            if (File(dir, Speakers.FILE).isFile) return
            if (!DiarModels.allExist(app)) return
            start(app, id)
        } catch (e: Throwable) {
            Log.w(TAG, "自動開始に失敗", e)
        }
    }

    /**
     * 話者の区別を始める。ほかの処理（文字起こし・要約・録音）が動いているときは何もせず false。
     * [requestedSpeakers] が 2 以上ならその人数に、0 なら自動で決める。
     */
    fun start(context: Context, id: String, requestedSpeakers: Int = 0): Boolean {
        val app = context.applicationContext
        synchronized(lock) {
            val rec = RecordingState.state.value
            if (runningId != null || TranscriptionJobs.anyRunning() || LlmJobs.anyRunning() || rec.recording || rec.liveRunning) return false
            runningId = id
            cancelRequested = false
        }
        update(id) { DiarizeState(running = true, status = "準備しています…", finishedSeq = it.finishedSeq) }
        val threads = AppSettings.threads(app)
        val dir = File(RecordingStore.root(app), id)
        scope.launch {
            var error: String? = null
            var summary: String? = null
            try {
                summary = run(app, id, dir, requestedSpeakers, threads)
            } catch (_: DiarizeCancelled) {
                error = "中止しました"
            } catch (e: Throwable) {
                Log.w(TAG, "失敗", e)
                error = "話者の区別に失敗: ${e.message ?: e.javaClass.simpleName}"
            }
            update(id) { it.copy(running = false, error = error, summary = summary ?: it.summary, percent = null, finishedSeq = it.finishedSeq + 1) }
            synchronized(lock) { runningId = null }
        }
        return true
    }

    private fun checkCancel() {
        if (cancelRequested) throw DiarizeCancelled()
    }

    private fun run(app: Context, id: String, dir: File, requested: Int, threads: Int): String {
        val info = SessionStore.read(dir) ?: error("session.json を読めません")
        val transcript = File(dir, RecordingStore.TRANSCRIPT)
        val lines = if (transcript.isFile) TranscriptParser.parse(transcript.readText()) else emptyList()
        if (lines.isEmpty()) error("文字起こしがありません")
        DiarModels.ALL.firstOrNull { !DiarModels.file(app, it).isFile }?.let {
            error("話者の区別モデルがありません（${it.fileName}）。設定から入れてください")
        }
        // ネイティブライブラリを読み込む前に命令セットの互換を確かめる（SIGILL 防止）
        CompatCheck.errorMessage(CpuInfo.read())?.let { error(it) }
        // メモリ節約のため、文字起こしと言語モデルは閉じておく
        Engine.close()
        LlmEngine.close()

        val segPath = DiarModels.file(app, DiarModels.SEGMENTATION).absolutePath
        val embPath = DiarModels.file(app, DiarModels.EMBEDDER).absolutePath
        val rate = AudioUtils.SAMPLE_RATE
        val t0 = SystemClock.elapsedRealtime()
        var segSec = 0.0
        var embSec = 0.0

        val turns = ArrayList<SpeechTurn>()          // 声の特徴を取れた発話
        val embeddings = ArrayList<FloatArray>()      // 同じ順の、長さ 1 にそろえた特徴
        var allTurns = 0

        return NativeDiarizer().use { nd ->
            update(id) { it.copy(status = "声の特徴モデルを読み込み中…") }
            nd.openEmbedder(embPath, threads)
            WavStream(File(dir, RecordingStore.AUDIO)).use { wav ->
                val total = wav.totalSamples
                if (total <= 0) error("録音が空です")
                var start = 0L
                val sliceCount = ((total + SLICE_SAMPLES - 1) / SLICE_SAMPLES).toInt()
                var sliceIndex = 0
                while (start < total) {
                    checkCancel()
                    val count = minOf(SLICE_SAMPLES.toLong(), total - start).toInt()
                    val pcm = wav.readFloats(start, count)
                    sliceIndex++
                    update(id) { it.copy(status = "話者を区別しています（$sliceIndex / $sliceCount）…", percent = (start * 100 / total).toInt().coerceIn(0, 99)) }

                    val sliceStartMs = start * 1000 / rate
                    val sliceEndMs = (start + count) * 1000 / rate
                    val s0 = SystemClock.elapsedRealtime()
                    val labels = nd.grid(pcm, sliceStartMs / 10, GRID_CS, segPath, threads)
                    segSec += (SystemClock.elapsedRealtime() - s0) / 1000.0
                    val sliceTurns = Speakers.turnsFromGrid(labels, GRID_CS * 10L, sliceStartMs, sliceEndMs)
                    allTurns += sliceTurns.size

                    val e0 = SystemClock.elapsedRealtime()
                    for ((ti, turn) in sliceTurns.withIndex()) {
                        checkCancel()
                        val (a, b) = Speakers.embedRange(turn) ?: continue
                        val from = (a * rate / 1000 - start).toInt().coerceIn(0, count)
                        val to = (b * rate / 1000 - start).toInt().coerceIn(from, count)
                        if (to - from < rate / 2) continue
                        val emb = nd.embed(pcm.copyOfRange(from, to)) ?: continue
                        turns.add(turn)
                        embeddings.add(Speakers.l2Normalize(emb))
                        if (ti % 8 == 0) {
                            val frac = (start + count.toLong() * (ti + 1) / sliceTurns.size) * 100 / total
                            update(id) { it.copy(percent = frac.toInt().coerceIn(0, 99)) }
                        }
                    }
                    embSec += (SystemClock.elapsedRealtime() - e0) / 1000.0
                    start += count
                }
            }

            if (embeddings.isEmpty()) error("話している区間を見つけられませんでした")
            checkCancel()
            update(id) { it.copy(status = "話者をまとめています（${embeddings.size} 件の発話）…", percent = 99) }
            val c0 = SystemClock.elapsedRealtime()
            val labels = Speakers.cluster(embeddings, requested) { flat, n, dim, thr, max -> nd.cluster(flat, n, dim, thr, max) }
            val clusterSec = (SystemClock.elapsedRealtime() - c0) / 1000.0

            val labeled = turns.mapIndexed { i, t -> LabeledTurn(t.startMs, t.endMs, labels[i]) }
            val endMs = (info.durationSec * 1000).toLong()
            val assigned = Speakers.assignLines(lines.map { it.startMs }, endMs, labeled)
            val count = (assigned.maxOrNull() ?: 0) + 1
            Speakers.write(
                dir,
                SpeakerData(
                    lineStartsMs = lines.map { it.startMs },
                    speakers = assigned.toList(),
                    names = List(count) { Speakers.defaultName(it) },
                    requestedSpeakers = if (requested >= 2) requested else 0,
                ),
            )
            val totalSec = (SystemClock.elapsedRealtime() - t0) / 1000.0
            val audioSec = info.durationSec
            val msg = "話者 %d 人（発話 %d 件のうち %d 件で声を比較）。音声 %s を %.0f 秒で処理（区切り %.0f 秒・声の特徴 %.0f 秒・まとめ %.1f 秒）".format(
                count, allTurns, embeddings.size, TranscriptFormat.formatDuration(audioSec), totalSec, segSec, embSec, clusterSec,
            )
            Log.i(TAG, msg)
            msg
        }
    }
}
