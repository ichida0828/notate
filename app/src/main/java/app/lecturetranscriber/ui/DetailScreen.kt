package app.lecturetranscriber.ui

import android.content.Intent
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.DiarizeJobs
import app.lecturetranscriber.DiarizeState
import app.lecturetranscriber.ExportKind
import app.lecturetranscriber.Exporter
import app.lecturetranscriber.Glossary
import app.lecturetranscriber.GlossaryStore
import app.lecturetranscriber.JobState
import app.lecturetranscriber.LlmJobState
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.ModelStore
import app.lecturetranscriber.PhotoEntry
import app.lecturetranscriber.PhotoMark
import app.lecturetranscriber.PhotoStore
import app.lecturetranscriber.RecordingEntry
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.SessionInfo
import app.lecturetranscriber.SessionStore
import app.lecturetranscriber.SilenceDetector
import app.lecturetranscriber.SilenceRange
import app.lecturetranscriber.SilenceStore
import app.lecturetranscriber.SpeakerData
import app.lecturetranscriber.Speakers
import app.lecturetranscriber.TranscriptFormat
import app.lecturetranscriber.TranscriptItem
import app.lecturetranscriber.TranscriptItems
import app.lecturetranscriber.TranscriptParser
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/** ユーザーが手でスクロールしたあと、自動スクロールを止める時間 */
private const val AUTO_SCROLL_PAUSE_MS = 5_000L

private val TAB_LABELS = listOf("本文", "要約", "写真", "質問")
private const val TAB_BODY = 0
private const val TAB_SUMMARY = 1
private const val TAB_PHOTOS = 2
private const val TAB_ASK = 3

