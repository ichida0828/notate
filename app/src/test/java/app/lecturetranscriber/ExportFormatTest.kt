package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportFormatTest {
    private val lines = listOf(
        TranscriptLine(0, "はじめに"),
        TranscriptLine(65_000, "本題です"),
        TranscriptLine(125_000, "まとめ"),
    )

    private fun md(
        summary: String? = "要点です",
        bookmarks: List<Long> = listOf(70_000L),
        photos: List<PhotoEntry> = listOf(PhotoEntry("1.jpg", 66.0), PhotoEntry("2.jpg", null)),
        links: Boolean = false,
        course: String = "情報理論",
        lines: List<TranscriptLine> = this.lines,
    ) = ExportFormat.markdown("第3回", course, "2026-12-08 10:00", "1:30:00", summary, lines, bookmarks, photos, links)

    @Test
    fun `タイトル・科目・日時・長さが入る`() {
        val t = md()
        assertTrue(t.startsWith("# 第3回\n"))
        assertTrue(t.contains("- 科目: 情報理論\n"))
        assertTrue(t.contains("- 日時: 2026-12-08 10:00\n"))
        assertTrue(t.contains("- 長さ: 1:30:00\n"))
    }

    @Test
    fun `科目が空なら科目の行を出さない`() {
        assertFalse(md(course = "").contains("科目"))
    }

    @Test
    fun `要約があれば本文の前に入り、無ければ見出しごと出さない`() {
        val t = md()
        assertTrue(t.indexOf("## 要約") in 0 until t.indexOf("## 文字起こし"))
        assertTrue(t.contains("要点です"))
        assertFalse(md(summary = null).contains("## 要約"))
        assertFalse(md(summary = "  \n").contains("## 要約"))
    }

    @Test
    fun `本文は時刻つきで、ブックマークと写真が時刻の位置に入る`() {
        val t = md()
        val iLine1 = t.indexOf("**00:01:05** 本題です")
        val iPhoto = t.indexOf("📷 00:01:06")
        val iMark = t.indexOf("> ★ 00:01:10")
        assertTrue(t.contains("**00:00:00** はじめに"))
        assertTrue(iPhoto in 0 until iMark)
        assertTrue(iMark in 0 until iLine1)
        assertTrue(t.indexOf("**00:00:00**") < iPhoto)
        assertTrue(t.contains("**00:02:05** まとめ"))
    }

    @Test
    fun `ブックマークの一覧が末尾に入る`() {
        val t = md()
        assertTrue(t.contains("## ブックマーク\n\n- ★ 00:01:10\n"))
        assertFalse(md(bookmarks = emptyList()).contains("## ブックマーク"))
    }

    @Test
    fun `リンクなしでは写真は文字だけ、ZIP 用では画像リンク`() {
        assertFalse(md(links = false).contains("]("))
        val z = md(links = true)
        assertTrue(z.contains("![📷 00:01:06](photos/1.jpg)"))
        // 時刻のない写真は末尾の「写真」にまとめる
        assertTrue(z.contains("## 写真\n\n![📷](photos/2.jpg)"))
        assertFalse(md(links = false).contains("## 写真"))
    }

    @Test
    fun `文字起こしが無いときの案内`() {
        val t = md(lines = emptyList(), bookmarks = emptyList(), photos = emptyList())
        assertTrue(t.contains("（文字起こしはまだありません）"))
        assertTrue(t.endsWith("\n"))
    }

    @Test
    fun `テキストは本文だけで時刻を含まない`() {
        assertEquals("はじめに\n本題です\nまとめ\n", ExportFormat.plainText(lines))
        assertEquals("", ExportFormat.plainText(emptyList()))
        assertEquals("a b\n", ExportFormat.plainText(listOf(TranscriptLine(0, "a\nb"))))
    }

    @Test
    fun `ファイル名に使えない文字は置き換える`() {
        assertEquals("a_b_c", ExportFormat.safeFileName("a/b:c"))
        assertEquals("recording", ExportFormat.safeFileName("  "))
        assertEquals("recording", ExportFormat.safeFileName("..."))
        assertEquals(60, ExportFormat.safeFileName("あ".repeat(100)).length)
        assertEquals("2026-12-08 10_00 の録音", ExportFormat.safeFileName("2026-12-08 10:00 の録音"))
    }
}
