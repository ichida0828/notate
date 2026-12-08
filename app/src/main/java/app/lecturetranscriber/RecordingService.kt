package app.lecturetranscriber

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * 長時間録音のフォアグラウンドサービス。1 回の録音を 1 つの WAV に直接書き込む。
 * 10 秒ごとに WAV ヘッダーを書き直して fsync するので、落ちても直前までの音声は残る。
 */
class RecordingService : Service() {
    private var worker: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var stopRequested = false
    @Volatile private var samplesWritten = 0L

    private val lock = Any()
    private var session = SessionInfo(0)
    private var sessionDir: File? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> if (worker == null) stopSelf() else stopRequested = true
            ACTION_BOOKMARK -> addBookmark()
            else -> start()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission") // 開始前に Activity が権限を確認している
    private fun start() {
        if (worker != null) return
        val startedAt = System.currentTimeMillis()
        val id = RecordingStore.idFor(startedAt)
        try {
            startForeground(buildNotification(0, 0))
        } catch (e: Exception) {
            RecordingState.update { it.copy(notice = "録音を開始できませんでした: ${e.message}") }
            stopSelf()
            return
        }

        val dir = File(RecordingStore.root(this), id)
        var raf: RandomAccessFile? = null
        var rec: AudioRecord? = null
        try {
            dir.mkdirs()
            val free = StatFs(dir.path).availableBytes
            val warn = if (free < LOW_SPACE_WARN) "空き容量が少なくなっています（残り ${free / 1048576} MB）。長い録音は途中で止まるおそれがあります。" else null

            val minBuf = AudioRecord.getMinBufferSize(
                AudioUtils.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            rec = AudioRecord(
                MediaRecorder.AudioSource.MIC, AudioUtils.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, AudioUtils.SAMPLE_RATE * 4)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) error("マイクを初期化できませんでした")

            session = SessionInfo(startedAtMs = startedAt)
            sessionDir = dir
            samplesWritten = 0
            stopRequested = false
            RecordingState.update { RecState(recording = true, activeId = id, notice = warn, finishedSeq = it.finishedSeq, lastFinishedId = it.lastFinishedId) }
            SessionStore.write(dir, session)
            raf = RandomAccessFile(File(dir, RecordingStore.AUDIO), "rw")
            raf.write(WavFormat.header(0))
            raf.fd.sync()

            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lecturetranscriber:recording").apply {
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            try { rec?.release() } catch (_: Exception) {}
            try { raf?.close() } catch (_: Exception) {}
            // 空のフォルダを残さない（session.json だけの録音が recording のまま残らないようにする）
            dir.deleteRecursively()
            RecordingState.update { it.copy(recording = false, activeId = null, notice = "録音を開始できませんでした: ${e.message}") }
            releaseWakeLock()
            finishService()
            return
        }

        val r = rec!!
        val f = raf!!
        worker = Thread({ recordLoop(r, f, dir) }, "recording-writer").also { it.start() }
    }

