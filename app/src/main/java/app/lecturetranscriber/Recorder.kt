package app.lecturetranscriber

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/** AudioRecord で 16kHz モノラル PCM16 を録音する。 */
class Recorder {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private val chunks = ArrayList<ShortArray>()
    @Volatile private var totalSamples = 0L
    @Volatile var error: String? = null
        private set

    val elapsedSeconds: Double get() = totalSamples.toDouble() / AudioUtils.SAMPLE_RATE

    @SuppressLint("MissingPermission") // 呼び出し側で権限を確認済み
    fun start() {
        val minBuf = AudioRecord.getMinBufferSize(
            AudioUtils.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = maxOf(minBuf, AudioUtils.SAMPLE_RATE * 2)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, AudioUtils.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            error("録音を開始できませんでした")
        }
        record = rec
        chunks.clear()
        totalSamples = 0
        error = null
        running = true
        rec.startRecording()
        thread = Thread {
            val buf = ShortArray(AudioUtils.SAMPLE_RATE / 5)
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) {
                    synchronized(chunks) { chunks.add(buf.copyOf(n)) }
                    totalSamples += n
                } else if (n < 0) {
                    error = "録音中にエラーが起きました（コード $n）"
                    break
                }
            }
        }.also { it.start() }
    }

    /** 録音を止めて、録れた PCM16 を返す。 */
    fun stop(): ShortArray {
        running = false
        thread?.join()
        thread = null
        record?.let {
            try { it.stop() } catch (_: Exception) {}
            it.release()
        }
        record = null
        synchronized(chunks) {
            val out = ShortArray(chunks.sumOf { it.size })
            var pos = 0
            for (c in chunks) {
                System.arraycopy(c, 0, out, pos, c.size)
                pos += c.size
            }
            chunks.clear()
            return out
        }
    }
}
