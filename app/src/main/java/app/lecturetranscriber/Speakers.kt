package app.lecturetranscriber

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 発話の区切り（turn）。[local] はその区間（スライス）の中だけで通じる pyannote の番号。 */
data class SpeechTurn(val startMs: Long, val endMs: Long, val local: Int) {
    val durationMs: Long get() = endMs - startMs
}

/** 声の特徴からグループ分けした発話。[speaker] は録音全体で通じる 0 始まりの番号。 */
data class LabeledTurn(val startMs: Long, val endMs: Long, val speaker: Int)

/** speakers.json の内容。[lineStartsMs] と [speakers] は同じ長さで、本文の行（開始時刻）ごとの話者番号。 */
data class SpeakerData(
    val lineStartsMs: List<Long>,
    val speakers: List<Int>,
    /** 話者の名前（番号がそのまま添字）。 */
    val names: List<String>,
    /** 人数の指定。0 は自動。 */
    val requestedSpeakers: Int = 0,
) {
    /** 番号に対する名前。足りなければ既定名。 */
    fun nameOf(speaker: Int): String = names.getOrNull(speaker)?.takeIf { it.isNotBlank() } ?: Speakers.defaultName(speaker)

    /** 使われている話者の数（番号の最大 + 1）。 */
    val count: Int get() = maxOf((speakers.maxOrNull() ?: -1) + 1, names.size)

    fun rename(speaker: Int, name: String): SpeakerData {
        val list = names.toMutableList()
        while (list.size <= speaker) list.add(Speakers.defaultName(list.size))
        list[speaker] = name.trim().ifEmpty { Speakers.defaultName(speaker) }
        return copy(names = list)
    }
}

/** 話者の割り当て・グループ番号の扱い・本文への名前付け。Android に依存しない（JVM のユニットテスト対象）。 */
object Speakers {
    const val FILE = "speakers.json"

    fun defaultName(speaker: Int): String = "話者${speaker + 1}"

    // ---------------------------------------------------------------- 区切りの作成

    /**
     * pyannote が各マス（[gridMs] ミリ秒ずつ）に付けた話者番号（無音・判定なしは負）から、発話の区切りを作る。
     * 同じ番号が続く所を 1 つにまとめ、同じ番号どうしの間の短い無音（[bridgeGapMs] 以下）は埋める。
     * マスの時刻は区間の開始 [sliceStartMs] からの並びで、区間の長さ [sliceEndMs] を超えないように切る。
     */
    fun turnsFromGrid(labels: IntArray, gridMs: Long, sliceStartMs: Long, sliceEndMs: Long, bridgeGapMs: Long = 600): List<SpeechTurn> {
        require(gridMs > 0)
        val runs = ArrayList<SpeechTurn>()
        var i = 0
        while (i < labels.size) {
            val l = labels[i]
            if (l < 0) { i++; continue }
            var j = i + 1
            while (j < labels.size && labels[j] == l) j++
            val s = sliceStartMs + i * gridMs
            val e = minOf(sliceStartMs + j * gridMs, sliceEndMs)
            if (e > s) runs.add(SpeechTurn(s, e, l))
            i = j
        }
        // 同じ番号どうしの間の短い無音を埋める
        val merged = ArrayList<SpeechTurn>()
        for (r in runs) {
            val last = merged.lastOrNull()
            if (last != null && last.local == r.local && r.startMs - last.endMs <= bridgeGapMs) {
                merged[merged.size - 1] = last.copy(endMs = r.endMs)
            } else {
                merged.add(r)
            }
        }
        return merged
    }

    /** 声の特徴を取る範囲（開始, 終了のミリ秒）。[minMs] 未満の発話は捨て（null）、長い発話は先頭から最大 [maxMs]。 */
    fun embedRange(turn: SpeechTurn, minMs: Long = 500, maxMs: Long = 10_000): Pair<Long, Long>? {
        if (turn.durationMs < minMs) return null
        return turn.startMs to (turn.startMs + minOf(turn.durationMs, maxMs))
    }

    // ---------------------------------------------------------------- グループ分け

    /** ベクトルの長さを 1 にそろえる（コサイン類似度が内積になる）。長さ 0 はそのまま。 */
    fun l2Normalize(v: FloatArray): FloatArray {
        var sum = 0.0
        for (x in v) sum += x.toDouble() * x
        val n = Math.sqrt(sum)
        if (n < 1e-12) return v.copyOf()
        return FloatArray(v.size) { (v[it] / n).toFloat() }
    }

