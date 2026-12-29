package homes.snaix.app.yank.ui.common

import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.data.repo.ConfigRepository
import kotlinx.coroutines.flow.combine

internal data class SwipeActions(val left: SwipeAction?, val right: SwipeAction?) {
    fun action(item: HistoryEntity, toLeft: Boolean): SwipeAction? {
        if (item.type == "notes") return if (toLeft) SwipeAction.Delete else null
        val selected = if (toLeft) left else right
        return selected.takeUnless { it == SwipeAction.Archive && item.archived }
    }
}

internal fun ConfigRepository.swipes() = combine(swipeLeftKey(), swipeRightKey()) { left, right ->
    SwipeActions(SwipeAction.fromKey(left), SwipeAction.fromKey(right))
}