/** 詳しい画面（録音 1 件）。文字起こしの実行は [TranscriptionJobs] が持つので、離れても続く。 */
@Composable
fun DetailScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val rec by RecordingState.state.collectAsState()
    val jobs by TranscriptionJobs.states.collectAsState()
    val job = jobs[id] ?: JobState()
    val llmJobs by LlmJobs.states.collectAsState()
    val llm = llmJobs[id] ?: LlmJobState()
    val diarJobs by DiarizeJobs.states.collectAsState()
    val diar = diarJobs[id] ?: DiarizeState()
    // 「cards」「glossary」のとき、その画面を全面に出す
    var sub by rememberSaveable(id) { mutableStateOf<String?>(null) }

    val dir = remember(id) { File(RecordingStore.root(context), id) }
    var entry by remember { mutableStateOf<RecordingEntry?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var fileText by remember { mutableStateOf("") }
    var reloadTick by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var courses by remember { mutableStateOf<List<String>>(emptyList()) }
    var photos by remember { mutableStateOf<List<PhotoEntry>>(emptyList()) }
    var viewerName by remember { mutableStateOf<String?>(null) }
    var showExport by remember { mutableStateOf(false) }
    var exportKind by remember { mutableStateOf(ExportKind.MARKDOWN) }
    var exporting by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var speakerData by remember { mutableStateOf<SpeakerData?>(null) }
    var renameSpeaker by remember { mutableStateOf<Int?>(null) }
    var showSpeakerCount by remember { mutableStateOf(false) }
    var tab by rememberSaveable(id) { mutableStateOf(TAB_BODY) }
    val askState = rememberAskState(id)

    val photoActions = rememberPhotoActions(onAdded = { reloadTick++ }, onError = { message = it })

    // 書き出し先を選んでもらい（SAF）、そこへ書く。形式ごとに MIME が違うので、起動するものを分ける
    fun saveTo(kind: ExportKind, uri: android.net.Uri) {
        exporting = true
        exportMessage = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri) ?: error("保存先を開けません")
                    out.use { Exporter.write(dir, kind, it) }
                }
                exportMessage = "保存しました（${kind.label}）"
                showExport = false
            } catch (ex: Exception) {
                exportMessage = "書き出しに失敗: ${ex.message ?: ex.javaClass.simpleName}"
            } finally {
                exporting = false
            }
        }
    }
    val saveLaunchers = ExportKind.entries.associateWith { k ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(k.mime)) { uri ->
            if (uri != null) saveTo(k, uri)
        }
    }

    val compatError = remember { CompatCheck.errorMessage(CpuInfo.read()) }
    val modelExists = remember { ModelStore.modelFile(context).exists() }

    KeepScreenOn(job.running || llm.running || diarJobs.values.any { it.running })

    // ブロックが終わるたび・終わったとき・編集したときに読み直す
    // 録音中は、録音中の文字起こしのブロックが終わるたび・録音が終わったときにも読み直す
    LaunchedEffect(id, job.finishedSeq, job.progress?.blockIndex, reloadTick, rec.liveSeq, rec.finishedSeq, diar.finishedSeq) {
        val (info, text) = withContext(Dispatchers.IO) {
            SessionStore.read(dir) to (File(dir, RecordingStore.TRANSCRIPT).takeIf { it.isFile }?.readText() ?: "")
        }
        photos = withContext(Dispatchers.IO) { PhotoStore.list(dir) }
        speakerData = withContext(Dispatchers.IO) { Speakers.read(dir) }
        entry = info?.let { RecordingEntry(id, dir, it, text.isNotEmpty()) }
        fileText = text
        loaded = true
    }

    val e = entry
    // 実行中はライブ本文、それ以外はファイルの中身
    val bodyText = if (job.running) job.liveText else fileText
    val recordingNow = rec.activeId == id
    val otherBusy = (TranscriptionJobs.anyRunning() && !job.running) || rec.recording || rec.liveRunning || llmJobs.values.any { it.running } || (diarJobs.values.any { it.running })

    // ---- 再生 ----
    val audioFile = remember(id) { File(dir, RecordingStore.AUDIO) }
    val canPlay = e != null && e.info.isFinished && !recordingNow && audioFile.isFile
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var playError by remember { mutableStateOf<String?>(null) }
    // 無音を飛ばす（検出結果は silence.json に保存して使い回す。初回は再生を始めるときに裏で計算する）
    var skipSilence by remember { mutableStateOf(AppSettings.skipSilence(context)) }
    var silenceRanges by remember(id) { mutableStateOf<List<SilenceRange>?>(null) }
    var silenceBusy by remember(id) { mutableStateOf(false) }
    val skipNow by rememberUpdatedState(skipSilence)
    val rangesNow by rememberUpdatedState(silenceRanges)

    // 画面を離れたら release する。録音中のものは開かない
    DisposableEffect(id, canPlay) {
        var mp: MediaPlayer? = null
        if (canPlay) {
            try {
                mp = MediaPlayer().apply {
                    setDataSource(audioFile.absolutePath)
                    prepare()
                    setOnCompletionListener { playing = false }
                }
                durationMs = mp.duration.toLong().coerceAtLeast(0L)
                positionMs = 0L
                playError = null
            } catch (ex: Exception) {
                mp?.release()
                mp = null
                playError = "音声を再生できません: ${ex.message ?: ex.javaClass.simpleName}"
            }
        }
        player = mp
        onDispose {
            mp?.release()
            player = null
            playing = false
        }
    }

    // 無音を飛ばす設定がオンで再生が始まったら、無音区間を用意する（保存済みならそれを読む）
    LaunchedEffect(skipSilence, playing, canPlay) {
        if (skipSilence && playing && canPlay && silenceRanges == null && !silenceBusy) {
            silenceBusy = true
            // 画面を離れても計算を続けて保存できるよう、画面の scope で動かす
            scope.launch {
                try {
                    silenceRanges = withContext(Dispatchers.Default) { runCatching { SilenceStore.loadOrCompute(dir) }.getOrNull() ?: emptyList() }
                } finally {
                    silenceBusy = false
                }
            }
        }
    }

    // 再生位置を読む。無音を飛ばすときは、区間に入ったらすぐ終わりへ飛べるよう間隔を短くする
    LaunchedEffect(player) {
        val mp = player ?: return@LaunchedEffect
        var lastSkipAt = 0L
        while (true) {
            try {
                positionMs = mp.currentPosition.toLong()
                playing = mp.isPlaying
                val ranges = rangesNow
                if (skipNow && playing && ranges != null) {
                    val target = SilenceDetector.skipTarget(ranges, positionMs)
                    val now = SystemClock.elapsedRealtime()
                    if (target != null && now - lastSkipAt > 250) {
                        lastSkipAt = now
                        mp.seekTo(minOf(target, maxOf(0L, durationMs)).toInt())
                        positionMs = target
                    }
                }
            } catch (_: IllegalStateException) {
                break
            }
            delay(if (skipNow) 60 else 200)
        }
    }

    fun applySpeed(mp: MediaPlayer) {
        try {
            mp.playbackParams = PlaybackParams().setSpeed(speed)
        } catch (_: Exception) {
        }
    }

    fun seekTo(ms: Long, play: Boolean = false) {
        val mp = player ?: return
        val to = ms.coerceIn(0L, maxOf(0L, durationMs)).toInt()
        mp.seekTo(to)
        positionMs = to.toLong()
        if (play && !mp.isPlaying) {
            mp.start()
            applySpeed(mp)
            playing = true
        }
    }

    fun togglePlay() {
        val mp = player ?: return
        if (mp.isPlaying) {
            mp.pause()
            playing = false
        } else {
            // 最後まで再生したあとは先頭から
            if (durationMs > 0 && positionMs >= durationMs - 200) mp.seekTo(0)
            mp.start()
            applySpeed(mp)
            playing = true
        }
    }

    // ---- 本文 ----
    val lines = remember(bodyText) { TranscriptParser.parse(bodyText) }
    val bookmarksMs = remember(e?.info?.bookmarks) { (e?.info?.bookmarks ?: emptyList()).map { (it * 1000).toLong() } }
    val photoMarks = remember(photos) { photos.mapNotNull { p -> p.ms?.let { PhotoMark(it, p.name) } } }
    val items = remember(lines, bookmarksMs, photoMarks) { TranscriptItems.build(lines, bookmarksMs, photoMarks) }
    val lineSpeakers = remember(lines, speakerData) { Speakers.speakersForLines(lines, speakerData) }
    val currentLine = if (player != null && (playing || positionMs > 0)) TranscriptItems.currentLine(lines, positionMs) else -1
    val currentItem by remember(items) {
        derivedStateOf { items.indexOfFirst { it is TranscriptItem.Line && it.index == currentLine } }
    }

    val listState = rememberLazyListState()
    var lastUserScrollAt by remember { mutableLongStateOf(0L) }
    var programmaticScroll by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !programmaticScroll) lastUserScrollAt = SystemClock.elapsedRealtime()
        }
    }
    // 今の行へ自動スクロール（手で動かしたあとの 5 秒は止める）
    LaunchedEffect(currentItem, playing, tab) {
        if (tab != TAB_BODY || !playing || currentItem < 0) return@LaunchedEffect
        if (SystemClock.elapsedRealtime() - lastUserScrollAt < AUTO_SCROLL_PAUSE_MS) return@LaunchedEffect
        programmaticScroll = true
        try {
            // 先頭の 1 項目は見出し部分
            listState.animateScrollToItem(currentItem + 1)
        } finally {
            programmaticScroll = false
        }
    }

    if (e == null) {
        Column(Modifier.systemBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
                Text("録音", style = MaterialTheme.typography.titleLarge)
            }
            Text(if (loaded) "この録音は見つかりません" else "読み込み中…", modifier = Modifier.padding(horizontal = 4.dp))
        }
        return
    }
    val info = e.info

    when (sub) {
        "cards" -> { CardsScreen(id, dir, hasTranscript = e.hasTranscript, onBack = { sub = null }); return }
        "glossary" -> { GlossaryScreen(info.course, onBack = { sub = null; reloadTick++ }); return }
    }

    val colors = MaterialTheme.colorScheme
    val dim = colors.onSurfaceVariant
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val canUseLlm = !recordingNow && info.isFinished
    val marks = remember(bookmarksMs, durationMs) { markFractions(bookmarksMs, durationMs) }
    val starredLines = remember(lines, bookmarksMs) {
        if (lines.isEmpty()) emptySet() else bookmarksMs.map { TranscriptItems.currentLine(lines, it).coerceAtLeast(0) }.toSet()
    }

    Column(Modifier.systemBarsPadding().imePadding().fillMaxSize().background(colors.background)) {
        DetailTopBar(title = info.displayTitle(), onBack = onBack) { close ->
            DropdownMenuItem(
                text = { Text("名前と科目を編集") },
                enabled = !recordingNow,
                onClick = {
                    close()
                    scope.launch {
                        courses = withContext(Dispatchers.IO) { RecordingStore.courses(RecordingStore.list(RecordingStore.root(context))) }
                        showEdit = true
                    }
                },
            )
            for ((kind, label) in listOf(SessionInfo.KIND_LECTURE to "講義", SessionInfo.KIND_MEETING to "会議")) {
                DropdownMenuItem(
                    text = { Text("種類: $label") },
                    enabled = !recordingNow,
                    leadingIcon = if (info.kind == kind) ({ Icon(Icons.Default.Check, contentDescription = "選択中") }) else null,
                    onClick = {
                        close()
                        scope.launch {
                            withContext(Dispatchers.IO) { RecordingStore.updateKind(dir, kind) }
                            reloadTick++
                            if (kind == SessionInfo.KIND_MEETING) withContext(Dispatchers.IO) { DiarizeJobs.maybeAutoStart(context, id) }
                        }
                    },
                )
            }
            HorizontalDivider(color = colors.outlineVariant)
            DropdownMenuItem(
                text = { Text("書き出し") },
                enabled = canUseLlm,
                onClick = { close(); exportMessage = null; showExport = true },
            )
            DropdownMenuItem(
                text = { Text("用語集を編集") },
                enabled = canUseLlm,
                onClick = { close(); sub = "glossary" },
            )
            DropdownMenuItem(
                text = { Text("用語集で直す") },
                enabled = canUseLlm && e.hasTranscript && !job.running && !otherBusy,
                onClick = {
                    close()
                    val name = info.course.ifBlank { Glossary.COMMON }
                    val n = GlossaryStore.applyToRecording(dir, GlossaryStore.read(context, name))
                    exportMessage = if (n > 0) "${n} 件を置き換えました（元の本文は transcript.orig.txt に残しました）" else "置き換える語はありませんでした"
                    if (n > 0) reloadTick++
                },
            )
            HorizontalDivider(color = colors.outlineVariant)
            val deletable = !recordingNow && !job.running && info.isFinished
            DropdownMenuItem(
                text = {
                    Column {
                        Text("削除", color = if (deletable) colors.error else Color.Unspecified)
                        if (recordingNow || job.running) {
                            Text("録音中・文字起こし中は削除できません", style = MaterialTheme.typography.bodySmall, color = dim)
                        }
                    }
                },
                enabled = deletable,
                onClick = { close(); showDelete = true },
            )
        }
        DetailTabs(selected = tab, onSelect = { tab = it })
        message?.let {
            Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        exportMessage?.takeIf { !showExport }?.let {
            Text(it, color = dim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                TAB_BODY -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                listOf(
                                    info.course.takeIf { it.isNotBlank() },
                                    SessionInfo.formatDateTime(info.startedAtMs),
                                    "長さ ${TranscriptFormat.formatDuration(if (recordingNow) rec.elapsedSec.toDouble() else info.durationSec)}",
                                ).filterNotNull().joinToString("・"),
                                style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                                color = dim,
                            )
                            if (recordingNow) {
                                Text(
                                    "録音中です。再生・編集・要約・書き出し・削除は、録音を止めてからできます。本文は録音しながら追記されます（写真は撮れます）",
                                    style = MaterialTheme.typography.bodySmall, color = colors.primary,
                                )
                            }

                            // 文字起こしの操作
                            val trLabel = when {
                                info.transcribed -> "やり直す"
                                info.transcribedSamples > 0 -> "続きから"
                                else -> "文字起こし"
                            }
                            val canTranscribe = info.isFinished && !job.running && !otherBusy && modelExists && compatError == null
                            val startTranscribe = {
                                message = null
                                if (!TranscriptionJobs.start(context, id)) message = "ほかの文字起こしか録音が動いています"
                            }
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (bodyText.isEmpty() && !job.running) {
                                    Button(onClick = startTranscribe, enabled = canTranscribe) { Text(trLabel) }
                                } else {
                                    OutlinedButton(onClick = startTranscribe, enabled = canTranscribe) { Text(trLabel) }
                                }
                                if (job.running) TextButton(onClick = { TranscriptionJobs.cancel(id) }) { Text("中止") }
                                if (bodyText.isNotEmpty()) {
                                    TextButton(onClick = { clipboard.setText(AnnotatedString(bodyText)) }) { Text("コピー") }
                                    TextButton(
                                        onClick = {
                                            val send = Intent(Intent.ACTION_SEND)
                                                .setType("text/plain")
                                                .putExtra(Intent.EXTRA_SUBJECT, info.displayTitle())
                                                .putExtra(Intent.EXTRA_TEXT, bodyText)
                                            context.startActivity(Intent.createChooser(send, "共有"))
                                        },
                                    ) { Text("共有") }
                                }
                            }
                            if (!modelExists) Text("文字起こしのモデルがありません。設定から入れてください", color = colors.error, style = MaterialTheme.typography.bodySmall)
                            compatError?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
                            if (otherBusy) Text("ほかの文字起こしか録音が動いているため、今は始められません", style = MaterialTheme.typography.bodySmall, color = dim)

                            if (job.running) {
                                val p = job.progress
                                if (p != null) {
                                    Text(
                                        "進捗: %s / %s（ブロック %d 完了）　%.1f倍速".format(
                                            TranscriptFormat.formatDuration(p.doneSec), TranscriptFormat.formatDuration(p.totalSec), p.blockIndex, p.speedX,
                                        ),
                                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                                    )
                                    LinearProgressIndicator(progress = { (p.doneSec / p.totalSec).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                } else {
                                    Text("文字起こし中（モデルを読み込み、最初のブロックを処理しています）", style = MaterialTheme.typography.bodySmall)
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                            }
                            job.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = dim) }
                            job.error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }

                            // 話者（会議の録音だけ）
                            if (!recordingNow && info.isFinished && (info.isMeeting || speakerData != null)) {
                                HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))
                                DiarizeSection(
                                    info = info,
                                    state = diar,
                                    data = speakerData,
                                    hasTranscript = e.hasTranscript,
                                    busy = job.running || otherBusy,
                                    modelMissing = DiarizeJobs.modelMissingMessage(context),
                                    onStart = { message = null; if (!DiarizeJobs.start(context, id)) message = "ほかの処理が動いています" },
                                    onStartWithCount = { showSpeakerCount = true },
                                    onCancel = { DiarizeJobs.cancel(id) },
                                    onRename = { renameSpeaker = it },
                                )
                                HorizontalDivider(color = colors.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))
                            }
                            if (bodyText.isEmpty()) Text("文字起こしはまだありません", style = MaterialTheme.typography.bodySmall, color = dim)
                        }
                    }

                    itemsIndexed(items) { _, item ->
                        when (item) {
                            is TranscriptItem.Mark -> Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .clickable(enabled = player != null) { seekTo(item.ms, play = true) }
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("★", style = MaterialTheme.typography.labelSmall, color = AppTheme.colors.record)
                                Text(TranscriptFormat.formatHms(item.ms), style = MaterialTheme.typography.labelSmall.tabularNumbers(), color = AppTheme.colors.record)
                            }
                            is TranscriptItem.Photo -> Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .clickable { viewerName = item.name }
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("写真", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                                Text(TranscriptFormat.formatHms(item.ms), style = MaterialTheme.typography.labelSmall.tabularNumbers(), color = dim)
                            }
                            is TranscriptItem.Line -> {
                                val isCurrent = item.index == currentLine
                                // 一度も再生していないときは、全部ふつうの濃さ。再生中・一時停止中は、いまの文だけ濃く
                                val played = currentLine >= 0
                                val dimmed = played && !isCurrent
                                val spk = lineSpeakers?.getOrNull(item.index)
                                val hasSpeakers = lineSpeakers != null
                                if (spk != null && speakerRunStarts(lineSpeakers, item.index)) {
                                    val name = speakerData?.nameOf(spk) ?: Speakers.defaultName(spk)
                                    Row(
                                        Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable { renameSpeaker = spk },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        SpeakerAvatar(name)
                                        Text(name, style = MaterialTheme.typography.labelMedium, color = dim)
                                    }
                                }
                                Column(
                                    Modifier.fillMaxWidth()
                                        .clickable(enabled = player != null) { seekTo(item.line.startMs, play = true) }
                                        .padding(start = if (hasSpeakers) 48.dp else 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            TranscriptFormat.formatClock(item.line.startMs),
                                            style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                                            color = when {
                                                isCurrent -> colors.primary
                                                dimmed -> AppTheme.colors.dimText
                                                else -> dim
                                            },
                                        )
                                        if (item.index in starredLines) {
                                            Text("★", style = MaterialTheme.typography.labelSmall, color = AppTheme.colors.record)
                                        }
                                    }
                                    Text(
                                        item.line.text,
                                        style = if (isCurrent) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                                        color = if (dimmed) AppTheme.colors.dimText else colors.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                TAB_SUMMARY -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
                    if (canUseLlm) {
                        SummarySection(id, dir, info.kind, hasTranscript = e.hasTranscript)
                    } else {
                        Text(
                            if (recordingNow) "録音を止めてから使えます" else "録音が終わってから使えます",
                            style = MaterialTheme.typography.bodyMedium, color = dim,
                        )
                    }
                }

                TAB_PHOTOS -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val cell = (maxWidth - 56.dp) / 3
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                PhotoAddButton(photoActions, id, label = "写真を追加")
                                Text(
                                    if (photos.isEmpty()) "写真はまだありません" else "${photos.size} 枚",
                                    style = MaterialTheme.typography.bodySmall, color = dim,
                                )
                            }
                        }
                        items(photos, key = { it.name }) { p ->
                            PhotoThumb(PhotoStore.file(dir, p.name), photoTimeLabel(p.ms), cell) { viewerName = p.name }
                        }
                    }
                }

                else -> Column(Modifier.fillMaxSize()) {
                    if (canUseLlm) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { sub = "cards" }) { Text("単語カード") }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                        AskPanel(id, hasTranscript = e.hasTranscript, state = askState, modifier = Modifier.weight(1f))
                    } else {
                        Text(
                            if (recordingNow) "録音を止めてから使えます" else "録音が終わってから使えます",
                            style = MaterialTheme.typography.bodyMedium, color = dim,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        )
                    }
                }
            }
        }

        // 再生の操作（再生できるときだけ。キーボードが出ている間は隠す）
        val mp = player
        if (mp != null) {
            if (!imeVisible) {
                val total = maxOf(durationMs, 1L)
                PlayerBar(
                    playing = playing,
                    durationMs = durationMs,
                    shownMs = if (dragging) dragValue.toLong() else positionMs,
                    marks = marks,
                    speed = speed,
                    skipSilence = skipSilence,
                    silenceBusy = silenceBusy,
                    silenceRanges = silenceRanges,
                    onTogglePlay = { togglePlay() },
                    onSkip = { seekTo(positionMs + it) },
                    onPreview = { dragging = true; dragValue = it * total },
                    onCommit = { seekTo((it * total).toLong()); dragging = false },
                    onTap = { seekTo((it * total).toLong()) },
                    onSpeed = { speed = it; if (playing) applySpeed(mp) },
                    onSkipSilence = { skipSilence = it; AppSettings.setSkipSilence(context, it) },
                )
            }
        } else {
            playError?.let {
                Column(Modifier.fillMaxWidth().background(colors.surfaceVariant)) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
        }
    }

    viewerName?.let { name ->
        val p = photos.firstOrNull { it.name == name }
        PhotoViewer(
            file = PhotoStore.file(dir, name),
            title = photoTimeLabel(p?.ms),
            onClose = { viewerName = null },
            onDelete = {
                viewerName = null
                scope.launch {
                    withContext(Dispatchers.IO) { PhotoStore.remove(dir, name) }
                    reloadTick++
                }
            },
        )
    }
    if (showExport) {
        AlertDialog(
            onDismissRequest = { if (!exporting) showExport = false },
            title = { Text("書き出し") },
            text = {
                Column {
                    for (k in ExportKind.entries) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !exporting) { exportKind = k },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = exportKind == k, onClick = { exportKind = k }, enabled = !exporting)
                            Text(k.label)
                        }
                    }
                    Text(
                        when (exportKind) {
                            ExportKind.MARKDOWN -> "タイトル・科目・日時・長さ、要約、時刻つきの本文、ブックマーク"
                            ExportKind.TEXT -> "本文だけ（時刻なし）"
                            ExportKind.WAV -> "録音した音声（16kHz モノラル）"
                            ExportKind.ZIP -> "Markdown・音声・写真をまとめた ZIP"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = dim,
                    )
                    if (exporting) {
                        Text("書き出し中…", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                    }
                    exportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { saveLaunchers[exportKind]?.launch(Exporter.fileName(info, exportKind)) },
                    enabled = !exporting,
                ) { Text("保存先を選ぶ") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            exporting = true
                            exportMessage = null
                            scope.launch {
                                try {
                                    val file = withContext(Dispatchers.IO) { Exporter.writeToCache(context, dir, exportKind) }
                                    context.startActivity(Exporter.shareIntent(context, file, exportKind, info.displayTitle()))
                                    showExport = false
                                } catch (ex: Exception) {
                                    exportMessage = "共有に失敗: ${ex.message ?: ex.javaClass.simpleName}"
                                } finally {
                                    exporting = false
                                }
                            }
                        },
                        enabled = !exporting,
                    ) { Text("共有") }
                    TextButton(onClick = { showExport = false }, enabled = !exporting) { Text("閉じる") }
                }
            },
        )
    }
    renameSpeaker?.let { spk ->
        RenameSpeakerDialog(
            current = speakerData?.nameOf(spk) ?: Speakers.defaultName(spk),
            onDismiss = { renameSpeaker = null },
            onSave = { name ->
                renameSpeaker = null
                scope.launch {
                    withContext(Dispatchers.IO) { Speakers.rename(dir, spk, name) }
                    reloadTick++
                }
            },
        )
    }
    if (showSpeakerCount) {
        SpeakerCountDialog(
            initial = speakerData?.requestedSpeakers?.takeIf { it >= 2 } ?: speakerData?.count ?: 2,
            onDismiss = { showSpeakerCount = false },
            onStart = { n ->
                showSpeakerCount = false
                message = null
                if (!DiarizeJobs.start(context, id, n)) message = "ほかの処理が動いています"
            },
        )
    }
    if (showEdit) {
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

/** 上部: 「←」・録音の名前（1 行）・右に「︙」メニュー。 */
@Composable
private fun DetailTopBar(title: String, onBack: () -> Unit, menu: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, contentDescription = "メニュー") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
        }
    }
}