    /** ラベルを、先に出てきた順の番号（0, 1, 2 …）に付け直す。負（未割り当て）はそのまま。 */
    fun renumberByAppearance(labels: IntArray): IntArray {
        val map = HashMap<Int, Int>()
        return IntArray(labels.size) { i ->
            val l = labels[i]
            if (l < 0) l else map.getOrPut(l) { map.size }
        }
    }

    /** 等間隔に最大 [max] 個の添字を選ぶ（n ≤ max なら全部）。 */
    fun subsampleIndices(n: Int, max: Int): IntArray {
        if (n <= max) return IntArray(n) { it }
        return IntArray(max) { (it.toLong() * n / max).toInt() }
    }

    /**
     * [embeddings]（長さ 1 にそろえた特徴）をグループ分けする。戻り値は録音全体で通じる番号（先に出てきた順）。
     * [nativeCluster] は CrispASR の crispasr_speaker_cluster_abi 相当（特徴の行列, 個数, 次元, しきい値, 最大人数 → 番号）。
     * 内部が個数の 3 乗に近い時間がかかるので、[maxForCluster] を超えるときは等間隔に選んだ分だけをまとめ、
     * 残りは一番近いグループの中心に入れる。[requested] が 2 以上なら、その人数にそろえる（個数が足りなければ減る）。
     */
    fun cluster(
        embeddings: List<FloatArray>,
        requested: Int,
        maxSpeakers: Int = MAX_SPEAKERS,
        threshold: Float = AUTO_THRESHOLD,
        maxForCluster: Int = MAX_FOR_CLUSTER,
        nativeCluster: (FloatArray, Int, Int, Float, Int) -> IntArray,
    ): IntArray {
        val n = embeddings.size
        if (n == 0) return IntArray(0)
        val dim = embeddings[0].size
        val limit = if (requested >= 2) requested.coerceAtMost(maxSpeakers) else maxSpeakers
        // 人数の指定があるときは、しきい値を 1 より大きくして、指定の人数になるまで必ず統合させる
        val thr = if (requested >= 2) FORCE_THRESHOLD else threshold

        val picked = subsampleIndices(n, maxForCluster)
        val flat = FloatArray(picked.size * dim)
        for ((row, idx) in picked.withIndex()) System.arraycopy(embeddings[idx], 0, flat, row * dim, dim)
        val sub = nativeCluster(flat, picked.size, dim, thr, limit)
        require(sub.size == picked.size) { "グループ分けの結果の数が合いません" }

        val labels = IntArray(n) { -1 }
        for ((row, idx) in picked.withIndex()) labels[idx] = sub[row]
        if (picked.size < n) {
            val k = (sub.maxOrNull() ?: -1) + 1
            val centroids = Array(k) { FloatArray(dim) }
            for ((row, idx) in picked.withIndex()) {
                val c = centroids[sub[row]]
                val e = embeddings[idx]
                for (d in 0 until dim) c[d] += e[d]
            }
            val cn = centroids.map { l2Normalize(it) }
            for (i in 0 until n) {
                if (labels[i] >= 0) continue
                var best = 0
                var bestSim = Float.NEGATIVE_INFINITY
                for (c in 0 until k) {
                    var dot = 0f
                    for (d in 0 until dim) dot += cn[c][d] * embeddings[i][d]
                    if (dot > bestSim) { bestSim = dot; best = c }
                }
                labels[i] = best
            }
        }
        return renumberByAppearance(labels)
    }

    const val MAX_SPEAKERS = 8
    const val AUTO_THRESHOLD = 0.5f
    const val FORCE_THRESHOLD = 1.1f
    const val MAX_FOR_CLUSTER = 600

    // ---------------------------------------------------------------- 行への割り当て

