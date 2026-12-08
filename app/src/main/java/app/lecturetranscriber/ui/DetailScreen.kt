package app.lecturetranscriber.ui

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.JobState
import app.lecturetranscriber.ModelStore
import app.lecturetranscriber.RecordingEntry
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.SessionInfo
import app.lecturetranscriber.SessionStore
import app.lecturetranscriber.TranscriptFormat
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 詳しい画面（録音 1 件）。文字起こしの実行は [TranscriptionJobs] が持つので、離れても続く。 */
@Composable
fun DetailScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val rec by RecordingState.state.collectAsState()
    val jobs by TranscriptionJobs.states.collectAsState()
    val job = jobs[id] ?: JobState()

    val dir = remember(id) { File(RecordingStore.root(context), id) }
    var entry by remember { mutableStateOf<RecordingEntry?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var fileText by remember { mutableStateOf("") }
    var reloadTick by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var courses by remember { mutableStateOf<List<String>>(emptyList()) }

    val compatError = remember { CompatCheck.errorMessage(CpuInfo.read()) }
    val modelExists = remember { ModelStore.modelFile(context).exists() }

    KeepScreenOn(job.running)

    // ブロックが終わるたび・終わったとき・編集したときに読み直す
    LaunchedEffect(id, job.finishedSeq, job.progress?.blockIndex, reloadTick) {
        val (info, text) = withContext(Dispatchers.IO) {
            SessionStore.read(dir) to (File(dir, RecordingStore.TRANSCRIPT).takeIf { it.isFile }?.readText() ?: "")
        }
        entry = info?.let { RecordingEntry(id, dir, it, text.isNotEmpty()) }
        fileText = text
        loaded = true
    }

    val e = entry
    // 実行中はライブ本文、それ以外はファイルの中身
    val bodyText = if (job.running) job.liveText else fileText
    val recordingNow = rec.activeId == id
    val otherBusy = (TranscriptionJobs.anyRunning() && !job.running) || rec.recording

    Column(
        Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
            Text(e?.info?.displayTitle() ?: "録音", style = MaterialTheme.typography.titleLarge)
        }

        if (e == null) {
            Text(if (loaded) "この録音は見つかりません" else "読み込み中…")
            return@Column
        }
        val info = e.info

        if (info.course.isNotBlank()) Text("科目: ${info.course}", style = MaterialTheme.typography.titleSmall)
        Text(
            "${SessionInfo.formatDateTime(info.startedAtMs)}　長さ ${TranscriptFormat.formatDuration(info.durationSec)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (info.bookmarks.isNotEmpty()) {
            Text("★ " + info.bookmarks.joinToString("　") { TranscriptFormat.formatHms((it * 1000).toLong()) }, style = MaterialTheme.typography.bodySmall)
        }

        OutlinedButton(
            onClick = {
                scope.launch {
                    courses = withContext(Dispatchers.IO) { RecordingStore.courses(RecordingStore.list(RecordingStore.root(context))) }
                    showEdit = true
                }
            },
        ) { Text("名前と科目を編集") }

        // 文字起こしの操作
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val label = when {
                info.transcribed -> "やり直す"
                info.transcribedSamples > 0 -> "続きから"
                else -> "文字起こし"
            }
            Button(
                onClick = {
                    message = null
                    if (!TranscriptionJobs.start(context, id)) message = "ほかの文字起こしか録音が動いています"
                },
                enabled = info.isFinished && !job.running && !otherBusy && modelExists && compatError == null,
            ) { Text(label) }
            if (job.running) OutlinedButton(onClick = { TranscriptionJobs.cancel(id) }) { Text("中止") }
        }
        if (!modelExists) Text("文字起こしのモデルがありません。設定から入れてください", color = MaterialTheme.colorScheme.error)
        compatError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (otherBusy) Text("ほかの文字起こしか録音が動いているため、今は始められません", style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        if (job.running) {
            val p = job.progress
            if (p != null) {
                Text(
                    "進捗: %s / %s（ブロック %d 完了）　%.1f倍速".format(
                        TranscriptFormat.formatDuration(p.doneSec), TranscriptFormat.formatDuration(p.totalSec), p.blockIndex, p.speedX,
                    ),
                )
                LinearProgressIndicator(progress = { (p.doneSec / p.totalSec).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else {
                Text("文字起こし中（モデルを読み込み、最初のブロックを処理しています）")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        job.summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        job.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        // 本文
        Text("文字起こし", style = MaterialTheme.typography.titleMedium)
        if (bodyText.isEmpty()) {
            Text("まだありません", style = MaterialTheme.typography.bodySmall)
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(bodyText)) }) { Text("コピー") }
                OutlinedButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, info.displayTitle())
                            .putExtra(Intent.EXTRA_TEXT, bodyText)
                        context.startActivity(Intent.createChooser(send, "共有"))
                    },
                ) { Text("共有") }
            }
            SelectionContainer { Text(bodyText, style = MaterialTheme.typography.bodySmall) }
        }

        OutlinedButton(
            onClick = { showDelete = true },
            enabled = !recordingNow && !job.running && info.isFinished,
        ) { Text("削除", color = MaterialTheme.colorScheme.error) }
        if (recordingNow || job.running) {
            Text("録音中・文字起こし中の録音は削除できません", style = MaterialTheme.typography.bodySmall)
        }
        Text("", Modifier.padding(16.dp))
    }

    if (showEdit && e != null) {
        EditMetaDialog(
            initialTitle = e.info.title,
            initialCourse = e.info.course,
            titleHint = SessionInfo.displayTitle("", e.info.startedAtMs),
            courses = courses,
            onDismiss = { showEdit = false },
            onSave = { title, course ->
                showEdit = false
                scope.launch {
                    withContext(Dispatchers.IO) { RecordingStore.updateMeta(dir, title, course) }
                    reloadTick++
                }
            },
        )
    }
    if (showDelete) {
        ConfirmDeleteDialog(
            onDismiss = { showDelete = false },
            onConfirm = {
                showDelete = false
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { RecordingStore.delete(dir) }
                    if (ok) onBack() else message = "削除できませんでした"
                }
            },
        )
    }
}
