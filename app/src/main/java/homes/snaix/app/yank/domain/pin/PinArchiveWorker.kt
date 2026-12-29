package homes.snaix.app.yank.domain.pin

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import homes.snaix.app.yank.YankApp

class PinArchiveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val historyId = inputData.getString(KEY_HISTORY_ID) ?: return Result.failure()
        val notificationId = inputData.getInt(KEY_NOTIFICATION_ID, -1)
        if (notificationId < 0) return Result.failure()
        (applicationContext as YankApp).di.router.stop(historyId, archive = true, expectedId = notificationId, automatic = true)
        return Result.success()
    }
    companion object {
        const val KEY_HISTORY_ID = "history_id"
        const val KEY_NOTIFICATION_ID = "notification_id"
    }
}
