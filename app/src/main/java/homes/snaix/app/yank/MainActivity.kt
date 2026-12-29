package homes.snaix.app.yank

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.content.IntentCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.snackbar.Snackbar
import homes.snaix.app.yank.domain.capture.PipelineOutcome
import homes.snaix.app.yank.domain.capture.ScreenReviews
import homes.snaix.app.yank.domain.pin.ChannelIds
import homes.snaix.app.yank.domain.pin.PinNotificationBuilder
import homes.snaix.app.yank.domain.routing.ResultEvent
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.ui.common.ImageImport
import homes.snaix.app.yank.ui.common.PinRequest
import homes.snaix.app.yank.ui.nav.YankNavGraph
import homes.snaix.app.yank.ui.result.showFailure
import homes.snaix.app.yank.ui.result.showReview
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.StateFlow
import homes.snaix.app.yank.ui.theme.applyAppearance
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    internal val di get() = (application as YankApp).di
    private lateinit var nav: YankNavGraph
    private val importer by viewModels<ImageImport> { viewModelFactory { initializer { ImageImport(di) } } }
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) withNotifications(PinRequest.Image(uri))
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        importer.continueRequest()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyAppearance()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        nav = YankNavGraph(this)
        nav.start(savedInstanceState)
        val progress = findViewById<View>(R.id.processing)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { importer.busy.collect { progress.isVisible = it } }
                fun <T : Any> prompt(flow: StateFlow<T?>, show: (T) -> AlertDialog) = launch {
                    flow.collectLatest { item ->
                        if (item != null) {
                            val dialog = show(item)
                            try { awaitCancellation() } finally { dialog.dismiss() }
                        }
                    }
                }
                prompt(importer.failure) { showFailure(it, importer) }
                prompt(importer.review) { showReview(it, importer) }
                prompt(importer.sharedImage) { uri ->
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(R.string.share_title).setMessage(R.string.share_message)
                        .setOnCancelListener { importer.sharedImage.value = null }
                        .setNegativeButton(R.string.action_cancel) { _, _ -> importer.sharedImage.value = null }
                        .setPositiveButton(R.string.share_action) { _, _ ->
                            importer.sharedImage.value = null
                            withNotifications(PinRequest.Image(uri, localOnly = true))
                        }.show()
                }
                launch {
                    di.deletedEntities.collect { item ->
                        snackbar(R.string.snackbar_deleted).setAction(R.string.action_undo) {
                            di.appScope.launch { di.router.restore(item) }
                        }.show()
                    }
                }
                launch {
                    di.captureOutcomes.filterIsInstance<PipelineOutcome.Success>().collect { success ->
                        val events = success.events
                        when {
                            events.all { it is ResultEvent.NoteSaved } ->
                                snackbar(R.string.note_saved).setAction(R.string.tab_notes) { selectTab(R.id.notes) }.show()
                            events.any { it is ResultEvent.TodoArchivedExpired } ->
                                snackbar(R.string.reminder_expired).show()
                            !notificationsEnabled() -> notificationWarning()
                            events.all { it is ResultEvent.TodoScheduled } -> snackbar(R.string.reminder_saved).show()
                            else -> snackbar(R.string.recognize_saved).show()
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        nav.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onPostResume() {
        super.onPostResume()
        val occupied = importer.busy.value || importer.pending != null || importer.review.value != null ||
            importer.failure.value != null || importer.sharedImage.value != null
        if (intent.action == Intent.ACTION_SEND) {
            val request = intent
            setIntent(Intent(this, MainActivity::class.java))
            val uri = runCatching {
                IntentCompat.getParcelableExtra(request, Intent.EXTRA_STREAM, Uri::class.java)
            }.getOrNull()
            when {
                uri == null || uri.scheme != "content" || uri.authority.isNullOrEmpty() ||
                    request.type?.startsWith("image/") != true -> snackbar(R.string.error_image_unreadable).show()
                occupied -> snackbar(R.string.import_busy).show()
                else -> importer.sharedImage.value = uri
            }
            return
        }
        // An existing task may still have its fragment state saved in onNewIntent.
        val id = intent.getStringExtra(PinNotificationBuilder.EXTRA_HISTORY_ID)
        if (id != null) {
            intent.removeExtra(PinNotificationBuilder.EXTRA_HISTORY_ID)
            if (id.length in 1..80) showDetail(id)
            return
        }
        val token = intent.action?.takeIf { it.startsWith(ScreenReviews.ACTION) }
            ?.removePrefix(ScreenReviews.ACTION)
        if (token != null) setIntent(Intent(this, MainActivity::class.java))
        if (occupied) {
            if (token != null) snackbar(R.string.import_busy).show()
            return
        }
        val review = di.screenReviews.take(token)
        if (review != null) importer.review.value = review
        else if (token != null) snackbar(R.string.review_expired).show()
    }

    internal fun snackbar(text: Int): Snackbar =
        Snackbar.make(findViewById<View>(R.id.content_area), text, Snackbar.LENGTH_LONG).apply {
            val navBar = findViewById<View>(R.id.navigation)
            if (navBar.isVisible) anchorView = navBar
        }

    internal fun notificationsEnabled(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled() &&
            nm.getNotificationChannel(ChannelIds.PIN)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    internal fun notificationSettings() {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    private fun notificationWarning() {
        snackbar(R.string.notification_blocked).setAction(R.string.tab_settings) { notificationSettings() }.show()
    }

    internal fun withNotifications(request: PinRequest) {
        importer.pending = request
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else importer.continueRequest()
    }

    internal fun saveManual(record: Recognition) {
        if (record is Recognition.Note) importer.save(record) else withNotifications(PinRequest.Manual(record))
    }

    internal fun pickImage() { if (!importer.busy.value) picker.launch("image/*") }
    internal fun selectTab(id: Int) = nav.select(id)
    internal fun endSearch() = nav.endSearch()
    internal fun showDetail(id: String) = nav.showDetail(id)
    internal fun leaveDetail() = nav.leaveDetail()
}
