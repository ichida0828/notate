package app.lecturetranscriber

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioUtilsTest {
    @Test
    fun pcm16ToFloat_範囲が正規化される() {
        val f = AudioUtils.pcm16ToFloat(shortArrayOf(0, 16384, -32768, 32767))
        assertEquals(0f, f[0], 1e-6f)
        assertEquals(0.5f, f[1], 1e-6f)
        assertEquals(-1f, f[2], 1e-6f)
        assertEquals(32767f / 32768f, f[3], 1e-6f)
    }

    @Test
    fun floatToPcm16_クリップされる() {
        val s = AudioUtils.floatToPcm16(floatArrayOf(2f, -2f, 0f))
        assertEquals(32767, s[0].toInt())
        assertEquals(-32767, s[1].toInt())
        assertEquals(0, s[2].toInt())
    }

    @Test
    fun resample_同じレートならそのまま() {
        val x = floatArrayOf(0f, 1f, 2f)
        assertArrayEquals(x, AudioUtils.resampleLinear(x, 16000, 16000), 0f)
    }

    @Test
    fun resample_ダウンサンプルで長さが比例する() {
        val x = FloatArray(48000) { it.toFloat() }
        val y = AudioUtils.resampleLinear(x, 48000, 16000)
        assertEquals(16000, y.size)
        // 3 倍間引き: out[i] は in[3i]
        assertEquals(0f, y[0], 1e-3f)
        assertEquals(300f, y[100], 1e-3f)
    }

    @Test
    fun resample_アップサンプルで線形補間される() {
        val y = AudioUtils.resampleLinear(floatArrayOf(0f, 1f, 2f, 3f), 8000, 16000)
        assertEquals(8, y.size)
        assertEquals(0.5f, y[1], 1e-5f)
        assertEquals(1f, y[2], 1e-5f)
    }

    @Test
    fun resample_空入力は空() {
        assertEquals(0, AudioUtils.resampleLinear(FloatArray(0), 44100).size)
    }

    @Test
    fun downmix_ステレオを平均する() {
        val m = AudioUtils.downmixToMono(floatArrayOf(1f, 0f, 0.5f, 0.5f), 2)
        assertArrayEquals(floatArrayOf(0.5f, 0.5f), m, 1e-6f)
    }

    @Test
    fun wavBytes_ヘッダが正しい() {
        val pcm = shortArrayOf(1, -2, 3)
        val b = AudioUtils.wavBytes(pcm, 16000)
        assertEquals(44 + 6, b.size)
        assertEquals("RIFF", String(b, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(b, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(b, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(b, 36, 4, Charsets.US_ASCII))
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + 6, bb.getInt(4))
        assertEquals(16, bb.getInt(16))
        assertEquals(1, bb.getShort(20).toInt()) // PCM
        assertEquals(1, bb.getShort(22).toInt()) // モノラル
        assertEquals(16000, bb.getInt(24))
        assertEquals(32000, bb.getInt(28))
        assertEquals(2, bb.getShort(32).toInt())
        assertEquals(16, bb.getShort(34).toInt())
        assertEquals(6, bb.getInt(40))
        assertEquals(1, bb.getShort(44).toInt())
        assertEquals(-2, bb.getShort(46).toInt())
        assertEquals(3, bb.getShort(48).toInt())
    }

    @Test
    fun formatMmSs() {
        assertEquals("00:00", AudioUtils.formatMmSs(0))
        assertEquals("01:05", AudioUtils.formatMmSs(65_400))
        assertTrue(AudioUtils.formatMmSs(-5).startsWith("00"))
    }
}
