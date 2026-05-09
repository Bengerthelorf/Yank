package homes.snaix.app.yank.domain.pin

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import homes.snaix.app.yank.R
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.displayPrimary
import homes.snaix.app.yank.domain.schema.displaySecondary

class PinNotificationBuilder(private val ctx: Context) {

    fun build(
        recognition: Recognition,
        progress: ProgressConfig?,
        qrPayload: String?,
    ): Notification {
        val title = recognition.displayPrimary().ifEmpty { "Yank" }
        val text = recognition.displaySecondary().orEmpty()
        val largeIcon: Bitmap? = qrPayload?.let { QrRenderer.render(it, sizePx = 512) }

        val builder = NotificationCompat.Builder(ctx, ChannelIds.PIN)
            .setSmallIcon(R.drawable.ic_yank)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setColorized(true)
            .setColor(ContextCompat.getColor(ctx, R.color.notif_pin))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (progress != null) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
            .setContentTitle(title)
            .setContentText(text)
            .setShortCriticalText(title.take(SHORT_CRITICAL_LIMIT))
            .apply { largeIcon?.let { setLargeIcon(it) } }

        if (Build.VERSION.SDK_INT >= 36) builder.setRequestPromotedOngoing(true)

        if (progress != null) {
            builder.setProgress(100, progress.percent.coerceIn(0, 100), progress.isStatic)
            builder.setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgress(progress.percent.coerceIn(0, 100))
                    .setProgressIndeterminate(progress.isStatic)
                    .setStyledByProgress(true)
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(buildString {
                append(title)
                if (text.isNotEmpty()) {
                    append('\n')
                    append(text)
                }
            }))
        }

        return builder.build()
    }

    private companion object {
        const val SHORT_CRITICAL_LIMIT = 24
    }
}
