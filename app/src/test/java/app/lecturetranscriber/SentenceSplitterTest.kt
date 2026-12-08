package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceSplitterTest {
    private fun w(t: String, a: Long, b: Long) = Word(t, a, b)

    @Test
    fun 単語あり_文末記号で切る() {
        val seg = Segment("今日は晴れです。明日は雨です。", 0, 4000, listOf(w("今日は", 0, 500), w("晴れ", 500, 900), w("です。", 900, 1300), w("明日は", 1400, 1800), w("雨です。", 1800, 2400)))
        val out = SentenceSplitter.split(listOf(seg))
        assertEquals(listOf("今日は晴れです。", "明日は雨です。"), out.map { it.text })
        assertEquals(0L, out[0].t0Ms)
        assertEquals(1300L, out[0].t1Ms)
        assertEquals(1400L, out[1].t0Ms)
    }

    @Test
    fun 単語あり_無音で切る() {
        val seg = Segment("あいう", 0, 5000, listOf(w("あ", 0, 300), w("い", 300, 600), w("う", 1500, 1800)))
        val out = SentenceSplitter.split(listOf(seg))
        assertEquals(listOf("あい", "う"), out.map { it.text })
        assertEquals(1500L, out[1].t0Ms)
    }

    @Test
    fun 単語あり_無音が0点6秒未満なら切らない() {
        val seg = Segment("あい", 0, 5000, listOf(w("あ", 0, 300), w("い", 900, 1200)))
        assertEquals(listOf("あい"), SentenceSplitter.split(listOf(seg)).map { it.text })
    }

    @Test
    fun 単語あり_英語は区切り記号と空白を使う() {
        val seg = Segment("Hello world. It costs 3.5 yen", 0, 3000, listOf(w("▁Hello", 0, 300), w("▁world", 300, 700), w(".", 700, 750), w("▁It", 800, 900), w("▁costs", 900, 1200), w("▁3", 1200, 1400), w(".", 1400, 1420), w("5", 1420, 1500), w("▁yen", 1500, 1800)))
        val out = SentenceSplitter.split(listOf(seg))
        assertEquals(listOf("Hello world.", "It costs 3.5 yen"), out.map { it.text })
    }

    @Test
    fun 単語あり_閉じ括弧は同じ文に入る() {
        val seg = Segment("「はい。」次", 0, 3000, listOf(w("「はい。", 0, 500), w("」", 500, 600), w("次", 700, 900)))
        val out = SentenceSplitter.split(listOf(seg))
        assertEquals(listOf("「はい。」", "次"), out.map { it.text })
    }

    @Test
    fun 単語あり_長い文は読点で切る() {
        // 「あ」を 30 個 + 読点、さらに 60 個。80 文字を超えるので読点の後で切れる
        val words = ArrayList<Word>()
        var t = 0L
        repeat(30) { words.add(w("あ", t, t + 100)); t += 100 }
        words.add(w("、", t, t + 100)); t += 100
        repeat(60) { words.add(w("い", t, t + 100)); t += 100 }
        val out = SentenceSplitter.split(listOf(Segment("あ".repeat(30) + "、" + "い".repeat(60), 0, t, words)))
        assertEquals(2, out.size)
        assertEquals("あ".repeat(30) + "、", out[0].text)
        assertTrue(out.all { it.text.length <= SentenceSplitter.MAX_CHARS })
    }

    @Test
    fun 単語あり_読点が無ければ最も長い間で切る() {
        val words = ArrayList<Word>()
        var t = 0L
        repeat(50) { words.add(w("あ", t, t + 10)); t += 10 }
        t += 500 // 0.5 秒の間（0.7 秒未満なので自動では切れない）
        repeat(40) { words.add(w("い", t, t + 10)); t += 10 }
        val out = SentenceSplitter.split(listOf(Segment("あ".repeat(50) + "い".repeat(40), 0, t, words)))
        assertEquals(2, out.size)
        assertEquals("あ".repeat(50), out[0].text)
        assertEquals("い".repeat(40), out[1].text)
    }

    @Test
    fun 単語あり_20秒を超えそうなら切る() {
        val words = ArrayList<Word>()
        var t = 0L
        repeat(30) { words.add(w("あ", t, t + 900)); t += 1000 } // 30 秒、30 文字
        val out = SentenceSplitter.split(listOf(Segment("あ".repeat(30), 0, t, words)))
        assertTrue(out.size >= 2)
        assertTrue(out.all { it.t1Ms - it.t0Ms <= SentenceSplitter.MAX_MS })
    }

    @Test
    fun 単語あり_時刻なしの単語は文字数に比例して補う() {
        val seg = Segment("ああいいううううえ", 0, 1000, listOf(w("ああ", 0, 200), w("いい", -1, -1), w("うううう", -1, -1), w("え", 800, 1000)))
        val out = SentenceSplitter.split(listOf(seg))
        assertEquals(1, out.size)
        assertEquals("ああいいううううえ", out[0].text)
        // 補完後の時刻は単調に増える（先頭 0、末尾 1000）
        assertEquals(0L, out[0].t0Ms)
        assertEquals(1000L, out[0].t1Ms)
    }

    @Test
    fun 時刻なしの単語_先頭の文の開始は直前までの時刻から補う() {
        val seg = Segment("あ。い。", 1000, 2000, listOf(w("あ。", -1, -1), w("い。", -1, -1)))
        val out = SentenceSplitter.split(listOf(seg))
        assertEquals(2, out.size)
        assertEquals(1000L, out[0].t0Ms)
        assertEquals(1500L, out[1].t0Ms)
        assertEquals(2000L, out[1].t1Ms)
    }

    @Test
    fun 単語なし_文末記号で分けて時刻は文字数比例() {
        val seg = Segment("あいうえ。かきくけ。", 0, 10_000)
        val out = SentenceSplitter.split(listOf(seg))
        assertEquals(listOf("あいうえ。", "かきくけ。"), out.map { it.text })
        assertEquals(0L, out[0].t0Ms)
        assertEquals(5000L, out[0].t1Ms)
        assertEquals(5000L, out[1].t0Ms)
        assertEquals(10_000L, out[1].t1Ms)
    }

    @Test
    fun 単語なし_文末記号が無い長い文は上限で切る() {
        val text = "あ".repeat(70) + "、" + "い".repeat(60)
        val out = SentenceSplitter.split(listOf(Segment(text, 0, 10_000)))
        assertTrue(out.size >= 2)
        assertTrue(out.all { it.text.length <= SentenceSplitter.MAX_CHARS })
        assertEquals("あ".repeat(70) + "、", out[0].text)
        assertEquals(text, out.joinToString("") { it.text })
    }

    @Test
    fun 単語なし_長い時間は20秒を超えないよう切る() {
        val text = "あ".repeat(70)
        val out = SentenceSplitter.split(listOf(Segment(text, 0, 120_000)))
        assertTrue(out.size >= 6)
        assertTrue(out.all { it.t1Ms - it.t0Ms <= SentenceSplitter.MAX_MS + 100 })
        assertEquals(text, out.joinToString("") { it.text })
    }

    @Test
    fun 単語なし_小数点と英語のピリオド() {
        val out = SentenceSplitter.split(listOf(Segment("It is 3.5 yen. Next one.", 0, 2400)))
        assertEquals(listOf("It is 3.5 yen.", "Next one."), out.map { it.text })
    }

    @Test
    fun 空の文は捨て_前後の空白は除く() {
        val out = SentenceSplitter.split(listOf(Segment("  ", 0, 100), Segment(" あ。 。 ", 100, 600)))
        assertEquals(listOf("あ。", "。"), out.map { it.text })
    }

    @Test
    fun 単語が空白だけなら本文から分ける() {
        val out = SentenceSplitter.split(listOf(Segment("はい。", 0, 1000, listOf(w(" ", 0, 10)))))
        assertEquals(listOf("はい。"), out.map { it.text })
    }

    @Test
    fun 行にしても_transcriptの形式は変わらない() {
        val seg = Segment("あ。い。", 0, 3000, listOf(w("あ。", 0, 500), w("い。", 1000, 1500)))
        val text = TranscriptFormat.lines(TranscriptFormat.shift(SentenceSplitter.split(listOf(seg)), 300_000))
        assertEquals("[00:05:00] あ。\n[00:05:01] い。\n", text)
    }

    @Test
    fun shiftは単語の時刻もずらし_負の値はそのまま() {
        val out = TranscriptFormat.shift(listOf(Segment("a", 0, 100, listOf(Word("x", 10, 20), Word("y", -1, -1)))), 1000)
        assertEquals(1010L, out[0].words[0].t0Ms)
        assertEquals(-1L, out[0].words[1].t0Ms)
    }

    @Test
    fun JNIの戻り値を読む() {
        val raw = arrayOf("全体", "0", "1000", "2", "▁a", "0", "400", "b", "-1", "-1", "次", "1000", "2000", "0")
        val segs = SegmentParser.parse(raw)
        assertEquals(2, segs.size)
        assertEquals(2, segs[0].words.size)
        assertEquals("▁a", segs[0].words[0].text)
        assertEquals(-1L, segs[0].words[1].t0Ms)
        assertTrue(segs[1].words.isEmpty())
    }

    @Test
    fun 単語の文字が欠けていても本文はセグメントのtextと同じで句読点も残る() {
        val text = "講義を始めます。締め切りは第3章です。扱います。"
        // 単語側は文字が抜け、句読点も無い（実機の CTC 出力の例）
        val words = listOf(
            w("義を始めます", 0, 1500), w("め切りは", 1600, 2400), w("第3", 2400, 3000), w("です", 3000, 3400), w("ています", 3500, 4300),
        )
        val out = SentenceSplitter.split(listOf(Segment(text, 0, 4500, words)))
        assertEquals(listOf("講義を始めます。", "締め切りは第3章です。", "扱います。"), out.map { it.text })
        assertEquals(text, out.joinToString("") { it.text })
        assertTrue(out[1].t0Ms >= 1500 && out[1].t0Ms <= 2500)
        assertTrue(out[2].t0Ms >= 3300)
    }

    @Test
    fun 単語の文字列が全く合わなくても本文は変わらない() {
        val text = "あいうえお。かきくけこ。"
        val out = SentenceSplitter.split(listOf(Segment(text, 0, 2000, listOf(w("zzz", 0, 1000), w("yyy", 1000, 2000)))))
        assertEquals(text, out.joinToString("") { it.text })
        assertTrue(out.all { it.t0Ms in 0..2000 && it.t1Ms in it.t0Ms..2000 })
    }

    @Test
    fun 長すぎる入力でもDPを使わず動く() {
        val text = "あ".repeat(4500) + "。"
        val words = List(4500) { w("あ", it * 10L, it * 10L + 10) }
        val out = SentenceSplitter.split(listOf(Segment(text, 0, 45_000, words)))
        assertEquals(text, out.joinToString("") { it.text })
    }
}
