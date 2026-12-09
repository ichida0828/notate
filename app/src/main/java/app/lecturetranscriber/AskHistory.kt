package app.lecturetranscriber

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 「質問」タブの会話を録音ごとに残す（`ask.json`）。Android に依存しない。 */
object AskHistory {
    const val FILE = "ask.json"

    fun toJson(messages: List<ChatMessage>): String {
        val arr = JSONArray()
        for (m in messages) arr.put(JSONObject().put("role", m.role).put("content", m.content))
        return arr.toString(2)
    }

    /** 本人の質問と答えだけを読む。壊れていたら空。 */
    fun fromJson(text: String): List<ChatMessage> = try {
        val arr = JSONArray(text)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChatMessage(o.getString("role"), o.getString("content"))
        }.filter { it.role == "user" || it.role == "assistant" }
    } catch (_: Exception) {
        emptyList()
    }

    fun read(dir: File): List<ChatMessage> {
        val f = File(dir, FILE)
        return if (f.isFile) fromJson(f.readText()) else emptyList()
    }

    /** 書きかけで落ちても前の会話が壊れないよう、別名に書いてから置き換える。 */
    fun write(dir: File, messages: List<ChatMessage>) {
        if (messages.isEmpty()) {
            clear(dir)
            return
        }
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(toJson(messages))
        val dst = File(dir, FILE)
        if (dst.exists()) dst.delete()
        tmp.renameTo(dst)
    }

    fun clear(dir: File) {
        File(dir, FILE).delete()
    }
}
