package app.lecturetranscriber

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 単語カード 1 枚。[known] は null = 未判定、true = 覚えた、false = まだ。 */
data class Card(val q: String, val a: String, val known: Boolean? = null)

/** カードの読み取り・保存・復習の絞り込み。Android に依存しない。 */
object Cards {
    const val FILE = "cards.json"

    // 行頭の箇条書き記号や番号（「- 」「1. 」「1) 」「・」「* 」）
    private val BULLET = Regex("^\\s*(?:[-*・•]\\s+|\\d+\\s*[.)．）、]\\s*)")
    private val SEPARATOR = Regex("\\s*(?:\\|\\|\\||｜｜｜)\\s*")
    private val Q_PREFIX = Regex("^[QqＱｑ]\\s*[:：]\\s*")
    private val A_PREFIX = Regex("^[AaＡａ]\\s*[:：]\\s*")

    /**
     * モデルの出力（1 行 1 枚の `Q: … ||| A: …`）を読む。形式に合わない行（前置き・空行・片方だけ）は読み飛ばし、
     * 同じ問題の重複は 1 枚にする。`**` や引用符（`` ` ``）の装飾は外す。
     */
    fun parse(text: String): List<Card> {
        val out = ArrayList<Card>()
        val seen = HashSet<String>()
        // 区切り無しで「Q: …」の次の行に「A: …」が来る形（小さいモデルがよく出す）も読む
        var pendingQ: String? = null
        for (raw in text.lineSequence()) {
            var line = raw.trim().replace("**", "").replace("`", "")
            line = BULLET.replace(line, "")
            val parts = SEPARATOR.split(line, 2)
            if (parts.size != 2) {
                if (Q_PREFIX.containsMatchIn(line)) {
                    pendingQ = Q_PREFIX.replace(line, "").trim().ifEmpty { null }
                } else if (A_PREFIX.containsMatchIn(line) && pendingQ != null) {
                    val q = pendingQ
                    val a = A_PREFIX.replace(line, "").trim()
                    pendingQ = null
                    if (a.isNotEmpty() && seen.add(q)) out.add(Card(q, a))
                } else if (line.isEmpty()) {
                    // 空行は Q と A の間に挟まることがあるので、待っている問題は残す
                } else {
                    pendingQ = null
                }
                continue
            }
            pendingQ = null
            val q = Q_PREFIX.replace(parts[0].trim(), "").trim()
            val a = A_PREFIX.replace(parts[1].trim(), "").trim()
            if (!Q_PREFIX.containsMatchIn(parts[0].trim()) && !A_PREFIX.containsMatchIn(parts[1].trim())) continue
            if (q.isEmpty() || a.isEmpty()) continue
            if (seen.add(q)) out.add(Card(q, a))
        }
        return out
    }

    /** 復習の対象。[onlyUnknown] が true なら「まだ」と未判定だけ。 */
    fun deck(cards: List<Card>, onlyUnknown: Boolean): List<Card> =
        if (onlyUnknown) cards.filter { it.known != true } else cards

    fun toJson(cards: List<Card>): String {
        val arr = JSONArray()
        for (c in cards) {
            val o = JSONObject().put("q", c.q).put("a", c.a)
            if (c.known != null) o.put("known", c.known)
            arr.put(o)
        }
        return arr.toString(2)
    }

    /** 壊れていたら空。 */
    fun fromJson(text: String): List<Card> = try {
        val arr = JSONArray(text)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Card(o.getString("q"), o.getString("a"), if (o.has("known") && !o.isNull("known")) o.getBoolean("known") else null)
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun read(dir: File): List<Card> {
        val f = File(dir, FILE)
        return if (f.isFile) fromJson(f.readText()) else emptyList()
    }

    fun write(dir: File, cards: List<Card>) {
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(toJson(cards))
        val dst = File(dir, FILE)
        if (dst.exists()) dst.delete()
        tmp.renameTo(dst)
    }
}
