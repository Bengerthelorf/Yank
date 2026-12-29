package homes.snaix.app.yank.ui.reminders

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.oneuiproject.oneui.R as Oui
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.common.newReminder
import homes.snaix.app.yank.ui.records.HistoryScreen
import homes.snaix.app.yank.ui.records.Row

class RemindersScreen : HistoryScreen() {
    override suspend fun collectRows() {
        val vm = ViewModelProvider(this, viewModelFactory {
            initializer { RemindersViewModel(repo) }
        })[RemindersViewModel::class.java]
        vm.state.collect { state ->
            val content = buildList {
                if (state.active.isNotEmpty()) {
                    add(Row.Header(R.string.reminders_active))
                    addAll(state.active.map(Row::Item))
                }
                if (state.upcoming.isNotEmpty()) {
                    add(Row.Header(R.string.reminders_upcoming))
                    addAll(state.upcoming.map(Row::Item))
                }
            }
            display(content)
            if (content.isEmpty()) empty.show(Oui.drawable.ic_oui_reminder_outline,
                R.string.empty_reminders_title, R.string.empty_reminders_subtitle,
                R.string.action_new_reminder, host::newReminder)
        }
    }
}
