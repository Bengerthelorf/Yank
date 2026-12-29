package homes.snaix.app.yank.ui.nav

import androidx.fragment.app.Fragment
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.notes.NotesScreen
import homes.snaix.app.yank.ui.records.RecordsScreen
import homes.snaix.app.yank.ui.reminders.RemindersScreen
import homes.snaix.app.yank.ui.settings.SettingsScreen

internal enum class TopDest(val id: Int, val title: Int, val create: () -> Fragment) {
    Records(R.id.records, R.string.tab_records, ::RecordsScreen),
    Notes(R.id.notes, R.string.tab_notes, ::NotesScreen),
    Reminders(R.id.reminders, R.string.tab_reminders, ::RemindersScreen),
    Settings(R.id.settings, R.string.tab_settings, ::SettingsScreen);

    companion object {
        fun forId(id: Int) = entries.firstOrNull { it.id == id } ?: Records
    }
}
