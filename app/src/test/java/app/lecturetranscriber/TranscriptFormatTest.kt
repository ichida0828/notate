package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptFormatTest {
    @Test
    fun shift_時刻にブロック開始を足す() {
        val out = TranscriptFormat.shift(listOf(Segment("a", 1000, 2500), Segment("b", 3000, 4000)), 300_000)
        assertEquals(301_000L, out[0].t0Ms)
        assertEquals(302_500L, out[0].t1Ms)
        assertEquals(303_000L, out[1].t0Ms)
        assertEquals("a", out[0].text)
    }

    @Test
    fun formatClock() {
        assertEquals("00:00", TranscriptFormat.formatClock(0))
        assertEquals("05:07", TranscriptFormat.formatClock(307_999))
        assertEquals("1:01:01", TranscriptFormat.formatClock(3_661_000))
    }

    @Test
    fun formatHms() {
        assertEquals("00:00:00", TranscriptFormat.formatHms(0))
        assertEquals("00:05:07", TranscriptFormat.formatHms(307_999))
        assertEquals("01:30:00", TranscriptFormat.formatHms(5_400_000))
        assertEquals("00:00:00", TranscriptFormat.formatHms(-5))
    }

    @Test
    fun lines_空の本文は捨て_前後の空白は削る() {
        val text = TranscriptFormat.lines(
            listOf(Segment(" こんにちは ", 0, 1000), Segment("  ", 1000, 2000), Segment("次", 3_661_000, 3_662_000))
        )
        assertEquals("[00:00:00] こんにちは\n[01:01:01] 次\n", text)
    }

    @Test
    fun formatDuration() {
        assertEquals("0:05", TranscriptFormat.formatDuration(5.9))
        assertEquals("5:07", TranscriptFormat.formatDuration(307.0))
        assertEquals("1:30:00", TranscriptFormat.formatDuration(5400.0))
    }
}