/** タブ（本文｜要約｜写真｜質問）。選択中は青い下線と青い文字。 */
@Composable
private fun DetailTabs(selected: Int, onSelect: (Int) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            TAB_LABELS.forEachIndexed { i, label ->
                val sel = i == selected
                Box(
                    Modifier.weight(1f).height(48.dp).selectable(selected = sel, role = Role.Tab, onClick = { onSelect(i) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sel) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private val RoundButton = RoundedCornerShape(50)

/** 画面の下に固定する再生バー。細い進み具合の線（★の位置に赤い印）と、10 秒戻る・再生/一時停止・10 秒進む・速度。 */
@Composable
private fun PlayerBar(
    playing: Boolean,
    durationMs: Long,
    shownMs: Long,
    marks: List<Float>,
    speed: Float,
    skipSilence: Boolean,
    silenceBusy: Boolean,
    silenceRanges: List<SilenceRange>?,
    onTogglePlay: () -> Unit,
    onSkip: (Long) -> Unit,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    onTap: (Float) -> Unit,
    onSpeed: (Float) -> Unit,
    onSkipSilence: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fraction = (shownMs.toFloat() / maxOf(durationMs, 1L)).coerceIn(0f, 1f)
    var speedOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.surfaceVariant)) {
        HorizontalDivider(color = colors.outlineVariant)
        SeekBar(fraction, marks, onPreview, onCommit, onTap, Modifier.padding(horizontal = 14.dp))
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${TranscriptFormat.formatClock(shownMs)} / ${TranscriptFormat.formatClock(durationMs)}",
                style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                color = colors.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier.size(48.dp).clip(RoundButton).clickable(role = Role.Button, onClick = { onSkip(-10_000) })
                        .semantics { contentDescription = "10秒戻る" },
                    contentAlignment = Alignment.Center,
                ) { Text("−10", style = MaterialTheme.typography.labelLarge.tabularNumbers(), color = colors.onSurface) }
                Box(
                    Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(colors.onSurface)
                        .clickable(role = Role.Button, onClick = onTogglePlay)
                        .semantics { contentDescription = if (playing) "一時停止" else "再生" },
                    contentAlignment = Alignment.Center,
                ) {
                    if (playing) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(2) { Box(Modifier.size(width = 4.dp, height = 16.dp).clip(RoundedCornerShape(1.dp)).background(colors.surface)) }
                        }
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = colors.surface, modifier = Modifier.size(28.dp))
                    }
                }
                Box(
                    Modifier.size(48.dp).clip(RoundButton).clickable(role = Role.Button, onClick = { onSkip(10_000) })
                        .semantics { contentDescription = "10秒進む" },
                    contentAlignment = Alignment.Center,
                ) { Text("+10", style = MaterialTheme.typography.labelLarge.tabularNumbers(), color = colors.onSurface) }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = { speedOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("${speed}×", style = MaterialTheme.typography.labelLarge.tabularNumbers(), color = colors.onSurface)
                }
                DropdownMenu(expanded = speedOpen, onDismissRequest = { speedOpen = false }) {
                    for (v in SPEEDS) {
                        DropdownMenuItem(
                            text = { Text("${v}×", style = MaterialTheme.typography.bodyMedium.tabularNumbers()) },
                            leadingIcon = if (speed == v) ({ Icon(Icons.Default.Check, contentDescription = "選択中") }) else null,
                            onClick = { onSpeed(v); speedOpen = false },
                        )
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("無音を飛ばす")
                                val r = silenceRanges
                                when {
                                    !skipSilence -> Unit
                                    silenceBusy -> Text("解析中…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    r != null -> Text(
                                        "${r.size} か所・約 ${TranscriptFormat.formatDuration(SilenceDetector.totalSkippedMs(r) / 1000.0)} を飛ばします",
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        trailingIcon = { Switch(checked = skipSilence, onCheckedChange = null) },
                        onClick = { onSkipSilence(!skipSilence) },
                    )
                }
            }
        }
    }
}

