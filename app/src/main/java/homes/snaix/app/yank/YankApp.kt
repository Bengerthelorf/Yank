package homes.snaix.app.yank

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import homes.snaix.app.yank.data.repo.ConfigRepository
import homes.snaix.app.yank.domain.pin.ChannelIds
import homes.snaix.app.yank.domain.pin.HistoryRetentionWorker
import homes.snaix.app.yank.trigger.CaptureActivity
import kotlinx.coroutines.flow.first
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class YankApp : Application() {
    lateinit var di: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        di = AppContainer(this)
        applyPersistedLocale()
        ensureChannels()
        scheduleRetention()
        registerCaptureShortcut()
    }

    // On Android 13+ the OS already applies the language at process start, including
    // changes made outside the app. Never block the main thread waiting for DataStore.
    private fun applyPersistedLocale() {
        if (Build.VERSION.SDK_INT < 33) {
            di.appScope.launch(Dispatchers.Main) {
                ConfigRepository.applyLocaleTag(this@YankApp, di.configRepo.localeTag().first())
            }
        }
    }

    private fun ensureChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(
            ChannelIds.SERVICE, "Yank Service", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "FG service" })
        nm.createNotificationChannel(NotificationChannel(
            ChannelIds.PIN, getString(R.string.channel_pin_name), NotificationManager.IMPORTANCE_HIGH
        ).apply { description = getString(R.string.channel_pin_desc) })
        nm.createNotificationChannel(NotificationChannel(
            ChannelIds.ERROR, getString(R.string.channel_error_name), NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = getString(R.string.channel_error_desc) })
    }

    private fun scheduleRetention() {
        val req = PeriodicWorkRequestBuilder<HistoryRetentionWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "yank_retention", ExistingPeriodicWorkPolicy.KEEP, req
        )
    }

    private fun registerCaptureShortcut() {
        val intent = Intent(this, CaptureActivity::class.java).apply {
            action = Intent.ACTION_VIEW
        }
        val shortcut = ShortcutInfoCompat.Builder(this, "yank_capture")
            .setShortLabel(getString(R.string.shortcut_capture_short))
            .setLongLabel(getString(R.string.shortcut_capture_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_yank))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(this, shortcut)
    }
}
