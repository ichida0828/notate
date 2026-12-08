package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecordingKindTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun entry(root: File, id: String, info: SessionInfo): RecordingEntry {
        val dir = File(root, id).apply { mkdirs() }
        SessionStore.write(dir, info)
        return RecordingEntry(id, dir, info, false)
    }

    @Test
    fun kind_古いjsonは講義_往復する_知らない値は講義() {
        val old = SessionJson.decode("""{"startedAtMs": 5, "state": "finished"}""")!!
        assertEquals("lecture", old.kind)
        assertFalse(old.isMeeting)
        val m = SessionInfo(5, kind = SessionInfo.KIND_MEETING)
        assertEquals(m, SessionJson.decode(SessionJson.encode(m)))
        assertTrue(SessionJson.decode(SessionJson.encode(m))!!.isMeeting)
        assertEquals("lecture", SessionJson.decode("""{"startedAtMs": 5, "kind": "party"}""")!!.kind)
    }

    @Test
    fun 要約の種類の既定は録音の種類に合わせる() {
        assertEquals(SummaryKind.LECTURE, SummaryKind.defaultFor("lecture"))
        assertEquals(SummaryKind.MEETING, SummaryKind.defaultFor("meeting"))
        assertEquals(SummaryKind.LECTURE, SummaryKind.defaultFor(""))
    }

    @Test
    fun 会議の要約の指示にToDoの担当に話者名を使うことが入る() {
        assertTrue(LlmPrompts.summarySystem(SummaryKind.MEETING, "").contains("話者名"))
        assertFalse(LlmPrompts.summarySystem(SummaryKind.LECTURE, "").contains("話者名"))
        val note = LlmPrompts.noteMessages(SummaryKind.MEETING, "x", "00:00:00〜00:01:00", 1, 2, "")[0].content
        assertTrue(note.contains("話者名"))
    }

    @Test
    fun updateKind_他の欄を保つ_updateはファイルを読み直して書く() {
        val root = tmp.newFolder()
        val e = entry(root, "a", SessionInfo(1, state = "finished", durationSec = 9.0, course = "数学"))
        RecordingStore.updateKind(e.dir, "meeting")
        assertEquals("meeting", SessionStore.read(e.dir)!!.kind)
        // 録音サービスが持っている古い写し（kind も course も古い）を書いても、名前・科目・種類は消えない
        RecordingStore.updateCourse(e.dir, "物理")
        SessionStore.writeKeepingMeta(e.dir, SessionInfo(1, state = "finished", durationSec = 12.0, bookmarks = listOf(3.0)))
        val s = SessionStore.read(e.dir)!!
        assertEquals("物理", s.course)
        assertEquals("meeting", s.kind)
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
