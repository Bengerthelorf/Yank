package homes.snaix.app.yank.domain.routing

import homes.snaix.app.yank.Defaults
import homes.snaix.app.yank.data.db.DedupEntity
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.data.db.Source
import homes.snaix.app.yank.data.repo.HistoryRepository
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.RecognitionJson
import homes.snaix.app.yank.domain.schema.TicketSubType
import homes.snaix.app.yank.domain.schema.displayPrimary
import homes.snaix.app.yank.domain.schema.displaySecondary
import homes.snaix.app.yank.domain.schema.rawTextBlob
import homes.snaix.app.yank.domain.schema.subType
import homes.snaix.app.yank.domain.schema.type
import homes.snaix.app.yank.domain.time.EventClock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import homes.snaix.app.yank.domain.schema.codes
import homes.snaix.app.yank.domain.schema.recognition
import homes.snaix.app.yank.domain.schema.storedCodes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock


interface PinPublisher {
    suspend fun publish(history: HistoryEntity, notificationId: Int, recognition: Recognition, payload: String?)
    suspend fun cancel(notificationId: Int)
}

interface PinScheduler {
    suspend fun scheduleArchive(historyId: String, archiveAt: Long, notificationId: Int)
    suspend fun scheduleTodoPin(historyId: String, pinTime: Long, notificationId: Int)
    suspend fun cancelTodo(historyId: String)
    suspend fun cancelRefresh(historyId: String)
    suspend fun cancelArchive(historyId: String)
    suspend fun scheduleRefresh(historyId: String, delay: Long, notificationId: Int)
}

