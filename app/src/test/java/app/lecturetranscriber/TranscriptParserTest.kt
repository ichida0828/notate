package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptParserTest {
    @Test
    fun 通常の行() {
        val out = TranscriptParser.parse("[00:00:05] こんにちは\n[01:02:03] 次\n")
        assertEquals(2, out.size)
        assertEquals(5_000L, out[0].startMs)
        assertEquals("こんにちは", out[0].text)
        assertEquals(3_723_000L, out[1].startMs)
    }

    @Test
    fun 形式でない行は直前の行の続き() {
        val out = TranscriptParser.parse("[00:00:01] あ\nつづき\n[00:00:09] い\n")
        assertEquals(2, out.size)
        assertEquals("あ\nつづき", out[0].text)
    }

    @Test
    fun 先頭に時刻が無ければ0() {
        val out = TranscriptParser.parse("時刻なし\n[00:00:02] あ\n")
        assertEquals(0L, out[0].startMs)
        assertEquals("時刻なし", out[0].text)
        assertEquals(2_000L, out[1].startMs)
    }

    @Test
    fun 空の入力() {
        assertTrue(TranscriptParser.parse("").isEmpty())
    }

    @Test
    fun formatで作った文字列を読み戻せる() {
        val text = TranscriptFormat.lines(listOf(Segment("a", 1000, 2000), Segment("b", 61_000, 62_000)))
        val out = TranscriptParser.parse(text)
        assertEquals(listOf(1000L, 61_000L), out.map { it.startMs })
        assertEquals(listOf("a", "b"), out.map { it.text })
    }
}

class TranscriptItemsTest {
    private val lines = listOf(TranscriptLine(0, "a"), TranscriptLine(10_000, "b"), TranscriptLine(20_000, "c"))

    @Test
    fun ブックマークは時刻を含む行の前に入る() {
        val out = TranscriptItems.build(lines, listOf(15_000, 5_000))
        assertEquals(
            listOf(
                TranscriptItem.Mark(5_000), TranscriptItem.Line(0, lines[0]),
                TranscriptItem.Mark(15_000), TranscriptItem.Line(1, lines[1]),
                TranscriptItem.Line(2, lines[2]),
            ),
            out,
        )
    }

    @Test
    fun 行が無ければブックマークだけ並ぶ() {
        assertEquals(listOf(TranscriptItem.Mark(1), TranscriptItem.Mark(2)), TranscriptItems.build(emptyList(), listOf(2, 1)))
    }

    @Test
    fun 最後の行より後のブックマークは最後の行の前() {
        val out = TranscriptItems.build(lines, listOf(99_000))
        assertEquals(TranscriptItem.Mark(99_000), out[2])
    }

    @Test
    fun currentLine() {
        assertEquals(-1, TranscriptItems.currentLine(emptyList(), 0))
        assertEquals(0, TranscriptItems.currentLine(lines, 0))
        assertEquals(0, TranscriptItems.currentLine(lines, 9_999))
        assertEquals(1, TranscriptItems.currentLine(lines, 10_000))
        assertEquals(2, TranscriptItems.currentLine(lines, 1_000_000))
    }
}