    private fun recordLoop(rec: AudioRecord, raf: RandomAccessFile, dir: File) {
        val rate = AudioUtils.SAMPLE_RATE
        val buf = ShortArray(rate / 5)
        val bytes = ByteArray(buf.size * 2)
        var lastCheckpoint = 0L
        var lastSecond = -1L
        var notice: String? = null
        try {
            rec.startRecording()
            while (!stopRequested) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) {
                    notice = "録音中にエラーが起きたため停止しました（コード $n）"
                    break
                }
                if (n == 0) continue
                for (i in 0 until n) {
                    val v = buf[i].toInt()
                    bytes[i * 2] = v.toByte()
                    bytes[i * 2 + 1] = (v shr 8).toByte()
                }
                raf.write(bytes, 0, n * 2)
                samplesWritten += n

                val sec = samplesWritten / rate
                if (sec != lastSecond) {
                    lastSecond = sec
                    val marks = synchronized(lock) { session.bookmarks.size }
                    RecordingState.update { it.copy(elapsedSec = sec, bookmarks = marks) }
                    notifyProgress(sec, marks)
                }
                if (samplesWritten - lastCheckpoint >= rate * CHECKPOINT_SEC) {
                    lastCheckpoint = samplesWritten
                    checkpoint(raf, dir)
                    val free = StatFs(dir.path).availableBytes
                    if (free < LOW_SPACE_STOP) {
                        notice = "空き容量が ${free / 1048576} MB を切ったため、録音を自動で停止して保存しました"
                        break
                    }
                }
            }
        } catch (e: IOException) {
            notice = "録音の保存中にエラーが起きたため停止しました: ${e.message}"
        } catch (e: Exception) {
            notice = "録音中にエラーが起きたため停止しました: ${e.message}"
        } finally {
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
            // 終了処理: 最後のヘッダー書き直し、finished への更新
            try {
                checkpoint(raf, dir, finished = true)
            } catch (e: Exception) {
                notice = notice ?: "録音の最終保存に失敗しました: ${e.message}"
            }
            try { raf.close() } catch (_: Exception) {}
            val id = dir.name
            RecordingState.update {
                it.copy(
                    recording = false, activeId = null, notice = notice,
                    finishedSeq = it.finishedSeq + 1, lastFinishedId = id,
                )
            }
            releaseWakeLock()
            worker = null
            finishService()
        }
    }

    /** WAV ヘッダーのサイズ欄を書き直して fsync し、session.json に長さを反映する。 */
    private fun checkpoint(raf: RandomAccessFile, dir: File, finished: Boolean = false) {
        val dataLen = samplesWritten * 2
        val pos = raf.filePointer
        raf.seek(0)
        raf.write(WavFormat.header(dataLen))
        raf.seek(pos)
        raf.fd.sync()
        val snapshot = synchronized(lock) {
            session = session.copy(
                durationSec = samplesWritten.toDouble() / AudioUtils.SAMPLE_RATE,
                state = if (finished) SessionInfo.STATE_FINISHED else session.state,
            )
            session
        }
        SessionStore.write(dir, snapshot)
    }

    private fun addBookmark() {
        val dir = sessionDir
        if (worker == null || dir == null) return
        val at = samplesWritten.toDouble() / AudioUtils.SAMPLE_RATE
        val snapshot = synchronized(lock) {
            session = session.copy(bookmarks = session.bookmarks + at)
            session
        }
        try { SessionStore.write(dir, snapshot) } catch (_: Exception) {}
        RecordingState.update { it.copy(bookmarks = snapshot.bookmarks.size) }
        notifyProgress(samplesWritten / AudioUtils.SAMPLE_RATE, snapshot.bookmarks.size)
    }

    private fun releaseWakeLock() {
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
    }

    private fun finishService() {
        main.post {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        // システムに止められた場合も、書き込み中の音声をできるだけ確定させる
        stopRequested = true
        worker?.join(3000)
        releaseWakeLock()
        super.onDestroy()
    }

    // --- 通知 ---

    private fun startForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
    }

    private fun notifyProgress(sec: Long, marks: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(sec, marks))
    }

    private fun buildNotification(sec: Long, marks: Int): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "録音", NotificationManager.IMPORTANCE_LOW))
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            flags,
        )
        fun action(code: Int, act: String) = PendingIntent.getService(
            this, code, Intent(this, RecordingService::class.java).setAction(act), flags,
        )
        val text = "経過 ${TranscriptFormat.formatDuration(sec.toDouble())}　★$marks"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("録音中")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "停止", action(1, ACTION_STOP))
            .addAction(0, "★ ブックマーク", action(2, ACTION_BOOKMARK))
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.lecturetranscriber.action.STOP"
        const val ACTION_BOOKMARK = "app.lecturetranscriber.action.BOOKMARK"
        private const val CHANNEL_ID = "recording"
        private const val NOTIFICATION_ID = 1
        private const val CHECKPOINT_SEC = 10
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60 * 60 * 1000
        private const val LOW_SPACE_WARN = 500L * 1024 * 1024
        private const val LOW_SPACE_STOP = 100L * 1024 * 1024

        /** 録音を始める。アプリが前面にあるときだけ呼ぶこと（Android 14 以降の制約）。 */
        fun start(context: Context) {
            androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_STOP))
        }

        fun bookmark(context: Context) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_BOOKMARK))
        }
    }
}