class Router(
    private val repo: HistoryRepository,
    private val publisher: PinPublisher,
    private val scheduler: PinScheduler,
    private val clock: EventClock = EventClock(),
    private val nextNotificationId: () -> Int,
    private val now: () -> Long = System::currentTimeMillis,
    private val json: Json = RecognitionJson,
) {

    // One application-scoped router serializes actions with worker callbacks.
    // A worker queued before an edit, dismissal or archive must re-read the current row.
    private val mutations = Mutex()

    private suspend fun allocateId(): Int {
        var id: Int
        do { id = nextNotificationId() } while (repo.hasNotification(id))
        return id
    }

    suspend fun route(
        results: List<Recognition>,
        screenshotPath: String?,
        zxingPayloads: List<String>,
        source: Source,
    ): List<ResultEvent> = mutations.withLock {
        results.map { r ->
            // A QR in a multi-order screenshot cannot safely be assigned to every order.
            val codes = if (results.size == 1) zxingPayloads else zxingPayloads.filter { it == r.displayPrimary() }
            save(r, screenshotPath, codes, source)
        }
    }

    private suspend fun save(
        r: Recognition, screenshotPath: String?, codes: List<String>, source: Source,
    ): ResultEvent {
        val key = dedupKey(r)
        val time = now()
        val existing = repo.findFreshDedup(key, time - Defaults.DEDUP_WINDOW_MS)
        val id = existing?.historyId ?: UUID.randomUUID().toString()
        val event = computeEventTime(r)
        val expired = r is Recognition.Todo && (event == null || event < time)
        val start = when {
            expired || r is Recognition.Note -> null
            r is Recognition.Todo -> clock.pinTime(requireNotNull(event), r.pinLeadMinutes.coerceAtLeast(0))
            else -> time
        }
        val nid = existing?.notificationId ?: if (start != null) allocateId() else null
        val entity = HistoryEntity(
            id = id, type = r.type, displayPrimary = r.displayPrimary(),
            displaySecondary = r.displaySecondary(), rawText = r.rawTextBlob(),
            rawJson = json.encodeToString(r), zxingPayloads = codes.storedCodes(),
            screenshotPath = screenshotPath, createdAt = time, eventTime = event,
            archiveAt = computeArchiveAt(r, time, event), archived = expired, source = source,
            notificationId = nid, pinAt = start,
        )
        if (existing != null) cancelJobs(id)
        repo.upsert(entity)
        if (nid != null) repo.insertDedup(DedupEntity(key, nid, id, time))
        if (r is Recognition.Note) return ResultEvent.NoteSaved(id)
        if (expired) {
            if (nid != null) publisher.cancel(nid)
            return ResultEvent.TodoArchivedExpired(id)
        }
        schedule(entity, r, time)
        return when {
            start != null && start > time -> ResultEvent.TodoScheduled(id, start)
            existing != null -> ResultEvent.DedupReplaced(id, existing.notificationId)
            else -> ResultEvent.PinPublished(id, requireNotNull(nid))
        }
    }

    private suspend fun cancelJobs(id: String) {
        scheduler.cancelTodo(id)
        scheduler.cancelRefresh(id)
        scheduler.cancelArchive(id)
    }

    private suspend fun schedule(entity: HistoryEntity, r: Recognition, time: Long) {
        val nid = entity.notificationId ?: return
        if (entity.archived) return
        if (r !is Recognition.Note) scheduler.scheduleArchive(entity.id, entity.archiveAt, nid)
        val start = entity.pinAt ?: return
        if (start > time) {
            publisher.cancel(nid)
            scheduler.scheduleTodoPin(entity.id, start, nid)
        } else {
            publish(entity, r, time)
        }
    }

    private suspend fun publish(entity: HistoryEntity, r: Recognition, time: Long) {
        val nid = entity.notificationId ?: return
        publisher.publish(entity, nid, r, entity.codes().firstOrNull())
        val remaining = (entity.eventTime ?: return) - time
        if (remaining <= 0) return
        val interval = if (remaining > 3_600_000) 600_000L else 60_000L
        scheduler.scheduleRefresh(entity.id, minOf(interval, remaining), nid)
    }

    suspend fun refresh(id: String, notificationId: Int) = mutations.withLock {
        val entity = repo.get(id) ?: return@withLock
        val time = now()
        if (entity.archived || entity.notificationId != notificationId ||
            entity.pinAt == null || entity.pinAt > time || entity.archiveAt <= time) return@withLock
        entity.recognition()?.let { publish(entity, it, time) }
    }

    suspend fun redrawPins() = mutations.withLock {
        val time = now()
        repo.observeReminders().first().forEach { item ->
            val nid = item.notificationId ?: return@forEach
            val r = item.recognition() ?: return@forEach
            if (item.pinAt != null && item.pinAt <= time && item.archiveAt > time)
                publisher.publish(item, nid, r, item.codes().firstOrNull())
        }
    }

    suspend fun repin(id: String) = mutations.withLock {
        val entity = repo.get(id) ?: return@withLock
        val r = entity.recognition() ?: return@withLock
        val time = now()
        val updated = entity.copy(
            archived = false, notificationId = entity.notificationId ?: allocateId(), pinAt = time,
            archiveAt = computeArchiveAt(r, time, entity.eventTime?.takeIf { it > time }),
        )
        cancelJobs(id)
        repo.upsert(updated)
        schedule(updated, r, time)
    }

    suspend fun stop(id: String, archive: Boolean, expectedId: Int? = null, automatic: Boolean = false) =
        mutations.withLock {
            val entity = repo.get(id) ?: return@withLock
            if (expectedId != null && entity.notificationId != expectedId) return@withLock
            if (automatic && entity.archiveAt > now()) return@withLock
            val shouldArchive = archive && entity.type != "notes"
            if (shouldArchive) repo.setArchived(id) else repo.upsert(entity.copy(pinAt = null))
            entity.notificationId?.let { publisher.cancel(it) }
            scheduler.cancelTodo(id)
            scheduler.cancelRefresh(id)
            if (shouldArchive && !automatic) scheduler.cancelArchive(id)
        }

    suspend fun delete(id: String): HistoryEntity? = mutations.withLock {
        val entity = repo.get(id) ?: return@withLock null
        repo.delete(id)
        entity.notificationId?.let { publisher.cancel(it) }
        cancelJobs(id)
        entity
    }

    suspend fun restore(entity: HistoryEntity) = mutations.withLock {
        if (repo.get(entity.id) != null) return@withLock
        val time = now()
        val expired = entity.archiveAt <= time
        val restored = if (expired) entity.copy(archived = true, pinAt = null) else entity
        repo.upsert(restored)
        val r = restored.recognition() ?: return@withLock
        if (!restored.archived && restored.notificationId != null && r !is Recognition.Note) {
            val key = dedupKey(r)
            if (repo.findFreshDedup(key, 0) == null) {
                repo.insertDedup(DedupEntity(key, restored.notificationId, restored.id, restored.createdAt))
            }
        }
        schedule(restored, r, time)
    }

    suspend fun edit(id: String, change: (Recognition) -> Recognition) = mutations.withLock {
        val entity = repo.get(id) ?: return@withLock
        val old = entity.recognition() ?: return@withLock
        val r = change(old)
        val updated = entity.copy(
            displayPrimary = r.displayPrimary(), displaySecondary = r.displaySecondary(),
            rawText = r.rawTextBlob(), rawJson = json.encodeToString(r),
        )
        repo.upsert(updated)
        if (r !is Recognition.Note && dedupKey(r) != dedupKey(old)) {
            val entry = repo.findDedupByHistoryId(id)
            repo.forgetDedup(id)
            if (entry != null && repo.findFreshDedup(dedupKey(r), 0) == null) {
                repo.insertDedup(entry.copy(key = dedupKey(r)))
            }
        }
        // Editing an upcoming reminder must not fire it early.
        if (!updated.archived && updated.pinAt != null && updated.pinAt <= now()) {
            updated.notificationId?.let { publisher.publish(updated, it, r, updated.codes().firstOrNull()) }
        }
    }

    private fun computeEventTime(r: Recognition): Long? = when (r) {
        is Recognition.Ticket -> when (r.subType) {
            TicketSubType.TRAIN  -> clock.toEpochMillis(r.trainDate, r.trainDepartTime)
            TicketSubType.FLIGHT -> clock.toEpochMillis(r.departDate, r.boardingTime ?: r.departTime)
            TicketSubType.MOVIE  -> clock.toEpochMillis(r.date, r.time)
            TicketSubType.GENERIC -> clock.toEpochMillis(r.date, r.time)
        }
        is Recognition.Todo -> clock.toEpochMillis(r.date, r.time)
        else -> null
    }

    private fun computeArchiveAt(r: Recognition, tNow: Long, eventTime: Long?): Long {
        val oneHour = 60 * 60_000L
        return when (r) {
            is Recognition.Queue, is Recognition.Pickup, is Recognition.Voucher ->
                tNow + 6 * oneHour
            is Recognition.Express ->
                tNow + 48 * oneHour
            is Recognition.Ticket, is Recognition.Todo ->
                (eventTime ?: tNow) + oneHour
            is Recognition.Note ->
                tNow + Long.MAX_VALUE / 2  // notes never auto-archive
        }
    }
}

