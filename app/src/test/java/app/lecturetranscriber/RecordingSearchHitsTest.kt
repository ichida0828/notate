package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingSearchHitsTest {
    private val lines = listOf(
        TranscriptLine(1_000, "今日は極限の話をします"),
        TranscriptLine(65_000, "微分は極限で定義されます"),
        TranscriptLine(130_000, "Integral and Limit"),
        TranscriptLine(200_000, "微分の応用"),
    )

    @Test
    fun 一致行_全語を含む行を優先する() {
        val hits = RecordingSearch.findHits(lines, "微分 極限")
        assertEquals(listOf(65_000L), hits.map { it.startMs })
    }

    @Test
    fun 一致行_全語の行が無ければいずれかの語の行() {
        val hits = RecordingSearch.findHits(lines, "微分 積分")
        assertEquals(listOf(65_000L, 200_000L), hits.map { it.startMs })
    }

    @Test
    fun 一致行_大文字小文字を区別せず_語が空なら空() {
        assertEquals(listOf(130_000L), RecordingSearch.findHits(lines, "limit").map { it.startMs })
        assertTrue(RecordingSearch.findHits(lines, "  ").isEmpty())
        assertTrue(RecordingSearch.findHits(lines, "存在しない").isEmpty())
    }

    @Test
    fun 要約で一致_本文に一致行が無いときだけ() {
        assertTrue(RecordingSearch.summaryMatched("極限の概要", "極限", emptyList()))
        assertFalse(RecordingSearch.summaryMatched("極限の概要", "極限", listOf(lines[0])))
        assertFalse(RecordingSearch.summaryMatched("別の話", "極限", emptyList()))
        assertFalse(RecordingSearch.summaryMatched("極限", "", emptyList()))
    }

    @Test
    fun 検索_要約も対象() {
        assertTrue(RecordingSearch.matches("a", "b", "c", "要点", summaryText = "要点まとめ"))
        assertFalse(RecordingSearch.matches("a", "b", "c", "要点"))
        // AND は欄をまたいでよい
        assertTrue(RecordingSearch.matches("微分", "", "", "微分 極限", summaryText = "極限"))
    }

    @Test
    fun 抜粋_一致語の前後を短く() {
        val text = "あ".repeat(30) + "極限" + "い".repeat(60)
        val ex = RecordingSearch.excerpt(text, "極限", before = 5, after = 10)
        assertEquals("…" + "あ".repeat(5) + "極限" + "い".repeat(10) + "…", ex)
        assertEquals("短い極限", RecordingSearch.excerpt("短い極限", "極限"))
        assertEquals("a b", RecordingSearch.excerpt("a\nb", "zzz"))
    }

    @Test
    fun しまう絞り込み() {
        val items = listOf("数学", " 物理 ", "", "化学")
        val archived = setOf("物理")
        assertEquals(listOf("数学", "", "化学"), RecordingSearch.filterArchived(items, archived, false) { it })
        assertEquals(listOf(" 物理 "), RecordingSearch.filterArchived(items, archived, true) { it })
        assertEquals(items, RecordingSearch.filterArchived(items, emptySet(), false) { it })
        assertTrue(RecordingSearch.isArchived(" 物理", archived))
        assertFalse(RecordingSearch.isArchived("", archived))
    }
}
