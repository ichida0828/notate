package app.lecturetranscriber.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AudioImporter
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.ModelStore
import app.lecturetranscriber.RecordingEntry
import app.lecturetranscriber.RecordingSearch
import app.lecturetranscriber.RecordingService
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.SessionInfo
import app.lecturetranscriber.TranscriptFormat
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ホーム: 録音・取り込み・検索・録音一覧。 */
@Composable
fun HomeScreen(
    onOpenDetail: (String) -> Unit,
    onOpenSettings: () -> Unit,
    startRecordingRequest: Boolean = false,
    onStartRecordingHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val compatError = remember { CompatCheck.errorMessage(CpuInfo.read()) }
    // 設定から戻ったときに作り直されるので、モデルを入れた直後も正しく出る
    val modelExists = remember { ModelStore.modelFile(context).exists() }

    val rec by RecordingState.state.collectAsState()
    val jobs by TranscriptionJobs.states.collectAsState()

    var recordings by remember { mutableStateOf<List<RecordingEntry>>(emptyList()) }
    var recoveredMessage by remember { mutableStateOf<String?>(null) }
    var recovered by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    var query by remember { mutableStateOf("") }
    var courseFilter by remember { mutableStateOf<String?>(null) }
    var transcripts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    var importing by remember { mutableStateOf(false) }
    KeepScreenOn(importing)

    // 録音中のカードの「写真」ボタン用（カメラから戻ったときに受け取れるよう、画面の最上位で用意する）
    val photoActions = rememberPhotoActions(onAdded = {}, onError = { error = it })

    // 文字起こしの進捗（ブロックが終わるたび）や録音の開始・終了で一覧を読み直す
    val jobKey = jobs.entries.joinToString { "${it.key}:${it.value.running}:${it.value.progress?.blockIndex}:${it.value.finishedSeq}" }
    LaunchedEffect(rec.activeId, rec.finishedSeq, jobKey, refreshTick) {
        if (!recovered) {
            // 起動時: 中断された録音を復元してから一覧を出す
            val fixed = withContext(Dispatchers.IO) {
                RecordingStore.recoverInterrupted(RecordingStore.root(context), RecordingState.state.value.activeId)
            }
            if (fixed.isNotEmpty()) recoveredMessage = "中断された録音を復元しました（${fixed.size} 件）"
            recovered = true
        }
        recordings = withContext(Dispatchers.IO) { RecordingStore.list(RecordingStore.root(context)) }
    }

    // 検索語があるときだけ、文字起こし本文を読む
    LaunchedEffect(recordings, query) {
        transcripts = if (query.isBlank()) emptyMap() else withContext(Dispatchers.IO) {
            recordings.filter { it.hasTranscript }.associate { it.id to runCatching { it.transcriptFile.readText() }.getOrDefault("") }
        }
    }

    fun beginRecording() {
        error = null
        recoveredMessage = null
        RecordingService.start(context)
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 通知が拒否されても録音はできる（通知バーに出ないだけ）
        beginRecording()
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            error = "マイクの権限が許可されませんでした"
        } else if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            beginRecording()
        }
    }

    fun requestRecording() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            beginRecording()
        }
    }

    // クイック設定のタイルから、権限の確認つきで録音を始めるよう頼まれたとき
    LaunchedEffect(startRecordingRequest) {
        if (startRecordingRequest) {
            onStartRecordingHandled()
            if (!RecordingState.state.value.recording && !RecordingState.state.value.liveRunning) requestRecording()
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.Default) { AudioImporter.importFrom(context, uri) }
                refreshTick++
            } catch (e: Throwable) {
                error = "音声の取り込みに失敗: ${e.message}"
            } finally {
                importing = false
            }
        }
    }

    val courses = remember(recordings) { RecordingStore.courses(recordings) }
    val activeCourse = courseFilter?.takeIf { it in courses }
    val shown = remember(recordings, query, activeCourse, transcripts) {
        recordings.filter {
            RecordingSearch.matches(it.info.displayTitle(), it.info.course, transcripts[it.id].orEmpty(), query, activeCourse)
        }
    }

    LazyColumn(
        Modifier.systemBarsPadding().imePadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("講義文字起こし", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "設定") }
            }
        }

        if (compatError != null) {
            item { Text(compatError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall) }
        }
        if (!modelExists) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("文字起こしのモデルがありません。設定から入れてください")
                        OutlinedButton(onClick = onOpenSettings) { Text("設定を開く") }
                    }
                }
            }
        }

        item {
            if (!rec.recording) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = { requestRecording() },
                        // 録音を止めたあと、録音中の文字起こしの最後のブロックが終わるまでは始められない
                        enabled = !rec.liveRunning,
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                    ) { Text("録音開始", style = MaterialTheme.typography.titleLarge) }
                    if (rec.liveRunning) {
                        Text("録音中の文字起こしを仕上げています…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                Card(
                    Modifier.fillMaxWidth().clickable(enabled = rec.activeId != null) { rec.activeId?.let(onOpenDetail) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "録音中 ${TranscriptFormat.formatDuration(rec.elapsedSec.toDouble())}　★${rec.bookmarks}",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        if (rec.liveTail.isNotEmpty()) {
                            // 録音しながら文字起こしできた、最後の数文
                            Text(rec.liveTail.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                        } else if (rec.liveRunning) {
                            Text("文字起こしは、音声が 40 秒たまると始まります", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { RecordingService.bookmark(context) }) { Text("★ブックマーク") }
                            rec.activeId?.let { PhotoAddButton(photoActions, it) }
                            Button(onClick = { RecordingService.stop(context) }) { Text("停止") }
                        }
                        Text("タップすると、本文と写真を見られます", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        rec.notice?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        recoveredMessage?.let { item { Text(it, style = MaterialTheme.typography.titleSmall) } }

        item {
            OutlinedButton(
                onClick = { audioPicker.launch(arrayOf("audio/*", "video/mp4")) },
                enabled = !importing && !rec.recording,
            ) { Text("音声ファイルを取り込む") }
        }
        if (importing) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("取り込み中（16kHz モノラルに変換して保存しています）", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("検索（名前・科目・本文）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = activeCourse == null, onClick = { courseFilter = null }, label = { Text("すべて") })
                for (c in courses) {
                    FilterChip(selected = activeCourse == c, onClick = { courseFilter = c }, label = { Text(c) })
                }
            }
        }

        if (shown.isEmpty()) {
            item {
                Text(
                    if (recordings.isEmpty()) "録音はまだありません" else "条件に合う録音がありません",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        items(shown, key = { it.id }) { entry ->
            RecordingRow(entry, recordingNow = entry.id == rec.activeId, onClick = { onOpenDetail(entry.id) })
        }
        item { Text("", Modifier.height(16.dp)) }
    }
}

@Composable
private fun RecordingRow(entry: RecordingEntry, recordingNow: Boolean, onClick: () -> Unit) {
    val jobs by TranscriptionJobs.states.collectAsState()
    val job = jobs[entry.id]
    // 録音中のものも開ける（詳しい画面では本文と写真だけ見られる）
    val clickable = entry.info.isFinished || recordingNow
    val status = when {
        recordingNow || !entry.info.isFinished -> "録音中"
        job?.running == true -> {
            val p = job.progress
            if (p != null && p.totalSec > 0) "文字起こし中 ${(p.doneSec * 100 / p.totalSec).toInt().coerceIn(0, 99)}%" else "文字起こし中"
        }
        else -> entry.statusText()
    }
    val length = if (entry.info.isFinished) TranscriptFormat.formatDuration(entry.info.durationSec) else "録音中"
    Card(
        Modifier.fillMaxWidth().clickable(enabled = clickable, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (clickable) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.info.displayTitle(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                // 会議の録音には小さな印を付ける
                if (entry.info.isMeeting) {
                    Text(
                        "会議",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (entry.info.course.isNotBlank()) {
                Text(entry.info.course, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                "${SessionInfo.formatDateTime(entry.info.startedAtMs)}　$length　★${entry.info.bookmarks.size}　$status",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
