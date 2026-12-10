package app.lecturetranscriber

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一覧に出す 1 件分。 */
data class RecordingEntry(val id: String, val dir: File, val info: SessionInfo, val hasTranscript: Boolean) {
    val audioFile: File get() = File(dir, RecordingStore.AUDIO)
    val transcriptFile: File get() = File(dir, RecordingStore.TRANSCRIPT)

    /** 文字起こしの進捗（0〜100）。録音が空なら 0。 */
    fun progressPercent(): Int {
        val total = info.durationSec * AudioUtils.SAMPLE_RATE
        if (info.transcribed) return 100
        if (total <= 0) return 0
        return (info.transcribedSamples * 100 / total).toLong().coerceIn(0, 99).toInt()
    }

    /** 一覧に出す状態: 未／途中 n%／済み。 */
    fun statusText(): String = when {
        info.transcribed -> "済み"
        info.transcribedSamples > 0 -> "途中 ${progressPercent()}%"
        else -> "未"
    }

    /** 画面の一覧用の 1 行。 */
    fun label(): String {
        val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.JAPAN).format(Date(info.startedAtMs))
        val len = if (info.isFinished) TranscriptFormat.formatDuration(info.durationSec) else "録音中"
        val total = info.durationSec * AudioUtils.SAMPLE_RATE
        val status = when {
            info.transcribed -> "文字起こし済み"
            info.transcribedSamples > 0 && total > 0 ->
                "途中（%d%%）".format((info.transcribedSamples * 100 / total).toLong().coerceIn(0, 99))
            else -> "未"
        }
        return "$whenText　$len　★${info.bookmarks.size}　$status"
    }
}

/** 録音フォルダの場所・一覧・中断された録音の復元。Android 依存は root() だけ。 */
object RecordingStore {
    const val AUDIO = "audio.wav"
    const val SESSION = "session.json"
    const val TRANSCRIPT = "transcript.txt"

    fun root(context: Context): File = File(context.getExternalFilesDir(null), "recordings")

    fun idFor(ms: Long): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(ms))

    /** 新しい順の一覧。session.json の無いフォルダ（旧形式の rec_*.wav など）は含めない。 */
    fun list(root: File): List<RecordingEntry> =
        (root.listFiles { f -> f.isDirectory } ?: emptyArray())
            .mapNotNull { dir ->
                val info = SessionStore.read(dir) ?: return@mapNotNull null
                RecordingEntry(dir.name, dir, info, File(dir, TRANSCRIPT).let { it.isFile && it.length() > 0 })
            }
            .sortedByDescending { it.info.startedAtMs }

    /**
     * title・course だけを書き換える（他の欄は今の session.json のまま）。
     * 名前が変わったときはユーザーが付けた名前なので titleAuto を false にする（科目だけ変えたときは AI の名前のまま）。
     */
    fun updateMeta(dir: File, title: String, course: String) {
        SessionStore.update(dir) {
            val t = title.trim()
            it.copy(title = t, titleAuto = if (t == it.title) it.titleAuto else false, course = course.trim())
        }
    }

    /** 科目だけを書き換える（通知のボタンから）。 */
    fun updateCourse(dir: File, course: String) {
        SessionStore.update(dir) { it.copy(course = course.trim()) }
    }

    /** 最近使った科目（新しい録音から順に、重複を除いて最大 [max] 件）。 */
    fun recentCourses(list: List<RecordingEntry>, max: Int): List<String> =
        list.sortedByDescending { it.info.startedAtMs }
            .map { it.info.course.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(max)

    /** 録音フォルダを中身ごと消す。戻り値は消せたか。 */
    fun delete(dir: File): Boolean = dir.deleteRecursively()

    /** 空でない科目の一覧。重複を除き、名前順。 */
    fun courses(list: List<RecordingEntry>): List<String> =
        list.map { it.info.course.trim() }.filter { it.isNotEmpty() }.distinct().sorted()

    /** 復元後の session。長さはデータ長から求める。 */
    fun recovered(info: SessionInfo, dataLengthBytes: Long): SessionInfo =
        info.copy(
            state = SessionInfo.STATE_FINISHED,
            durationSec = dataLengthBytes / 2.0 / AudioUtils.SAMPLE_RATE,
        )

    /**
     * session.json が recording のまま残っている録音（アプリが落ちた・端末が再起動した）を見つけ、
     * WAV ヘッダーを実際のファイルサイズに直して finished にする。
     * [activeId] は今まさに録音中のフォルダ名で、触らない。戻り値は復元したフォルダ名。
     */
    fun recoverInterrupted(root: File, activeId: String?): List<String> {
        val done = ArrayList<String>()
        for (dir in root.listFiles { f -> f.isDirectory } ?: emptyArray()) {
            if (dir.name == activeId) continue
            val info = SessionStore.read(dir) ?: continue
            if (info.state != SessionInfo.STATE_RECORDING) continue
            try {
                val audio = File(dir, AUDIO)
                val dataLen = if (audio.isFile) WavFormat.repairHeader(audio) else 0L
                SessionStore.write(dir, recovered(info, dataLen))
                done.add(dir.name)
            } catch (_: Exception) {
                // 1 件の失敗で他の復元を止めない
            }
        }
        return done
    }
}
