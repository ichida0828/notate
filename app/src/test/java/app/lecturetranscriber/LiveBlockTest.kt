package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LiveBlockTest {
    private val rate = AudioUtils.SAMPLE_RATE

    @Test
    fun `40秒たまるまではブロックを切らない`() {
        val read = { _: Long, _: Int -> error("読まないはず") }
        assertNull(BlockPlanner.liveBlockEnd(0, 39L * rate, read = read))
        assertNull(BlockPlanner.liveBlockEnd(10L * rate, 49L * rate, read = read))
    }

    @Test
    fun `40秒たまったら20〜40秒の範囲の静かな所で切る`() {
        // 25 秒の位置だけ無音、ほかは一定の音
        val total = 40L * rate
        val quietAt = 25 * rate
        val read = { from: Long, count: Int ->
            ShortArray(count) { i ->
                val pos = from + i
                if (pos in quietAt - 1000..quietAt + 1000) 0 else 1000
            }
        }
        val end = BlockPlanner.liveBlockEnd(0, total, read = read)
        assertNotNull(end)
        assertTrue("end=$end", end!! in 20L * rate..40L * rate)
        assertTrue("end=$end", kotlin.math.abs(end - quietAt) <= 1000)
    }

    @Test
    fun `読む範囲は書き込み済みの範囲に収まる`() {
        val total = 45L * rate
        var maxRead = 0L
        val read = { from: Long, count: Int ->
            maxRead = maxOf(maxRead, from + count)
            ShortArray(count)
        }
        BlockPlanner.liveBlockEnd(5L * rate, total, read = read)
        assertTrue(maxRead <= total)
    }

    @Test
    fun `ブロックを順に切っても開始が進み続ける`() {
        var start = 0L
        val total = 5 * 60L * rate
        val flat = { _: Long, count: Int -> ShortArray(count) { 100 } }
        var n = 0
        while (true) {
            val end = BlockPlanner.liveBlockEnd(start, total, read = flat) ?: break
            assertTrue(end - start in 20L * rate..40L * rate)
            start = end
            n++
        }
        assertTrue(n in 7..15)
    }

    @Test
    fun `録音中の WAV はヘッダーの長さによらず渡したサンプル数まで読める`() {
        val f = File.createTempFile("live", ".wav")
        try {
            // ヘッダーは長さ 0 のまま、データだけ先に書き込まれている状態
            val samples = ShortArray(1000) { it.toShort() }
            val bytes = ByteArray(samples.size * 2)
            for (i in samples.indices) {
                bytes[i * 2] = samples[i].toInt().toByte()
                bytes[i * 2 + 1] = (samples[i].toInt() shr 8).toByte()
            }
            f.writeBytes(WavFormat.header(0) + bytes)
            WavStream.live(f, 600).use { wav ->
                assertEquals(600L, wav.totalSamples)
                val got = wav.readShorts(100, 50)
                assertEquals(50, got.size)
                assertEquals(100.toShort(), got[0])
                assertEquals(149.toShort(), got[49])
                // 渡した数を超える所は読まない
                assertEquals(10, wav.readShorts(590, 100).size)
            }
            // ファイルにある分より多く渡されても、ファイルの範囲に収める
            WavStream.live(f, 5000).use { assertEquals(1000L, it.totalSamples) }
        } finally {
            Files.deleteIfExists(f.toPath())
        }
    }
}
