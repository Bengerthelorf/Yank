package homes.snaix.app.yank.domain.pin

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import homes.snaix.app.yank.YankApp
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.concurrent.TimeUnit

class HistoryRetentionWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as YankApp
        val days = app.di.configRepo.archiveRetentionDays().first()
        if (days <= 0) return Result.success()
        val cutoff = System.currentTimeMillis() - days * TimeUnit.DAYS.toMillis(1)
        val directory = File(app.filesDir, "screenshots").canonicalFile
        // A single capture can yield several rows with different retention windows.
        // Only unlink a local image after the transaction has removed its last reference.
        app.di.database.historyDao().expireAndFindUnusedImages(cutoff).forEach { path ->
            runCatching {
                val file = File(path).canonicalFile
                if (file.parentFile == directory && file.isFile) file.delete()
            }
        }
        return Result.success()
    }
}
