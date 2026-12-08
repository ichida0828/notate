package app.lecturetranscriber

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 用語集の 1 項目。[term] が正しい表記、[aliases] がよくある誤認識。 */
data class GlossaryEntry(val term: String, val aliases: List<String> = emptyList())

/** 用語集の純粋な処理（置き換え・指示文・JSON）。Android に依存しない。 */
object Glossary {
    /** 科目なしの録音が使う用語集の名前。 */
    const val COMMON = "共通"

    private const val MAX_PROMPT_ENTRIES = 150

    /** 「a, b，c、d」を分けて、空と重複を除く。 */
    fun parseAliases(text: String): List<String> =
        text.split(',', '，', '、', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun formatAliases(aliases: List<String>): String = aliases.joinToString(", ")

    /** 空の用語を除く。 */
    fun clean(entries: List<GlossaryEntry>): List<GlossaryEntry> =
        entries.map { GlossaryEntry(it.term.trim(), it.aliases.map { a -> a.trim() }.filter { a -> a.isNotEmpty() }.distinct()) }
            .filter { it.term.isNotEmpty() }

    /**
     * 決まった文字列の置き換え。[text] の中の誤認識を正しい表記へ直し、(結果, 置き換えた件数) を返す。
     * 1 回の走査で、長い誤認識を先に当てる。すでに正しい表記の一部になっている箇所
     * （例: 誤認識「フーリエ」が「フーリエ変換」の中にあるとき）は直さない。
     */
    fun replace(text: String, entries: List<GlossaryEntry>): Pair<String, Int> {
        data class Rule(val alias: String, val term: String)
        val rules = clean(entries)
            .flatMap { e -> e.aliases.filter { it != e.term }.map { Rule(it, e.term) } }
            .distinctBy { it.alias }
            .sortedByDescending { it.alias.length }
        if (rules.isEmpty() || text.isEmpty()) return text to 0

        val sb = StringBuilder(text.length)
        var count = 0
        var i = 0
        while (i < text.length) {
            var matched: Rule? = null
            for (r in rules) {
                if (text.startsWith(r.alias, i) && !insideTerm(text, i, r.alias, r.term)) {
                    matched = r
                    break
                }
            }
            if (matched != null) {
                sb.append(matched.term)
                i += matched.alias.length
                count++
            } else {
                sb.append(text[i])
                i++
            }
        }
        return sb.toString() to count
    }

    /** [pos] にある [alias] が、正しい表記 [term] の一部としてすでに現れているか。 */
    private fun insideTerm(text: String, pos: Int, alias: String, term: String): Boolean {
        if (term.length <= alias.length) return false
        var k = term.indexOf(alias)
        while (k >= 0) {
            if (pos - k >= 0 && text.startsWith(term, pos - k)) return true
            k = term.indexOf(alias, k + 1)
        }
        return false
    }

    private val TIME_PREFIX = Regex("^\\[\\d+:\\d{2}:\\d{2}]\\s?")

    /** transcript.txt 全体に [replace] をかける。行頭の `[hh:mm:ss]` には触れない。 */
    fun replaceInTranscript(text: String, entries: List<GlossaryEntry>): Pair<String, Int> {
        var total = 0
        val out = StringBuilder(text.length)
        val lines = text.split("\n")
        for ((i, line) in lines.withIndex()) {
            val m = TIME_PREFIX.find(line)
            val head = m?.value ?: ""
            val (body, n) = replace(line.substring(head.length), entries)
            total += n
            out.append(head).append(body)
            if (i < lines.size - 1) out.append('\n')
        }
        return out.toString() to total
    }

    /** 指示文に足す「この授業の用語」。項目が無ければ空文字。 */
    fun promptSection(entries: List<GlossaryEntry>): String {
        val list = clean(entries).take(MAX_PROMPT_ENTRIES)
        if (list.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("この授業の用語（正しい表記）:\n")
        for (e in list) {
            sb.append("- ").append(e.term)
            if (e.aliases.isNotEmpty()) sb.append("（よくある誤認識: ").append(e.aliases.joinToString("、")).append("）")
            sb.append('\n')
        }
        sb.append("文字起こしには音声認識の誤りが含まれます。上の誤認識らしい語は、正しい表記に直して使ってください。\n")
        return sb.toString()
    }

    fun toJson(entries: List<GlossaryEntry>): String {
        val arr = JSONArray()
        for (e in clean(entries)) {
            arr.put(JSONObject().put("term", e.term).put("aliases", JSONArray(e.aliases)))
        }
        return arr.toString(2)
    }

    /** 壊れていたら空。 */
    fun fromJson(text: String): List<GlossaryEntry> = try {
        val arr = JSONArray(text)
        clean(List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val a = o.optJSONArray("aliases")
            GlossaryEntry(o.optString("term", ""), if (a == null) emptyList() else List(a.length()) { a.getString(it) })
        })
    } catch (_: Exception) {
        emptyList()
    }

    /** 科目名をファイル名にする（使えない文字は %XX にして、別の科目と重ならないようにする）。 */
    fun fileNameFor(course: String): String {
        val name = course.trim().ifEmpty { COMMON }
        val sb = StringBuilder()
        for ((idx, ch) in name.withIndex()) {
            val bad = ch in "/\\:*?\"<>|%" || ch.code < 0x20 || (idx == 0 && ch == '.')
            if (bad) sb.append("%%%02X".format(ch.code and 0xFF)) else sb.append(ch)
        }
        return sb.toString() + ".json"
    }
}

/** 用語集の保存（files/glossary/<科目名>.json）と、録音の本文への適用。 */
object GlossaryStore {
    fun dir(context: Context): File = File(context.getExternalFilesDir(null), "glossary")

    /** 科目名が空なら「共通」。 */
    fun read(context: Context, course: String): List<GlossaryEntry> = read(dir(context), course)

    fun read(dir: File, course: String): List<GlossaryEntry> {
        val f = File(dir, Glossary.fileNameFor(course))
        return if (f.isFile) Glossary.fromJson(f.readText()) else emptyList()
    }

    fun write(context: Context, course: String, entries: List<GlossaryEntry>) = write(dir(context), course, entries)

    fun write(dir: File, course: String, entries: List<GlossaryEntry>) {
        dir.mkdirs()
        val f = File(dir, Glossary.fileNameFor(course))
        val cleaned = Glossary.clean(entries)
        if (cleaned.isEmpty()) f.delete() else f.writeText(Glossary.toJson(cleaned))
    }

    /**
     * 録音の transcript.txt に用語集を適用する。元のファイルは transcript.orig.txt として 1 回だけ残す。
     * session.json の transcriptBytes も更新する（再開時の切り詰めがずれないように）。戻り値は置き換えた件数。
     */
    fun applyToRecording(dir: File, entries: List<GlossaryEntry>): Int {
        val f = File(dir, RecordingStore.TRANSCRIPT)
        if (!f.isFile) return 0
        val (replaced, count) = Glossary.replaceInTranscript(f.readText(), entries)
        if (count == 0) return 0
        val orig = File(dir, "transcript.orig.txt")
        if (!orig.exists()) f.copyTo(orig)
        f.writeText(replaced)
        SessionStore.read(dir)?.let { SessionStore.write(dir, it.copy(transcriptBytes = f.length())) }
        return count
    }
}
