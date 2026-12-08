package app.lecturetranscriber

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 1 回の録音（session.json）の内容。 */
data class SessionInfo(
    val startedAtMs: Long,
    val state: String = STATE_RECORDING,
    val durationSec: Double = 0.0,
    /** ブックマークの位置（録音開始からの秒数）。 */
    val bookmarks: List<Double> = emptyList(),
    /** 文字起こしが済んだところまでのサンプル数（次のブロックはここから）。 */
    val transcribedSamples: Long = 0,
    /** その時点の transcript.txt のバイト数（再開時にここまで切り詰めて重複を防ぐ）。 */
    val transcriptBytes: Long = 0,
    /** 最後まで文字起こしが済んだか。 */
    val transcribed: Boolean = false,
    /** ユーザーが付けた名前。空なら日時から作った表示名を使う。 */
    val title: String = "",
    /** 科目名（自由入力）。空なら未設定。 */
    val course: String = "",
) {
    val isFinished: Boolean get() = state == STATE_FINISHED

    /** 画面に出す名前。title が空なら「yyyy-MM-dd HH:mm の録音」。 */
    fun displayTitle(): String = displayTitle(title, startedAtMs)

    companion object {
        const val STATE_RECORDING = "recording"
        const val STATE_FINISHED = "finished"

        fun displayTitle(title: String, startedAtMs: Long): String =
            title.ifBlank { formatDateTime(startedAtMs) + " の録音" }

        fun formatDateTime(ms: Long): String =
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.JAPAN).format(java.util.Date(ms))
    }
}

/** session.json の読み書き。Android に依存しない（org.json はテストでは別途追加）。 */
object SessionJson {
    fun encode(s: SessionInfo): String {
        val o = JSONObject()
        o.put("startedAtMs", s.startedAtMs)
        o.put("state", s.state)
        o.put("durationSec", s.durationSec)
        o.put("bookmarks", JSONArray(s.bookmarks))
        o.put("transcribedSamples", s.transcribedSamples)
        o.put("transcriptBytes", s.transcriptBytes)
        o.put("transcribed", s.transcribed)
        o.put("title", s.title)
        o.put("course", s.course)
        return o.toString(2)
    }

    /** 壊れていたら null。足りない欄は既定値。 */
    fun decode(text: String): SessionInfo? = try {
        val o = JSONObject(text)
        val arr = o.optJSONArray("bookmarks")
        val marks = if (arr == null) emptyList() else List(arr.length()) { arr.getDouble(it) }
        SessionInfo(
            startedAtMs = o.getLong("startedAtMs"),
            state = o.optString("state", SessionInfo.STATE_RECORDING),
            durationSec = o.optDouble("durationSec", 0.0),
            bookmarks = marks,
            transcribedSamples = o.optLong("transcribedSamples", 0),
            transcriptBytes = o.optLong("transcriptBytes", 0),
            transcribed = o.optBoolean("transcribed", false),
            title = o.optString("title", ""),
            course = o.optString("course", ""),
        )
    } catch (_: Exception) {
        null
    }
}

/** 録音フォルダ内の session.json を読み書きする。書き込みは一時ファイル経由で置き換える。 */
object SessionStore {
    fun read(dir: File): SessionInfo? {
        val f = File(dir, RecordingStore.SESSION)
        if (!f.isFile) return null
        return try { SessionJson.decode(f.readText()) } catch (_: Exception) { null }
    }

    @Synchronized
    fun write(dir: File, info: SessionInfo) {
        val tmp = File(dir, RecordingStore.SESSION + ".tmp")
        tmp.writeText(SessionJson.encode(info))
        val dst = File(dir, RecordingStore.SESSION)
        try {
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
