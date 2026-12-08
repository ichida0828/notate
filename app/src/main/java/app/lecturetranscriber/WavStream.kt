package app.lecturetranscriber

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 16kHz モノラル PCM16 の WAV を、必要な範囲だけ読む。全体をメモリに載せない。
 * 録音中のファイルは [live] で開く（長さをヘッダーやファイルサイズでなく、呼び出し側が渡す書き込み済みサンプル数で決める）。
 */
class WavStream private constructor(file: File, liveSamples: Long?) : Closeable {
    constructor(file: File) : this(file, null)

    private val raf = RandomAccessFile(file, "r")
    val info: WavInfo

    init {
        if (liveSamples != null) {
            // 書き込み途中の WAV は、ヘッダーのサイズ欄が古い。ファイルにある分を上限に、渡された数を使う
            val fileSamples = ((raf.length() - WavFormat.HEADER_SIZE) / 2).coerceAtLeast(0)
            info = WavInfo(
                WavFormat.HEADER_SIZE.toLong(), minOf(liveSamples.coerceAtLeast(0), fileSamples) * 2,
                AudioUtils.SAMPLE_RATE, 1, 16,
            )
        } else {
            val head = ByteArray(minOf(raf.length(), 4096L).toInt())
            raf.readFully(head)
            val parsed = WavFormat.parse(head, raf.length())
            if (parsed == null) {
                raf.close()
                error("WAV として読めません: ${file.name}")
            }
            if (parsed.channels != 1 || parsed.bitsPerSample != 16 || parsed.sampleRate != AudioUtils.SAMPLE_RATE) {
                raf.close()
                error("16kHz モノラル 16bit の WAV ではありません")
            }
            info = parsed
        }
    }

    companion object {
        /** 録音中の WAV を、先頭から [samples] サンプルまでの範囲で開く。 */
        fun live(file: File, samples: Long): WavStream = WavStream(file, samples)
    }

    val totalSamples: Long get() = info.totalSamples

    /** [start] から最大 [count] サンプルを PCM16 で返す（末尾を超える分は切り詰める）。 */
    fun readShorts(start: Long, count: Int): ShortArray {
        val s = start.coerceIn(0, totalSamples)
        val n = minOf(count.toLong(), totalSamples - s).toInt()
        if (n <= 0) return ShortArray(0)
        val bytes = ByteArray(n * 2)
        raf.seek(info.dataOffset + s * 2)
        raf.readFully(bytes)
        val out = ShortArray(n)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }

    fun readFloats(start: Long, count: Int): FloatArray = AudioUtils.pcm16ToFloat(readShorts(start, count))

    override fun close() = raf.close()
}
