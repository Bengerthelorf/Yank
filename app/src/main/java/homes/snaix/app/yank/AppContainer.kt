package homes.snaix.app.yank

import android.content.Context
import androidx.room.Room
import homes.snaix.app.yank.data.db.YankDatabase
import homes.snaix.app.yank.data.prefs.ConfigStore
import homes.snaix.app.yank.data.prefs.EncryptedKeyStore
import homes.snaix.app.yank.data.repo.ConfigRepository
import homes.snaix.app.yank.data.repo.HistoryRepository
import homes.snaix.app.yank.domain.capture.CapturePipeline
import homes.snaix.app.yank.domain.capture.ImagePickPipeline
import homes.snaix.app.yank.domain.capture.ScreenReviews
import homes.snaix.app.yank.domain.pin.NotificationPinPublisher
import homes.snaix.app.yank.domain.model.ModelPack
import homes.snaix.app.yank.domain.pin.WorkPinScheduler
import homes.snaix.app.yank.domain.routing.PinPublisher
import homes.snaix.app.yank.domain.routing.PinScheduler
import homes.snaix.app.yank.domain.routing.Router
import homes.snaix.app.yank.domain.time.EventClock
import homes.snaix.app.yank.domain.vlm.VlmClient
import homes.snaix.app.yank.domain.zxing.ZxingDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class AppContainer(private val ctx: Context) {

    // Process-scoped coroutine scope for fire-and-forget work that must
    // outlive any single screen's lifecycle (e.g. delete-then-emit when the
    // user pops back, where the source ViewModel is being torn down).
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob())

    val database: YankDatabase by lazy {
        Room.databaseBuilder(ctx, YankDatabase::class.java, "yank.db")
            .addMigrations(YankDatabase.MIGRATION_1_2)
            .build()
    }
    val configStore by lazy { ConfigStore(ctx) }
    val keyStore by lazy { EncryptedKeyStore(ctx) }
    val configRepo by lazy { ConfigRepository(ctx, configStore, keyStore) }
    val historyRepo by lazy { HistoryRepository(database.historyDao(), database.dedupDao()) }

    internal val modelPack by lazy { ModelPack(ctx.noBackupFilesDir.resolve("recognition")) }
    val zxing by lazy { ZxingDecoder() }
    val vlmClient by lazy { VlmClient() }

    val pinPublisher: PinPublisher by lazy { NotificationPinPublisher(ctx) }
    val pinScheduler: PinScheduler by lazy { WorkPinScheduler(ctx) }


    val router: Router by lazy {
        Router(
            repo = historyRepo,
            publisher = pinPublisher,
            scheduler = pinScheduler,
            clock = EventClock(),
            nextNotificationId = { kotlin.random.Random.nextInt(2001, Int.MAX_VALUE) },
        )
    }

    val capturePipeline: CapturePipeline by lazy {
        CapturePipeline(ctx, zxing, vlmClient, router, configRepo, modelPack)
    }

    val imagePickPipeline by lazy { ImagePickPipeline(ctx, capturePipeline) }
    internal val screenReviews by lazy { ScreenReviews(ctx, appScope) }

    // replay = 0: re-emitting after rotation would re-pop dismissed failure sheets.
    private val _outcomes = MutableSharedFlow<homes.snaix.app.yank.domain.capture.PipelineOutcome>(
        replay = 0, extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val captureOutcomeBus: MutableSharedFlow<homes.snaix.app.yank.domain.capture.PipelineOutcome> = _outcomes
    val captureOutcomes: SharedFlow<homes.snaix.app.yank.domain.capture.PipelineOutcome> = _outcomes.asSharedFlow()

    // Carries deleted entities so the NavGraph can offer an Undo snackbar.
    // replay = 0 + buffer = 8 mirrors the outcome bus rationale.
    private val _deleted = MutableSharedFlow<homes.snaix.app.yank.data.db.HistoryEntity>(
        replay = 0, extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val deletedBus: MutableSharedFlow<homes.snaix.app.yank.data.db.HistoryEntity> = _deleted
    val deletedEntities: SharedFlow<homes.snaix.app.yank.data.db.HistoryEntity> = _deleted.asSharedFlow()
}
