package app.lecturetranscriber

import android.Manifest
import android.app.Activity
import android.view.WindowManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxWidth()) { MainScreen() }
            }
        }
    }
}

private fun modelStatusText(context: Context): String {
    val f = ModelStore.modelFile(context)
    return if (f.exists()) "モデル: あり（%.1f MB）\n%s".format(f.length() / 1048576.0, f.absolutePath)
    else "モデル: なし\n置き場所: ${f.absolutePath}"
}

@Composable
private fun MainScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    // ネイティブライブラリを読み込む前に CPU の互換を調べる（読み込みは文字起こし実行時）
    val cpu = remember { CpuInfo.read() }
    val compatError = remember { CompatCheck.errorMessage(cpu) }

    var downloadLabel by remember { mutableStateOf<String?>(null) }
    var downloadFraction by remember { mutableStateOf<Float?>(null) }
    var lastTranscript by remember { mutableStateOf<String?>(null) }

    var modelStatus by remember { mutableStateOf(modelStatusText(context)) }
    var importProgress by remember { mutableStateOf<Float?>(null) }

    var audio by remember { mutableStateOf<FloatArray?>(null) }
    var audioLabel by remember { mutableStateOf("音声: 未選択") }
    var recorder by remember { mutableStateOf<Recorder?>(null) }
    var recSeconds by remember { mutableStateOf(0.0) }

    var language by remember { mutableStateOf<String?>("ja") }
    var threads by remember { mutableStateOf(minOf(4, Runtime.getRuntime().availableProcessors())) }

    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<BenchResult?>(null) }

    // ダウンロード中・文字起こし中などは画面を消さない
    DisposableEffect(busy) {
        val window = (context as? Activity)?.window
        if (busy) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // 録音中は経過秒数を更新する
    LaunchedEffect(recorder) {
        val r = recorder ?: return@LaunchedEffect
        while (recorder === r) {
            recSeconds = r.elapsedSeconds
            r.error?.let { error = it }
            delay(200)
        }
    }

    fun startRecording() {
        try {
            val r = Recorder()
            r.start()
            recorder = r
            error = null
        } catch (e: Exception) {
            error = "録音エラー: ${e.message}"
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else error = "マイクの権限が許可されませんでした"
    }

    fun stopRecording() {
        val r = recorder ?: return
        recorder = null
        busy = true
        busyLabel = "録音を保存中"
        scope.launch {
            try {
                val pcm = r.stop()
                val saved = withContext(Dispatchers.IO) {
                    val dir = File(context.getExternalFilesDir(null), "recordings").apply { mkdirs() }
                    val name = "rec_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".wav"
                    File(dir, name).also { it.writeBytes(AudioUtils.wavBytes(pcm)) }
                }
                audio = AudioUtils.pcm16ToFloat(pcm)
                audioLabel = "音声: 録音 %.1f 秒（保存先: %s）".format(pcm.size.toDouble() / AudioUtils.SAMPLE_RATE, saved.absolutePath)
            } catch (e: Exception) {
                error = "録音の保存に失敗: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        busyLabel = "モデルを取り込み中"
        importProgress = 0f
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ModelStore.importFrom(context, uri) { p -> importProgress = p }
                }
                modelStatus = modelStatusText(context)
            } catch (e: Exception) {
                error = "モデルの取り込みに失敗: ${e.message}"
            } finally {
                importProgress = null
                busy = false
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        busyLabel = "音声をデコード中"
        error = null
        scope.launch {
            try {
                val pcm = withContext(Dispatchers.Default) { AudioDecoder.decodeTo16kMono(context, uri) }
                audio = pcm
                audioLabel = "音声: ファイル %.1f 秒（16kHz モノラルに変換済み）".format(pcm.size.toDouble() / AudioUtils.SAMPLE_RATE)
            } catch (e: Exception) {
                error = "音声のデコードに失敗: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun download() {
        busy = true
        busyLabel = "モデルをダウンロード中"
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

    fun showLastTranscript() {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                File(context.getExternalFilesDir(null), "transcripts")
                    .listFiles { f -> f.isFile && f.name.endsWith(".txt") }
                    ?.maxByOrNull { it.name }?.readText()
            }
            lastTranscript = text ?: "前回の結果はありません"
        }
    }

    fun transcribe() {
        val pcm = audio ?: return
        busy = true
        busyLabel = "文字起こし中（長い音声では時間がかかります）"
        error = null
        scope.launch {
            try {
                result = withContext(Dispatchers.Default) { Engine.run(context, pcm, language, threads) }
                modelStatus = modelStatusText(context)
            } catch (e: Throwable) {
                error = "文字起こしに失敗: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("講義文字起こし（試作）", style = MaterialTheme.typography.titleLarge)
        Text(modelStatus, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { modelPicker.launch(arrayOf("*/*")) }, enabled = !busy) {
            Text("モデルを取り込む（.gguf）")
        }
        val modelExists = ModelStore.modelFile(context).exists()
        if (!modelExists || downloadLabel != null) {
            Button(onClick = { download() }, enabled = !busy) { Text("モデルをダウンロード（504MB）") }
            Text("Wi-Fi 推奨（モバイル通信だと 504MB の通信量がかかります）。途中で切れても、次回は続きから再開します。", style = MaterialTheme.typography.bodySmall)
        }
        downloadLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        downloadFraction?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        importProgress?.let {
            if (it >= 0f) LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        Text("CPU: ${cpu.summary()}", style = MaterialTheme.typography.bodySmall)
        Text("ビルド: v${BuildConfig.VERSION_NAME} / ${BuildConfig.GGML_ARM_ARCH}", style = MaterialTheme.typography.bodySmall)
        compatError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall) }

        Text("音声入力", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (recorder == null) {
                Button(onClick = {
                    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        startRecording()
                    } else {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }, enabled = !busy) { Text("録音開始") }
            } else {
                Button(onClick = { stopRecording() }) { Text("録音停止") }
                Text("%.1f 秒".format(recSeconds), Modifier.padding(top = 10.dp))
            }
            OutlinedButton(
                onClick = { audioPicker.launch(arrayOf("audio/*", "video/mp4")) },
                enabled = !busy && recorder == null,
            ) { Text("ファイルを選ぶ") }
        }
        Text(audioLabel, style = MaterialTheme.typography.bodySmall)

        Text("設定", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ja" to "日本語", "en" to "英語", null to "自動").forEach { (code, label) ->
                FilterChip(selected = language == code, onClick = { language = code }, label = { Text(label) }, enabled = !busy)
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("スレッド", Modifier.padding(top = 10.dp))
            (1..8).forEach { n ->
                FilterChip(selected = threads == n, onClick = { threads = n }, label = { Text("$n") }, enabled = !busy)
            }
        }
        Text(
            "※ スレッド数を変えると、次の実行でモデルを開き直します（読み込み時間が再び計測されます）",
            style = MaterialTheme.typography.bodySmall,
        )

        Button(onClick = { transcribe() }, enabled = !busy && audio != null && recorder == null && compatError == null) {
            Text("文字起こし")
        }
        OutlinedButton(onClick = { showLastTranscript() }, enabled = !busy) { Text("前回の結果を表示") }
        lastTranscript?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (busy && downloadLabel == null) {
            Text(busyLabel)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        result?.let { r ->
            Text("結果", style = MaterialTheme.typography.titleMedium)
            Text(r.summary(), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(r.fullText())) }) {
                Text("結果と測定値をコピー")
            }
            for (s in r.segments) {
                Text("[${AudioUtils.formatMmSs(s.t0Ms)}] ${s.text.trim()}")
            }
            if (r.segments.isEmpty()) Text("（セグメントなし）")
        }
    }
}
