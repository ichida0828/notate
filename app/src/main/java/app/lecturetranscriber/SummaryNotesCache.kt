package app.lecturetranscriber

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 長い文字起こしを要約するとき、部分ごとの要点メモを録音フォルダに残しておく入れ物。
 * 途中で止められても（充電が外れた・OS に止められた）、済んだ部分を飛ばして続きから再開できる。
 * 各メモには、元の本文・部分の分け方・モデルなどから作った鍵を付け、鍵が違えば使わない。
 * 要約が完成したらファイルごと消す。
 */
object SummaryNotesCache {
    const val FILE = "summary-notes.json"

    /** 1 部分のメモ。[key] は [chunkKey]。 */
    data class Entry(val key: String, val note: String)

    /**
     * 部分の鍵。本文・時刻の範囲・何番目／全部でいくつ・話者名の有無・用語集・モデルのどれかが変われば変わる。
     */
    fun chunkKey(modelId: String, withSpeakers: Boolean, glossary: String, range: String, index: Int, total: Int, text: String): String {
        val src = listOf(modelId, withSpeakers.toString(), glossary, range, index.toString(), total.toString(), text)
            .joinToString("\u0000")
        val d = MessageDigest.getInstance("SHA-256").digest(src.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }

    fun encode(entries: List<Entry>): String {
        val arr = JSONArray()
        for (e in entries) arr.put(JSONObject().put("key", e.key).put("note", e.note))
        return JSONObject().put("version", 1).put("notes", arr).toString()
    }

    /** 壊れていたら空。 */
    fun decode(text: String): List<Entry> = try {
        val arr = JSONObject(text).getJSONArray("notes")
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Entry(o.getString("key"), o.getString("note"))
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** [index] 番目の部分のメモ。鍵が合わなければ（本文や分け方が変わっていれば）null。 */
    fun lookup(entries: List<Entry>, index: Int, key: String): String? =
        entries.getOrNull(index)?.takeIf { it.key == key && it.note.isNotBlank() }?.note
}
