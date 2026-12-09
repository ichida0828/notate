package app.lecturetranscriber.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import app.lecturetranscriber.PhotoStore
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.TranscriptFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 写真の追加操作。引数は録音 ID。 */
class PhotoActions(val take: (String) -> Unit, val pick: (String) -> Unit)

/** 録音中ならその経過秒数、そうでなければ null（時刻なしの写真になる）。 */
private fun elapsedFor(id: String): Double? =
    RecordingState.state.value.let { if (it.recording && it.activeId == id) it.elapsedSec.toDouble() else null }

/**
 * カメラで撮る（TakePicture + FileProvider）／ギャラリーから選ぶ（PickVisualMedia でコピー）を用意する。
 * 結果は録音フォルダの photos/ に保存し、photos.json に録音開始からの秒数（録音中のみ）を記録する。
 * 画面の最上位で呼ぶこと（カメラから戻ったときも結果を受け取れるように）。
 */
@Composable
fun rememberPhotoActions(onAdded: () -> Unit, onError: (String) -> Unit): PhotoActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 「録音ID|ファイル名|経過秒数（空なら時刻なし）」。カメラに行っている間に画面が作り直されても残す
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val added by rememberUpdatedState(onAdded)
    val failed by rememberUpdatedState(onError)

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val parts = pending?.split("|")
        pending = null
        if (parts == null || parts.size < 3) return@rememberLauncherForActivityResult
        val dir = File(RecordingStore.root(context), parts[0])
        val file = PhotoStore.file(dir, parts[1])
        if (ok && file.length() > 0) {
            PhotoStore.add(dir, parts[1], parts[2].toDoubleOrNull())
            added()
        } else {
            file.delete()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val parts = pending?.split("|")
        pending = null
        if (uri == null || parts == null || parts.size < 3) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val dir = File(RecordingStore.root(context), parts[0])
                    val file = PhotoStore.newFile(dir, System.currentTimeMillis())
                    context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
                    PhotoStore.add(dir, file.name, parts[2].toDoubleOrNull())
                }
                added()
            } catch (e: Exception) {
                failed("写真を取り込めませんでした: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    return PhotoActions(
        take = { id ->
            try {
                val dir = File(RecordingStore.root(context), id)
                val file = PhotoStore.newFile(dir, System.currentTimeMillis())
                val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                pending = "$id|${file.name}|${elapsedFor(id)?.toString().orEmpty()}"
                camera.launch(uri)
            } catch (e: Exception) {
                pending = null
                failed("カメラを開けませんでした: ${e.message ?: e.javaClass.simpleName}")
            }
        },
        pick = { id ->
            try {
                pending = "$id||${elapsedFor(id)?.toString().orEmpty()}"
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            } catch (e: Exception) {
                pending = null
                failed("ギャラリーを開けませんでした: ${e.message ?: e.javaClass.simpleName}")
            }
        },
    )
}

/** 「写真」ボタン。押すと「カメラで撮る／ギャラリーから選ぶ」のメニューが出る。 */
@Composable
fun PhotoAddButton(actions: PhotoActions, id: String, enabled: Boolean = true, label: String = "📷 写真") {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("カメラで撮る") }, onClick = { open = false; actions.take(id) })
            DropdownMenuItem(text = { Text("ギャラリーから選ぶ") }, onClick = { open = false; actions.pick(id) })
        }
    }
}

/** 画像を [maxPx] 以内に縮小して読む（inSampleSize）。EXIF の向きも直す。読めなければ null。 */
fun decodePhoto(file: File, maxPx: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = PhotoStore.sampleSize(bounds.outWidth, bounds.outHeight, maxPx) }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val degrees = when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
    } catch (_: Throwable) {
        null
    }
}

/** 写真のサムネイル（下に時刻）。 */
@Composable
fun PhotoThumb(file: File, secLabel: String, size: Dp, onClick: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { decodePhoto(file, 256) } }
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            bmp?.let {
                Image(it.asImageBitmap(), contentDescription = "写真", contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            } ?: Text("…")
        }
        Text(secLabel, style = MaterialTheme.typography.labelSmall.tabularNumbers(), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

/** 写真の全画面表示。ピンチで拡大・ドラッグで移動できる。 */
@Composable
fun PhotoViewer(file: File, title: String, onClose: () -> Unit, onDelete: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { decodePhoto(file, 2048) } }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var confirm by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            bmp?.let {
                Image(
                    it.asImageBitmap(), contentDescription = "写真", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 6f)
                                offset = if (scale <= 1f) Offset.Zero else offset + pan
                            }
                        }
                        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                )
            } ?: Text("読み込み中…", color = Color.White, modifier = Modifier.align(Alignment.Center))
            Row(
                Modifier.systemBarsPadding().fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = onClose) { Text("閉じる") }
                OutlinedButton(onClick = { confirm = true }) { Text("削除", color = Color.White) }
                Text(title, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("この写真を削除しますか") },
            text = { Text("元に戻せません。") },
            confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("削除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("やめる") } },
        )
    }
}

/** 「00:01:23」または「時刻なし」。 */
fun photoTimeLabel(ms: Long?): String = if (ms == null) "時刻なし" else TranscriptFormat.formatHms(ms)
