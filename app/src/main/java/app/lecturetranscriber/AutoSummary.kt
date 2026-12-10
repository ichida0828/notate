package app.lecturetranscriber

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.util.concurrent.TimeUnit

/** 自動要約の対象にできる録音 1 件分の情報（選び方をテストしやすくするため、ファイルから切り離してある）。 */
data class AutoSummaryCandidate(val id: String, val info: SessionInfo, val hasSummary: Boolean)

/** 充電中の自動要約で、次に要約する録音を選ぶ規則。 */
object AutoSummaryPlanner {
    /** 失敗がこの回数に達した録音は、自動の対象から外す（手動の要約は普通にできる）。 */
    const val MAX_FAILURES = 3

    /**
     * 文字起こしが済んでいて、要約が無く、失敗が [MAX_FAILURES] 回未満の録音のうち、いちばん新しいものの id。無ければ null。
     */
    fun pickNext(candidates: List<AutoSummaryCandidate>, failures: Map<String, Int>): String? =
        candidates
            .filter { it.info.transcribed && !it.hasSummary && (failures[it.id] ?: 0) < MAX_FAILURES }
            .maxByOrNull { it.info.startedAtMs }
            ?.id
}

/** 録音ごとの自動要約の失敗回数（録音フォルダの summary-failures.txt。録音を消せば一緒に消える）。 */
object AutoSummaryFailures {
    const val FILE = "summary-failures.txt"

    fun read(dir: File): Int = try {
        File(dir, FILE).takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0
    } catch (_: Exception) {
        0
    }

    fun increment(dir: File) {
        try { File(dir, FILE).writeText((read(dir) + 1).toString()) } catch (_: Exception) {}
    }

    fun clear(dir: File) {
        try { File(dir, FILE).delete() } catch (_: Exception) {}
    }
}

/** 充電中の自動要約の予約・取り消し。 */
object AutoSummary {
    const val WORK_NAME = "auto_summary"

    private fun request() = OneTimeWorkRequestBuilder<AutoSummaryWorker>()
        .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
        .setBackoffCriteria(BackoffPolicy.LINEAR, 2, TimeUnit.MINUTES)
        .build()

    /**
     * 設定がオンなら予約する（すでに予約済み・実行中ならそのまま）。オフなら取り消す。
     * アプリの起動時・文字起こしの完了時・設定を変えたときに呼ぶ。対象があるかは worker が実行時に調べる。
     */
    fun schedule(context: Context) {
        val app = context.applicationContext
        try {
            val wm = WorkManager.getInstance(app)
            if (AppSettings.autoSummary(app)) {
                wm.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request())
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
        } catch (_: Exception) {
            // WorkManager が使えなくても、手動の要約には影響させない
        }
    }

    /** worker が 1 本終えたあと、次の対象が残っているとき、今の実行の後ろにもう 1 回つなぐ。 */
    internal fun chainNext(context: Context) {
        try {
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request())
        } catch (_: Exception) {}
    }

    /** いま対象になる録音を、新しい順に 1 本選ぶ。 */
    internal fun pickNext(context: Context): String? {
        val list = RecordingStore.list(RecordingStore.root(context))
        val candidates = list.map {
            AutoSummaryCandidate(it.id, it.info, File(it.dir, LlmJobs.SUMMARY_FILE).isFile)
        }
        val failures = HashMap<String, Int>()
        for (e in list) failures[e.id] = AutoSummaryFailures.read(e.dir)
        return AutoSummaryPlanner.pickNext(candidates, failures)
    }
}

/**
 * 充電中に、要約のない録音を 1 本だけ要約して名前を付ける。終わって対象が残っていれば自分をもう一度予約する。
 * 充電が外れるなどで止められたら LLM の生成を止め、次に充電したときに続きから（部分ごとのメモは録音フォルダに残してある）。
 */
class AutoSummaryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (!AppSettings.autoSummary(app)) return Result.success()
        // モデルが無いときは何もしない
        if (!LlmStore.exists(app, AppSettings.llmModel(app))) return Result.success()
        if (isBusy()) return Result.retry()

        val id = AutoSummary.pickNext(app) ?: return Result.success()
        val dir = File(RecordingStore.root(app), id)

        // 前面に出せなくても（OS が許さないとき）そのまま続ける。止められても続きから再開できる
        try {
            setForeground(foregroundInfo(titleOf(dir, id)))
        } catch (_: Exception) {
        }

        // 画面を閉じていても動くので、キャンセル（充電が外れた等）は LlmJobs.summarizeAuto が生成を止めて投げ直す
        val error = LlmJobs.summarizeAuto(app, id)
        when {
            error == null -> AutoSummaryFailures.clear(dir)
            error == LlmJobs.BUSY -> return Result.retry()
            error == LlmJobs.CANCELLED_MESSAGE -> return Result.retry()
            else -> AutoSummaryFailures.increment(dir)
        }
        if (AutoSummary.pickNext(app) != null) AutoSummary.chainNext(app)
        return Result.success()
    }

    private fun isBusy(): Boolean {
        val rec = RecordingState.state.value
        return rec.recording || rec.liveRunning || TranscriptionJobs.anyRunning() ||
            LlmJobs.anyRunning() || DiarizeJobs.anyRunning()
    }

    private fun titleOf(dir: File, id: String): String =
        SessionStore.read(dir)?.displayTitle() ?: id

    private fun foregroundInfo(title: String): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "自動要約", NotificationManager.IMPORTANCE_LOW))
        }
        val cancel = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val n: Notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("要約中")
            .setContentText(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .addAction(0, "中止", cancel)
            .build()
        return if (Build.VERSION.SDK_INT >= 34) {
            ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            ForegroundInfo(NOTIFICATION_ID, n)
        }
    }

    private companion object {
        const val CHANNEL = "auto_summary"
        const val NOTIFICATION_ID = 3
    }
}
