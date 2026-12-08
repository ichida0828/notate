package app.lecturetranscriber

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 板書写真 1 枚。[sec] は録音開始からの秒数（録音のあとで足した写真は null）。 */
data class PhotoEntry(val name: String, val sec: Double?) {
    val ms: Long? get() = sec?.let { (it * 1000).toLong() }
}

/** photos.json の読み書き。Android に依存しない（org.json はテストでは別途追加）。 */
object PhotoJson {
    fun encode(list: List<PhotoEntry>): String {
        val arr = JSONArray()
        for (p in list) {
            val o = JSONObject()
            o.put("name", p.name)
            if (p.sec != null) o.put("sec", p.sec)
            arr.put(o)
        }
        return JSONObject().put("photos", arr).toString(2)
    }

    /** 壊れていたら空。 */
    fun decode(text: String): List<PhotoEntry> = try {
        val arr = JSONObject(text).optJSONArray("photos")
        if (arr == null) emptyList() else List(arr.length()) {
            val o = arr.getJSONObject(it)
            PhotoEntry(o.getString("name"), if (o.has("sec")) o.getDouble("sec") else null)
        }
    } catch (_: Exception) {
        emptyList()
    }
}

/** 録音フォルダの `photos/` と `photos.json`。Android に依存しない。 */
object PhotoStore {
    const val DIR = "photos"
    const val INDEX = "photos.json"

    fun dir(rec: File) = File(rec, DIR)

    fun file(rec: File, name: String) = File(dir(rec), name)

    /** 時刻つきを時刻順、時刻なしをファイル名（撮影ミリ秒）順で末尾に並べる。 */
    fun order(list: List<PhotoEntry>): List<PhotoEntry> {
        fun key(p: PhotoEntry) = p.name.substringBefore('.').toLongOrNull() ?: Long.MAX_VALUE
        val timed = list.filter { it.sec != null }.sortedWith(compareBy({ it.sec }, { key(it) }, { it.name }))
        val untimed = list.filter { it.sec == null }.sortedWith(compareBy({ key(it) }, { it.name }))
        return timed + untimed
    }

    /**
     * 写真の一覧。photos.json にあってもファイルが無いものは除き、
     * ファイルだけあって photos.json に無いもの（途中で落ちた場合など）は時刻なしとして足す。
     */
    fun list(rec: File): List<PhotoEntry> {
        val idx = File(rec, INDEX)
        val saved = if (idx.isFile) PhotoJson.decode(idx.readText()) else emptyList()
        val existing = dir(rec).listFiles { f -> f.isFile && f.length() > 0 }?.map { it.name }?.toSet() ?: emptySet()
        val known = saved.filter { it.name in existing }
        val extra = (existing - known.map { it.name }.toSet()).map { PhotoEntry(it, null) }
        return order(known + extra)
    }

    /** 保存先のファイルを決める（フォルダも作る）。同じ名前があれば 1 ミリ秒ずらす。 */
    @Synchronized
    fun newFile(rec: File, nowMs: Long): File {
        dir(rec).mkdirs()
        var t = nowMs
        while (File(dir(rec), "$t.jpg").exists()) t++
        return File(dir(rec), "$t.jpg")
    }

    @Synchronized
    fun add(rec: File, name: String, sec: Double?) {
        val idx = File(rec, INDEX)
        val saved = if (idx.isFile) PhotoJson.decode(idx.readText()) else emptyList()
        idx.writeText(PhotoJson.encode(saved.filter { it.name != name } + PhotoEntry(name, sec)))
    }

    @Synchronized
    fun remove(rec: File, name: String) {
        file(rec, name).delete()
        val idx = File(rec, INDEX)
        if (!idx.isFile) return
        idx.writeText(PhotoJson.encode(PhotoJson.decode(idx.readText()).filter { it.name != name }))
    }

    /** 縮小して読むときの inSampleSize。長いほうの辺が [maxPx] 以上のまま残る最大の 2 のべき乗。 */
    fun sampleSize(width: Int, height: Int, maxPx: Int): Int {
        var s = 1
        val longSide = maxOf(width, height)
        while (longSide / (s * 2) >= maxPx) s *= 2
        return s
    }
}
