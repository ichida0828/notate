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
    /** title が AI の付けた名前か（ユーザーが付けた名前なら false。false の名前は AI に上書きさせない）。 */
    val titleAuto: Boolean = false,
    /** 科目名（自由入力）。空なら未設定。 */
    val course: String = "",
) {
    val isFinished: Boolean get() = state == STATE_FINISHED

    /** 画面に出す名前。title が空なら「yyyy-MM-dd HH:mm の録音」。 */
    fun displayTitle(): String = displayTitle(title, startedAtMs)

    /**
     * AI の付けた名前 [name] を反映する。title が空か、前回も AI が付けた名前（titleAuto）のときだけ上書きし、
     * ユーザーが自分で付けた名前は変えない。[name] が空なら何も変えない。
     */
    fun withAutoTitle(name: String): SessionInfo {
        val n = name.trim()
        if (n.isEmpty()) return this
        return if (title.isBlank() || titleAuto) copy(title = n, titleAuto = true) else this
    }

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
        o.put("titleAuto", s.titleAuto)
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
            titleAuto = o.optBoolean("titleAuto", false),
            course = o.optString("course", ""),
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * 録音フォルダ内の session.json を読み書きする。書き込みは一時ファイル経由で置き換える。
 * session.json は録音サービス・文字起こし・通知のボタン・画面など、複数の所から書く。
 * 一部の欄だけを変えるときは [update]（読み直してから書く）を使い、丸ごと書く [write] は新しく作るときだけにする。
 */
object SessionStore {
    fun read(dir: File): SessionInfo? {
        val f = File(dir, RecordingStore.SESSION)
        if (!f.isFile) return null
        return try { SessionJson.decode(f.readText()) } catch (_: Exception) { null }
    }

    /** 今の session.json を読み直し、[change] で変えて書く（読み書きの間は他の書き込みを待たせる）。無ければ何もしない。 */
    @Synchronized
    fun update(dir: File, change: (SessionInfo) -> SessionInfo): SessionInfo? {
        val cur = read(dir) ?: return null
        val next = change(cur)
        write(dir, next)
        return next
    }

    /**
     * 録音サービスが持つ [snapshot]（録音の長さ・ブックマーク・文字起こしの進み）を書く。
     * ただし名前・科目は、通知のボタンや画面で変えられているかもしれないので、ファイルにある値を残す。
     */
    @Synchronized
    fun writeKeepingMeta(dir: File, snapshot: SessionInfo) {
        val cur = read(dir)
        write(dir, if (cur == null) snapshot else snapshot.copy(title = cur.title, titleAuto = cur.titleAuto, course = cur.course))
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