    /**
     * 本文の各行（開始時刻 [lineStartsMs]。終了は次の行の開始、最後の行は [endMs]）に、時間の重なりが最も大きい話者を割り当てる。
     * 重なりが無い行は直前の行の話者（先頭の行は、最初に見つかった話者。話者がまったく無ければ 0）。
     */
    fun assignLines(lineStartsMs: List<Long>, endMs: Long, turns: List<LabeledTurn>): IntArray {
        val n = lineStartsMs.size
        val out = IntArray(n) { -1 }
        if (n == 0) return out
        val sorted = turns.filter { it.endMs > it.startMs && it.speaker >= 0 }.sortedBy { it.startMs }
        val maxDur = sorted.maxOfOrNull { it.endMs - it.startMs } ?: 0L
        for (i in 0 until n) {
            val a = lineStartsMs[i]
            val b = if (i + 1 < n) lineStartsMs[i + 1] else maxOf(endMs, a)
            // 開始が (a - 最長の発話) 以降のものだけ見ればよい
            var lo = 0
            var hi = sorted.size
            val from = a - maxDur
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (sorted[mid].startMs < from) lo = mid + 1 else hi = mid
            }
            val overlap = HashMap<Int, Long>()
            var k = lo
            while (k < sorted.size && sorted[k].startMs < b) {
                val t = sorted[k]
                val ov = minOf(b, t.endMs) - maxOf(a, t.startMs)
                if (ov > 0) overlap[t.speaker] = (overlap[t.speaker] ?: 0L) + ov
                k++
            }
            // 重なりが同じ長さなら、小さい番号を採る（結果を毎回同じにするため）
            val best = overlap.entries.maxWithOrNull(compareBy<Map.Entry<Int, Long>>({ it.value }, { -it.key }))
            if (best != null) out[i] = best.key
        }
        val first = out.firstOrNull { it >= 0 } ?: 0
        var prev = first
        for (i in 0 until n) {
            if (out[i] < 0) out[i] = prev else prev = out[i]
        }
        return out
    }

    // ---------------------------------------------------------------- speakers.json

    fun encode(d: SpeakerData): String {
        val o = JSONObject()
        o.put("version", 1)
        o.put("requestedSpeakers", d.requestedSpeakers)
        o.put("names", JSONArray(d.names))
        val lines = JSONArray()
        for (i in d.lineStartsMs.indices) lines.put(JSONArray().put(d.lineStartsMs[i]).put(d.speakers[i]))
        o.put("lines", lines)
        return o.toString(2)
    }

    /** 壊れていたら null。 */
    fun decode(text: String): SpeakerData? = try {
        val o = JSONObject(text)
        val namesArr = o.optJSONArray("names")
        val names = if (namesArr == null) emptyList() else List(namesArr.length()) { namesArr.getString(it) }
        val arr = o.getJSONArray("lines")
        val starts = ArrayList<Long>(arr.length())
        val spk = ArrayList<Int>(arr.length())
        for (i in 0 until arr.length()) {
            val pair = arr.getJSONArray(i)
            starts.add(pair.getLong(0))
            spk.add(pair.getInt(1))
        }
        SpeakerData(starts, spk, names, o.optInt("requestedSpeakers", 0))
    } catch (_: Exception) {
        null
    }

    fun read(dir: File): SpeakerData? {
        val f = File(dir, FILE)
        return if (f.isFile) try { decode(f.readText()) } catch (_: Exception) { null } else null
    }

    @Synchronized
    fun write(dir: File, data: SpeakerData) {
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(encode(data))
        val dst = File(dir, FILE)
        try {
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** 話者の名前だけを書き換える（今の speakers.json を読み直してから書く）。 */
    @Synchronized
    fun rename(dir: File, speaker: Int, name: String): SpeakerData? {
        val cur = read(dir) ?: return null
        val next = cur.rename(speaker, name)
        write(dir, next)
        return next
    }

    fun delete(dir: File) {
        File(dir, FILE).delete()
    }

    // ---------------------------------------------------------------- 本文との対応

    /**
     * [lines] の各行の話者番号。開始時刻が一致する行は保存された値、一致しない行（文字起こしのやり直しなどで変わった）は直前の行の値。
     * 話者の情報が無ければ null。
     */
    fun speakersForLines(lines: List<TranscriptLine>, data: SpeakerData?): IntArray? {
        if (data == null || data.lineStartsMs.isEmpty() || lines.isEmpty()) return null
        val map = HashMap<Long, Int>(data.lineStartsMs.size * 2)
        for (i in data.lineStartsMs.indices) map.putIfAbsent(data.lineStartsMs[i], data.speakers[i])
        var prev = data.speakers.first()
        return IntArray(lines.size) { i ->
            map[lines[i].startMs]?.also { prev = it } ?: prev
        }
    }

    /** 話者の情報があれば、各行の本文を「名前: 本文」にした行を返す（要約・質問・カード・書き出し用）。無ければそのまま。 */
    fun labelLines(lines: List<TranscriptLine>, data: SpeakerData?): List<TranscriptLine> {
        val spk = speakersForLines(lines, data) ?: return lines
        return lines.mapIndexed { i, l -> if (l.text.isEmpty()) l else l.copy(text = data!!.nameOf(spk[i]) + ": " + l.text) }
    }
}
