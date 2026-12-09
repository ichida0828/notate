package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedLevelTest {
    @Test
    fun 段階からスレッド数() {
        assertEquals(listOf(1, 2, 4), SpeedLevel.entries.map { SpeedKind.LIVE.threadsFor(it, 8) })
        assertEquals(listOf(2, 4, 6), SpeedLevel.entries.map { SpeedKind.TRANSCRIBE.threadsFor(it, 8) })
        assertEquals(listOf(2, 4, 6), SpeedLevel.entries.map { SpeedKind.SUMMARY.threadsFor(it, 8) })
    }

    @Test
    fun コア数で丸める() {
        assertEquals(listOf(2, 4, 4), SpeedLevel.entries.map { SpeedKind.TRANSCRIBE.threadsFor(it, 4) })
        assertEquals(listOf(1, 2, 2), SpeedLevel.entries.map { SpeedKind.LIVE.threadsFor(it, 2) })
        assertEquals(1, SpeedKind.TRANSCRIBE.threadsFor(SpeedLevel.FAST, 1))
        assertEquals(1, SpeedKind.TRANSCRIBE.threadsFor(SpeedLevel.SAVER, 0))
    }

    @Test
    fun スレッド数から最も近い段階() {
        assertEquals(SpeedLevel.SAVER, SpeedKind.TRANSCRIBE.nearestLevel(1, 8))
        assertEquals(SpeedLevel.SAVER, SpeedKind.TRANSCRIBE.nearestLevel(2, 8))
        assertEquals(SpeedLevel.NORMAL, SpeedKind.TRANSCRIBE.nearestLevel(4, 8))
        assertEquals(SpeedLevel.FAST, SpeedKind.TRANSCRIBE.nearestLevel(6, 8))
        assertEquals(SpeedLevel.FAST, SpeedKind.TRANSCRIBE.nearestLevel(8, 8))
        assertEquals(SpeedLevel.SAVER, SpeedKind.LIVE.nearestLevel(1, 8))
        assertEquals(SpeedLevel.NORMAL, SpeedKind.LIVE.nearestLevel(2, 8))
        assertEquals(SpeedLevel.FAST, SpeedKind.LIVE.nearestLevel(4, 8))
        assertEquals(SpeedLevel.FAST, SpeedKind.LIVE.nearestLevel(8, 8))
    }

    @Test
    fun 距離が同じなら省電力側() {
        // 3 は 2（省電力）と 4（標準）の真ん中
        assertEquals(SpeedLevel.SAVER, SpeedKind.TRANSCRIBE.nearestLevel(3, 8))
        // 5 は 4（標準）と 6（速い）の真ん中
        assertEquals(SpeedLevel.NORMAL, SpeedKind.TRANSCRIBE.nearestLevel(5, 8))
    }

    @Test
    fun 段階を書いて読むと同じ段階に戻る() {
        for (kind in SpeedKind.entries) for (cores in listOf(8, 6)) for (level in SpeedLevel.entries) {
            val n = kind.threadsFor(level, cores)
            assertEquals("$kind $cores $level", level, kind.nearestLevel(n, cores))
        }
    }

    @Test
    fun コア数が少ないと同じ値になる段階は低いほうを返す() {
        assertEquals(SpeedLevel.NORMAL, SpeedKind.TRANSCRIBE.nearestLevel(4, 4))
    }
}
