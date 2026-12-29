package homes.snaix.app.yank.ui.common

import android.content.Context
import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.picker.app.SeslDatePickerDialog
import androidx.picker.app.SeslTimePickerDialog
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.withPrimary
import homes.snaix.app.yank.ui.records.RecordType
import homes.snaix.app.yank.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class Editor(private val context: Context) {
    private val body = context.column().apply {
        setPadding(context.dp(24), context.gap, context.dp(24), context.gap)
    }
    private val inputs = mutableListOf<AppCompatEditText>()

    fun hint(text: Int) = body.full(context.label(14, context.muted).apply { setText(text) })

    fun field(label: Int, initial: String? = null, lines: Int = 1, secret: Boolean = false) =
        AppCompatEditText(context).apply {
            setHint(label)
            setText(initial)
            minimumHeight = context.touch
            isSingleLine = lines == 1
            minLines = lines
            maxLines = maxOf(lines, if (lines > 1) 10 else 1)
            if (secret) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                isSaveEnabled = false
            }
            if (lines > 1) gravity = Gravity.START or Gravity.TOP
            body.full(this, 6)
            inputs.add(this)
        }

    fun choice(label: String, items: List<String>, initial: Int, onSelect: (Int) -> Unit) {
        body.full(AppCompatButton(context).apply {
            var index = initial
            isAllCaps = false
            minimumHeight = context.touch
            text = items[index]
            setOnClickListener {
                AlertDialog.Builder(context).setTitle(label)
                    .setSingleChoiceItems(items.toTypedArray(), index) { dialog, i ->
                        index = i
                        text = items[i]
                        onSelect(i)
                        dialog.dismiss()
                    }.show()
            }
        }, 8)
    }

    fun moment(initial: LocalDateTime, update: (LocalDateTime) -> Unit): View {
        val fields = context.column()
        body.full(fields)
        var current = initial
        fields.full(AppCompatButton(context).apply {
            minimumHeight = context.touch
            fun refresh() { text = current.toLocalDate().toString() }
            refresh()
            setOnClickListener {
                SeslDatePickerDialog(context, { _, y, m, d ->
                    current = current.with(LocalDate.of(y, m + 1, d))
                    refresh()
                    update(current)
                }, current.year, current.monthValue - 1, current.dayOfMonth).show()
            }
        }, 8)
        fields.full(AppCompatButton(context).apply {
            minimumHeight = context.touch
            fun refresh() { text = current.format(clockFormat) }
            refresh()
            setOnClickListener {
                SeslTimePickerDialog(context, { _, hour, minute ->
                    current = current.with(LocalTime.of(hour, minute))
                    refresh()
                    update(current)
                }, current.hour, current.minute, DateFormat.is24HourFormat(context)).show()
            }
        }, 8)
        return fields
    }

    fun show(title: Int, accept: Int = R.string.action_save, save: () -> Boolean) {
        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(ScrollView(context).apply { addView(body) })
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(accept, null).create()
        dialog.setOnShowListener {
            val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            confirm.setOnClickListener { if (save()) dialog.dismiss() }
            inputs.lastOrNull()?.takeIf { it.maxLines == 1 }?.apply {
                imeOptions = (imeOptions and EditorInfo.IME_MASK_ACTION.inv()) or EditorInfo.IME_ACTION_DONE
                setOnEditorActionListener { _, action, _ ->
                    if (action == EditorInfo.IME_ACTION_DONE) { confirm.performClick(); true } else false
                }
            }
        }
        dialog.show()
    }
}

internal fun AppCompatEditText.value() = text.toString().trim()
internal fun AppCompatEditText.invalid(message: Int): Boolean {
    error = context.getString(message)
    requestFocus()
    return false
}

internal fun MainActivity.editPrimary(item: HistoryEntity) = with(Editor(this)) {
    hint(R.string.edit_primary_hint)
    val field = field(R.string.edit_primary_label, item.displayPrimary)
    show(R.string.action_edit) {
        val value = field.value()
        if (value.isBlank()) return@show field.invalid(R.string.field_required)
        di.appScope.launch { di.router.edit(item.id) { it.withPrimary(value) } }
        true
    }
}

internal fun MainActivity.newCode() = with(Editor(this)) {
    val types = listOf(RecordType.Pickup, RecordType.Express, RecordType.Queue, RecordType.Voucher, RecordType.Ticket)
    var kind = types.first()
    lateinit var code: AppCompatEditText
    lateinit var source: AppCompatEditText
    lateinit var schedule: View
    choice(getString(R.string.code_type), types.map { getString(it.labelRes) }, 0) {
        kind = types[it]
        val ticket = kind == RecordType.Ticket
        code.setHint(if (ticket) R.string.ticket_title else R.string.code_value)
        source.setHint(if (ticket) R.string.ticket_venue else R.string.code_source)
        schedule.isVisible = ticket
    }
    code = field(R.string.code_value)
    source = field(R.string.code_source)
    var start = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)
    schedule = moment(start) { start = it }.apply { isVisible = false }
    show(R.string.action_new_code, R.string.action_pin_now) {
        val number = code.value()
        val origin = source.value().ifBlank { null }
        if (number.isBlank()) return@show code.invalid(R.string.field_required)
        if (kind == RecordType.Ticket && !start.isAfter(LocalDateTime.now())) {
            return@show code.invalid(R.string.future_required)
        }
        saveManual(when (kind) {
            RecordType.Ticket -> Recognition.Ticket(title = number, store = origin,
                date = start.toLocalDate().toString(), time = start.format(clockFormat))
            RecordType.Queue -> Recognition.Queue(number = number, store = origin)
            RecordType.Express -> Recognition.Express(number = number, station = origin)
            RecordType.Pickup -> Recognition.Pickup(number = number, store = origin)
            else -> Recognition.Voucher(number = number, store = origin)
        })
        true
    }
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun MainActivity.newReminder() = with(Editor(this)) {
    val title = field(R.string.reminder_title)
    var whenToRemind = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)
    moment(whenToRemind) { whenToRemind = it }
    var lead = 0
    val leads = listOf(0, 5, 15, 30, 60)
    choice(getString(R.string.reminder_lead), leads.map {
        if (it == 0) getString(R.string.remind_on_time) else getString(R.string.remind_before, it)
    }, 0) { lead = leads[it] }
    show(R.string.action_new_reminder) {
        if (title.value().isBlank()) return@show title.invalid(R.string.field_required)
        if (!whenToRemind.isAfter(LocalDateTime.now())) return@show title.invalid(R.string.future_required)
        saveManual(Recognition.Todo(title.value(), whenToRemind.toLocalDate().toString(),
            whenToRemind.format(clockFormat), lead))
        true
    }
}
