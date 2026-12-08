package app.lecturetranscriber

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 飛ばしてよい無音の区間（ミリ秒）。前後の余白は取り除いたあとの範囲。 */
data class SilenceRange(val startMs: Long, val endMs: Long)

/**
 * 無音を飛ばす再生のための、無音区間の検出。Android に依存しない純粋な計算（JVM のユニットテスト対象）。
 * 50ms ごとの RMS → 録音ごとのしきい値 → しきい値より小さい状態が 1.5 秒以上続いた区間 → 前後 0.3 秒の余白を残す。
 */
object SilenceDetector {
    const val FRAME_MS = 50
    const val MIN_SILENCE_MS = 1500L
    const val MARGIN_MS = 300L

    /** −50dBFS 相当の振幅（フルスケールを 1 としたとき）。 */
    val FLOOR_RMS: Float = Math.pow(10.0, -50.0 / 20.0).toFloat()

    /** 1 フレームのサンプル数。 */
    fun frameSamples(sampleRate: Int = AudioUtils.SAMPLE_RATE): Int = sampleRate * FRAME_MS / 1000

    /**
     * PCM16 を [frameSamples] ごとに区切って RMS（フルスケール 1）を求める。端数のフレームは捨てる。
     * 長い録音は何回かに分けて読むので、区切りが [frameSamples] の倍数になるようにして呼ぶ。
     */
    fun rmsFrames(pcm: ShortArray, frameSamples: Int): FloatArray {
        val n = pcm.size / frameSamples
        val out = FloatArray(n)
        for (f in 0 until n) {
            var sum = 0.0
            val base = f * frameSamples
            for (i in 0 until frameSamples) {
                val v = pcm[base + i] / 32768.0
                sum += v * v
            }
            out[f] = Math.sqrt(sum / frameSamples).toFloat()
        }
        return out
    }

    /** 小さい方から [p]（0〜1）の位置の値。空なら 0。 */
    fun percentile(values: FloatArray, p: Double): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sortedArray()
        val idx = (p * (sorted.size - 1)).toInt().coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }

    /** 録音ごとのしきい値: RMS の 20 パーセンタイルの 2 倍と、−50dBFS 相当の大きいほう。 */
    fun threshold(rms: FloatArray): Float = maxOf(percentile(rms, 0.20) * 2f, FLOOR_RMS)

    /**
     * しきい値より小さいフレームが [minSilenceMs] 以上続いた区間を無音とし、前後 [marginMs] を残した範囲を返す。
     * 余白を引いて長さが 0 以下になる区間は含めない。結果は時刻順で、重ならない。
     */
    fun detect(
        rms: FloatArray,
        threshold: Float = threshold(rms),
        frameMs: Int = FRAME_MS,
        minSilenceMs: Long = MIN_SILENCE_MS,
        marginMs: Long = MARGIN_MS,
    ): List<SilenceRange> {
        val out = ArrayList<SilenceRange>()
        var i = 0
        while (i < rms.size) {
            if (rms[i] >= threshold) { i++; continue }
            var j = i + 1
            while (j < rms.size && rms[j] < threshold) j++
            val startMs = i.toLong() * frameMs
            val endMs = j.toLong() * frameMs
            if (endMs - startMs >= minSilenceMs) {
                val a = startMs + marginMs
                val b = endMs - marginMs
                if (b > a) out.add(SilenceRange(a, b))
            }
            i = j
        }
        return out
    }

    /** 再生位置 [posMs] が無音区間の中なら、飛ばす先（区間の終わり）。そうでなければ null。[ranges] は時刻順。 */
    fun skipTarget(ranges: List<SilenceRange>, posMs: Long): Long? {
        var lo = 0
        var hi = ranges.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (ranges[mid].startMs <= posMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (ans < 0) return null
        val r = ranges[ans]
        return if (posMs < r.endMs) r.endMs else null
    }

    fun totalSkippedMs(ranges: List<SilenceRange>): Long = ranges.sumOf { it.endMs - it.startMs }

    // ---------------------------------------------------------------- silence.json

    fun encode(ranges: List<SilenceRange>): String {
        val o = JSONObject()
        o.put("version", 1)
        val arr = JSONArray()
        for (r in ranges) arr.put(JSONArray().put(r.startMs).put(r.endMs))
        o.put("ranges", arr)
        return o.toString()
    }

    /** 壊れていたら null。 */
    fun decode(text: String): List<SilenceRange>? = try {
        val arr = JSONObject(text).getJSONArray("ranges")
        List(arr.length()) { i -> arr.getJSONArray(i).let { SilenceRange(it.getLong(0), it.getLong(1)) } }
    } catch (_: Exception) {
        null
    }
}

/** silence.json（無音区間の検出結果）の保存と、録音からの計算。 */
object SilenceStore {
    const val FILE = "silence.json"

    fun read(dir: File): List<SilenceRange>? {
        val f = File(dir, FILE)
        return if (f.isFile) try { SilenceDetector.decode(f.readText()) } catch (_: Exception) { null } else null
    }

    fun write(dir: File, ranges: List<SilenceRange>) {
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(SilenceDetector.encode(ranges))
        try {
            Files.move(tmp.toPath(), File(dir, FILE).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), File(dir, FILE).toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** 1 回に読む長さ（60 秒。フレームの倍数）。 */
    private const val CHUNK_SAMPLES = 60 * AudioUtils.SAMPLE_RATE

    /** [wav] を [CHUNK_SAMPLES] ずつ読んで RMS を集める（全体をメモリに載せない）。重い処理。 */
    fun computeRms(wav: WavStream): FloatArray {
        val frame = SilenceDetector.frameSamples()
        val chunk = CHUNK_SAMPLES / frame * frame
        val total = wav.totalSamples
        val out = FloatArray((total / frame).toInt())
        var pos = 0L
        var fi = 0
        while (pos < total) {
            val n = minOf(chunk.toLong(), total - pos).toInt()
            val rms = SilenceDetector.rmsFrames(wav.readShorts(pos, n), frame)
            System.arraycopy(rms, 0, out, fi, rms.size)
            fi += rms.size
            pos += n
        }
        return out
    }

    /** 保存済みがあればそれを、無ければ計算して保存して返す。重い処理（バックグラウンドから呼ぶ）。 */
    fun loadOrCompute(dir: File): List<SilenceRange> {
        read(dir)?.let { return it }
        val ranges = WavStream(File(dir, RecordingStore.AUDIO)).use { wav ->
            SilenceDetector.detect(computeRms(wav))
        }
        write(dir, ranges)
        return ranges
    }
}
