package app.lecturetranscriber.ui

import androidx.compose.foundation.layout.width

import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.material3.ButtonDefaults

import android.net.Uri
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.DiarModels
import app.lecturetranscriber.DiarizeJobs
import app.lecturetranscriber.Engine
import app.lecturetranscriber.LlmEngine
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.LlmModel
import app.lecturetranscriber.LlmModels
import app.lecturetranscriber.LlmStore
import app.lecturetranscriber.ModelDownloader
import app.lecturetranscriber.ModelStore
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** モデルの種類。ダウンロード・取り込み・削除の対象を決める。 */
private sealed class ModelTarget {
    object Asr : ModelTarget()
    data class Llm(val model: LlmModel) : ModelTarget()
    object Diar : ModelTarget()
}

/** モデルの管理: 3 つのモデルの状態を一覧にし、ダウンロード・取り込み・削除をする。 */
@Composable
fun ModelsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ファイルの有無を読み直させるための番号（ダウンロード・取り込み・削除のあとに増やす）
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    // 進行中の対象。ダウンロードか取り込みのどちらか 1 つだけ
    var active by remember { mutableStateOf<ModelTarget?>(null) }
    var activeIsImport by remember { mutableStateOf(false) }
    var fraction by remember { mutableStateOf<Float?>(null) }
    var progressLabel by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorTarget by remember { mutableStateOf<ModelTarget?>(null) }
    var confirmDelete by remember { mutableStateOf<ModelTarget?>(null) }
    var importTarget by remember { mutableStateOf<ModelTarget?>(null) }

    KeepScreenOn(busy)
    // ダウンロード・取り込み中は、処理を途中で手放さないよう戻れなくする
    BackHandler(enabled = busy) {}

    val selectedLlm = remember(refresh) { AppSettings.llmModel(context) }

    fun fail(target: ModelTarget, message: String) {
        error = message
        errorTarget = target
    }

    fun begin(target: ModelTarget, isImport: Boolean) {
        busy = true
        active = target
        activeIsImport = isImport
        error = null
        errorTarget = null
        fraction = if (isImport) null else 0f
        progressLabel = if (isImport) "取り込み中…" else "接続中…"
    }

    fun end() {
        busy = false
        active = null
        fraction = null
        progressLabel = null
        refresh++
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = importTarget
        importTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        begin(target, isImport = true)
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when (target) {
                        is ModelTarget.Asr -> ModelStore.importFrom(context, uri) { p -> fraction = p.takeIf { it >= 0f } }
                        is ModelTarget.Llm -> {
                            LlmEngine.close()
                            LlmStore.importFrom(context, target.model, uri) { p -> fraction = p.takeIf { it >= 0f } }
                        }
                        is ModelTarget.Diar -> Unit
                    }
                }
            } catch (e: Exception) {
                fail(target, if (target is ModelTarget.Asr) "モデルの取り込みに失敗: ${e.message}" else "取り込みに失敗: ${e.message}")
            } finally {
                end()
            }
        }
    }

    fun download(target: ModelTarget) {
        begin(target, isImport = false)
        val onProgress = { done: Long, total: Long ->
            fraction = (done.toFloat() / total).coerceIn(0f, 1f)
            progressLabel = "%d%%".format(done * 100 / total)
        }
        val onVerifying = {
            fraction = null
            progressLabel = "確認中…"
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when (target) {
                        is ModelTarget.Asr -> ModelDownloader.download(context, onProgress = onProgress, onVerifying = onVerifying)
                        is ModelTarget.Llm -> {
                            LlmEngine.close()
                            LlmStore.download(context, target.model, onProgress = onProgress, onVerifying = onVerifying)
                        }
                        is ModelTarget.Diar -> DiarModels.download(context, onProgress = onProgress, onVerifying = onVerifying)
                    }
                }
            } catch (e: Exception) {
                fail(target, "ダウンロードに失敗: ${e.message}")
            } finally {
                end()
            }
        }
    }

    confirmDelete?.let { target ->
        val name = when (target) {
            is ModelTarget.Asr -> "文字起こしのモデル"
            is ModelTarget.Llm -> target.model.label
            is ModelTarget.Diar -> "話者の区別のモデル"
        }
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("$name を削除しますか") },
            text = { Text("端末内のモデルファイルを消します。また使うときは、ダウンロードか取り込みをやり直します。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    when (target) {
                        is ModelTarget.Asr -> {
                            Engine.close()
                            val f = ModelStore.modelFile(context)
                            f.delete()
                            File(f.parentFile, f.name + ".part").delete()
                        }
                        is ModelTarget.Llm -> {
                            LlmEngine.close()
                            LlmStore.delete(context, target.model)
                        }
                        is ModelTarget.Diar -> DiarModels.delete(context)
                    }
                    refresh++
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("やめる") } },
        )
    }

    // 要約モデル: 選んでいるものは常に出す。ほかは入っているものだけ出す
    val llmRows = remember(refresh) {
        LlmModels.ALL.filter { it.id == selectedLlm.id || LlmStore.exists(context, it) }
    }
    val freeText = remember(refresh) { freeSpaceText(context) }

    Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState())) {
        SubScreenHeader("モデルの管理", onBack, backEnabled = !busy)
        Text(
            "端末の空き容量  $freeText",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )

        val asrInstalled = ModelStore.modelFile(context).exists().also { refresh }
        ModelRow(
            icon = Icons.Filled.Edit,
            title = "文字起こし",
            detail = "Cohere Transcribe 2 Nano・504MB",
            installed = asrInstalled,
            activeState = rowState(ModelTarget.Asr, active, activeIsImport, fraction, progressLabel),
            busy = busy,
            error = error.takeIf { errorTarget == ModelTarget.Asr },
            canDelete = !TranscriptionJobs.anyRunning(),
            onDownload = { download(ModelTarget.Asr) },
            onImport = { importTarget = ModelTarget.Asr; picker.launch(arrayOf("*/*")) },
            onDelete = { confirmDelete = ModelTarget.Asr },
        )
        llmRows.forEach { m ->
            val target = ModelTarget.Llm(m)
            ModelRow(
                icon = Icons.Filled.List,
                title = if (llmRows.size > 1 && m.id == selectedLlm.id) "要約（選択中）" else "要約",
                detail = "${m.label.substringBefore("（")}・${m.sizeText()}",
                installed = LlmStore.exists(context, m).also { refresh },
                activeState = rowState(target, active, activeIsImport, fraction, progressLabel),
                busy = busy,
                error = error.takeIf { errorTarget == target },
                canDelete = !LlmJobs.anyRunning(),
                onDownload = { download(target) },
                onImport = { importTarget = target; picker.launch(arrayOf("*/*")) },
                onDelete = { confirmDelete = target },
            )
        }
        ModelRow(
            icon = Icons.Filled.Person,
            title = "話者の区別",
            detail = "${DiarModels.TOTAL_SIZE_TEXT.removePrefix("約 ")}・話者の区別に使います",
            installed = DiarModels.allExist(context).also { refresh },
            activeState = rowState(ModelTarget.Diar, active, activeIsImport, fraction, progressLabel),
            busy = busy,
            error = error.takeIf { errorTarget == ModelTarget.Diar },
            canDelete = !DiarizeJobs.anyRunning(),
            onDownload = { download(ModelTarget.Diar) },
            // 話者の区別のモデルは 2 つのファイルなので、取り込みには対応しない
            onImport = null,
            onDelete = { confirmDelete = ModelTarget.Diar },
        )

        if (busy) {
            Text(
                "処理中は戻れません",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        Text(
            "Wi-Fi で入れるのがおすすめです。途中で切れても、次は続きから始めます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** 行に出す進行状況。この行が対象でなければ null。 */
private class RowProgress(val isImport: Boolean, val fraction: Float?, val label: String?)

private fun rowState(target: ModelTarget, active: ModelTarget?, isImport: Boolean, fraction: Float?, label: String?): RowProgress? =
    if (active == target) RowProgress(isImport, fraction, label) else null

/** モデル 1 つ分の行。状態の文・進み具合の線・ボタン／メニューを出す。 */
@Composable
private fun ModelRow(
    icon: ImageVector,
    title: String,
    detail: String,
    installed: Boolean,
    activeState: RowProgress?,
    busy: Boolean,
    error: String?,
    canDelete: Boolean,
    onDownload: () -> Unit,
    onImport: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    activeState != null -> Text(
                        if (activeState.isImport) "取り込み中" else "ダウンロード中 ${activeState.label ?: ""}".trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    installed -> Text("入っています", style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.done)
                    else -> Text("未導入", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (activeState == null) {
                if (installed) {
                    IconButton(onClick = { menu = true }, enabled = !busy) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "メニュー")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("削除", color = MaterialTheme.colorScheme.error) },
                            enabled = canDelete,
                            onClick = { menu = false; onDelete() },
                        )
                        if (onImport != null) {
                            DropdownMenuItem(
                                text = { Text("ファイルから取り込む（.gguf）") },
                                onClick = { menu = false; onImport() },
                            )
                        }
                    }
                } else {
                    // 小さめの黒い（ダークでは白い）ボタン。青は選択中と進み具合だけに使う
                    Button(
                        onClick = onDownload,
                        enabled = !busy,
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface,
                            contentColor = MaterialTheme.colorScheme.surface,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                    ) { Text("ダウンロード", style = MaterialTheme.typography.labelLarge) }
                    if (onImport == null) {
                        // 「︙」の無い行でも、ボタンの右端を他の行とそろえる
                        Spacer(Modifier.width(48.dp))
                    } else {
                        IconButton(onClick = { menu = true }, enabled = !busy) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "メニュー")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("ファイルから取り込む（.gguf）") },
                                onClick = { menu = false; onImport() },
                            )
                        }
                    }
                }
            }
        }
        if (activeState != null) {
            Spacer(Modifier.height(8.dp))
            val f = activeState.fraction
            if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** 端末の空き容量の文（例: 12.3 GB）。読めなければ「不明」。 */
private fun freeSpaceText(context: android.content.Context): String = try {
    val dir = context.getExternalFilesDir(null) ?: context.filesDir
    val free = StatFs(dir.path).availableBytes
    if (free >= 1_000_000_000L) "%.1f GB".format(free / 1e9) else "%d MB".format(free / 1_000_000L)
} catch (_: Exception) {
    "不明"
}
