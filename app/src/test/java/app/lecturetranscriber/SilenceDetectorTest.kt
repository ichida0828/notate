package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SilenceDetectorTest {
    @get:Rule val tmp = TemporaryFolder()

    private val frame = SilenceDetector.frameSamples()

    @Test
    fun フレームは50msで800サンプル() {
        assertEquals(800, frame)
    }

    @Test
    fun rmsFrames_大きさに応じた値_端数のフレームは捨てる() {
        val loud = ShortArray(frame) { 16384 }         // 振幅 0.5 の直流 → RMS 0.5
        val quiet = ShortArray(frame)                   // 無音
        val rms = SilenceDetector.rmsFrames(loud + quiet + ShortArray(100), frame)
        assertEquals(2, rms.size)
        assertEquals(0.5f, rms[0], 1e-4f)
        assertEquals(0f, rms[1], 0f)
    }

    @Test
    fun threshold_20パーセンタイルの2倍と_マイナス50dBの大きいほう() {
        // ほとんどが 0.1 の録音: 20 パーセンタイル × 2 = 0.2
        assertEquals(0.2f, SilenceDetector.threshold(FloatArray(100) { 0.1f }), 1e-6f)
        // 全部が無音に近い録音: 下限（−50dBFS ≒ 0.00316）
        assertEquals(SilenceDetector.FLOOR_RMS, SilenceDetector.threshold(FloatArray(100) { 0.0001f }), 1e-9f)
        assertEquals(0.00316f, SilenceDetector.FLOOR_RMS, 1e-5f)
        assertEquals(SilenceDetector.FLOOR_RMS, SilenceDetector.threshold(FloatArray(0)), 1e-9f)
    }

    /** 1 フレーム 50ms。[seq] は (大きさ, フレーム数) の並び。 */
    private fun frames(vararg seq: Pair<Float, Int>): FloatArray =
        seq.flatMap { (v, n) -> List(n) { v } }.toFloatArray()

    @Test
    fun detect_1秒半以上の無音だけを拾い_前後に0点3秒の余白を残す() {
        // 声 1 秒(20) → 無音 3 秒(60) → 声 1 秒(20)。無音は 1000〜4000ms、余白を引いて 1300〜3700ms
        val rms = frames(0.1f to 20, 0.0f to 60, 0.1f to 20)
        val r = SilenceDetector.detect(rms, threshold = 0.01f)
        assertEquals(listOf(SilenceRange(1300, 3700)), r)
    }

    @Test
    fun detect_1秒半未満は無音としない_ちょうど1秒半は無音() {
        // 29 フレーム = 1450ms → 対象外。30 フレーム = 1500ms → 対象（余白を引いて 900ms）
        val short = SilenceDetector.detect(frames(0.1f to 5, 0f to 29, 0.1f to 5), threshold = 0.01f)
        assertTrue(short.isEmpty())
        val exact = SilenceDetector.detect(frames(0.1f to 5, 0f to 30, 0.1f to 5), threshold = 0.01f)
        assertEquals(listOf(SilenceRange(250 + 300, 250 + 1500 - 300)), exact)
    }

    @Test
    fun detect_先頭と末尾の無音も拾う_全部無音でも動く() {
        val r = SilenceDetector.detect(frames(0f to 40, 0.1f to 10, 0f to 40), threshold = 0.01f)
        assertEquals(listOf(SilenceRange(300, 1700), SilenceRange(2500 + 300, 4500 - 300)), r)
        val all = SilenceDetector.detect(FloatArray(100) { 0f }, threshold = 0.01f)
        assertEquals(listOf(SilenceRange(300, 4700)), all)
        assertTrue(SilenceDetector.detect(FloatArray(0)).isEmpty())
    }

    @Test
    fun detect_しきい値は録音ごとに決まる() {
        // 全体が静かな録音（背景 0.02 / 声 0.2）でも、背景の 2 倍より小さい所は無音になる
        val rms = frames(0.2f to 20, 0.02f to 60, 0.2f to 20)
        val th = SilenceDetector.threshold(rms)
        assertEquals(0.04f, th, 1e-6f)
        assertEquals(1, SilenceDetector.detect(rms, th).size)
    }

    @Test
    fun skipTarget_区間に入ったら終わりへ_外ならnull() {
        val ranges = listOf(SilenceRange(1000, 2000), SilenceRange(5000, 6000))
        assertNull(SilenceDetector.skipTarget(ranges, 999))
        assertEquals(2000L, SilenceDetector.skipTarget(ranges, 1000))
        assertEquals(2000L, SilenceDetector.skipTarget(ranges, 1999))
        assertNull(SilenceDetector.skipTarget(ranges, 2000))
        assertEquals(6000L, SilenceDetector.skipTarget(ranges, 5500))
        assertNull(SilenceDetector.skipTarget(ranges, 9000))
        assertNull(SilenceDetector.skipTarget(emptyList(), 0))
    }

    @Test
    fun json_往復する() {
        val r = listOf(SilenceRange(1, 2), SilenceRange(30, 400))
        assertEquals(r, SilenceDetector.decode(SilenceDetector.encode(r)))
        assertEquals(emptyList<SilenceRange>(), SilenceDetector.decode(SilenceDetector.encode(emptyList())))
        assertNull(SilenceDetector.decode("壊れている"))
        assertEquals(1100L, SilenceDetector.totalSkippedMs(listOf(SilenceRange(0, 100), SilenceRange(500, 1500))))
    }

    @Test
    fun WAVを少しずつ読んで無音区間を保存し_2回目は保存を読む() {
        // 声（440Hz 風の矩形波）2 秒 → 無音 4 秒 → 声 2 秒。
        val rate = AudioUtils.SAMPLE_RATE
        val pcm = ShortArray(rate * 8) { i ->
            val sec = i / rate
            if (sec in 2..5) 0 else (if ((i / 20) % 2 == 0) 12000 else -12000).toShort()
        }
        val dir = tmp.newFolder()
        File(dir, RecordingStore.AUDIO).writeBytes(AudioUtils.wavBytes(pcm))
        val first = SilenceStore.loadOrCompute(dir)
        // 無音は 2000〜6000ms。余白を引いて 2300〜5700ms 付近
        assertEquals(1, first.size)
        assertTrue(first[0].startMs in 2250..2350)
        assertTrue(first[0].endMs in 5650..5750)
        assertTrue(File(dir, SilenceStore.FILE).isFile)
        // 音声を消しても、保存済みの結果が返る
        File(dir, RecordingStore.AUDIO).delete()
        assertEquals(first, SilenceStore.loadOrCompute(dir))
        assertNotNull(SilenceStore.read(dir))
    }
}
