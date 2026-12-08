package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SessionAndRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun json_往復できる() {
        val s = SessionInfo(
            startedAtMs = 1_700_000_000_000, state = SessionInfo.STATE_FINISHED, durationSec = 123.5,
            bookmarks = listOf(1.5, 60.0), transcribedSamples = 4_800_000, transcriptBytes = 321, transcribed = true,
        )
        assertEquals(s, SessionJson.decode(SessionJson.encode(s)))
    }

    @Test
    fun json_足りない欄は既定値_壊れたらnull() {
        val s = SessionJson.decode("""{"startedAtMs": 5}""")!!
        assertEquals(SessionInfo.STATE_RECORDING, s.state)
        assertEquals(emptyList<Double>(), s.bookmarks)
        assertNull(SessionJson.decode("これはJSONではない"))
        assertNull(SessionJson.decode("{}"))
    }

    @Test
    fun store_書いて読める_上書きもできる() {
        val dir = tmp.newFolder()
        assertNull(SessionStore.read(dir))
        SessionStore.write(dir, SessionInfo(1))
        SessionStore.write(dir, SessionInfo(1, durationSec = 9.0))
        assertEquals(9.0, SessionStore.read(dir)!!.durationSec, 0.0)
        assertFalse(File(dir, "session.json.tmp").exists())
    }

    private fun makeRecording(root: File, id: String, state: String, samples: Int, headerLen: Long): File {
        val dir = File(root, id).apply { mkdirs() }
        SessionStore.write(dir, SessionInfo(1000, state = state, bookmarks = listOf(3.0)))
        File(dir, "audio.wav").writeBytes(WavFormat.header(headerLen) + ByteArray(samples * 2))
        return dir
    }

    @Test
    fun recover_recordingのままの録音を直してfinishedにする() {
        val root = tmp.newFolder()
        val d = makeRecording(root, "20260101-000000", SessionInfo.STATE_RECORDING, samples = 32000, headerLen = 0)
        val ok = makeRecording(root, "20260101-000100", SessionInfo.STATE_FINISHED, samples = 16000, headerLen = 32000)
        val active = makeRecording(root, "20260101-000200", SessionInfo.STATE_RECORDING, samples = 16000, headerLen = 0)

        val fixed = RecordingStore.recoverInterrupted(root, activeId = active.name)

        assertEquals(listOf(d.name), fixed)
        val s = SessionStore.read(d)!!
        assertTrue(s.isFinished)
        assertEquals(2.0, s.durationSec, 1e-9)
        assertEquals(listOf(3.0), s.bookmarks)
        WavStream(File(d, "audio.wav")).use { assertEquals(32000L, it.totalSamples) }
        // 完了済みと録音中のものには触れない
        assertTrue(SessionStore.read(ok)!!.isFinished)
        assertEquals(SessionInfo.STATE_RECORDING, SessionStore.read(active)!!.state)
        // 2 回目は何も起きない
        assertEquals(emptyList<String>(), RecordingStore.recoverInterrupted(root, active.name))
    }

    @Test
    fun recover_音声ファイルが無くても落ちず長さ0で終わる() {
        val root = tmp.newFolder()
        val dir = File(root, "x").apply { mkdirs() }
        SessionStore.write(dir, SessionInfo(1))
        assertEquals(listOf("x"), RecordingStore.recoverInterrupted(root, null))
        assertEquals(0.0, SessionStore.read(dir)!!.durationSec, 0.0)
    }

    @Test
    fun list_新しい順で_session無しは含めない() {
        val root = tmp.newFolder()
        makeRecording(root, "a", SessionInfo.STATE_FINISHED, 10, 20).also { SessionStore.write(it, SessionInfo(100, state = "finished")) }
        makeRecording(root, "b", SessionInfo.STATE_FINISHED, 10, 20).also { SessionStore.write(it, SessionInfo(200, state = "finished")) }
        File(root, "rec_old.wav").writeBytes(ByteArray(3))
        File(root, "empty").mkdirs()
        File(root, "b/transcript.txt").writeText("[00:00:00] あ\n")
        val list = RecordingStore.list(root)
        assertEquals(listOf("b", "a"), list.map { it.id })
        assertTrue(list[0].hasTranscript)
        assertFalse(list[1].hasTranscript)
    }

    @Test
    fun label_進捗と状態が出る() {
        val dir = tmp.newFolder()
        val base = SessionInfo(1_700_000_000_000, state = "finished", durationSec = 3723.0, bookmarks = listOf(1.0, 2.0))
        assertTrue(RecordingEntry("i", dir, base, false).label().let { "1:02:03" in it && "★2" in it && it.endsWith("未") })
        val half = base.copy(transcribedSamples = (3723.0 * 16000 / 2).toLong())
        assertTrue(RecordingEntry("i", dir, half, true).label().endsWith("途中（50%）"))
        assertTrue(RecordingEntry("i", dir, base.copy(transcribed = true), true).label().endsWith("文字起こし済み"))
    }

    @Test
    fun wavStream_範囲を読める_末尾は切り詰める() {
        val f = tmp.newFile()
        val pcm = ShortArray(16000) { it.toShort() }
        f.writeBytes(AudioUtils.wavBytes(pcm))
        WavStream(f).use { w ->
            assertEquals(16000L, w.totalSamples)
            val part = w.readShorts(100, 3)
            assertEquals(listOf<Short>(100, 101, 102), part.toList())
            assertEquals(10, w.readShorts(15990, 100).size)
            assertEquals(0, w.readShorts(20000, 10).size)
        }
    }
}
