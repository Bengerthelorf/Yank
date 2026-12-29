package homes.snaix.app.yank.ui.notes

import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.recognition
import homes.snaix.app.yank.ui.common.Editor
import homes.snaix.app.yank.ui.common.invalid
import homes.snaix.app.yank.ui.common.value
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

internal fun MainActivity.noteEditor(item: HistoryEntity? = null, draft: String? = null) = with(Editor(this)) {
    val current = item?.recognition() as? Recognition.Note
    val title = field(R.string.note_title_optional, current?.title)
    val body = field(R.string.note_body, current?.body ?: draft, lines = 4)
    val date = field(R.string.note_date_label, current?.date)
    val time = field(R.string.note_time_label, current?.time)
    show(if (item == null) R.string.note_new else R.string.note_edit) {
        if (body.value().isEmpty()) return@show body.invalid(R.string.field_required)
        if (date.value().isNotEmpty() && runCatching { LocalDate.parse(date.value()) }.isFailure)
            return@show date.invalid(R.string.note_date_label)
        if (time.value().isNotEmpty() && runCatching { LocalTime.parse(time.value()) }.isFailure)
            return@show time.invalid(R.string.note_time_label)
        val note = Recognition.Note(title.value().ifBlank { null }, body.value(),
            date.value().ifBlank { null }, time.value().ifBlank { null })
        if (item == null) saveManual(note) else di.appScope.launch { di.router.edit(item.id) { note } }
        true
    }
}
