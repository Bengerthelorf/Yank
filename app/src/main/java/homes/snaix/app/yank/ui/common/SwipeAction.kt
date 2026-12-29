package homes.snaix.app.yank.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.oneuiproject.oneui.R as Oui
import homes.snaix.app.yank.R

// Names are persisted by DataStore.
enum class SwipeAction(@DrawableRes val icon: Int, @StringRes val labelRes: Int) {
    Delete(Oui.drawable.ic_oui_delete_outline, R.string.swipe_action_delete),
    Archive(Oui.drawable.ic_oui_inbox_outline, R.string.swipe_action_archive),
    Pin(Oui.drawable.ic_oui_pin_outline, R.string.swipe_action_pin);

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.name == key }
    }
}
