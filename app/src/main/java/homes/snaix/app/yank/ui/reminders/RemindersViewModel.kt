package homes.snaix.app.yank.ui.reminders

import androidx.lifecycle.ViewModel
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.data.repo.HistoryRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow

data class RemindersUiState(
    val active: List<HistoryEntity>,
    val upcoming: List<HistoryEntity>,
)

internal fun remindersAt(items: List<HistoryEntity>, now: Long): RemindersUiState {
    val (active, upcoming) = items.filter { !it.archived && it.pinAt != null && it.archiveAt > now }
        .partition { requireNotNull(it.pinAt) <= now }
    return RemindersUiState(active.sortedBy { it.eventTime ?: it.archiveAt }, upcoming.sortedBy { it.pinAt })
}

class RemindersViewModel(repo: HistoryRepository) : ViewModel() {
    private val minute = flow {
        while (true) {
            val now = System.currentTimeMillis()
            emit(now)
            delay(60_000 - now % 60_000)
        }
    }
    val state = combine(repo.observeReminders(), minute) { rows, time ->
        remindersAt(rows, maxOf(time, System.currentTimeMillis()))
    }
}
