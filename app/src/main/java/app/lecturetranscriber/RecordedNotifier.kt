package app.lecturetranscriber

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import java.io.File

/**
 * 録音を止めたあとの通知（タイルからでも、録音画面・通知の停止ボタンからでも同じ）。
 * 1. 「科目を付けますか？」: 最近使った科目（最大 2 つ）のボタンと、自由入力（RemoteInput）のボタン。
 * 2. 科目を選ぶか入力すると、同じ通知が「講義／会議」の 2 ボタンに変わる。
 * 3. 種類を押すと、保存したことを伝える通知になる。
 * 何も押さなければ、科目は空、種類は講義のまま。通知をタップすると、その録音の詳しい画面を開く。
 */
object RecordedNotifier {
    const val ACTION_COURSE = "app.lecturetranscriber.action.RECORDED_COURSE"
    const val ACTION_COURSE_INPUT = "app.lecturetranscriber.action.RECORDED_COURSE_INPUT"
    const val ACTION_KIND = "app.lecturetranscriber.action.RECORDED_KIND"
    const val EXTRA_ID = "recording_id"
    const val EXTRA_COURSE = "course"
    const val EXTRA_KIND = "kind"
    const val KEY_COURSE_INPUT = "course_input"

    private const val CHANNEL = "recorded"
    private const val ID_BASE = 3000

    private fun notificationId(id: String) = ID_BASE + (id.hashCode() and 0xFFFF)

    private fun ensureChannel(context: Context): NotificationManager {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "録音のあとの設定", NotificationManager.IMPORTANCE_DEFAULT))
        }
        return nm
    }

    private fun openIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_ID, id)
        return PendingIntent.getActivity(
            context, 20 + (id.hashCode() and 0x7FFF), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun broadcast(context: Context, action: String, id: String, key: String, value: String, mutable: Boolean = false): PendingIntent {
        val intent = Intent(context, RecordingMetaReceiver::class.java).setAction(action)
            .putExtra(EXTRA_ID, id).putExtra(key, value)
        // RemoteInput の答えを入れるので、Android 12 以降は変更できる PendingIntent にする必要がある
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE)
        return PendingIntent.getBroadcast(context, (action + id + value).hashCode() and 0x7FFFFFFF, intent, flags)
    }

    private fun base(context: Context, id: String, title: String, text: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent(context, id))

    private fun summaryText(context: Context, id: String): String {
        val info = SessionStore.read(File(RecordingStore.root(context), id)) ?: return id
        return info.displayTitle() + "（" + TranscriptFormat.formatDuration(info.durationSec) + "）"
    }

    /** 1 つ目の通知「科目を付けますか？」を出す。 */
    fun postAskCourse(context: Context, id: String) {
        val app = context.applicationContext
        val recent = RecordingStore.recentCourses(RecordingStore.list(RecordingStore.root(app)), 2)
        val b = base(app, id, "科目を付けますか？", summaryText(app, id))
        for (c in recent) b.addAction(0, c, broadcast(app, ACTION_COURSE, id, EXTRA_COURSE, c))
        val input = RemoteInput.Builder(KEY_COURSE_INPUT).setLabel("科目").build()
        val inputAction = NotificationCompat.Action.Builder(0, "入力", broadcast(app, ACTION_COURSE_INPUT, id, EXTRA_COURSE, "", mutable = true))
            .addRemoteInput(input)
            .build()
        b.addAction(inputAction)
        notify(app, id, b)
    }

    /** 2 つ目の通知「講義／会議」を、同じ通知（同じ ID）として出す。 */
    fun postAskKind(context: Context, id: String) {
        val app = context.applicationContext
        val course = SessionStore.read(File(RecordingStore.root(app), id))?.course.orEmpty()
        val text = (if (course.isBlank()) "" else "科目: $course　") + summaryText(app, id)
        val b = base(app, id, "講義ですか、会議ですか？", text)
        b.addAction(0, "講義", broadcast(app, ACTION_KIND, id, EXTRA_KIND, SessionInfo.KIND_LECTURE))
        b.addAction(0, "会議", broadcast(app, ACTION_KIND, id, EXTRA_KIND, SessionInfo.KIND_MEETING))
        notify(app, id, b)
    }

    /** 種類まで決まったあとの通知（ボタンなし）。 */
    fun postDone(context: Context, id: String) {
        val app = context.applicationContext
        val info = SessionStore.read(File(RecordingStore.root(app), id)) ?: return
        val kindLabel = if (info.isMeeting) "会議" else "講義"
        val b = base(app, id, "$kindLabel として保存しました", (if (info.course.isBlank()) "" else "科目: ${info.course}　") + summaryText(app, id))
        notify(app, id, b)
    }

    private fun notify(context: Context, id: String, b: NotificationCompat.Builder) {
        try {
            ensureChannel(context).notify(notificationId(id), b.build())
        } catch (_: SecurityException) {
            // 通知の権限が無いとき。出さなくてよい
        }
    }
}

/** 停止後の通知のボタン（科目・自由入力・種類）を受けて session.json を書き換える。 */
class RecordingMetaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(RecordedNotifier.EXTRA_ID) ?: return
        val app = context.applicationContext
        val dir = File(RecordingStore.root(app), id)
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    RecordedNotifier.ACTION_COURSE -> {
                        intent.getStringExtra(RecordedNotifier.EXTRA_COURSE)?.let { RecordingStore.updateCourse(dir, it) }
                        RecordedNotifier.postAskKind(app, id)
                    }
                    RecordedNotifier.ACTION_COURSE_INPUT -> {
                        val typed = RemoteInput.getResultsFromIntent(intent)
                            ?.getCharSequence(RecordedNotifier.KEY_COURSE_INPUT)?.toString().orEmpty().trim()
                        if (typed.isNotEmpty()) RecordingStore.updateCourse(dir, typed)
                        RecordedNotifier.postAskKind(app, id)
                    }
                    RecordedNotifier.ACTION_KIND -> {
                        val kind = SessionInfo.normalizeKind(intent.getStringExtra(RecordedNotifier.EXTRA_KIND))
                        RecordingStore.updateKind(dir, kind)
                        RecordedNotifier.postDone(app, id)
                        // 会議にしたとき、文字起こしがもう済んでいれば、ここで話者の区別を始める（まだなら、済んだときに始まる）
                        if (kind == SessionInfo.KIND_MEETING) DiarizeJobs.maybeAutoStart(app, id)
                    }
                }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
