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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import app.lecturetranscriber.DiarModels
import app.lecturetranscriber.DiarizeJobs
import app.lecturetranscriber.LlmEngine
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.LlmModel
import app.lecturetranscriber.LlmModels
import app.lecturetranscriber.LlmStore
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

private fun llmStatusText(context: android.content.Context, model: LlmModel): String {
    val f = LlmStore.file(context, model)
    return if (f.isFile) "状態: あり（%.1f MB）\n%s".format(f.length() / 1048576.0, f.absolutePath)
    else "状態: なし\n置き場所: ${f.absolutePath}"
}

/** 設定: モデル・言語とスレッド数・要約モデル・情報。 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    var showGlossary by remember { mutableStateOf(false) }
    if (showGlossary) {
        GlossaryScreen(initialCourse = "", onBack = { showGlossary = false })
        return
    }
    SettingsMain(onBack = onBack, onOpenGlossary = { showGlossary = true })
}

@Composable
private fun SettingsMain(onBack: () -> Unit, onOpenGlossary: () -> Unit) {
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
    var liveOn by remember { mutableStateOf(AppSettings.liveTranscribe(context)) }
    var liveThreads by remember { mutableStateOf(AppSettings.liveThreads(context)) }

    var llmModel by remember { mutableStateOf(AppSettings.llmModel(context)) }
    var llmThreads by remember { mutableStateOf(AppSettings.llmThreads(context)) }
    var llmStatus by remember { mutableStateOf(llmStatusText(context, llmModel)) }
    var llmDownloadLabel by remember { mutableStateOf<String?>(null) }
    var llmDownloadFraction by remember { mutableStateOf<Float?>(null) }
    var llmImporting by remember { mutableStateOf(false) }
    var llmImportProgress by remember { mutableStateOf<Float?>(null) }
    var llmError by remember { mutableStateOf<String?>(null) }
    var confirmDeleteLlm by remember { mutableStateOf(false) }

    var diarStatus by remember { mutableStateOf(diarModelStatusText(context)) }
    var diarDownloadLabel by remember { mutableStateOf<String?>(null) }
    var diarDownloadFraction by remember { mutableStateOf<Float?>(null) }
    var diarError by remember { mutableStateOf<String?>(null) }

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

    val llmPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val model = llmModel
        busy = true
        llmImporting = true
        llmImportProgress = 0f
        llmError = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LlmEngine.close()
                    LlmStore.importFrom(context, model, uri) { p -> llmImportProgress = p }
                }
                llmStatus = llmStatusText(context, model)
            } catch (e: Exception) {
                llmError = "取り込みに失敗: ${e.message}"
            } finally {
                llmImportProgress = null
                llmImporting = false
                busy = false
            }
        }
    }

    fun downloadLlm() {
        val model = llmModel
        busy = true
        llmError = null
        llmDownloadFraction = 0f
        llmDownloadLabel = "接続中…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LlmEngine.close()
                    LlmStore.download(
                        context, model,
                        onProgress = { done, total ->
                            llmDownloadFraction = (done.toFloat() / total).coerceIn(0f, 1f)
                            llmDownloadLabel = "%.1f / %.1f MB（%d%%）".format(done / 1048576.0, total / 1048576.0, done * 100 / total)
                        },
                        onVerifying = {
                            llmDownloadFraction = null
                            llmDownloadLabel = "サイズとハッシュを確認中…"
                        },
                    )
                }
                llmStatus = llmStatusText(context, model)
            } catch (e: Exception) {
                llmError = "ダウンロードに失敗: ${e.message}"
            } finally {
                llmDownloadFraction = null
                llmDownloadLabel = null
                busy = false
            }
        }
    }

    fun downloadDiar() {
        busy = true
        diarError = null
        diarDownloadFraction = 0f
        diarDownloadLabel = "接続中…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    DiarModels.download(
                        context,
                        onProgress = { done, total ->
                            diarDownloadFraction = (done.toFloat() / total).coerceIn(0f, 1f)
                            diarDownloadLabel = "%.1f / %.1f MB（%d%%）".format(done / 1048576.0, total / 1048576.0, done * 100 / total)
                        },
                        onVerifying = {
                            diarDownloadFraction = null
                            diarDownloadLabel = "サイズとハッシュを確認中…"
                        },
                    )
                }
                diarStatus = diarModelStatusText(context)
            } catch (e: Exception) {
                diarError = "ダウンロードに失敗: ${e.message}"
                diarStatus = diarModelStatusText(context)
            } finally {
                diarDownloadFraction = null
                diarDownloadLabel = null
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

    if (confirmDeleteLlm) {
        AlertDialog(
            onDismissRequest = { confirmDeleteLlm = false },
            title = { Text("${llmModel.label} を削除しますか") },
            text = { Text("端末内のモデルファイルを消します。また使うときは、ダウンロードか取り込みをやり直します。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteLlm = false
                    LlmEngine.close()
                    LlmStore.delete(context, llmModel)
                    llmStatus = llmStatusText(context, llmModel)
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteLlm = false }) { Text("やめる") } },
        )
    }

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

        Text("録音しながら文字起こし", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Switch(
                checked = liveOn,
                onCheckedChange = {
                    liveOn = it
                    AppSettings.setLiveTranscribe(context, it)
                },
            )
            Text(if (liveOn) "オン（録音中にも文字起こしを進めます）" else "オフ（録音を止めてから文字起こしします）")
        }
        Text("録音中のスレッド数（少ないほど発熱と電池の消費を抑えられます）", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..4).forEach { n ->
                FilterChip(
                    selected = liveThreads == n,
                    onClick = {
                        liveThreads = n
                        AppSettings.setLiveThreads(context, n)
                    },
                    enabled = liveOn,
                    label = { Text("$n") },
                )
            }
        }
        Text(
            "※ 録音中も CPU を使うので、端末が温まり、電池が減ります。長い録音では「オフ」にすると抑えられます。録音を始めた時点の設定が使われます",
            style = MaterialTheme.typography.bodySmall,
        )

        Text("情報", style = MaterialTheme.typography.titleMedium)
        Text("CPU: ${cpu.summary()}", style = MaterialTheme.typography.bodySmall)
        Text("ビルド: v${BuildConfig.VERSION_NAME} / ${BuildConfig.GGML_ARM_ARCH}", style = MaterialTheme.typography.bodySmall)
        compatError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall) }

        Text("要約モデル", style = MaterialTheme.typography.titleMedium)
        Text("要約・質問・単語カードに使う、端末内で動く言語モデルです。", style = MaterialTheme.typography.bodySmall)
        LlmModels.ALL.forEach { m ->
            FilterChip(
                selected = llmModel.id == m.id,
                onClick = {
                    llmModel = m
                    AppSettings.setLlmModel(context, m)
                    llmStatus = llmStatusText(context, m)
                    llmError = null
                },
                enabled = !busy && !LlmJobs.anyRunning(),
                label = { Text(m.label) },
            )
        }
        Text(llmStatus, style = MaterialTheme.typography.bodySmall)
        val llmExists = LlmStore.exists(context, llmModel)
        if (!llmExists || llmDownloadLabel != null) {
            Button(onClick = { downloadLlm() }, enabled = !busy) { Text("ダウンロード（${llmModel.sizeText()}）") }
            Text(
                "Wi-Fi 推奨（モバイル通信だと ${llmModel.sizeText()} の通信量がかかります）。途中で切れても、次回は続きから再開します。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        llmDownloadLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        llmDownloadFraction?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { llmPicker.launch(arrayOf("*/*")) }, enabled = !busy) { Text("取り込む（.gguf）") }
            if (llmExists) {
                OutlinedButton(onClick = { confirmDeleteLlm = true }, enabled = !busy && !LlmJobs.anyRunning()) {
                    Text("削除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (llmImporting) {
            llmImportProgress?.let {
                if (it >= 0f) LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        llmError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Text("要約モデルのスレッド数", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..8).forEach { n ->
                FilterChip(
                    selected = llmThreads == n,
                    onClick = {
                        llmThreads = n
                        AppSettings.setLlmThreads(context, n)
                    },
                    label = { Text("$n") },
                )
            }
        }
        Text("※ 既定は文字起こしと同じ（今は $threads）。変えると、次の要約でモデルを開き直します", style = MaterialTheme.typography.bodySmall)
        Text("※ 端末内で動かすので時間がかかります。要約の質はモデルによって変わります", style = MaterialTheme.typography.bodySmall)

        Text("話者の区別モデル（${DiarModels.TOTAL_SIZE_TEXT}）", style = MaterialTheme.typography.titleMedium)
        Text("会議の録音で、誰が話したかを区別するためのモデルです（話者の区切りと、声の特徴の 2 つ）。", style = MaterialTheme.typography.bodySmall)
        Text(diarStatus, style = MaterialTheme.typography.bodySmall)
        val diarExists = DiarModels.allExist(context)
        if (!diarExists || diarDownloadLabel != null) {
            Button(onClick = { downloadDiar() }, enabled = !busy) { Text("ダウンロード（${DiarModels.TOTAL_SIZE_TEXT}）") }
            Text("Wi-Fi 推奨。途中で切れても、次回は続きから再開します。", style = MaterialTheme.typography.bodySmall)
        }
        diarDownloadLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        diarDownloadFraction?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        if (diarExists) {
            OutlinedButton(onClick = { DiarModels.delete(context); diarStatus = diarModelStatusText(context) }, enabled = !busy && !DiarizeJobs.anyRunning()) {
                Text("削除", color = MaterialTheme.colorScheme.error)
            }
        }
        diarError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text(
            "※ モデルのライセンス: 話者の区切り（pyannote segmentation 3.0）は MIT、声の特徴（NVIDIA TitaNet-Large）は CC-BY 4.0。詳しくは README に書いてあります",
            style = MaterialTheme.typography.bodySmall,
        )

        Text("用語集", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = onOpenGlossary, enabled = !busy) { Text("用語集を編集") }
        Text("", Modifier.padding(16.dp))
    }
}
