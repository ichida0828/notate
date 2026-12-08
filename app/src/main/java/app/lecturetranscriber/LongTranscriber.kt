package app.lecturetranscriber

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/** 長い録音の進捗。 */
data class LongProgress(
    val doneSec: Double,
    val totalSec: Double,
    /** 今回の実行での処理速度（音声秒 ÷ 経過秒）。まだ測れないときは 0。 */
    val speedX: Double,
    val blockIndex: Int,
)

/**
 * 録音フォルダの WAV を約 5 分のブロックに切りながら文字起こしする。
 * ブロックが終わるたびに transcript.txt と session.json を更新するので、
 * 途中で落ちても次回は続きのブロックから再開できる。
 */
object LongTranscriber {
    /**
     * 重い処理。バックグラウンドから呼ぶこと。
     * [onText] は transcript.txt に追記した分（再開時は最初に既存の本文全体）を受け取る。
     * [cancelled] が true を返したら、次のブロックの前で終了する（続きから再開できる）。
     * 返り値は完了のまとめ文。
     */
    fun run(
        context: Context,
        dir: File,
        language: String?,
        threads: Int,
        cancelled: () -> Boolean,
        onText: (String) -> Unit,
        onProgress: (LongProgress) -> Unit,
    ): String {
        var info = SessionStore.read(dir) ?: error("session.json を読めません")
        if (!info.isFinished) error("この録音はまだ終わっていません")
        val transcript = File(dir, RecordingStore.TRANSCRIPT)

        WavStream(File(dir, RecordingStore.AUDIO)).use { wav ->
            val total = wav.totalSamples
            if (total <= 0) error("録音が空です")
            val rate = AudioUtils.SAMPLE_RATE

            // 前回の続きから。最後まで済んでいる録音は最初からやり直す
            var start = if (info.transcribed) 0L else info.transcribedSamples.coerceIn(0, total)
            val keepBytes = if (start == 0L) 0L else info.transcriptBytes
            truncate(transcript, keepBytes)
            if (start == 0L) {
                // 最初からやり直すので、前の話者の区別も消す（終わったあと、会議なら自動でやり直す）
                Speakers.delete(dir)
                info = SessionStore.update(dir) { it.copy(transcribedSamples = 0, transcriptBytes = 0, transcribed = false) } ?: info
            }
            // 録音中の文字起こしが最後まで済ませていた場合は、ここで済みにする
            if (start >= total && !info.transcribed) {
                info = SessionStore.update(dir) { it.copy(transcribed = true) } ?: info
            }
            if (transcript.isFile && transcript.length() > 0) onText(transcript.readText())

            val runStartSamples = start
            val t0 = SystemClock.elapsedRealtimeNanos()
            var blockIndex = 0
            var loadSec = 0.0
            while (start < total) {
                if (cancelled()) return "中断しました（%s まで済み。続きから再開できます）".format(TranscriptFormat.formatDuration(start.toDouble() / rate))
                val end = BlockPlanner.nextBlockEnd(start, total) { from, count -> wav.readShorts(from, count) }
                val pcm = wav.readFloats(start, (end - start).toInt())
                val out = Engine.runBlock(context, pcm, language, threads)
                loadSec += out.loadSec
                // 単語の情報が埋まっているかの確認用（logcat のタグ LongTranscriber）
                val wordCount = out.segments.sumOf { it.words.size }
                val untimed = out.segments.sumOf { seg -> seg.words.count { it.t0Ms < 0 || it.t1Ms < 0 } }
                Log.i("LongTranscriber", "ブロック: セグメント %d / 単語 %d（時刻なし %d）".format(out.segments.size, wordCount, untimed))

                val text = TranscriptFormat.lines(TranscriptFormat.shift(SentenceSplitter.split(out.segments), start * 1000 / rate))
                appendSynced(transcript, text)
                // 通知のボタンなどが科目・種類を書いているかもしれないので、読み直してから進み具合だけ変える
                val bytes = transcript.length()
                info = SessionStore.update(dir) {
                    it.copy(transcribedSamples = end, transcriptBytes = bytes, transcribed = end >= total)
                } ?: info

                start = end
                blockIndex++
                if (text.isNotEmpty()) onText(text)
                val elapsed = (SystemClock.elapsedRealtimeNanos() - t0) / 1e9 - loadSec
                val speed = if (elapsed > 0) (end - runStartSamples).toDouble() / rate / elapsed else 0.0
                onProgress(LongProgress(end.toDouble() / rate, total.toDouble() / rate, speed, blockIndex))
            }
            val elapsed = (SystemClock.elapsedRealtimeNanos() - t0) / 1e9
            val audioSec = (total - runStartSamples).toDouble() / rate
            return "完了: 音声 %s を %.0f 秒で処理（%.1f倍速、モデル読み込み %.1f 秒を含む）／ピークメモリ %d MB".format(
                TranscriptFormat.formatDuration(audioSec), elapsed, if (elapsed > 0) audioSec / elapsed else 0.0, loadSec,
                BenchResult.readStatusKb("VmHWM") / 1024,
            )
        }
    }

    private fun truncate(file: File, bytes: Long) {
        if (!file.isFile) return
        if (file.length() > bytes) RandomAccessFile(file, "rw").use { it.setLength(bytes) }
    }

    /** 録音中の文字起こし（[LiveTranscriber]）からも使う。 */
    internal fun appendSynced(file: File, text: String) {
        FileOutputStream(file, true).use {
            it.write(text.toByteArray(Charsets.UTF_8))
            it.fd.sync()
        }
    }
}
