package app.lecturetranscriber.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.BuildConfig
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo

/** 使っているモデルと、ライセンス（名前とライセンス名だけ）。README のライセンス表に合わせる。 */
private val LICENSES = listOf(
    "CrispASR（文字起こしの実行）" to "MIT",
    "Cohere Transcribe 2 Nano（文字起こし）" to "Apache 2.0",
    "pyannote segmentation 3.0（話者の区切り）" to "MIT",
    "NVIDIA TitaNet-Large（声の特徴）" to "CC-BY 4.0",
)

/** このアプリについて: バージョン・CPU・使っているモデルとライセンス。 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val cpu = remember { CpuInfo.read() }
    val compatError = remember { CompatCheck.errorMessage(cpu) }

    Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState())) {
        SubScreenHeader("このアプリについて", onBack)

        compatError?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        AboutHeading("バージョン")
        AboutText("v${BuildConfig.VERSION_NAME} / ${BuildConfig.GGML_ARM_ARCH}")

        AboutHeading("この端末の CPU")
        AboutText(cpu.summary())

        AboutHeading("使っているモデルとライセンス")
        LICENSES.forEach { (name, license) ->
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(name, style = MaterialTheme.typography.bodyLarge)
                Text(license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        AboutText("要約に使うモデルは、ダウンロード元の配布ページに書かれたライセンスに従います。詳しくは README に書いてあります。")
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun AboutHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun AboutText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}
