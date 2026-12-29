package homes.snaix.app.yank.domain.capture

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Build
import android.app.NotificationManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import homes.snaix.app.yank.R
import homes.snaix.app.yank.YankApp
import homes.snaix.app.yank.data.db.Source
import homes.snaix.app.yank.domain.pin.ChannelIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class CaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val grant = intent?.let { IntentCompat.getParcelableExtra(it, GRANT, Intent::class.java) }
        if (grant == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val notification = NotificationCompat.Builder(this, ChannelIds.SERVICE)
            .setSmallIcon(R.drawable.ic_yank_tile)
            .setContentTitle(getString(R.string.recognize_in_flight))
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, ChannelIds.SERVICE_NOTIFICATION_ID, notification, type)
        scope.launch {
            try {
                val bitmap = MediaProjectionHolder(this@CaptureService).capture(grant)
                val di = (application as YankApp).di
                val outcome = di.capturePipeline.process(bitmap, Source.SCREENSHOT)
                if (outcome is PipelineOutcome.Failure) toast(outcome.message)
                else if (outcome is PipelineOutcome.Review) {
                    if (!di.screenReviews.offer(outcome)) toast(R.string.review_open_app)
                } else {
                    val nm = getSystemService(NotificationManager::class.java)
                    if (!nm.areNotificationsEnabled() ||
                        nm.getNotificationChannel(ChannelIds.PIN)?.importance == NotificationManager.IMPORTANCE_NONE) {
                        toast(R.string.notification_blocked)
                    }
                    di.captureOutcomeBus.emit(outcome)
                }
            } catch (_: TimeoutCancellationException) {
                toast(R.string.error_timeout)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                toast(R.string.capture_projection_revoked)
            } catch (_: Exception) {
                toast(R.string.result_recognize_failed)
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object { const val GRANT = "media_projection_grant" }
}
