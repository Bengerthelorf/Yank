package homes.snaix.app.yank.ui.common

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import dev.oneuiproject.oneui.R as Oui
import dev.oneuiproject.oneui.app.SemBottomSheetDialogFragment
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.ui.notes.noteEditor
import homes.snaix.app.yank.ui.theme.*
import kotlinx.coroutines.launch

/** Recover the current row by ID when the sheet is recreated. No screenshot or OCR data in arguments. */
class ActionSheet : SemBottomSheetDialogFragment(R.layout.action_sheet) {
    override fun getTheme() = R.style.YankSheet

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val host = requireActivity() as MainActivity
        val dialog = requireDialog() as BottomSheetDialog
        dialog.behavior.apply {
            maxWidth = host.dp(600)
            skipCollapsed = true
            this.state = BottomSheetBehavior.STATE_EXPANDED
        }
        val body = view.findViewById<LinearLayout>(R.id.actions)
        val title = view.findViewById<TextView>(R.id.action_title)
        val id = requireNotNull(requireArguments().getString("history"))
        viewLifecycleOwner.lifecycleScope.launch {
            val item = host.di.historyRepo.get(id)
            if (item == null) {
                dismissAllowingStateLoss()
                return@launch
            }
            title.text = item.displayPrimary
            populate(host, body, item)
        }
    }

    private fun populate(host: MainActivity, body: LinearLayout, item: HistoryEntity) = with(host) {
        fun add(image: Int, name: Int, danger: Boolean = false, onClick: () -> Unit) {
            val color = if (danger) errorColor else ink
            body.full(label(17, color).apply {
                setText(name)
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = touch
                setPaddingRelative(dp(24), dp(12), dp(24), dp(12))
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon(image, color), null, null, null)
                compoundDrawablePadding = dp(18)
                feedback()
                setOnClickListener {
                    dismiss()
                    onClick()
                }
            })
        }
        add(Oui.drawable.ic_oui_copy, R.string.action_copy) { copyEntity(item) }
        add(Oui.drawable.ic_oui_edit, R.string.action_edit) {
            if (item.type == "notes") noteEditor(item) else editPrimary(item)
        }
        if (item.pinAt != null && item.pinAt <= System.currentTimeMillis()) {
            add(Oui.drawable.ic_oui_pin_off, R.string.action_unpin) {
                di.appScope.launch { di.router.stop(item.id, archive = false) }
            }
        } else add(Oui.drawable.ic_oui_pin_outline, R.string.action_pin_now) { applyAction(item, SwipeAction.Pin) }
        if (item.type != "notes" && !item.archived) {
            add(Oui.drawable.ic_oui_inbox_outline, R.string.action_archive) { applyAction(item, SwipeAction.Archive) }
        }
        add(Oui.drawable.ic_oui_delete_outline, R.string.action_delete, danger = true) {
            applyAction(item, SwipeAction.Delete)
        }
    }
}

internal fun MainActivity.showActions(item: HistoryEntity) {
    if (supportFragmentManager.isStateSaved || supportFragmentManager.findFragmentByTag("actions") != null) return
    ActionSheet().apply { arguments = bundleOf("history" to item.id) }.show(supportFragmentManager, "actions")
}

internal fun MainActivity.applyAction(item: HistoryEntity, action: SwipeAction) {
    when (action) {
        SwipeAction.Pin -> withNotifications(PinRequest.Repin(item.id))
        SwipeAction.Archive -> {
            di.appScope.launch { di.router.stop(item.id, archive = true) }
            leaveDetail()
        }
        SwipeAction.Delete -> AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_description, item.displayPrimary.take(80)))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                di.appScope.launch { di.router.delete(item.id)?.let { di.deletedBus.emit(it) } }
                leaveDetail()
            }.show()
    }
}
