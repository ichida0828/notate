package app.lecturetranscriber.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.lecturetranscriber.RecordingService
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.SessionStore
import app.lecturetranscriber.TranscriptFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** 録音中の全画面。明るい表示でもダークモードでも、いつも暗い。閉じても録音は続く。 */
@Composable
fun RecordingScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val rec by RecordingState.state.collectAsState()
    val id = rec.activeId

    BackHandler(onBack = onClose)
    // 録音中は画面を点けたままにする
    KeepScreenOn(rec.recording)
    // 状態バー・ナビゲーションバーのアイコンを、この画面の間だけ明るくする
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevStatus = controller?.isAppearanceLightStatusBars
        val prevNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (prevStatus != null) controller.isAppearanceLightStatusBars = prevStatus
            if (prevNav != null) controller.isAppearanceLightNavigationBars = prevNav
        }
    }

    // 科目は録音フォルダの session.json から読む
    var course by remember { mutableStateOf("") }
    LaunchedEffect(id) {
        while (id != null) {
            course = withContext(Dispatchers.IO) {
                SessionStore.read(File(RecordingStore.root(context), id))?.course.orEmpty()
            }
            delay(3000)
        }
    }

    // 波形用: 直近の音の大きさを新しい側が右になるように溜める
    val levels = remember { mutableStateListOf<Float>() }
    LaunchedEffect(Unit) {
        RecordingState.level.collect {
            levels.add(it)
            while (levels.size > WAVE_BARS) levels.removeAt(0)
        }
    }

    var error by remember { mutableStateOf<String?>(null) }
    val photoActions = rememberPhotoActions(onAdded = {}, onError = { error = it })
    var photoMenu by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().background(RecordingColors.background).systemBarsPadding().padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(RecordingColors.record))
            Text("録音中", color = RecordingColors.record, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
            IconButton(onClick = onClose, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "閉じる（録音は続きます）", tint = RecordingColors.muted, modifier = Modifier.size(32.dp))
            }
        }
        if (course.isNotBlank()) {
            Text(course, color = RecordingColors.muted, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge)
        }

        Spacer(Modifier.height(24.dp))
        Text(
            TranscriptFormat.formatDuration(rec.elapsedSec.toDouble()),
            color = RecordingColors.text,
            fontSize = 52.sp,
            fontWeight = FontWeight.Light,
            style = androidx.compose.material3.MaterialTheme.typography.displayMedium.tabularNumbers(),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "経過時間 ${TranscriptFormat.formatDuration(rec.elapsedSec.toDouble())}" },
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Waveform(levels, Modifier.fillMaxWidth().height(72.dp))
        Spacer(Modifier.height(20.dp))

        // その場で文字にした最後の数文。最後の文だけ濃く大きく
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Bottom) {
            val tail = rec.liveTail.takeLast(3)
            if (tail.isNotEmpty()) {
                tail.forEachIndexed { i, line ->
                    val last = i == tail.lastIndex
                    Text(
                        line,
                        color = if (last) RecordingColors.text else RecordingColors.faint,
                        fontSize = if (last) 20.sp else 16.sp,
                        lineHeight = if (last) 30.sp else 24.sp,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            } else if (rec.liveRunning) {
                Text("文字起こしは、音声が 40 秒たまると始まります", color = RecordingColors.faint, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
            }
            error?.let { Text(it, color = RecordingColors.record, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp)) }
            rec.notice?.let { Text(it, color = RecordingColors.record, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp)) }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top,
        ) {
            BigButton(label = "ここ大事", description = "ここ大事。この場所に星を付ける", onClick = { RecordingService.bookmark(context) }) {
                Icon(Icons.Default.Star, contentDescription = null, tint = RecordingColors.record, modifier = Modifier.size(30.dp))
            }
            BigButton(label = "止める", description = "録音を止める", size = 88, container = RecordingColors.record, onClick = { RecordingService.stop(context) }) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF111418)))
            }
            Box {
                BigButton(label = "板書", description = "板書の写真を追加", onClick = { if (id != null) photoMenu = true }) { CameraMark(RecordingColors.text) }
                DropdownMenu(expanded = photoMenu, onDismissRequest = { photoMenu = false }) {
                    DropdownMenuItem(text = { Text("カメラで撮る") }, onClick = { photoMenu = false; id?.let(photoActions.take) })
                    DropdownMenuItem(text = { Text("ギャラリーから選ぶ") }, onClick = { photoMenu = false; id?.let(photoActions.pick) })
                }
            }
        }
    }
}

private const val WAVE_BARS = 48

@Composable
private fun BigButton(
    label: String,
    description: String,
    onClick: () -> Unit,
    size: Int = 72,
    container: Color = RecordingColors.button,
    content: @Composable () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 4.dp)) {
        Surface(
            onClick = onClick,
            shape = if (size > 80) RoundedCornerShape(28.dp) else CircleShape,
            color = container,
            modifier = Modifier.size(size.dp).semantics { contentDescription = description },
        ) { Box(contentAlignment = Alignment.Center) { content() } }
        Text(label, color = RecordingColors.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/** カメラの印（アイコン素材が無いので描く）。 */
@Composable
private fun CameraMark(color: Color) {
    Canvas(Modifier.size(30.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(color, topLeft = Offset(w * 0.05f, h * 0.25f), size = Size(w * 0.9f, h * 0.62f), cornerRadius = CornerRadius(w * 0.12f), style = Stroke(width = 2.5f * density))
        drawCircle(color, radius = h * 0.17f, center = Offset(w / 2, h * 0.56f), style = Stroke(width = 2.5f * density))
    }
}

/** 音の大きさの波形。右が最新。無音のときも細い線を出す。 */
@Composable
private fun Waveform(levels: List<Float>, modifier: Modifier) {
    Canvas(modifier) {
        val n = WAVE_BARS
        val slot = size.width / n
        val bar = slot * 0.5f
        val mid = size.height / 2
        val offset = n - levels.size
        for (i in 0 until n) {
            val v = if (i < offset) 0f else levels[i - offset]
            val half = (size.height * 0.5f * v).coerceAtLeast(2f * density)
            val x = slot * i + slot / 2
            val newest = i >= n - 6
            drawLine(
                color = if (newest) RecordingColors.record else RecordingColors.waveOld,
                start = Offset(x, mid - half),
                end = Offset(x, mid + half),
                strokeWidth = bar,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
    }
}
