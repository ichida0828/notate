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
    private var live: Thread? = null
    private var liveThreads = 2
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
        // 録音しながらの文字起こし。設定がオンで、モデルがあり、CPU が対応しているときだけ
        val liveWanted = AppSettings.liveTranscribe(this)
        val liveOn = liveWanted && ModelStore.modelFile(this).exists() && CompatCheck.errorMessage(CpuInfo.read()) == null
        liveThreads = AppSettings.liveThreads(this)
        var raf: RandomAccessFile? = null
        var rec: AudioRecord? = null
        try {
            dir.mkdirs()
            val free = StatFs(dir.path).availableBytes
            val warns = ArrayList<String>()
            if (free < LOW_SPACE_WARN) warns.add("空き容量が少なくなっています（残り ${free / 1048576} MB）。長い録音は途中で止まるおそれがあります。")
            if (liveWanted && !liveOn) warns.add("文字起こしのモデルが使えないため、録音しながらの文字起こしは行いません。")
            val warn = warns.joinToString("\n").ifEmpty { null }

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
            RecordingState.update {
                RecState(
                    recording = true, activeId = id, notice = warn, finishedSeq = it.finishedSeq,
                    lastFinishedId = it.lastFinishedId, liveRunning = liveOn, liveSeq = it.liveSeq,
                )
            }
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
            RecordingState.update { it.copy(recording = false, activeId = null, liveRunning = false, notice = "録音を開始できませんでした: ${e.message}") }
            releaseWakeLock()
            finishService()
            return
        }

        val r = rec!!
        val f = raf!!
        worker = Thread({ recordLoop(r, f, dir) }, "recording-writer").also { it.start() }
        if (liveOn) {
            val app = applicationContext
            val language = AppSettings.language(app)
            val threads = liveThreads
            live = Thread({ runLive(app, dir, language, threads) }, "live-transcriber").also { it.start() }
        }
    }

    /** 録音中の文字起こし。録音の書き込みとは別のスレッドで動く。 */
    private fun runLive(app: Context, dir: File, language: String?, threads: Int) {
        LiveTranscriber(
            app, File(dir, RecordingStore.AUDIO), File(dir, RecordingStore.TRANSCRIPT), language, threads,
            availableSamples = { samplesWritten },
            stopRequested = { stopRequested },
            onBlock = { end, bytes, text ->
                // session.json の進み具合を更新する（録音側の checkpoint と同じ session を共有する）
                val snapshot = synchronized(lock) {
                    session = session.copy(transcribedSamples = end, transcriptBytes = bytes)
                    session
                }
                try { SessionStore.writeKeepingMeta(dir, snapshot) } catch (_: Exception) {}
                val added = TranscriptParser.parse(text).map { it.text }.filter { it.isNotBlank() }
                RecordingState.update { it.copy(liveTail = (it.liveTail + added).takeLast(LIVE_TAIL_LINES), liveSeq = it.liveSeq + 1) }
            },
            onError = { msg -> RecordingState.update { it.copy(notice = msg) } },
        ).run()
    }

    private fun recordLoop(rec: AudioRecord, raf: RandomAccessFile, dir: File) {
        val rate = AudioUtils.SAMPLE_RATE
        val buf = ShortArray(rate / 5)
        val bytes = ByteArray(buf.size * 2)
        var lastCheckpoint = 0L
        var lastSecond = -1L
        var notice: String? = null
        // 文字起こしの負荷があっても音声の取りこぼしが出ないよう、書き込みスレッドの優先度を上げる
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) } catch (_: Exception) {}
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
                // 波形表示用に、この区間の大きさ（RMS）を 0〜1 にして出す
                var sq = 0.0
                for (i in 0 until n) sq += buf[i].toDouble() * buf[i]
                RecordingState.level.value = (Math.sqrt(sq / n) / 6000.0).toFloat().coerceIn(0f, 1f)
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
            stopRequested = true // 録音中の文字起こしにも終わりを知らせる
            RecordingState.level.value = 0f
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
            val hadLive = live != null
            RecordingState.update {
                it.copy(
                    recording = false, activeId = null, notice = notice,
                    finishedSeq = it.finishedSeq + 1, lastFinishedId = id,
                )
            }
            // 止めたあとの通知「科目を付けますか？」（タイルからでも、画面・通知の停止ボタンからでも同じ）
            if (samplesWritten > 0) {
                try { RecordedNotifier.postAskCourse(applicationContext, id) } catch (_: Exception) {}
            }
            // 録音中の文字起こしの最後のブロックが終わるのを待つ（WAKE_LOCK はそれまで持つ）
            try { live?.join() } catch (_: InterruptedException) {}
            live = null
            RecordingState.update { it.copy(liveRunning = false, finishedSeq = it.finishedSeq + 1) }
            // 残りの文字起こしを、続きとして自動で始める（スレッド数は録音中と同じにして、モデルを開き直さない）
            if (hadLive && samplesWritten > 0) {
                try { TranscriptionJobs.start(applicationContext, id, liveThreads) } catch (_: Throwable) {}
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
        SessionStore.writeKeepingMeta(dir, snapshot)
    }

    private fun addBookmark() {
        val dir = sessionDir
        if (worker == null || dir == null) return
        val at = samplesWritten.toDouble() / AudioUtils.SAMPLE_RATE
        val snapshot = synchronized(lock) {
            session = session.copy(bookmarks = session.bookmarks + at)
            session
        }
        try { SessionStore.writeKeepingMeta(dir, snapshot) } catch (_: Exception) {}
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
        private const val LIVE_TAIL_LINES = 3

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
