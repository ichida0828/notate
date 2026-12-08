package app.lecturetranscriber

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** セッションを使い回して文字起こしと測定を行う。同時に 1 つだけ実行する前提。 */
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
    @Synchronized
    fun runBlock(context: Context, pcm: FloatArray, language: String?, threads: Int): BlockOutput {
        val (t, loadSec) = ensureOpen(context, threads)
        val start = SystemClock.elapsedRealtimeNanos()
        val segments = t.transcribe(pcm, language)
        val sec = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
        return BlockOutput(segments, loadSec, sec, t.backendName())
    }

    /** 重い処理。Dispatchers.Default などのバックグラウンドから呼ぶこと。 */
    @Synchronized
    fun run(context: Context, pcm: FloatArray, language: String?, threads: Int): BenchResult {
        val cpu = CpuInfo.read()
        val (t, loadSec) = ensureOpen(context, threads)

        val start = SystemClock.elapsedRealtimeNanos()
        val segments = t.transcribe(pcm, language)
        val transcribeSec = (SystemClock.elapsedRealtimeNanos() - start) / 1e9

        val result = BenchResult(
            device = BenchResult.deviceName(),
            abi = BenchResult.abi(),
            backend = t.backendName(),
            language = language ?: "auto",
            threads = threads,
            audioSec = pcm.size.toDouble() / AudioUtils.SAMPLE_RATE,
            loadSec = loadSec,
            transcribeSec = transcribeSec,
            vmHwmKb = BenchResult.readStatusKb("VmHWM"),
            vmRssKb = BenchResult.readStatusKb("VmRSS"),
            segments = segments,
            cpu = cpu.summary(),
            buildInfo = "v${BuildConfig.VERSION_NAME} / ${BuildConfig.GGML_ARM_ARCH}",
        )
        appendLog(context, result)
        return result
    }

    private fun appendLog(context: Context, r: BenchResult) {
        try {
            val ts = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
            val dir = context.getExternalFilesDir(null)
            File(dir, "bench.log").appendText(r.logLine(ts) + "\n")
            // 画面が作り直されても結果を失わないよう、本文も 1 回ごとにファイルへ残す
            val tdir = File(dir, "transcripts").apply { mkdirs() }
            File(tdir, ts.replace(":", "") + ".txt").writeText(r.fullText())
        } catch (_: Exception) {
            // ログの書き込み失敗で測定結果を失わないよう握りつぶす
        }
    }
}
