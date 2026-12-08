package app.lecturetranscriber

import android.os.Build
import java.io.File

/** ビルド時に要求した ARM 命令セット。 */
enum class RequiredIsa(val label: String) {
    NONE("なし"), DOTPROD("dotprod"), I8MM("i8mm")
}

/** 端末の CPU 情報。 */
data class CpuInfo(
    val features: Set<String>,
    val cores: Int,
    val socManufacturer: String?,
    val socModel: String?,
) {
    /** /proc/cpuinfo から Features を読めたか。 */
    val featuresKnown: Boolean get() = features.isNotEmpty()
    val hasDotprod: Boolean get() = "asimddp" in features
    val hasI8mm: Boolean get() = "i8mm" in features

    fun summary(): String {
        val soc = listOfNotNull(socManufacturer, socModel).filter { it.isNotBlank() }.joinToString(" ").ifEmpty { "不明" }
        val dot = if (!featuresKnown) "不明" else if (hasDotprod) "あり" else "なし"
        val i8 = if (!featuresKnown) "不明" else if (hasI8mm) "あり" else "なし"
        return "SoC: $soc / コア数: $cores / dotprod(asimddp): $dot / i8mm: $i8"
    }

    companion object {
        /**
         * /proc/cpuinfo の本文から命令セット名を取り出す。
         * big.LITTLE ではコアごとに Features が違いうるので、全コアに共通するものだけを返す
         * （片方のコアにしか無い命令を使うと、そのコアで SIGILL になるため）。
         * arm の "Features" と x86 の "flags" の両方を見る。
         */
        fun parseFeatures(cpuinfo: String): Set<String> {
            val perCore = cpuinfo.lineSequence()
                .mapNotNull { line ->
                    val idx = line.indexOf(':')
                    if (idx < 0) return@mapNotNull null
                    val key = line.substring(0, idx).trim().lowercase()
                    if (key != "features" && key != "flags") return@mapNotNull null
                    line.substring(idx + 1).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()
                }
                .toList()
            if (perCore.isEmpty()) return emptySet()
            return perCore.reduce { a, b -> a intersect b }
        }

        fun read(): CpuInfo {
            val text = try {
                File("/proc/cpuinfo").readText()
            } catch (_: Exception) {
                ""
            }
            val soc = Build.VERSION.SDK_INT >= 31
            return CpuInfo(
                features = parseFeatures(text),
                cores = Runtime.getRuntime().availableProcessors(),
                socManufacturer = if (soc) Build.SOC_MANUFACTURER else null,
                socModel = if (soc) Build.SOC_MODEL else null,
            )
        }
    }
}

/** ビルドが要求する命令セットと端末 CPU の互換判定。ネイティブライブラリを読み込む前に使う。 */
object CompatCheck {
    /** ggmlArmArch（例: armv8.2-a+dotprod+i8mm）から要求する命令セットを決める。 */
    fun requiredIsa(armArch: String): RequiredIsa = when {
        armArch.contains("i8mm") -> RequiredIsa.I8MM
        armArch.contains("dotprod") -> RequiredIsa.DOTPROD
        else -> RequiredIsa.NONE
    }

    /**
     * 非対応ならエラー文を返す。対応（または判定不要）なら null。
     * arm64 以外（x86_64 のエミュレーターなど）では判定しない。
     * Features を読めなかったときは判定できないので null（止めない）。
     */
    fun errorMessage(armArch: String, isArm64: Boolean, cpu: CpuInfo): String? {
        if (!isArm64 || !cpu.featuresKnown) return null
        return when (requiredIsa(armArch)) {
            RequiredIsa.I8MM ->
                if (cpu.hasI8mm) null else "この端末は i8mm に非対応です。dotprod 版の APK を入れてください"
            RequiredIsa.DOTPROD ->
                if (cpu.hasDotprod) null else "この端末は dotprod に非対応です。このアプリは動かせません"
            RequiredIsa.NONE -> null
        }
    }

    fun isArm64(): Boolean = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"

    fun errorMessage(cpu: CpuInfo): String? = errorMessage(BuildConfig.GGML_ARM_ARCH, isArm64(), cpu)
}
