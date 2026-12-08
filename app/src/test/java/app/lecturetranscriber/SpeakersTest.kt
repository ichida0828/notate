package app.lecturetranscriber

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpeakersTest {
    @get:Rule val tmp = TemporaryFolder()

    // ---- 区切りの作成 ----

    @Test
    fun turnsFromGrid_同じ番号が続く所をまとめ_無音は区切る() {
        // 250ms ごと: 0 0 0 -1 -1 -1 -1 -1 -1 1 1 → 0 は 0〜750ms、(1.5 秒の無音)、1 は 2250〜2750ms
        val labels = intArrayOf(0, 0, 0, -1, -1, -1, -1, -1, -1, 1, 1)
        val turns = Speakers.turnsFromGrid(labels, 250, 10_000, 20_000)
        assertEquals(listOf(SpeechTurn(10_000, 10_750, 0), SpeechTurn(12_250, 12_750, 1)), turns)
    }

    @Test
    fun turnsFromGrid_同じ番号の間の短い無音は埋める_番号が違えば埋めない() {
        // 0 0 -1 0 0（250ms の無音。同じ番号なので 1 つ）／ 0 -1 1（違う番号なので別）
        val a = Speakers.turnsFromGrid(intArrayOf(0, 0, -1, 0, 0), 250, 0, 99_999)
        assertEquals(listOf(SpeechTurn(0, 1250, 0)), a)
        val b = Speakers.turnsFromGrid(intArrayOf(0, -1, 1), 250, 0, 99_999)
        assertEquals(2, b.size)
    }

    @Test
    fun turnsFromGrid_番号が直接変わる所で区切る_区間の終わりを超えない() {
        val t = Speakers.turnsFromGrid(intArrayOf(0, 0, 1, 1, 1), 250, 1000, 2000)
        assertEquals(listOf(SpeechTurn(1000, 1500, 0), SpeechTurn(1500, 2000, 1)), t)
    }

    @Test
    fun embedRange_半秒未満は捨て_長い発話は先頭から10秒() {
        assertNull(Speakers.embedRange(SpeechTurn(0, 499, 0)))
        assertEquals(0L to 500L, Speakers.embedRange(SpeechTurn(0, 500, 0)))
        assertEquals(5_000L to 15_000L, Speakers.embedRange(SpeechTurn(5_000, 65_000, 0)))
    }

    // ---- 行への割り当て ----

    @Test
    fun assignLines_重なりが最も大きい話者() {
        // 行: 0〜10 秒 / 10〜20 秒 / 20〜30 秒
        val starts = listOf(0L, 10_000L, 20_000L)
        val turns = listOf(
            LabeledTurn(0, 7_000, 0), LabeledTurn(7_000, 10_000, 1),   // 行 0: 話者0 が 7 秒、話者1 が 3 秒
            LabeledTurn(10_000, 13_000, 0), LabeledTurn(13_000, 20_000, 1), // 行 1: 話者1
            LabeledTurn(20_000, 30_000, 1),
        )
        assertArrayEquals(intArrayOf(0, 1, 1), Speakers.assignLines(starts, 30_000, turns))
    }

    @Test
    fun assignLines_重なりが無い行は直前の話者_先頭は最初の話者() {
        val starts = listOf(0L, 10_000L, 20_000L, 30_000L)
        val turns = listOf(LabeledTurn(10_500, 15_000, 2), LabeledTurn(30_000, 31_000, 0))
        // 行 0 は重なり無し → 最初に見つかった話者 2。行 2（20〜30 秒）は重なり無し → 直前の 2
        assertArrayEquals(intArrayOf(2, 2, 2, 0), Speakers.assignLines(starts, 40_000, turns))
    }

    @Test
    fun assignLines_最後の行は録音の終わりまで_話者が無ければ0() {
        assertArrayEquals(intArrayOf(1), Speakers.assignLines(listOf(0L), 5_000, listOf(LabeledTurn(2_000, 4_000, 1))))
        assertArrayEquals(intArrayOf(0, 0), Speakers.assignLines(listOf(0L, 100L), 200, emptyList()))
        assertEquals(0, Speakers.assignLines(emptyList(), 100, emptyList()).size)
    }

    @Test
    fun assignLines_長い発話が行をまたいでも見つける() {
        // 長い発話（0〜100 秒）の途中の行でも、開始が遠い発話の重なりを拾う
        val starts = listOf(60_000L, 70_000L)
        val turns = listOf(LabeledTurn(0, 100_000, 3), LabeledTurn(61_000, 62_000, 1))
        assertArrayEquals(intArrayOf(3, 3), Speakers.assignLines(starts, 80_000, turns))
    }

    // ---- グループ分け ----

    @Test
    fun renumberByAppearance_先に出てきた順() {
        assertArrayEquals(intArrayOf(0, 1, 0, 2, 1, -1), Speakers.renumberByAppearance(intArrayOf(5, 3, 5, 9, 3, -1)))
    }

    @Test
    fun l2Normalize_長さが1になる() {
        val v = Speakers.l2Normalize(floatArrayOf(3f, 4f))
        assertEquals(0.6f, v[0], 1e-6f)
        assertEquals(0.8f, v[1], 1e-6f)
        assertArrayEquals(floatArrayOf(0f, 0f), Speakers.l2Normalize(floatArrayOf(0f, 0f)), 0f)
    }

    @Test
    fun subsampleIndices_等間隔で最大数まで() {
        assertArrayEquals(intArrayOf(0, 1, 2), Speakers.subsampleIndices(3, 5))
        val idx = Speakers.subsampleIndices(1000, 10)
        assertEquals(10, idx.size)
        assertEquals(0, idx.first())
        assertTrue(idx.last() < 1000)
        assertTrue(idx.toList().zipWithNext().all { (a, b) -> b > a })
    }

    /** x 軸に近いものと y 軸に近いものの 2 グループに分ける簡易版（本物の代わり）。しきい値と最大人数は記録する。 */
    private class FakeCluster {
        var lastThreshold = 0f
        var lastMax = 0
        var lastN = 0
        fun run(flat: FloatArray, n: Int, dim: Int, thr: Float, max: Int): IntArray {
            lastThreshold = thr; lastMax = max; lastN = n
            return IntArray(n) { if (flat[it * dim] > flat[it * dim + 1]) 7 else 3 }
        }
    }

    private fun emb(i: Int) = if (i % 2 == 0) floatArrayOf(1f, 0.1f) else floatArrayOf(0.1f, 1f)

    @Test
    fun cluster_全体で一度に分け_先に出てきた順の番号にする() {
        val fake = FakeCluster()
        val e = List(6) { emb(it) }.map { Speakers.l2Normalize(it) }
        val labels = Speakers.cluster(e, requested = 0, nativeCluster = fake::run)
        assertArrayEquals(intArrayOf(0, 1, 0, 1, 0, 1), labels)
        assertEquals(Speakers.AUTO_THRESHOLD, fake.lastThreshold, 0f)
        assertEquals(8, fake.lastMax)
    }

    @Test
    fun cluster_人数の指定があればしきい値を上げて人数を渡す() {
        val fake = FakeCluster()
        Speakers.cluster(List(4) { Speakers.l2Normalize(emb(it)) }, requested = 3, nativeCluster = fake::run)
        assertEquals(3, fake.lastMax)
        assertTrue(fake.lastThreshold > 1f)
    }

    @Test
    fun cluster_多いときは一部だけをまとめ_残りは近い中心へ() {
        val fake = FakeCluster()
        val e = List(50) { Speakers.l2Normalize(emb(it)) }
        val labels = Speakers.cluster(e, requested = 0, maxForCluster = 10, nativeCluster = fake::run)
        assertEquals(10, fake.lastN)
        assertEquals(50, labels.size)
        // 偶数番は同じ話者、奇数番は別の話者
        assertTrue(labels.indices.all { labels[it] == labels[it % 2] })
        assertTrue(labels[0] != labels[1])
        assertEquals(0, labels[0])
    }

    @Test
    fun cluster_空なら空() {
        assertEquals(0, Speakers.cluster(emptyList(), 0) { _, _, _, _, _ -> IntArray(0) }.size)
    }

    // ---- speakers.json と本文との対応 ----

    private fun data() = SpeakerData(
        lineStartsMs = listOf(0L, 5_000L, 9_000L), speakers = listOf(0, 1, 0), names = listOf("話者1", "田中"), requestedSpeakers = 3,
    )

    @Test
    fun json_往復する_壊れていたらnull() {
        val d = data()
        assertEquals(d, Speakers.decode(Speakers.encode(d)))
        assertNull(Speakers.decode("これはjsonではない"))
        assertNull(Speakers.decode("{}"))
    }

    @Test
    fun 保存と名前の付け替え() {
        val dir = tmp.newFolder()
        assertNull(Speakers.read(dir))
        Speakers.write(dir, data())
        assertEquals(data(), Speakers.read(dir))
        val r = Speakers.rename(dir, 0, "  佐藤 ")!!
        assertEquals("佐藤", r.nameOf(0))
        assertEquals("田中", Speakers.read(dir)!!.nameOf(1))
        // 空にすると既定名に戻る
        assertEquals("話者1", Speakers.rename(dir, 0, " ")!!.nameOf(0))
        assertNull(Speakers.rename(tmp.newFolder(), 0, "x"))
    }

    @Test
    fun speakersForLines_開始時刻が一致する行は保存値_ずれた行は直前() {
        val lines = listOf(TranscriptLine(0, "あ"), TranscriptLine(5_000, "い"), TranscriptLine(7_000, "う"), TranscriptLine(9_000, "え"))
        assertArrayEquals(intArrayOf(0, 1, 1, 0), Speakers.speakersForLines(lines, data()))
        assertNull(Speakers.speakersForLines(lines, null))
        assertNull(Speakers.speakersForLines(emptyList(), data()))
    }

    @Test
    fun labelLines_名前を行頭に付ける_話者情報が無ければそのまま() {
        val lines = listOf(TranscriptLine(0, "はじめます"), TranscriptLine(5_000, "お願いします"), TranscriptLine(9_000, ""))
        val out = Speakers.labelLines(lines, data())
        assertEquals("話者1: はじめます", out[0].text)
        assertEquals("田中: お願いします", out[1].text)
        assertEquals("", out[2].text) // 空の行には付けない
        assertEquals(lines, Speakers.labelLines(lines, null))
    }

    @Test
    fun 名前が足りない番号は既定名() {
        val d = SpeakerData(listOf(0L), listOf(2), emptyList())
        assertEquals("話者3", d.nameOf(2))
        assertEquals(3, d.count)
        assertNotNull(d.rename(2, "A").names)
    }

    @Test
    fun 要約と質問と書き出しに渡す本文に名前が入る() {
        val lines = listOf(TranscriptLine(0, "はじめます"), TranscriptLine(5_000, "お願いします"))
        val labeled = Speakers.labelLines(lines, data())
        assertEquals("話者1: はじめます\n田中: お願いします", TranscriptText.plain(labeled))
        val md = ExportFormat.plainText(labeled)
        assertTrue(md.startsWith("話者1: はじめます\n"))
    }
}
