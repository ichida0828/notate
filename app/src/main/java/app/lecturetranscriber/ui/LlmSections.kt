package app.lecturetranscriber.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.Glossary
import app.lecturetranscriber.GlossaryStore
import app.lecturetranscriber.LlmJobState
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.LlmKind
import app.lecturetranscriber.LlmStore
import app.lecturetranscriber.SummaryKind
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 言語モデルを使えない理由（使えるなら null）。 */
@Composable
fun llmUnavailableReason(): String? {
    val context = LocalContext.current
    val compat = remember { CompatCheck.errorMessage(CpuInfo.read()) }
    val jobs by LlmJobs.states.collectAsState()
    // 設定で入れた・消したあとに戻ってきたときのため、状態が変わるたびに確かめる
    val model = AppSettings.llmModel(context)
    val exists = remember(jobs, model) { LlmStore.exists(context, model) }
    return when {
        compat != null -> compat
        !exists -> "要約モデルがありません。設定の「要約モデル」から入れてください"
        else -> null
    }
}

/** 詳しい画面の「要約」の区画。 */
@Composable
fun SummarySection(id: String, dir: File, recordingKind: String, hasTranscript: Boolean) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val jobs by LlmJobs.states.collectAsState()
    val llm = jobs[id] ?: LlmJobState()
    val trJobs by TranscriptionJobs.states.collectAsState()
    val transcribing = trJobs.values.any { it.running }
    val otherBusy = jobs.any { (k, v) -> v.running && k != id } || transcribing
    val unavailable = llmUnavailableReason()

    // 録音の種類（講義／会議）に合わせた既定。種類を切り替えたら、既定も変わる
    var kindName by rememberSaveable(id, recordingKind) { mutableStateOf(SummaryKind.defaultFor(recordingKind).name) }
    val kind = SummaryKind.valueOf(kindName)
    var saved by remember(id) { mutableStateOf("") }
    var message by remember(id) { mutableStateOf<String?>(null) }

    // 保存済みの要約を、開いたときと処理が終わったときに読む
    LaunchedEffect(id, llm.finishedSeq) {
        saved = withContext(Dispatchers.IO) { File(dir, LlmJobs.SUMMARY_FILE).takeIf { it.isFile }?.readText() ?: "" }
    }

    val summarizing = llm.running && llm.kind == LlmKind.SUMMARY
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("要約", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryKind.entries.forEach { k ->
                FilterChip(selected = kind == k, onClick = { kindName = k.name }, enabled = !llm.running, label = { Text(k.label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    message = null
                    if (!LlmJobs.summarize(context, id, kind)) message = "ほかの処理が動いています"
                },
                enabled = hasTranscript && !llm.running && !otherBusy && unavailable == null,
            ) { Text(if (saved.isNotEmpty()) "要約し直す" else "要約する") }
            if (summarizing) OutlinedButton(onClick = { LlmJobs.cancel(id) }) { Text("中止") }
        }
        if (!hasTranscript) Text("先に文字起こしをしてください", style = MaterialTheme.typography.bodySmall)
        unavailable?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (otherBusy && !llm.running) Text("ほかの文字起こしか言語モデルの処理が動いているため、今は始められません", style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (summarizing) {
            Text(llm.status, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (llm.kind == LlmKind.SUMMARY) llm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val shown = if (summarizing && llm.stream.isNotEmpty()) llm.stream else saved
        if (shown.isNotEmpty()) {
            MarkdownText(shown)
            if (!summarizing) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(saved)) }) { Text("要約をコピー") }
                    OutlinedButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, saved)
                        context.startActivity(Intent.createChooser(send, "共有"))
                    }) { Text("要約を共有") }
                }
            }
        }
        Text(
            "※ 端末内の AI が作ります。時間がかかり、間違いを含むことがあります。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** 詳しい画面の「用語集」の区画（編集への入口と、本文への適用）。 */
@Composable
fun GlossarySection(dir: File, course: String, hasTranscript: Boolean, busy: Boolean, onEdit: () -> Unit, onApplied: () -> Unit) {
    val context = LocalContext.current
    val name = course.ifBlank { Glossary.COMMON }
    var message by remember { mutableStateOf<String?>(null) }
    var count by remember(name) { mutableStateOf(GlossaryStore.read(context, name).size) }
    LaunchedEffect(name, busy) { count = GlossaryStore.read(context, name).size }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("用語集（$name・${count}件）", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onEdit) { Text("用語集を編集") }
            OutlinedButton(
                onClick = {
                    val entries = GlossaryStore.read(context, name)
                    val n = GlossaryStore.applyToRecording(dir, entries)
                    message = if (n > 0) "${n} 件を置き換えました（元の本文は transcript.orig.txt に残しました）" else "置き換える語はありませんでした"
                    if (n > 0) onApplied()
                },
                enabled = hasTranscript && !busy && count > 0,
            ) { Text("用語集で直す") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
