package homes.snaix.app.yank.ui.notes

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.oneuiproject.oneui.R as Oui
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.records.HistoryScreen
import homes.snaix.app.yank.ui.records.Row

class NotesScreen : HistoryScreen() {
    private val vm by lazy {
        ViewModelProvider(this, viewModelFactory { initializer { NotesViewModel(repo) } })[NotesViewModel::class.java]
    }
    override val query get() = vm.query.value
    override fun search(text: String?) = vm.setQuery(text)

    override suspend fun collectRows() {
        vm.items.collect { items ->
            display(items.map(Row::Item))
            if (items.isEmpty()) {
                if (query != null) {
                    empty.show(Oui.drawable.ic_oui_list_search, R.string.empty_filter_title,
                        R.string.empty_filter_subtitle, R.string.clear_filter, host::endSearch)
                } else {
                    empty.show(Oui.drawable.ic_oui_notes, R.string.empty_notes_title,
                        R.string.empty_notes_subtitle, R.string.action_new_note) { host.noteEditor() }
                }
            }
        }
    }
}
