package app.lecturetranscriber.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.AudioImporter
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.ModelStore
import app.lecturetranscriber.RecordingEntry
import app.lecturetranscriber.RecordingSearch
import app.lecturetranscriber.RecordingService
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.SessionInfo
import app.lecturetranscriber.Speakers
import app.lecturetranscriber.SummaryPreview
import app.lecturetranscriber.TranscriptFormat
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** ホーム: 録音・取り込み・検索・録音一覧。 */
@Composable
fun HomeScreen(
    onOpenDetail: (String, Long?) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenRecording: () -> Unit,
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
    // 一覧を一度読み終えるまでは「録音はまだありません」の案内を出さない（画面を開いた瞬間のちらつき防止）
    var listLoaded by remember { mutableStateOf(false) }
    var recoveredMessage by remember { mutableStateOf<String?>(null) }
    var recovered by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    var query by remember { mutableStateOf("") }
    var courseFilter by remember { mutableStateOf<String?>(null) }
    var archived by remember { mutableStateOf(AppSettings.archivedCourses(context)) }
    // 長押しで「しまう」を選んだ科目（確認ダイアログ用）
    var archiveAsk by remember { mutableStateOf<String?>(null) }

    var searchOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    var importing by remember { mutableStateOf(false) }
    KeepScreenOn(importing)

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
        listLoaded = true
    }

    // しまった科目の録音は、一覧にも検索結果にも出さない
    val visible = remember(recordings, archived) {
        RecordingSearch.filterArchived(recordings, archived, archivedOnly = false) { it.info.course }
    }
    // 検索語があるときだけ、文字起こし本文と要約を読む
    val docs = rememberSearchDocs(visible, query)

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

    val courses = remember(visible) { RecordingStore.courses(visible) }
    // 名前と科目の編集で選べる科目（しまった科目も含む）
    val allCourses = remember(recordings) { RecordingStore.courses(recordings) }
    val activeCourse = courseFilter?.takeIf { it in courses }
    val shown = remember(visible, query, activeCourse, docs) {
        visible.filter { it.matchesQuery(docs[it.id], query, activeCourse) }
    }
    val hasArchived = remember(recordings, archived) {
        recordings.any { RecordingSearch.isArchived(it.info.course, archived) }
    }
    // 日付ごとに区切る（一覧は新しい順のまま）
    val groups = remember(shown) { shown.groupBy { dayStart(it.info.startedAtMs) }.entries.toList() }
    val activeEntry = recordings.firstOrNull { it.id == rec.activeId }

    archiveAsk?.let { course ->
        val count = visible.count { it.info.course.trim() == course }
        AlertDialog(
            onDismissRequest = { archiveAsk = null },
            title = { Text("この科目をしまう") },
            text = { Text("${course}の録音 $count 件を一覧から外します。右上のメニューの「しまった科目」からいつでも見られます。") },
            confirmButton = {
                TextButton(onClick = {
                    AppSettings.setCourseArchived(context, course, true)
                    archived = AppSettings.archivedCourses(context)
                    if (courseFilter == course) courseFilter = null
                    archiveAsk = null
                }) { Text("しまう") }
            },
            dismissButton = { TextButton(onClick = { archiveAsk = null }) { Text("やめる") } },
        )
    }

    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("録音", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        if (searchOpen) query = ""
                        searchOpen = !searchOpen
                    }) {
                        Icon(
                            if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = if (searchOpen) "検索を閉じる" else "検索",
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, contentDescription = "メニュー") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("音声ファイルを取り込む") },
                                enabled = !importing && !rec.recording,
                                onClick = {
                                    menuOpen = false
                                    audioPicker.launch(arrayOf("audio/*", "video/mp4"))
                                },
                            )
                            if (hasArchived) {
                                DropdownMenuItem(text = { Text("しまった科目") }, onClick = { menuOpen = false; onOpenArchive() })
                            }
                            DropdownMenuItem(text = { Text("設定") }, onClick = { menuOpen = false; onOpenSettings() })
                        }
                    }
                }
            }

            if (rec.recording) {
                item {
                    RecordingBand(
                        elapsedSec = rec.elapsedSec,
                        course = activeEntry?.info?.course.orEmpty(),
                        bookmarks = rec.bookmarks,
                        onClick = onOpenRecording,
                    )
                }
            }

            if (searchOpen) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("検索（名前・科目・本文・要約）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CourseChip("すべて", activeCourse == null, onClick = { courseFilter = null })
                    for (c in courses) {
                        CourseChip(c, activeCourse == c, onClick = { courseFilter = c }, onArchive = { archiveAsk = c })
                    }
                }
            }

            if (compatError != null) {
                item { Text(compatError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall) }
            }
            if (!modelExists) {
                item {
                    Surface(Modifier.fillMaxWidth().padding(vertical = 6.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("文字起こしのモデルがありません。設定から入れてください")
                            OutlinedButton(onClick = onOpenSettings) { Text("設定を開く") }
                        }
                    }
                }
            }
            if (rec.liveRunning && !rec.recording) {
                item { Text("録音中の文字起こしを仕上げています…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            rec.notice?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            recoveredMessage?.let { item { Text(it, style = MaterialTheme.typography.titleSmall) } }
            if (importing) {
                item {
                    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("取り込み中（16kHz モノラルに変換して保存しています）", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }

            if (listLoaded && shown.isEmpty()) {
                item {
                    Text(
                        if (recordings.isEmpty()) "右下のボタンで録音を始めます。音声ファイルは右上の「︙」から取り込めます" else "条件に合う録音がありません",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            for ((day, list) in groups) {
                item(key = "day-$day") {
                    Text(
                        dayLabel(day),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { it.id }) { entry ->
                    RecordingRow(
                        entry,
                        recordingNow = entry.id == rec.activeId,
                        onClick = { onOpenDetail(entry.id, null) },
                        query = query,
                        doc = docs[entry.id],
                        onHitClick = { ms -> onOpenDetail(entry.id, ms) },
                        courses = allCourses,
                        onChanged = { refreshTick++ },
                    )
                }
            }
        }

        // 録音を始める丸いボタン（録音中は上の帯に置き換わる）
        if (!rec.recording) {
            val enabled = !rec.liveRunning
            Surface(
                onClick = { requestRecording() },
                enabled = enabled,
                shape = RoundedCornerShape(18.dp),
                color = AppTheme.colors.record,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 20.dp)
                    .size(56.dp)
                    .alpha(if (enabled) 1f else 0.4f)
                    .semantics { contentDescription = "録音を始める" },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(AppTheme.colors.onRecord))
                }
            }
        }
    }
}

/** 科目のチップ。長押しで「この科目をしまう」のメニューを出す（[onArchive] が null なら出さない）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CourseChip(label: String, selected: Boolean, onClick: () -> Unit, onArchive: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (selected) colors.secondaryContainer else Color.Transparent,
            border = if (selected) null else BorderStroke(1.dp, colors.outlineVariant),
            modifier = Modifier
                .height(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .combinedClickable(onClick = onClick, onLongClick = if (onArchive != null) ({ menu = true }) else null),
        ) {
            Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                )
            }
        }
        if (onArchive != null) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("この科目をしまう") }, onClick = { menu = false; onArchive() })
            }
        }
    }
}

/** 録音中の小さな帯。タップで録音中の全画面を開く。 */
@Composable
private fun RecordingBand(elapsedSec: Long, course: String, bookmarks: Int, onClick: () -> Unit) {
    val time = TranscriptFormat.formatDuration(elapsedSec.toDouble())
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .semantics { contentDescription = "録音中 $time。タップで録音の画面を開く" },
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(AppTheme.colors.record))
            Text("録音中 $time", style = MaterialTheme.typography.titleMedium.tabularNumbers(), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            if (course.isNotBlank()) {
                Text(course, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            Box(Modifier.weight(1f))
            // ★がまだ無いときは出さない
            if (bookmarks > 0) Text("★$bookmarks", style = MaterialTheme.typography.bodyMedium.tabularNumbers(), color = AppTheme.colors.record)
        }
    }
}

internal fun dayStart(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** 「今日」「昨日」「12月8日（月）」。 */
internal fun dayLabel(dayMs: Long): String {
    val today = dayStart(System.currentTimeMillis())
    val days = Math.round((today - dayMs) / 86_400_000.0)
    return when (days) {
        0L -> "今日"
        1L -> "昨日"
        else -> SimpleDateFormat("M月d日（E）", Locale.JAPAN).format(Date(dayMs))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecordingRow(
    entry: RecordingEntry,
    recordingNow: Boolean,
    onClick: () -> Unit,
    query: String = "",
    doc: SearchDoc? = null,
    onHitClick: (Long) -> Unit = {},
    /** 「名前と科目を編集」で選べる既存の科目。 */
    courses: List<String> = emptyList(),
    /** 長押しメニューで名前・科目を変えた、または削除したあと（一覧を読み直す）。 */
    onChanged: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf(false) }
    val jobs by TranscriptionJobs.states.collectAsState()
    val job = jobs[entry.id]
    // 録音中のものも開ける（詳しい画面では本文と写真だけ見られる）
    val clickable = entry.info.isFinished || recordingNow
    val running = job?.running == true
    val percent: Int? = if (running) {
        job?.progress?.takeIf { it.totalSec > 0 }?.let { (it.doneSec * 100 / it.totalSec).toInt().coerceIn(0, 99) }
    } else null
    val status = when {
        recordingNow || !entry.info.isFinished -> "録音中"
        running -> "文字起こし中"
        else -> entry.statusText()
    }
    val length = if (entry.info.isFinished) TranscriptFormat.formatDuration(entry.info.durationSec) else "録音中"
    val time = SimpleDateFormat("HH:mm", Locale.JAPAN).format(Date(entry.info.startedAtMs))
    // 話者データがあれば、出てきた順に頭文字を最大 3 人
    val initials by produceState<List<String>>(emptyList(), entry.id, entry.info.transcribed, job?.finishedSeq) {
        value = withContext(Dispatchers.IO) {
            val d = Speakers.read(entry.dir) ?: return@withContext emptyList()
            d.speakers.distinct().take(3).map { d.nameOf(it).take(1) }
        }
    }
    // 要約の書き出し（要約が無ければ null）。要約が作り直されたら読み直す
    val llmJob = LlmJobs.states.collectAsState().value[entry.id]
    val preview by produceState<String?>(null, entry.id, llmJob?.finishedSeq, llmJob?.running) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                File(entry.dir, LlmJobs.SUMMARY_FILE).takeIf { it.isFile }?.readText()?.let { SummaryPreview.extract(it) }
            }.getOrNull()
        }
    }
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = clickable,
                onClick = onClick,
                // 録音が終わったものだけ、長押しで編集・削除のメニュー
                onLongClick = if (entry.info.isFinished && !recordingNow) ({ menuOpen = true }) else null,
            )
            .padding(vertical = 10.dp)
            .alpha(if (clickable) 1f else 0.6f),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    entry.info.displayTitle(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sub = buildList {
                        if (entry.info.course.isNotBlank()) add(entry.info.course)
                        add(time)
                    }.joinToString("・")
                    Text(sub, style = MaterialTheme.typography.bodySmall.tabularNumbers(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (entry.info.bookmarks.isNotEmpty()) {
                        Text("★${entry.info.bookmarks.size}", style = MaterialTheme.typography.bodySmall.tabularNumbers(), color = AppTheme.colors.record)
                    }
                    if (initials.isNotEmpty()) Avatars(initials)
                    if (!running && status != "済み") {
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(length, style = MaterialTheme.typography.bodyMedium.tabularNumbers(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (running) {
                    Text(
                        if (percent != null) "$percent%" else "文字起こし中",
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = primary,
                    )
                }
            }
        }
        preview?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (query.isNotBlank() && doc != null) {
            SearchHitLines(doc, query, onHitClick, Modifier.padding(top = 4.dp))
        }
        if (running) {
            val p = percent
            if (p != null) {
                LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(2.dp), color = primary)
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(2.dp), color = primary)
            }
        }
        if (deleteError) {
            Text("削除できませんでした", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text("名前と科目を編集") }, onClick = { menuOpen = false; showEdit = true })
            val deletable = !running
            DropdownMenuItem(
                text = {
                    Column {
                        Text("削除", color = if (deletable) MaterialTheme.colorScheme.error else Color.Unspecified)
                        if (!deletable) {
                            Text("文字起こし中は削除できません", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                enabled = deletable,
                onClick = { menuOpen = false; showDelete = true },
            )
        }
    }
    if (showEdit) {
        EditMetaDialog(
            initialTitle = entry.info.title,
            initialCourse = entry.info.course,
            titleHint = SessionInfo.displayTitle("", entry.info.startedAtMs),
            courses = courses,
            onDismiss = { showEdit = false },
            onSave = { title, course ->
                showEdit = false
                scope.launch {
                    withContext(Dispatchers.IO) { RecordingStore.updateMeta(entry.dir, title, course) }
                    onChanged()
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
                    // 消す直前にもう一度確かめる（長押しのあとで文字起こしが始まっていたら消さない）
                    val ok = TranscriptionJobs.states.value[entry.id]?.running != true &&
                        withContext(Dispatchers.IO) { RecordingStore.delete(entry.dir) }
                    deleteError = !ok
                    if (ok) onChanged()
                }
            },
        )
    }
}

/** 話者の頭文字の丸（少し重ねる）。 */
@Composable
private fun Avatars(initials: List<String>) {
    val size = 20
    val step = 14
    Box(Modifier.width((size + step * (initials.size - 1)).dp).height(size.dp)) {
        initials.forEachIndexed { i, ch ->
            Box(
                Modifier
                    .offset(x = (step * i).dp)
                    .size(size.dp)
                    .clip(CircleShape)
                    .background(AppTheme.colors.avatar)
                    .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(ch, color = AppTheme.colors.onAvatar, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
