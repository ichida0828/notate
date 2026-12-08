package app.lecturetranscriber

/** 簡単な Markdown（見出し・箇条書き・太字）の読み取り。表示用ライブラリは使わず、Android に依存しない形で持つ。 */
sealed interface MdBlock {
    data class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock
    /** [marker] は「•」または「1.」のような番号。[indent] は入れ子の深さ（0 から）。 */
    data class Bullet(val indent: Int, val marker: String, val spans: List<MdSpan>) : MdBlock
    data class Paragraph(val spans: List<MdSpan>) : MdBlock
    object Blank : MdBlock
}

data class MdSpan(val text: String, val bold: Boolean)

object Markdown {
    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val BULLET = Regex("^(\\s*)[-*+・]\\s+(.*)$")
    private val NUMBERED = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")

    /** `**太字**` を分ける。閉じていない `**` はそのまま文字として残す。 */
    fun inline(text: String): List<MdSpan> {
        val out = ArrayList<MdSpan>()
        var i = 0
        val sb = StringBuilder()
        while (i < text.length) {
            val open = text.indexOf("**", i)
            if (open < 0) break
            val close = text.indexOf("**", open + 2)
            if (close < 0) break
            sb.append(text, i, open)
            if (sb.isNotEmpty()) { out.add(MdSpan(sb.toString(), false)); sb.setLength(0) }
            val inner = text.substring(open + 2, close)
            if (inner.isNotEmpty()) out.add(MdSpan(inner, true))
            i = close + 2
        }
        sb.append(text, i, text.length)
        if (sb.isNotEmpty()) out.add(MdSpan(sb.toString(), false))
        return out
    }

    fun parse(text: String): List<MdBlock> {
        val out = ArrayList<MdBlock>()
        for (raw in text.lines()) {
            val line = raw.trimEnd()
            val h = HEADING.matchEntire(line)
            val b = BULLET.matchEntire(line)
            val n = NUMBERED.matchEntire(line)
            when {
                line.isBlank() -> if (out.lastOrNull() !is MdBlock.Blank && out.isNotEmpty()) out.add(MdBlock.Blank)
                h != null -> out.add(MdBlock.Heading(h.groupValues[1].length, inline(h.groupValues[2].trim())))
                b != null -> out.add(MdBlock.Bullet(b.groupValues[1].length / 2, "•", inline(b.groupValues[2].trim())))
                n != null -> out.add(MdBlock.Bullet(n.groupValues[1].length / 2, n.groupValues[2] + ".", inline(n.groupValues[3].trim())))
                else -> out.add(MdBlock.Paragraph(inline(line.trim())))
            }
        }
        while (out.lastOrNull() is MdBlock.Blank) out.removeAt(out.size - 1)
        return out
    }
}
