package app.lecturetranscriber.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailUiLogicTest {
    @Test
    fun speakerRunStarts_話者が変わる文と先頭だけ() {
        val s = intArrayOf(0, 0, 1, 1, 0)
        assertEquals(listOf(true, false, true, false, true), s.indices.map { speakerRunStarts(s, it) })
    }

    @Test
    fun speakerRunStarts_話者なしや範囲外は偽() {
        assertFalse(speakerRunStarts(null, 0))
        assertFalse(speakerRunStarts(intArrayOf(0), 1))
        assertFalse(speakerRunStarts(intArrayOf(0), -1))
        assertTrue(speakerRunStarts(intArrayOf(2), 0))
    }

    @Test
    fun speakerInitial_先頭の1文字() {
        assertEquals("話", speakerInitial("話者1"))
        assertEquals("A", speakerInitial("alice"))
        assertEquals("田", speakerInitial("  田中"))
        assertEquals("?", speakerInitial("  "))
    }

    @Test
    fun seekFraction_余白と範囲() {
        assertEquals(0f, seekFraction(0f, 100f, 10f), 0f)
        assertEquals(0.5f, seekFraction(50f, 100f, 10f), 0.0001f)
        assertEquals(1f, seekFraction(200f, 100f, 10f), 0f)
        assertEquals(0f, seekFraction(5f, 10f, 5f), 0f)
    }

    @Test
    fun markFractions_長さに対する割合() {
        assertEquals(listOf(0.25f, 0.5f), markFractions(listOf(25_000L, 50_000L), 100_000L))
        assertEquals(emptyList<Float>(), markFractions(listOf(1_000L), 0L))
        assertEquals(emptyList<Float>(), markFractions(listOf(200_000L), 100_000L))
    }
}
