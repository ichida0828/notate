package app.lecturetranscriber

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 音声の変換まわりの純粋関数（JVM のユニットテスト対象）。 */
object AudioUtils {
    const val SAMPLE_RATE = 16000

    /** PCM16（リトルエンディアンのバイト列）を -1.0〜1.0 の float に変換する。 */
    fun pcm16ToFloat(pcm: ShortArray, length: Int = pcm.size): FloatArray {
        val out = FloatArray(length)
        for (i in 0 until length) out[i] = pcm[i] / 32768f
        return out
    }

    /** float を PCM16 に戻す（範囲外はクリップ）。 */
    fun floatToPcm16(samples: FloatArray): ShortArray =
        ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }

    /** インターリーブされた多チャンネルの float を平均してモノラルにする。 */
    fun downmixToMono(interleaved: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return interleaved
        val frames = interleaved.size / channels
        return FloatArray(frames) { f ->
            var sum = 0f
            for (c in 0 until channels) sum += interleaved[f * channels + c]
            sum / channels
        }
    }

    /** 線形補間によるリサンプリング。 */
    fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int = SAMPLE_RATE): FloatArray {
        require(srcRate > 0 && dstRate > 0) { "サンプルレートが不正です" }
        if (input.isEmpty()) return input
        if (srcRate == dstRate) return input
        val outLen = maxOf(1, (input.size.toLong() * dstRate / srcRate).toInt())
        val ratio = srcRate.toDouble() / dstRate
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx = pos.toInt()
            val frac = (pos - idx).toFloat()
            val a = input[minOf(idx, input.size - 1)]
            val b = input[minOf(idx + 1, input.size - 1)]
            out[i] = a + (b - a) * frac
        }
        return out
    }

    /** 16bit モノラル PCM の WAV ファイルのバイト列を作る（44 バイトのヘッダ付き）。 */
    fun wavBytes(pcm: ShortArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val dataLen = pcm.size * 2
        val buf = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataLen)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(1) // モノラル
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2) // byte rate
        buf.putShort(2) // block align
        buf.putShort(16) // bits per sample
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataLen)
        for (s in pcm) buf.putShort(s)
        return buf.array()
    }

    /** ミリ秒を mm:ss 形式にする。 */
    fun formatMmSs(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d".format(total / 60, total % 60)
    }
}
