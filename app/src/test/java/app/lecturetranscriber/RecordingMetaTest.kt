package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class RecordingMetaTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun entry(root: File, id: String, info: SessionInfo): RecordingEntry {
        val dir = File(root, id).apply { mkdirs() }
        SessionStore.write(dir, info)
        return RecordingEntry(id, dir, info, false)
    }

    @Test
    fun json_titleとcourseが往復する_古いjsonは空文字() {
        val s = SessionInfo(5, state = "finished", title = "第3回 微分", course = "数学")
        assertEquals(s, SessionJson.decode(SessionJson.encode(s)))
        val old = SessionJson.decode("""{"startedAtMs": 5, "state": "finished"}""")!!
        assertEquals("", old.title)
        assertEquals("", old.course)
    }

    @Test
    fun 表示名_titleが空なら日時の録音() {
        val ms = 1_700_000_000_000
        val expected = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.JAPAN).format(java.util.Date(ms)) + " の録音"
        assertEquals(expected, SessionInfo(ms).displayTitle())
        assertEquals(expected, SessionInfo(ms, title = "  ").displayTitle())
        assertEquals("線形代数", SessionInfo(ms, title = "線形代数").displayTitle())
    }

    @Test
    fun updateMeta_他の欄を保ったまま書き換える() {
        val root = tmp.newFolder()
        val e = entry(root, "a", SessionInfo(1, state = "finished", durationSec = 9.0, bookmarks = listOf(2.0)))
        RecordingStore.updateMeta(e.dir, "  題名 ", " 物理 ")
        val s = SessionStore.read(e.dir)!!
        assertEquals("題名", s.title)
        assertEquals("物理", s.course)
        assertEquals(9.0, s.durationSec, 0.0)
        assertEquals(listOf(2.0), s.bookmarks)
    }

    @Test
    fun delete_フォルダを中身ごと消す() {
        val root = tmp.newFolder()
        val e = entry(root, "a", SessionInfo(1))
        File(e.dir, "audio.wav").writeBytes(ByteArray(10))
        File(e.dir, "sub").mkdirs()
        File(e.dir, "sub/x.txt").writeText("x")
        assertTrue(RecordingStore.delete(e.dir))
        assertFalse(e.dir.exists())
    }

    @Test
    fun courses_空を除き重複なしで名前順() {
        val root = tmp.newFolder()
        val list = listOf(
            entry(root, "a", SessionInfo(1, course = "物理")),
            entry(root, "b", SessionInfo(2, course = "化学")),
            entry(root, "c", SessionInfo(3, course = "")),
            entry(root, "d", SessionInfo(4, course = "物理")),
            entry(root, "e", SessionInfo(5, course = " ")),
        )
        assertEquals(listOf("化学", "物理"), RecordingStore.courses(list))
    }

    @Test
    fun 検索_部分一致で大文字小文字を区別しない() {
        assertTrue(RecordingSearch.matches("Linear Algebra", "", "", "algebra"))
        assertTrue(RecordingSearch.matches("", "数学", "", "数"))
        assertTrue(RecordingSearch.matches("", "", "[00:00:01] Hello World", "hello"))
        assertFalse(RecordingSearch.matches("あ", "い", "う", "え"))
        assertTrue(RecordingSearch.matches("あ", "い", "う", ""))
    }

    @Test
    fun 検索_複数語はAND_語ごとに別の欄でもよい() {
        assertTrue(RecordingSearch.matches("微分", "数学", "極限の話", "数学 極限"))
        assertTrue(RecordingSearch.matches("微分", "数学", "極限の話", "数学　微分"))
        assertFalse(RecordingSearch.matches("微分", "数学", "極限の話", "数学 積分"))
    }

    @Test
    fun 検索_科目の絞り込み() {
        assertTrue(RecordingSearch.matches("a", "数学", "", "", courseFilter = "数学"))
        assertFalse(RecordingSearch.matches("a", "物理", "", "", courseFilter = "数学"))
        assertFalse(RecordingSearch.matches("a", "", "", "", courseFilter = "数学"))
        assertTrue(RecordingSearch.matches("微分", "数学", "", "微分", courseFilter = "数学"))
        assertFalse(RecordingSearch.matches("微分", "数学", "", "積分", courseFilter = "数学"))
    }

    @Test
    fun 取り込み_ファイル名から拡張子を除く() {
        assertEquals("講義1", AudioImporter.titleFromFileName("講義1.m4a"))
        assertEquals("a.b", AudioImporter.titleFromFileName("a.b.mp3"))
        assertEquals("noext", AudioImporter.titleFromFileName("noext"))
        assertEquals(".hidden", AudioImporter.titleFromFileName(".hidden"))
        assertEquals("", AudioImporter.titleFromFileName(null))
    }

    @Test
    fun 取り込み_録音と同じ形のフォルダができる() {
        val root = File(tmp.newFolder(), "recordings")
        val pcm = FloatArray(32000) { if (it % 2 == 0) 0.5f else -0.5f }
        val now = 1_700_000_000_000
        val dir = AudioImporter.writeRecording(root, pcm, "講義1", now)
        assertEquals(RecordingStore.idFor(now), dir.name)
        val s = SessionStore.read(dir)!!
        assertTrue(s.isFinished)
        assertEquals(2.0, s.durationSec, 1e-9)
        assertEquals("講義1", s.title)
        WavStream(File(dir, RecordingStore.AUDIO)).use { w ->
            assertEquals(32000L, w.totalSamples)
            assertEquals(16383, w.readShorts(0, 1)[0].toInt())
        }
        // 一覧に並ぶ
        assertEquals(listOf(dir.name), RecordingStore.list(root).map { it.id })
        // 同じ時刻でも別のフォルダになる
        val dir2 = AudioImporter.writeRecording(root, pcm, "講義2", now)
        assertEquals(dir.name + "-2", dir2.name)
    }

    @Test
    fun スレッド数の既定はmin4とコア数() {
        assertEquals(4, AppSettings.defaultThreads(8))
        assertEquals(2, AppSettings.defaultThreads(2))
        assertEquals(1, AppSettings.defaultThreads(0))
    }

    @Test
    fun 状態表示_未_途中_済み() {
        val dir = tmp.newFolder()
        val base = SessionInfo(1, state = "finished", durationSec = 100.0)
        assertEquals("未", RecordingEntry("i", dir, base, false).statusText())
        assertEquals("途中 50%", RecordingEntry("i", dir, base.copy(transcribedSamples = 800_000), true).statusText())
        assertEquals("済み", RecordingEntry("i", dir, base.copy(transcribed = true), true).statusText())
    }
}
