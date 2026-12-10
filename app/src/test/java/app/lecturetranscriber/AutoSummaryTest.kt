package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AutoSummaryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun cand(id: String, startedAt: Long, transcribed: Boolean = true, summary: Boolean = false) =
        AutoSummaryCandidate(id, SessionInfo(startedAt, state = "finished", transcribed = transcribed), summary)

    // ---- 対象選び

    @Test
    fun 対象選び_要約の無い録音のうち一番新しいもの() {
        val list = listOf(cand("a", 1), cand("b", 3), cand("c", 2))
        assertEquals("b", AutoSummaryPlanner.pickNext(list, emptyMap()))
    }

    @Test
    fun 対象選び_文字起こし前と要約済みは除く() {
        val list = listOf(
            cand("new-untranscribed", 9, transcribed = false),
            cand("new-summarized", 8, summary = true),
            cand("target", 5),
        )
        assertEquals("target", AutoSummaryPlanner.pickNext(list, emptyMap()))
    }

    @Test
    fun 対象選び_失敗3回で外し_2回ならまだ対象() {
        val list = listOf(cand("a", 2), cand("b", 1))
        assertEquals("a", AutoSummaryPlanner.pickNext(list, mapOf("a" to 2)))
        assertEquals("b", AutoSummaryPlanner.pickNext(list, mapOf("a" to 3)))
        assertNull(AutoSummaryPlanner.pickNext(list, mapOf("a" to 3, "b" to 5)))
    }

    @Test
    fun 対象選び_対象が無ければnull() {
        assertNull(AutoSummaryPlanner.pickNext(emptyList(), emptyMap()))
        assertNull(AutoSummaryPlanner.pickNext(listOf(cand("a", 1, summary = true)), emptyMap()))
    }

    @Test
    fun 失敗回数_ファイルに数えて消せる() {
        val dir = tmp.newFolder()
        assertEquals(0, AutoSummaryFailures.read(dir))
        AutoSummaryFailures.increment(dir)
        AutoSummaryFailures.increment(dir)
        assertEquals(2, AutoSummaryFailures.read(dir))
        AutoSummaryFailures.clear(dir)
        assertEquals(0, AutoSummaryFailures.read(dir))
        File(dir, AutoSummaryFailures.FILE).writeText("壊れた")
        assertEquals(0, AutoSummaryFailures.read(dir))
    }

    // ---- 名前の整形

    @Test
    fun 名前の整形_1行目だけ取り記号と引用符を除く() {
        assertEquals("回帰分析の前提条件と残差", LlmPrompts.cleanTitle("回帰分析の前提条件と残差"))
        assertEquals("回帰分析の前提条件と残差", LlmPrompts.cleanTitle("「回帰分析の前提条件と残差」\n補足の説明です"))
        assertEquals("回帰分析", LlmPrompts.cleanTitle("\n  『回帰分析』  \n"))
        assertEquals("回帰分析", LlmPrompts.cleanTitle("題名：回帰分析"))
        assertEquals("回帰分析", LlmPrompts.cleanTitle("タイトル: 「回帰分析」"))
        assertEquals("回帰分析", LlmPrompts.cleanTitle("\"回帰分析\""))
    }

    @Test
    fun 名前の整形_30字で切り_空なら空() {
        val long = "あ".repeat(50)
        assertEquals(30, LlmPrompts.cleanTitle(long).length)
        assertEquals("", LlmPrompts.cleanTitle(""))
        assertEquals("", LlmPrompts.cleanTitle("  \n \n"))
        assertEquals("", LlmPrompts.cleanTitle("「」"))
        assertEquals("", LlmPrompts.cleanTitle("題名："))
    }

    // ---- titleAuto

    @Test
    fun titleAuto_jsonで往復し_古いjsonはfalse() {
        val s = SessionInfo(5, state = "finished", title = "回帰分析", titleAuto = true)
        assertEquals(s, SessionJson.decode(SessionJson.encode(s)))
        assertFalse(SessionJson.decode("""{"startedAtMs": 5, "title": "x"}""")!!.titleAuto)
    }

    @Test
    fun 自動の名前_空かtitleAutoのときだけ上書き() {
        // 空 → 付ける
        val a = SessionInfo(1).withAutoTitle("  回帰分析  ")
        assertEquals("回帰分析", a.title)
        assertTrue(a.titleAuto)
        // 前回も AI の名前 → 上書き
        val b = a.withAutoTitle("残差の診断")
        assertEquals("残差の診断", b.title)
        assertTrue(b.titleAuto)
        // ユーザーが付けた名前 → 変えない
        val c = SessionInfo(1, title = "第3回 統計").withAutoTitle("回帰分析")
        assertEquals("第3回 統計", c.title)
        assertFalse(c.titleAuto)
        // 空の名前は何もしない
        assertEquals(b, b.withAutoTitle("  "))
    }

    @Test
    fun ユーザーの改名でtitleAutoはfalse_科目だけの変更では保つ() {
        val dir = tmp.newFolder()
        SessionStore.write(dir, SessionInfo(1, state = "finished", title = "AIの名前", titleAuto = true))
        RecordingStore.updateMeta(dir, "AIの名前", "統計")
        assertTrue(SessionStore.read(dir)!!.titleAuto)
        RecordingStore.updateMeta(dir, "自分の名前", "統計")
        val s = SessionStore.read(dir)!!
        assertEquals("自分の名前", s.title)
        assertFalse(s.titleAuto)
        // 自分の名前は、そのあと自動では上書きされない
        assertEquals("自分の名前", s.withAutoTitle("別の名前").title)
    }

    @Test
    fun writeKeepingMeta_titleAutoも残す() {
        val dir = tmp.newFolder()
        SessionStore.write(dir, SessionInfo(1, title = "AI", titleAuto = true))
        SessionStore.writeKeepingMeta(dir, SessionInfo(1, durationSec = 5.0))
        val s = SessionStore.read(dir)!!
        assertEquals("AI", s.title)
        assertTrue(s.titleAuto)
        assertEquals(5.0, s.durationSec, 0.0)
    }

    // ---- メモのキャッシュ

    private fun key(text: String, model: String = "m", index: Int = 1, total: Int = 3) =
        SummaryNotesCache.chunkKey(model, false, "", "00:00:00〜00:10:00", index, total, text)

    @Test
    fun メモのキャッシュ_往復し壊れていれば空() {
        val e = listOf(SummaryNotesCache.Entry("k1", "メモ1"), SummaryNotesCache.Entry("k2", "メモ2\n- 要点"))
        assertEquals(e, SummaryNotesCache.decode(SummaryNotesCache.encode(e)))
        assertTrue(SummaryNotesCache.decode("{壊れた").isEmpty())
        assertTrue(SummaryNotesCache.decode("{}").isEmpty())
    }

    @Test
    fun メモのキャッシュ_鍵が合うときだけ使う() {
        val k = key("本文A")
        val entries = listOf(SummaryNotesCache.Entry(k, "メモA"))
        assertEquals("メモA", SummaryNotesCache.lookup(entries, 0, k))
        // 本文・モデル・分け方（何番目／全部でいくつ）が変われば無効
        assertNull(SummaryNotesCache.lookup(entries, 0, key("本文B")))
        assertNull(SummaryNotesCache.lookup(entries, 0, key("本文A", model = "other")))
        assertNull(SummaryNotesCache.lookup(entries, 0, key("本文A", total = 4)))
        assertNull(SummaryNotesCache.lookup(entries, 0, key("本文A", index = 2)))
        // 範囲外・空のメモは使わない
        assertNull(SummaryNotesCache.lookup(entries, 1, k))
        assertNull(SummaryNotesCache.lookup(listOf(SummaryNotesCache.Entry(k, "  ")), 0, k))
    }

    @Test
    fun メモの鍵_話者の有無と用語集でも変わる() {
        val base = SummaryNotesCache.chunkKey("m", false, "", "r", 1, 2, "t")
        assertEquals(base, SummaryNotesCache.chunkKey("m", false, "", "r", 1, 2, "t"))
        assertFalse(base == SummaryNotesCache.chunkKey("m", true, "", "r", 1, 2, "t"))
        assertFalse(base == SummaryNotesCache.chunkKey("m", false, "用語", "r", 1, 2, "t"))
    }
}
