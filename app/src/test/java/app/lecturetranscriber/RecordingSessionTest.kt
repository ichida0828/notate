package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecordingSessionTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun entry(root: File, id: String, info: SessionInfo): RecordingEntry {
        val dir = File(root, id).apply { mkdirs() }
        SessionStore.write(dir, info)
        return RecordingEntry(id, dir, info, false)
    }

    @Test
    fun 古いjsonのkindは読み飛ばし_書き出さない() {
        val old = SessionJson.decode("""{"startedAtMs": 5, "state": "finished", "kind": "meeting"}""")!!
        assertEquals(SessionInfo(5, state = "finished"), old)
        assertFalse(SessionJson.encode(old).contains("kind"))
        assertEquals(old, SessionJson.decode(SessionJson.encode(old)))
    }

    @Test
    fun writeKeepingMeta_名前と科目を保つ_updateはファイルを読み直して書く() {
        val root = tmp.newFolder()
        val e = entry(root, "a", SessionInfo(1, state = "finished", durationSec = 9.0, course = "数学"))
        // 録音サービスが持っている古い写し（course が古い）を書いても、名前・科目は消えない
        RecordingStore.updateCourse(e.dir, "物理")
        SessionStore.writeKeepingMeta(e.dir, SessionInfo(1, state = "finished", durationSec = 12.0, bookmarks = listOf(3.0)))
        val s = SessionStore.read(e.dir)!!
        assertEquals("物理", s.course)
        assertEquals(12.0, s.durationSec, 0.0)
        assertEquals(listOf(3.0), s.bookmarks)
        // 無い録音への update は何もしない
        assertEquals(null, SessionStore.update(File(root, "none")) { it })
    }

    @Test
    fun recentCourses_新しい順に重複なしで最大数() {
        val root = tmp.newFolder()
        val list = listOf(
            entry(root, "a", SessionInfo(100, course = "数学")),
            entry(root, "b", SessionInfo(300, course = "物理")),
            entry(root, "c", SessionInfo(200, course = "数学")),
            entry(root, "d", SessionInfo(400, course = "")),
            entry(root, "e", SessionInfo(50, course = "英語")),
        )
        assertEquals(listOf("物理", "数学"), RecordingStore.recentCourses(list, 2))
        assertEquals(listOf("物理", "数学", "英語"), RecordingStore.recentCourses(list, 5))
        assertEquals(emptyList<String>(), RecordingStore.recentCourses(emptyList(), 2))
    }
}
