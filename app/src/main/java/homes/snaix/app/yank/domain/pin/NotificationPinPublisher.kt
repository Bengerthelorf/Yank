package homes.snaix.app.yank.domain.pin

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import homes.snaix.app.yank.YankApp
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.domain.routing.PinPublisher
import homes.snaix.app.yank.domain.schema.Recognition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class NotificationPinPublisher(
    private val context: Context,
    private val builder: PinNotificationBuilder = PinNotificationBuilder(context),
) : PinPublisher {
    private val nm = context.getSystemService(NotificationManager::class.java)

    @SuppressLint("MissingPermission") // Keep the record and its schedule if system notifications are blocked.
    override suspend fun publish(
        history: HistoryEntity, notificationId: Int, recognition: Recognition, payload: String?,
    ) {
        if (nm?.areNotificationsEnabled() != true) return
        val hide = (context.applicationContext as YankApp).di.configRepo.lockHide().first()
        val notification = withContext(Dispatchers.Default) {
            builder.build(history, notificationId, recognition, payload, hide)
        }
        try {
            nm.notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission may have been revoked while generating a QR code.
        }
    }

    override suspend fun cancel(notificationId: Int) {
        nm?.cancel(notificationId)
    }
}
