package app.lecturetranscriber

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** WAV ファイルの中のデータ領域の位置と大きさ。 */
data class WavInfo(
    val dataOffset: Long,
    val dataLength: Long,
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
) {
    /** 1 チャンネルあたりのサンプル数（フレーム数）。 */
    val totalSamples: Long get() = dataLength / (channels * bitsPerSample / 8)
}

/** WAV ヘッダーの作成・解析・修復。Android に依存しない（JVM のユニットテスト対象）。 */
object WavFormat {
    const val HEADER_SIZE = 44

    /** 16bit モノラル PCM の 44 バイトヘッダーを作る。dataLen はデータ部のバイト数。 */
    fun header(dataLen: Long, sampleRate: Int = AudioUtils.SAMPLE_RATE): ByteArray {
        // RIFF のサイズ欄は 32bit 符号なし。4GB を超える分は書けないので切り詰める
        val len = dataLen.coerceIn(0L, 0xFFFFFFFFL - 36)
        val buf = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt((36 + len).toInt())
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(1) // モノラル
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(len.toInt())
        return buf.array()
    }

    /**
     * ファイル先頭のバイト列（最大数 KB）から WAV のデータ領域を調べる。
     * データ長がヘッダー上 0 か、ファイルより大きい（書き込み途中・中断）ときは、ファイルの残り全部をデータとみなす。
     * PCM 以外・壊れたヘッダーは null。
     */
    fun parse(head: ByteArray, fileLength: Long): WavInfo? {
        if (head.size < 12) return null
        if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12L
        var fmtFound = false
        var channels = 0
        var rate = 0
        var bits = 0
        while (pos + 8 <= head.size) {
            val p = pos.toInt()
            val id = String(head, p, 4, Charsets.US_ASCII)
            val size = bb.getInt(p + 4).toLong() and 0xFFFFFFFFL
            val body = pos + 8
            if (id == "fmt ") {
                if (body + 16 > head.size) return null
                val b = body.toInt()
                if (bb.getShort(b).toInt() != 1) return null
                channels = bb.getShort(b + 2).toInt()
                rate = bb.getInt(b + 4)
                bits = bb.getShort(b + 14).toInt()
                if (channels <= 0 || bits <= 0 || bits % 8 != 0) return null
                fmtFound = true
            } else if (id == "data") {
                if (!fmtFound) return null
                val avail = (fileLength - body).coerceAtLeast(0)
                var len = size
                if (len == 0L || len > avail) len = avail
                val align = (channels * bits / 8).toLong()
                len = len / align * align
                return WavInfo(body, len, rate, channels, bits)
            }
            pos = body + size + (size and 1L)
        }
        return null
    }

    /** ファイルサイズだけから、44 バイトヘッダーのデータ長を求める（端数の 1 バイトは捨てる）。 */
    fun dataLengthFromFileSize(fileLength: Long): Long =
        if (fileLength <= HEADER_SIZE) 0L else (fileLength - HEADER_SIZE) / 2 * 2

    /**
     * 録音が途中で途切れた WAV のヘッダーを、実際のファイルサイズに合わせて書き直す。
     * 戻り値は修復後のデータ長（バイト）。
     */
    fun repairHeader(file: File): Long {
        RandomAccessFile(file, "rw").use { raf ->
            val len = raf.length()
            val dataLen = dataLengthFromFileSize(len)
            if (len < HEADER_SIZE) raf.setLength(HEADER_SIZE.toLong())
            else if ((len - HEADER_SIZE) % 2 != 0L) raf.setLength(HEADER_SIZE + dataLen)
            raf.seek(0)
            raf.write(header(dataLen))
            raf.fd.sync()
            return dataLen
        }
    }
}
