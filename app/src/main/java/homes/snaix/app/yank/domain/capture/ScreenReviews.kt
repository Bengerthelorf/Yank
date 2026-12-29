package homes.snaix.app.yank.domain.capture

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.domain.pin.ArchiveReceiver
import homes.snaix.app.yank.domain.pin.ChannelIds
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One transient review for the most recent quick capture. No OCR text or image in intents. */
internal class ScreenReviews(private val context: Context, private val scope: CoroutineScope) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var pending: PipelineOutcome.Review? = null
    private var token: String? = null
    private var deadline = 0L
    private var timeout: Job? = null
    private var openInApp = false

    @Synchronized
    @SuppressLint("MissingPermission") // A revoked permission leaves a short-lived in-app review.
    fun offer(review: PipelineOutcome.Review): Boolean {
        val id = UUID.randomUUID().toString()
        timeout?.cancel()
        pending = review
        token = id
        deadline = SystemClock.elapsedRealtime() + LIFETIME
        openInApp = true
        timeout = scope.launch {
            delay(LIFETIME)
            take(id)
        }
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(ChannelIds.PIN)?.importance == NotificationManager.IMPORTANCE_NONE) {
            return false
        }
        val open = Intent(context, MainActivity::class.java).setAction(ACTION + id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val dismiss = Intent(context, ArchiveReceiver::class.java).setAction(ACTION + id)
        val alert = NotificationCompat.Builder(context, ChannelIds.PIN)
            .setSmallIcon(R.drawable.ic_yank)
            .setContentTitle(context.getString(R.string.review_codes))
            .setContentText(context.getString(R.string.review_screen_note))
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setTimeoutAfter(LIFETIME)
            .setLocalOnly(true)
            .setSilent(true)
            .setContentIntent(PendingIntent.getActivity(context, ID, open, PendingIntent.FLAG_IMMUTABLE))
            .setDeleteIntent(PendingIntent.getBroadcast(context, ID, dismiss, PendingIntent.FLAG_IMMUTABLE))
            .build()
        try {
            manager.notify(ID, alert)
            openInApp = false
        } catch (_: SecurityException) {
            return false
        }
        return true
    }

    /** A stale notification can never confirm, cancel or reveal a newer screenshot. */
    @Synchronized
    fun take(id: String?): PipelineOutcome.Review? {
        if (token == null) return null
        if (id == null && !openInApp) return null
        if (id != null && id != token) return null
        val result = pending.takeIf { SystemClock.elapsedRealtime() < deadline }
        pending = null
        token = null
        timeout?.cancel()
        timeout = null
        manager.cancel(ID)
        return result
    }

    companion object {
        const val ACTION = "homes.snaix.app.yank.REVIEW."
        private const val ID = 1002
        private const val LIFETIME = 120_000L
    }
}
