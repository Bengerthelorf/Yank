package homes.snaix.app.yank.ui.theme

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import dev.oneuiproject.oneui.R as Oui
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.records.RecordType

// Distinguish categories by symbol and label, keeping the system accent across all screens.
internal val RecordType?.symbol: Int
    get() = when (this) {
        RecordType.Queue -> Oui.drawable.ic_oui_time_outline
        RecordType.Pickup -> Oui.drawable.ic_oui_food
        RecordType.Express -> Oui.drawable.ic_oui_inbox
        RecordType.Ticket -> Oui.drawable.ic_oui_ticket
        RecordType.Voucher -> Oui.drawable.ic_oui_coupon
        RecordType.Todo -> Oui.drawable.ic_oui_calendar_task
        null -> Oui.drawable.ic_oui_notes
    }

internal fun Context.typeTitle(kind: RecordType?) = getString(kind?.labelRes ?: R.string.type_label_notes)
internal fun Context.symbolBackground(): Drawable = rounded(ColorUtils.blendARGB(panel, accent, .11f), 24)
