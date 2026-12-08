package app.lecturetranscriber

import android.content.Context
import android.os.SystemClock

/** セッションを使い回して文字起こしを行う。同時に 1 つだけ実行する前提。 */
object Engine {
    private var transcriber: NativeTranscriber? = null
    private var openedThreads = 0

    /** 1 ブロック分の結果。 */
    class BlockOutput(val segments: List<Segment>, val loadSec: Double, val transcribeSec: Double, val backend: String)

    /** モデルを開く（開いていれば使い回す）。返り値は (文字起こし器, 今回の読み込み秒)。 */
    private fun ensureOpen(context: Context, threads: Int): Pair<NativeTranscriber, Double> {
        val model = ModelStore.modelFile(context)
        if (!model.exists()) error("モデルがありません: ${model.absolutePath}")
        // ネイティブライブラリ（NativeTranscriber）を読み込む前に命令セットの互換を確かめる（SIGILL 防止）
        CompatCheck.errorMessage(CpuInfo.read())?.let { error(it) }

        var loadSec = 0.0
        var t = transcriber
        if (t != null && openedThreads != threads) {
            // スレッド数は open 時に固定されるため、変更されたら開き直す
            t.close()
            t = null
            transcriber = null
        }
        if (t == null) {
            val start = SystemClock.elapsedRealtimeNanos()
            val n = NativeTranscriber()
            n.open(model.absolutePath, threads)
            loadSec = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
            transcriber = n
            openedThreads = threads
            t = n
        }
        return t to loadSec
    }

    /** 長い録音のブロック用。測定ログは書かず、セグメントだけ返す。 */
    fun runBlock(context: Context, pcm: FloatArray, language: String?, threads: Int): BlockOutput {
        // 言語モデルとはメモリ節約のため同時に開かない（先に閉じる。ロックの入れ子を避けるため同期の外で）
        LlmEngine.close()
        return runBlockLocked(context, pcm, language, threads)
    }

    /** 開いている文字起こしモデルを閉じる（言語モデルを開く前に呼ぶ）。 */
    @Synchronized
    fun close() {
        transcriber?.close()
        transcriber = null
        openedThreads = 0
    }

    @Synchronized
    private fun runBlockLocked(context: Context, pcm: FloatArray, language: String?, threads: Int): BlockOutput {
        val (t, loadSec) = ensureOpen(context, threads)
        val start = SystemClock.elapsedRealtimeNanos()
        val segments = t.transcribe(pcm, language)
        val sec = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
        return BlockOutput(segments, loadSec, sec, t.backendName())
    }
}
