package app.lecturetranscriber

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 文字起こし（[TranscriptionJobs]）と言語モデルの処理（[LlmJobs]）が動いている間だけ起動するフォアグラウンドサービス。
 * 処理そのものはしない。プロセスを生かし、通知に進み具合と中止ボタンを出し、CPU を止めないよう部分的な WakeLock を持つ。
 * 処理が終わったら止まり、終わりの通知を出す。起動は [LectureApp] が処理の開始を見て行う。
 */
class WorkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var observer: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStartId = 0
    private var prev: Map<String, Work> = emptyMap()
    private val titles = HashMap<String, String>()

    /** 動いている処理 1 件。[key] は種類と録音 ID。 */
    private data class Work(val key: String, val id: String, val kind: LlmKind?, val title: String, val percent: Int?, val status: String)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL) {
            cancelAll()
            if (observer == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            ServiceCompat.startForeground(this, ONGOING_ID, ongoing("処理中", null, null, null), type)
        } catch (_: Exception) {
            active = false
            stopSelf(startId)
            return START_NOT_STICKY
        }
        active = true
        acquireWakeLock()
        if (observer == null) {
            observer = scope.launch {
                combine(TranscriptionJobs.states, LlmJobs.states, DiarizeJobs.states) { t, l, d -> Triple(t, l, d) }.collect { (t, l, d) ->
                    val now = snapshot(t, l, d)
                    for ((k, w) in prev) if (k !in now) notifyDone(w, t, l, d)
                    prev = now
                    if (now.isEmpty()) {
                        finish()
                    } else {
                        val w = now.values.first()
                        notificationManager().notify(ONGOING_ID, ongoing(w.title, w.percent, w.status, w.id))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun snapshot(
        t: Map<String, JobState>,
        l: Map<String, LlmJobState>,
        d: Map<String, DiarizeState>,
    ): Map<String, Work> {
        val out = LinkedHashMap<String, Work>()
        for ((id, st) in t) {
            if (!st.running) continue
            val p = st.progress
            val pct = if (p != null && p.totalSec > 0) (p.doneSec * 100 / p.totalSec).toInt().coerceIn(0, 99) else null
            out["t:$id"] = Work("t:$id", id, null, if (pct != null) "文字起こし中 $pct%" else "文字起こし中", pct, titleOf(id))
        }
        for ((id, st) in d) {
            if (!st.running) continue
            out["d:$id"] = Work("d:$id", id, null, "話者を区別中", st.percent, st.status.ifBlank { titleOf(id) })
        }
        for ((id, st) in l) {
            if (!st.running) continue
            val title = when (st.kind) {
                LlmKind.SUMMARY -> "要約中"
                LlmKind.ASK -> "質問に回答中"
                LlmKind.CARDS -> "単語カードを作成中"
                null -> "処理中"
            }
            out["l:$id"] = Work("l:$id", id, st.kind, title, null, st.status.ifBlank { titleOf(id) })
        }
        return out
    }

    private suspend fun titleOf(id: String): String = titles.getOrPut(id) {
        withContext(Dispatchers.IO) {
            SessionStore.read(File(RecordingStore.root(this@WorkService), id))?.displayTitle() ?: id
        }
    }

    /** 終わった処理の通知。中止したもの・質問の回答は出さない。 */
    private fun notifyDone(w: Work, t: Map<String, JobState>, l: Map<String, LlmJobState>, d: Map<String, DiarizeState>) {
        val text: String? = if (w.key.startsWith("d:")) {
            val st = d[w.id]
            when {
                st == null -> null
                st.error == "中止しました" -> null
                st.error != null -> "話者の区別に失敗しました"
                else -> "話者の区別が終わりました"
            }
        } else if (w.key.startsWith("t:")) {
            val st = t[w.id]
            when {
                st == null -> null
                st.error != null -> "文字起こしに失敗しました"
                st.summary?.startsWith("中断") == true -> null
                else -> "文字起こしが終わりました"
            }
        } else {
            val st = l[w.id]
            val label = when (w.kind) {
                LlmKind.SUMMARY -> "要約"
                LlmKind.CARDS -> "単語カード"
                else -> null
            }
            when {
                st == null || label == null -> null
                st.error == "中止しました" -> null
                st.error != null -> "${label}の作成に失敗しました"
                else -> "${label}ができました"
            }
        }
        if (text == null) return
        val nm = notificationManager()
        ensureChannels(nm)
        val n = NotificationCompat.Builder(this, DONE_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(text)
            .setContentText(titles[w.id] ?: w.id)
            .setAutoCancel(true)
            .setContentIntent(openIntent(w.id))
            .build()
        nm.notify(DONE_ID_BASE + (w.key.hashCode() and 0xFFFF), n)
    }

    private fun finish() {
        active = false
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId)
    }

    private fun cancelAll() {
        for ((id, st) in TranscriptionJobs.states.value) if (st.running) TranscriptionJobs.cancel(id)
        for ((id, st) in LlmJobs.states.value) if (st.running) LlmJobs.cancel(id)
        for ((id, st) in DiarizeJobs.states.value) if (st.running) DiarizeJobs.cancel(id)
    }

    // --- WakeLock ---

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lecturetranscriber:work").apply {
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
    }

    // --- 通知 ---

    private fun notificationManager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun ensureChannels(nm: NotificationManager) {
        if (nm.getNotificationChannel(WORK_CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(WORK_CHANNEL, "処理中", NotificationManager.IMPORTANCE_LOW))
        }
        if (nm.getNotificationChannel(DONE_CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(DONE_CHANNEL, "処理の完了", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    private fun openIntent(id: String?): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (id != null) intent.putExtra(MainActivity.EXTRA_OPEN_ID, id)
        // 録音ごとに別の PendingIntent にする（extra だけ違うと同じものとみなされるため）
        return PendingIntent.getActivity(
            this, 10 + (id?.hashCode() ?: 0) and 0x7FFF, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun ongoing(title: String, percent: Int?, text: String?, id: String?): Notification {
        ensureChannels(notificationManager())
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, WorkService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(this, WORK_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openIntent(id))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "中止", cancel)
        if (text != null) b.setContentText(text)
        if (percent != null) b.setProgress(100, percent, false) else b.setProgress(0, 0, true)
        return b.build()
    }

    /** Android 15 以降、dataSync の時間切れ。サービスだけ止める（処理は、プロセスが残る限り続く）。 */
    override fun onTimeout(startId: Int, fgsType: Int) {
        finish()
    }

    override fun onDestroy() {
        active = false
        observer?.cancel()
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CANCEL = "app.lecturetranscriber.action.WORK_CANCEL"
        private const val WORK_CHANNEL = "work"
        private const val DONE_CHANNEL = "done"
        private const val ONGOING_ID = 2
        private const val DONE_ID_BASE = 1000
        private const val WAKE_LOCK_TIMEOUT_MS = 5L * 60 * 60 * 1000

        /** サービスが処理の通知を出している間 true。 */
        @Volatile var active = false

        /** 起動する（アプリが前面にあるか、ほかのフォアグラウンドサービスが動いているときに呼ぶ）。 */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, WorkService::class.java))
            } catch (_: Exception) {
                // 背景からの起動が許されないとき。処理自体はプロセスの中で続く
            }
        }
    }
}
