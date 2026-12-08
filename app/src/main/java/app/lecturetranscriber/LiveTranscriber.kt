package app.lecturetranscriber

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File

/**
 * 録音しながらの文字起こし。録音サービスの中の別スレッドで動かす。
 * 書き込み済みの音声が 40 秒分たまるたびに、20〜40 秒の範囲の静かな所までを 1 ブロックとして文字起こしし、
 * transcript.txt に追記する。[LongTranscriber] と同じ形で記録するので、録音を止めたあとの残りはその続きとして処理できる。
 * 録音のスレッドは止めない。文字起こしが遅れても、たまった分を順に処理するだけ。
 */
class LiveTranscriber(
    private val context: Context,
    private val wavFile: File,
    private val transcript: File,
    private val language: String?,
    private val threads: Int,
    /** 書き込み済みのサンプル数（録音スレッドが更新する）。 */
    private val availableSamples: () -> Long,
    private val stopRequested: () -> Boolean,
    /** ブロックが終わるたびに呼ぶ: (どこまで済んだか[サンプル], transcript.txt のバイト数, 追記した本文)。 */
    private val onBlock: (end: Long, bytes: Long, text: String) -> Unit,
    private val onError: (String) -> Unit,
) {
    /** 録音の終わりか、エラーまで動く（重い処理。専用スレッドで呼ぶ）。[startSamples] は済んでいるところ。 */
    fun run(startSamples: Long = 0L) {
        // 録音の書き込みスレッドを邪魔しないよう、優先度を下げる（ネイティブのスレッドもこれを引き継ぐ）
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) } catch (_: Exception) {}
        val rate = AudioUtils.SAMPLE_RATE
        var start = startSamples
        val minAvail = BlockPlanner.LIVE_BLOCK_SAMPLES + BlockPlanner.LIVE_RADIUS
        try {
            while (!stopRequested()) {
                val avail = availableSamples()
                // 言語モデルが動いている間は譲る（たまった分はあとで処理する）。足りない間は待つ
                if (avail - start < minAvail || LlmJobs.anyRunning()) {
                    Thread.sleep(POLL_MS)
                    continue
                }
                var end = 0L
                var pcm: FloatArray? = null
                WavStream.live(wavFile, avail).use { wav ->
                    val e = BlockPlanner.liveBlockEnd(start, avail) { from, count -> wav.readShorts(from, count) }
                    if (e != null) {
                        end = e
                        pcm = wav.readFloats(start, (e - start).toInt())
                    }
                }
                val block = pcm ?: continue
                val out = Engine.runBlock(context, block, language, threads)
                val text = TranscriptFormat.lines(
                    TranscriptFormat.shift(SentenceSplitter.split(out.segments), start * 1000 / rate)
                )
                if (text.isNotEmpty()) LongTranscriber.appendSynced(transcript, text)
                onBlock(end, transcript.length(), text)
                Log.i("LiveTranscriber", "ブロック %.1f〜%.1f 秒: %.2f 秒で処理".format(start.toDouble() / rate, end.toDouble() / rate, out.transcribeSec))
                start = end
            }
        } catch (_: InterruptedException) {
            // 終了
        } catch (e: Throwable) {
            Log.w("LiveTranscriber", "失敗", e)
            onError("録音中の文字起こしを止めました: ${e.message ?: e.javaClass.simpleName}（録音は続きます。止めたあとに続きから処理できます）")
        }
    }

    private companion object {
        const val POLL_MS = 500L
    }
}
