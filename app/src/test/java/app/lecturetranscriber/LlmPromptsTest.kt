package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmPromptsTest {
    private fun lines(n: Int, len: Int) = List(n) { TranscriptLine(it * 10_000L, "あ".repeat(len)) }

    @Test
    fun 要約用の本文は行頭の時刻を除く() {
        val parsed = TranscriptParser.parse("[00:00:05] 一行目\n[00:01:00] 二行目\n")
        assertEquals("一行目\n二行目", TranscriptText.plain(parsed))
        assertEquals("[00:00:05] 一行目\n[00:01:00] 二行目", TranscriptText.withTimes(parsed))
    }

    @Test
    fun 部分に分けて時刻の範囲を持つ() {
        val chunks = TranscriptText.chunk(lines(10, 10), maxChars = 35, totalEndMs = 120_000L)
        // 1 部分に 3 行（10+1+10+1+10 = 32 文字）
        assertEquals(listOf(3, 3, 3, 1), chunks.map { it.text.split("\n").size })
        assertEquals(0L, chunks[0].startMs)
        assertEquals(30_000L, chunks[0].endMs)
        assertEquals(30_000L, chunks[1].startMs)
        assertEquals(120_000L, chunks.last().endMs)
        assertEquals(100, chunks.sumOf { it.text.replace("\n", "").length })
    }

    @Test
    fun 長すぎる一行は文字数で切る() {
        val chunks = TranscriptText.chunk(listOf(TranscriptLine(5_000L, "あ".repeat(25))), maxChars = 10, totalEndMs = 9_000L)
        assertEquals(listOf(10, 10, 5), chunks.map { it.text.length })
        assertTrue(chunks.all { it.startMs == 5_000L })
    }

    @Test
    fun 空の本文は部分を作らない() {
        assertTrue(TranscriptText.chunk(emptyList(), 100, 0L).isEmpty())
    }

    @Test
    fun 部分あたりの文字数はトークン比から余裕を見て決める() {
        // 1 トークン = 2 文字、予算 1000 トークン → 2000 文字 × 0.85
        assertEquals(1700, TranscriptText.charsForBudget(1000, bodyTokens = 500, bodyChars = 1000))
        assertTrue(TranscriptText.charsForBudget(10, 0, 0) >= 500)
    }

    @Test
    fun 時刻の範囲の表記() {
        assertEquals("00:12:30〜00:20:05", TranscriptText.rangeLabel(750_000L, 1_205_000L))
    }

    @Test
    fun 要約の指示に決められた6つの見出しと禁止事項が入る() {
        val s = LlmPrompts.summarySystem(false, "")
        listOf(
            "## 概要", "## 要点", "## 重要な用語と説明", "## 強調されたこと・試験やテストに関わりそうなこと",
            "## 決まったこと・ToDo", "## 課題・締め切り・連絡事項", "本文に書かれていない事実は書かない",
        ).forEach { assertTrue(it, s.contains(it)) }
        assertFalse(s.contains("先生"))
    }

    @Test
    fun 話者ありのときだけSPEAKERSの指示が入る() {
        assertTrue(LlmPrompts.summarySystem(true, "").contains("話者名"))
        assertFalse(LlmPrompts.summarySystem(false, "").contains("話者名"))
        val range = "00:00:00〜00:01:00"
        assertTrue(LlmPrompts.noteMessages(true, "x", range, 1, 2, "")[0].content.contains("話者名"))
        assertFalse(LlmPrompts.noteMessages(false, "x", range, 1, 2, "")[0].content.contains("話者名"))
        assertTrue(LlmPrompts.summaryMessages(true, "x", "", false)[0].content.contains("話者名"))
        assertFalse(LlmPrompts.summaryMessages(false, "x", "", false)[0].content.contains("話者名"))
    }

    @Test
    fun 用語集は指示に足される() {
        val g = Glossary.promptSection(listOf(GlossaryEntry("微分", listOf("尾分"))))
        assertTrue(LlmPrompts.summarySystem(false, g).contains("この授業の用語（正しい表記）"))
        assertTrue(LlmPrompts.askSystem("本文", g, false).contains("尾分"))
    }

    @Test
    fun 質問の指示は時刻と要約の切り替えを含む() {
        assertTrue(LlmPrompts.askSystem("本文", "", false).contains("[hh:mm:ss]"))
        assertTrue(LlmPrompts.askSystem("要約", "", true).contains("要約"))
        assertTrue(LlmPrompts.askSystem("[00:00:01] x", "", false).endsWith("[00:00:01] x"))
    }

    @Test
    fun 文脈長はメモリの見積もりで下げる() {
        val gb = 1024L * 1024 * 1024
        // 見積もり = 文脈長 × 500KB
        val est = { n: Int -> n * 500_000L }
        assertEquals(16384, LlmEngine.pickCtx(12 * gb, est))   // 8.2GB ≤ 10.8GB
        assertEquals(12288, LlmEngine.pickCtx(8 * gb, est))    // 6.1GB ≤ 7.2GB、16384 は 8.2GB で超える
        assertEquals(8192, LlmEngine.pickCtx(4 * gb, est))     // どれも収まらなければ最小
    }

    @Test
    fun 見積もりが使えないときは総メモリで決める() {
        val gb = 1024L * 1024 * 1024
        assertEquals(16384, LlmEngine.pickCtx(8 * gb) { 0L })
        assertEquals(8192, LlmEngine.pickCtx(4 * gb) { 0L })
    }

    @Test
    fun モデル定義が仕様どおり() {
        assertEquals("Qwen3.5-4B-Q4_K_M.gguf", LlmModels.QWEN.fileName)
        assertEquals(2740937888L, LlmModels.QWEN.sizeBytes)
        assertEquals(730894624L, LlmModels.LFM.sizeBytes)
        assertEquals(LlmModels.QWEN, LlmModels.byId(null))
        assertEquals(LlmModels.LFM, LlmModels.byId("lfm2.5-1.2b-jp"))
        assertEquals("2.7GB", LlmModels.QWEN.sizeText())
        assertEquals("730MB", LlmModels.LFM.sizeText())
        assertTrue(LlmModels.ALL.all { it.sha256.length == 64 && it.url.startsWith("https://huggingface.co/") })
    }
}
