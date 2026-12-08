package app.lecturetranscriber.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.BuildConfig
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.ModelDownloader
import app.lecturetranscriber.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun modelStatusText(context: android.content.Context): String {
    val f = ModelStore.modelFile(context)
    return if (f.exists()) "モデル: あり（%.1f MB）\n%s".format(f.length() / 1048576.0, f.absolutePath)
    else "モデル: なし\n置き場所: ${f.absolutePath}"
}

/** 設定: モデル・言語とスレッド数・情報。 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val cpu = remember { CpuInfo.read() }
    val compatError = remember { CompatCheck.errorMessage(cpu) }

    var modelStatus by remember { mutableStateOf(modelStatusText(context)) }
    var busy by remember { mutableStateOf(false) }
    var downloadLabel by remember { mutableStateOf<String?>(null) }
    var downloadFraction by remember { mutableStateOf<Float?>(null) }
    var importProgress by remember { mutableStateOf<Float?>(null) }
    var importing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var language by remember { mutableStateOf(AppSettings.language(context)) }
    var threads by remember { mutableStateOf(AppSettings.threads(context)) }

    KeepScreenOn(busy)
    // ダウンロード・取り込み中は、処理を途中で手放さないよう戻れなくする
    BackHandler(enabled = busy) {}

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        importing = true
        importProgress = 0f
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { ModelStore.importFrom(context, uri) { p -> importProgress = p } }
                modelStatus = modelStatusText(context)
            } catch (e: Exception) {
                error = "モデルの取り込みに失敗: ${e.message}"
            } finally {
                importProgress = null
                importing = false
                busy = false
            }
        }
    }

    fun download() {
        busy = true
        error = null
        downloadFraction = 0f
        downloadLabel = "接続中…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ModelDownloader.download(
                        context,
                        onProgress = { done, total ->
                            downloadFraction = (done.toFloat() / total).coerceIn(0f, 1f)
                            downloadLabel = "%.1f / %.1f MB（%d%%）".format(done / 1048576.0, total / 1048576.0, done * 100 / total)
                        },
                        onVerifying = {
                            downloadFraction = null
                            downloadLabel = "サイズとハッシュを確認中…"
                        },
                    )
                }
                modelStatus = modelStatusText(context)
            } catch (e: Exception) {
                error = "ダウンロードに失敗: ${e.message}"
            } finally {
                downloadFraction = null
                downloadLabel = null
                busy = false
            }
        }
    }

    val modelExists = ModelStore.modelFile(context).exists()

    Column(
        Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
            Text("設定", style = MaterialTheme.typography.titleLarge)
        }

        Text("文字起こしモデル", style = MaterialTheme.typography.titleMedium)
        Text(modelStatus, style = MaterialTheme.typography.bodySmall)
        if (!modelExists || downloadLabel != null) {
            Button(onClick = { download() }, enabled = !busy) { Text("モデルをダウンロード（504MB）") }
            Text(
                "Wi-Fi 推奨（モバイル通信だと 504MB の通信量がかかります）。途中で切れても、次回は続きから再開します。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        downloadLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        downloadFraction?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        OutlinedButton(onClick = { modelPicker.launch(arrayOf("*/*")) }, enabled = !busy) { Text("モデルを取り込む（.gguf）") }
        if (importing) {
            importProgress?.let {
                if (it >= 0f) LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (busy) Text("処理中は戻れません", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Text("言語", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ja" to "日本語", "en" to "英語", null to "自動").forEach { (code, label) ->
                FilterChip(
                    selected = language == code,
                    onClick = {
                        language = code
                        AppSettings.setLanguage(context, code)
                    },
                    label = { Text(label) },
                )
            }
        }

        Text("スレッド数", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..8).forEach { n ->
                FilterChip(
                    selected = threads == n,
                    onClick = {
                        threads = n
                        AppSettings.setThreads(context, n)
                    },
                    label = { Text("$n") },
                )
            }
        }
        Text("※ スレッド数を変えると、次の文字起こしでモデルを開き直します（読み込みに時間がかかります）", style = MaterialTheme.typography.bodySmall)

        Text("情報", style = MaterialTheme.typography.titleMedium)
        Text("CPU: ${cpu.summary()}", style = MaterialTheme.typography.bodySmall)
        Text("ビルド: v${BuildConfig.VERSION_NAME} / ${BuildConfig.GGML_ARM_ARCH}", style = MaterialTheme.typography.bodySmall)
        compatError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall) }

        Text("要約モデル（準備中）", style = MaterialTheme.typography.titleMedium)
        Text("", Modifier.padding(16.dp))
    }
}
