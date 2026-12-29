package homes.snaix.app.yank.domain.model

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import homes.snaix.app.yank.YankApp
import java.io.IOException

class ModelInstallWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Pre-upgrade requests only covered the three model files, never executable code.
        if (!inputData.getBoolean(INCLUDE_ENGINE, false)) return Result.success()
        val ref = HubRef.parse(inputData.getString(REPO).orEmpty()) ?: return fail(ModelError.REPOSITORY)
        val pack = (applicationContext as YankApp).di.modelPack
        return try {
            var last = -1
            pack.install(HuggingFaceSource(ref)) { bytes ->
                val percent = (bytes * 100 / pack.size).toInt()
                if (percent != last) {
                    setProgress(workDataOf(PERCENT to percent))
                    last = percent
                }
            }
            Result.success()
        } catch (e: ModelFailure) {
            fail(e.reason)
        } catch (_: java.io.FileNotFoundException) {
            fail(ModelError.STORAGE)
        } catch (_: IOException) {
            fail(ModelError.NETWORK)
        } catch (_: SecurityException) {
            fail(ModelError.STORAGE)
        }
    }

    private fun fail(reason: ModelError): Result =
        if (reason == ModelError.NETWORK && runAttemptCount < 2) Result.retry()
        else Result.failure(workDataOf(ERROR to reason.name))

    companion object {
        internal const val WORK = "yank-selector-" + YankSelector.VERSION
        internal const val PERCENT = "percent"
        internal const val ERROR = "error"
        private const val REPO = "repository"
        private const val INCLUDE_ENGINE = "include_engine"

        internal fun enqueue(wm: WorkManager, ref: HubRef) {
            val request = OneTimeWorkRequestBuilder<ModelInstallWorker>()
                .setInputData(workDataOf(REPO to ref.display, INCLUDE_ENGINE to true))
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresStorageNotLow(true)
                    .build())
                .build()
            wm.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
        }
    }
}
