package homes.snaix.app.yank.domain.pin

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.domain.schema.Recognition

class PinNotificationBuilder(
    private val ctx: Context,
    private val canPromote: () -> Boolean = {
        Build.VERSION.SDK_INT >= 36 &&
            ctx.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true
    },
) {
    fun build(
        history: HistoryEntity, nid: Int, recognition: Recognition, qrPayload: String?,
        hide: Boolean, now: Long = System.currentTimeMillis(),
    ): Notification {
        val progress = ProgressStyleMapper.configFor(recognition, history.eventTime, history.pinAt, now)
        val title = history.displayPrimary.ifBlank { ctx.getString(R.string.app_name) }
        val kind = when (recognition) {
            is Recognition.Pickup -> R.string.type_label_pickup
            is Recognition.Express -> R.string.type_label_express
            is Recognition.Queue -> R.string.type_label_queue
            is Recognition.Voucher -> R.string.type_label_voucher
            is Recognition.Ticket -> R.string.type_label_ticket
            is Recognition.Todo -> R.string.type_label_todo
            is Recognition.Note -> R.string.type_label_notes
        }
        val text = listOfNotNull(ctx.getString(kind), history.displaySecondary?.takeIf(String::isNotBlank))
            .joinToString(" · ")
        val open = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_HISTORY_ID, history.id)
        fun stop(archive: Boolean): PendingIntent {
            val intent = Intent(ctx, ArchiveReceiver::class.java)
                .setAction(if (archive) ArchiveReceiver.ARCHIVE else ArchiveReceiver.DISMISS)
                .putExtra(EXTRA_HISTORY_ID, history.id)
                .putExtra(ArchiveReceiver.NOTIFICATION_ID, nid)
            return PendingIntent.getBroadcast(ctx, nid, intent, FLAGS)
        }
        val archive = recognition !is Recognition.Note
        val builder = NotificationCompat.Builder(ctx, ChannelIds.PIN)
            .setSmallIcon(R.drawable.ic_yank)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setColor(ctx.getColor(R.color.app_accent))
            .setCategory(if (progress != null) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(ctx, nid, open, FLAGS))
            .setDeleteIntent(stop(false))
            .addAction(0, ctx.getString(if (archive) R.string.action_archive else R.string.action_unpin), stop(archive))
            .setVisibility(if (hide) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PUBLIC)

        val promote = !hide && Build.VERSION.SDK_INT >= 36 &&
            ProgressStyleMapper.isTimeSensitive(recognition, history.eventTime, now) && canPromote()
        if (promote) {
            builder.setRequestPromotedOngoing(true)
            if (progress == null) builder.setShortCriticalText(title.take(24))
        }
        if (progress != null) {
            builder.setWhen(progress.eventTime).setShowWhen(true)
                .setUsesChronometer(true).setChronometerCountDown(true)
                .setProgress(100, progress.percent, false)
                .setStyle(NotificationCompat.ProgressStyle().setProgress(progress.percent).setStyledByProgress(true))
        } else {
            builder.setShowWhen(false).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        qrPayload?.let { runCatching { QrRenderer.render(it) }.getOrNull()?.let(builder::setLargeIcon) }
        val standard = builder.build()
        // Android 16's initial AOSP release checks EXTRA_COLORIZED. Newer builds reject it.
        // Prefer the current contract and ask this platform to validate both shapes before posting.
        if (promote && Build.VERSION.SDK_INT == 36 && !standard.hasPromotableCharacteristics()) {
            val legacy = builder.setColorized(true).build()
            if (legacy.hasPromotableCharacteristics()) return legacy
        }
        return standard
    }

    companion object {
        const val EXTRA_HISTORY_ID = "homes.snaix.app.yank.HISTORY_ID"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
