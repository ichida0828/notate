package app.lecturetranscriber.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.DiarizeJobs
import app.lecturetranscriber.DiarizeState
import app.lecturetranscriber.SilenceDetector
import app.lecturetranscriber.SilenceRange
import app.lecturetranscriber.SilenceStore
import app.lecturetranscriber.SpeakerData
import app.lecturetranscriber.Speakers
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.ExportKind
import app.lecturetranscriber.Exporter
import app.lecturetranscriber.PhotoEntry
import app.lecturetranscriber.PhotoMark
import app.lecturetranscriber.PhotoStore
import app.lecturetranscriber.JobState
import app.lecturetranscriber.LlmJobState
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.ModelStore
import app.lecturetranscriber.RecordingEntry
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.SessionInfo
import app.lecturetranscriber.SessionStore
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
    // 「ask」「cards」「glossary」のとき、その画面を全面に出す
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
    LaunchedEffect(currentItem, playing) {
        if (!playing || currentItem < 0) return@LaunchedEffect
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
            Text(if (loaded) "この録音は見つかりません" else "読み込み中…")
        }
        return
    }
    val info = e.info

    when (sub) {
        "ask" -> { AskScreen(id, hasTranscript = e.hasTranscript, onBack = { sub = null }); return }
        "cards" -> { CardsScreen(id, dir, hasTranscript = e.hasTranscript, onBack = { sub = null }); return }
        "glossary" -> { GlossaryScreen(info.course, onBack = { sub = null; reloadTick++ }); return }
    }

    Column(Modifier.systemBarsPadding().fillMaxSize()) {
      LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
            Text(info.displayTitle(), style = MaterialTheme.typography.titleLarge)
        }


        if (info.course.isNotBlank()) Text("科目: ${info.course}", style = MaterialTheme.typography.titleSmall)
        // 種類（講義／会議）。会議にすると、文字起こしのあとに話者を自動で区別する
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("種類", style = MaterialTheme.typography.titleSmall)
            for ((kind, label) in listOf(SessionInfo.KIND_LECTURE to "講義", SessionInfo.KIND_MEETING to "会議")) {
                FilterChip(
                    selected = info.kind == kind,
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { RecordingStore.updateKind(dir, kind) }
                            reloadTick++
                            if (kind == SessionInfo.KIND_MEETING) withContext(Dispatchers.IO) { DiarizeJobs.maybeAutoStart(context, id) }
                        }
                    },
                    enabled = !recordingNow,
                    label = { Text(label) },
                )
            }
        }
        Text(
            "${SessionInfo.formatDateTime(info.startedAtMs)}　長さ ${TranscriptFormat.formatDuration(if (recordingNow) rec.elapsedSec.toDouble() else info.durationSec)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (recordingNow) {
            Text(
                "録音中です。再生・編集・要約・書き出し・削除は、録音を止めてからできます。本文は録音しながら追記されます（写真は撮れます）",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            )
        }
        if (bookmarksMs.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("★", style = MaterialTheme.typography.bodySmall)
                for (b in bookmarksMs) {
                    Text(
                        TranscriptFormat.formatHms(b),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(enabled = player != null) { seekTo(b, play = true) }.padding(vertical = 4.dp),
                    )
                }
            }
        }
        playError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        // 板書写真
        Text("写真", style = MaterialTheme.typography.titleMedium)
        PhotoAddButton(photoActions, id)
        if (photos.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (p in photos) {
                    PhotoThumb(PhotoStore.file(dir, p.name), photoTimeLabel(p.ms), 88.dp) { viewerName = p.name }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        courses = withContext(Dispatchers.IO) { RecordingStore.courses(RecordingStore.list(RecordingStore.root(context))) }
                        showEdit = true
                    }
                },
                enabled = !recordingNow,
            ) { Text("名前と科目を編集") }
            OutlinedButton(
                onClick = { exportMessage = null; showExport = true },
                enabled = !recordingNow && info.isFinished,
            ) { Text("書き出し") }
        }
        exportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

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

        // 言語モデルを使う機能（要約・質問・カード）と用語集
        if (!recordingNow && info.isFinished) {
            SummarySection(id, dir, info.kind, hasTranscript = e.hasTranscript)
            Text("質問とカード", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { sub = "ask" }) { Text("この録音に質問する") }
                OutlinedButton(onClick = { sub = "cards" }) { Text("単語カード") }
            }
            GlossarySection(
                dir, info.course, hasTranscript = e.hasTranscript, busy = job.running || otherBusy,
                onEdit = { sub = "glossary" }, onApplied = { reloadTick++ },
            )
        }

        // 話者（会議の録音だけ）
        if (!recordingNow && info.isFinished && (info.isMeeting || speakerData != null)) {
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
        }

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
        }
          }
        }

        itemsIndexed(items) { _, item ->
            when (item) {
                is TranscriptItem.Mark -> Text(
                    "★ " + TranscriptFormat.formatHms(item.ms),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.fillMaxWidth().clickable(enabled = player != null) { seekTo(item.ms, play = true) }.padding(vertical = 4.dp),
                )
                is TranscriptItem.Photo -> Text(
                    "📷 " + TranscriptFormat.formatHms(item.ms),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.fillMaxWidth().clickable { viewerName = item.name }.padding(vertical = 4.dp),
                )
                is TranscriptItem.Line -> {
                    val isCurrent = item.index == currentLine
                    // 話者が変わる行の前に、話者名の小さな見出し（タップで名前の付け替え）
                    val spk = lineSpeakers?.getOrNull(item.index)
                    if (spk != null && (item.index == 0 || lineSpeakers?.getOrNull(item.index - 1) != spk)) {
                        Text(
                            speakerData?.nameOf(spk) ?: Speakers.defaultName(spk),
                            style = MaterialTheme.typography.labelLarge,
                            color = speakerColor(spk),
                            modifier = Modifier.fillMaxWidth().clickable { renameSpeaker = spk }.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable(enabled = player != null) { seekTo(item.line.startMs, play = true) }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                    ) {
                        Text(
                            TranscriptFormat.formatClock(item.line.startMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(60.dp),
                        )
                        Text(
                            item.line.text,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = { showDelete = true },
            enabled = !recordingNow && !job.running && info.isFinished,
        ) { Text("削除", color = MaterialTheme.colorScheme.error) }
        if (recordingNow || job.running) {
            Text("録音中・文字起こし中の録音は削除できません", style = MaterialTheme.typography.bodySmall)
        }
        Text("", Modifier.padding(16.dp))
          }
        }
      }

      // 再生の操作（再生できるときだけ）
      val mp = player
      if (mp != null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            val total = maxOf(durationMs, 1L).toFloat()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TranscriptFormat.formatClock(if (dragging) dragValue.toLong() else positionMs), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = (if (dragging) dragValue else positionMs.toFloat()).coerceIn(0f, total),
                    onValueChange = {
                        dragging = true
                        dragValue = it
                    },
                    onValueChangeFinished = {
                        seekTo(dragValue.toLong())
                        dragging = false
                    },
                    valueRange = 0f..total,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(TranscriptFormat.formatClock(durationMs), style = MaterialTheme.typography.labelMedium)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { seekTo(positionMs - 10_000) }) { Text("-10秒") }
                Button(onClick = { togglePlay() }) { Text(if (playing) "一時停止" else "再生") }
                OutlinedButton(onClick = { seekTo(positionMs + 10_000) }) { Text("+10秒") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(
                    checked = skipSilence,
                    onCheckedChange = {
                        skipSilence = it
                        AppSettings.setSkipSilence(context, it)
                    },
                )
                Text("無音を飛ばす", style = MaterialTheme.typography.bodyMedium)
                val r = silenceRanges
                when {
                    !skipSilence -> Unit
                    silenceBusy -> Text("解析中…", style = MaterialTheme.typography.bodySmall)
                    r != null -> Text(
                        "（${r.size} か所・約 ${TranscriptFormat.formatDuration(SilenceDetector.totalSkippedMs(r) / 1000.0)} を飛ばします）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (v in SPEEDS) {
                    FilterChip(
                        selected = speed == v,
                        onClick = {
                            speed = v
                            if (playing) applySpeed(mp)
                        },
                        label = { Text("${v}x") },
                    )
                }
            }
        }
      }
    }

    viewerName?.let { name ->
        val p = photos.firstOrNull { it.name == name }
        PhotoViewer(
            file = PhotoStore.file(dir, name),
            title = "📷 " + photoTimeLabel(p?.ms),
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
                            Modifier.fillMaxWidth().clickable(enabled = !exporting) { exportKind = k },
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
                    )
                    if (exporting) {
                        Text("書き出し中…", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                    }
                    exportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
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