/** 細い進み具合の線。青が進んだ分、★の位置に赤い短い縦線。タップ・ドラッグで移動できる。 */
@Composable
private fun SeekBar(
    fraction: Float,
    marks: List<Float>,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    onTap: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outline
    val record = AppTheme.colors.record
    val previewNow by rememberUpdatedState(onPreview)
    val commitNow by rememberUpdatedState(onCommit)
    val tapNow by rememberUpdatedState(onTap)
    val inset = with(LocalDensity.current) { 6.dp.toPx() }
    Canvas(
        modifier.fillMaxWidth().height(48.dp)
            .semantics { contentDescription = "再生位置" }
            .pointerInput(inset) {
                detectTapGestures { off -> tapNow(seekFraction(off.x, size.width.toFloat(), inset)) }
            }
            .pointerInput(inset) {
                var last = 0f
                detectHorizontalDragGestures(
                    onDragStart = { off -> last = seekFraction(off.x, size.width.toFloat(), inset); previewNow(last) },
                    onDragEnd = { commitNow(last) },
                    onDragCancel = { commitNow(last) },
                ) { change, _ ->
                    change.consume()
                    last = seekFraction(change.position.x, size.width.toFloat(), inset)
                    previewNow(last)
                }
            },
    ) {
        val cy = size.height / 2
        val span = size.width - 2 * inset
        val xNow = inset + span * fraction.coerceIn(0f, 1f)
        val stroke = 3.dp.toPx()
        drawLine(track, Offset(inset, cy), Offset(inset + span, cy), strokeWidth = stroke, cap = StrokeCap.Round)
        if (xNow > inset) drawLine(primary, Offset(inset, cy), Offset(xNow, cy), strokeWidth = stroke, cap = StrokeCap.Round)
        for (m in marks) {
            val mx = inset + span * m
            drawLine(record, Offset(mx, cy - 14.dp.toPx()), Offset(mx, cy - 5.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(primary, radius = 6.dp.toPx(), center = Offset(xNow, cy))
    }
}
