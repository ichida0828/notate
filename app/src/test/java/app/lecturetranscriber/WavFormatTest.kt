package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavFormatTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun wavFile(samples: Int, headerDataLen: Long, extraBytes: Int = 0): File {
        val f = tmp.newFile()
        f.writeBytes(WavFormat.header(headerDataLen) + ByteArray(samples * 2 + extraBytes))
        return f
    }

    @Test
    fun header_は44バイトでparseできる() {
        val h = WavFormat.header(32000)
        assertEquals(44, h.size)
        val info = WavFormat.parse(h, 44 + 32000)!!
        assertEquals(44L, info.dataOffset)
        assertEquals(32000L, info.dataLength)
        assertEquals(16000, info.sampleRate)
        assertEquals(16000L, info.totalSamples)
    }

    @Test
    fun parse_データ長0やファイルより大きい値はファイル残り全部とみなす() {
        assertEquals(10000L, WavFormat.parse(WavFormat.header(0), 44 + 10000)!!.dataLength)
        assertEquals(10000L, WavFormat.parse(WavFormat.header(999999), 44 + 10000)!!.dataLength)
    }

    @Test
    fun parse_奇数バイトは切り捨てる() {
        assertEquals(10000L, WavFormat.parse(WavFormat.header(0), 44 + 10001)!!.dataLength)
    }

    @Test
    fun parse_LISTチャンクを飛ばしてdataを見つける() {
        val h = WavFormat.header(200)
        val list = ByteBuffer.allocate(8 + 4).order(ByteOrder.LITTLE_ENDIAN)
        list.put("LIST".toByteArray()); list.putInt(4); list.put("abcd".toByteArray())
        val bytes = h.copyOfRange(0, 36) + list.array() + h.copyOfRange(36, 44)
        val info = WavFormat.parse(bytes, bytes.size + 200L)!!
        assertEquals(56L, info.dataOffset)
        assertEquals(200L, info.dataLength)
    }

    @Test
    fun parse_壊れたものはnull() {
        assertNull(WavFormat.parse(ByteArray(5), 5))
        assertNull(WavFormat.parse(ByteArray(44), 44))
        val h = WavFormat.header(10)
        h[20] = 3 // PCM 以外
        assertNull(WavFormat.parse(h, 54))
    }

    @Test
    fun repairHeader_ヘッダーが0のままでもファイルサイズから直る() {
        val f = wavFile(samples = 16000, headerDataLen = 0)
        val len = WavFormat.repairHeader(f)
        assertEquals(32000L, len)
        val info = WavFormat.parse(f.readBytes().copyOf(44), f.length())!!
        assertEquals(32000L, info.dataLength)
        // RIFF のサイズ欄も 36 + データ長になっている
        val riff = ByteBuffer.wrap(f.readBytes(), 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(36 + 32000, riff)
    }

    @Test
    fun repairHeader_端数の1バイトは切り落とす() {
        val f = wavFile(samples = 100, headerDataLen = 0, extraBytes = 1)
        assertEquals(200L, WavFormat.repairHeader(f))
        assertEquals(244L, f.length())
    }

    @Test
    fun repairHeader_ヘッダー未満のファイルは空のWAVになる() {
        val f = tmp.newFile()
        f.writeBytes(ByteArray(10))
        assertEquals(0L, WavFormat.repairHeader(f))
        assertEquals(44L, f.length())
        assertNotNull(WavFormat.parse(f.readBytes(), f.length()))
    }

    @Test
    fun dataLengthFromFileSize() {
        assertEquals(0L, WavFormat.dataLengthFromFileSize(0))
        assertEquals(0L, WavFormat.dataLengthFromFileSize(44))
        assertEquals(2L, WavFormat.dataLengthFromFileSize(46))
        assertEquals(2L, WavFormat.dataLengthFromFileSize(47))
    }
}
