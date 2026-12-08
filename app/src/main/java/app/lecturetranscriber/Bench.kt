package app.lecturetranscriber

import android.os.Build
import java.io.File

/** 1 回の測定結果。 */
data class BenchResult(
    val device: String,
    val abi: String,
    val backend: String,
    val language: String,
    val threads: Int,
    val audioSec: Double,
    val loadSec: Double,
    val transcribeSec: Double,
    val vmHwmKb: Long,
    val vmRssKb: Long,
    val segments: List<Segment>,
    val cpu: String = "",
    val buildInfo: String = "",
) {
    /** 音声秒 ÷ 処理秒。 */
    val speedX: Double get() = if (transcribeSec > 0) audioSec / transcribeSec else 0.0

    fun summary(): String = buildString {
        appendLine("端末: $device ($abi)")
        if (buildInfo.isNotEmpty()) appendLine("ビルド: $buildInfo")
        if (cpu.isNotEmpty()) appendLine("CPU: $cpu")
        appendLine("バックエンド: $backend / 言語: $language / スレッド: $threads")
        appendLine("音声の長さ: %.1f 秒".format(audioSec))
        appendLine("モデル読み込み: %.2f 秒".format(loadSec))
        appendLine("文字起こし: %.2f 秒（%.2f倍速）".format(transcribeSec, speedX))
        append("メモリ: ピーク(VmHWM) ${vmHwmKb / 1024} MB / 現在(VmRSS) ${vmRssKb / 1024} MB")
    }

    fun fullText(): String = buildString {
        appendLine(summary())
        appendLine()
        for (s in segments) appendLine("[${AudioUtils.formatMmSs(s.t0Ms)}] ${s.text.trim()}")
    }

    /** bench.log 用のタブ区切り 1 行。 */
    fun logLine(timestamp: String): String = listOf(
        timestamp, device, abi, backend, language, threads.toString(),
        "%.2f".format(audioSec), "%.2f".format(loadSec), "%.2f".format(transcribeSec),
        "%.3f".format(speedX), vmHwmKb.toString(), vmRssKb.toString(), segments.size.toString(), buildInfo, cpu,
    ).joinToString("\t")

    companion object {
        fun deviceName(): String = Build.MODEL
        fun abi(): String = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

        /** /proc/self/status から "VmHWM:  1234 kB" の数値(kB)を読む。 */
        fun readStatusKb(key: String): Long = try {
            File("/proc/self/status").readLines()
                .firstOrNull { it.startsWith("$key:") }
                ?.filter { it.isDigit() }?.toLongOrNull() ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }
}
