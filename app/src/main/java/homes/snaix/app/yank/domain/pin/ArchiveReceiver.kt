package homes.snaix.app.yank.domain.pin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import homes.snaix.app.yank.YankApp
import homes.snaix.app.yank.domain.capture.ScreenReviews
import kotlinx.coroutines.launch

class ArchiveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val di = (context.applicationContext as YankApp).di
        val action = intent.action ?: return
        if (action.startsWith(ScreenReviews.ACTION)) {
            di.screenReviews.take(action.removePrefix(ScreenReviews.ACTION))
            return
        }
        val id = intent.getStringExtra(PinNotificationBuilder.EXTRA_HISTORY_ID) ?: return
        val nid = intent.getIntExtra(NOTIFICATION_ID, -1)
        if (nid < 0 || action !in listOf(ARCHIVE, DISMISS)) return
        val pending = goAsync()
        di.appScope.launch {
            try {
                di.router.stop(id, archive = intent.action == ARCHIVE, expectedId = nid)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ARCHIVE = "homes.snaix.app.yank.ARCHIVE"
        const val DISMISS = "homes.snaix.app.yank.DISMISS"
        const val NOTIFICATION_ID = "notification_id"
    }
}
