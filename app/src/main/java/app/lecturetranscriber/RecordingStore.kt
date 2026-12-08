package app.lecturetranscriber

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一覧に出す 1 件分。 */
data class RecordingEntry(val id: String, val dir: File, val info: SessionInfo, val hasTranscript: Boolean) {
    val audioFile: File get() = File(dir, RecordingStore.AUDIO)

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
