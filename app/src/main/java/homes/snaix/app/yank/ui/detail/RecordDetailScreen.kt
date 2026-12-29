package homes.snaix.app.yank.ui.detail

import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.oneuiproject.oneui.R as Oui
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.domain.pin.QrRenderer
import homes.snaix.app.yank.domain.schema.*
import homes.snaix.app.yank.ui.common.*
import homes.snaix.app.yank.ui.records.RecordType
import homes.snaix.app.yank.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RecordDetailScreen : Fragment() {
    private val host get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, state: Bundle?): View =
        NestedScrollView(host).apply { addView(host.column()) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val body = (view as NestedScrollView).getChildAt(0) as LinearLayout
        val vm = ViewModelProvider(this, viewModelFactory {
            initializer { RecordDetailViewModel(host.di.historyRepo, requireNotNull(requireArguments().getString("id"))) }
        })[RecordDetailViewModel::class.java]
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                vm.record.collectLatest { entity ->
                    body.removeAllViews()
                    if (entity == null) {
                        body.full(EmptyState(host).apply {
                            show(Oui.drawable.ic_oui_recent, R.string.detail_missing_title,
                                R.string.detail_missing_subtitle, R.string.back, host::leaveDetail)
                        })
                    } else render(entity, body)
                }
            }
        }
    }

    private suspend fun render(item: HistoryEntity, body: LinearLayout) = with(host) {
        val side = maxOf(dp(16), (resources.displayMetrics.widthPixels - dp(640)) / 2)
        body.setPadding(side, gap, side, dp(28))
        val type = RecordType.fromDiscriminator(item.type)
        val record = item.recognition()
        val main = column().apply {
            background = rounded()
            setPadding(dp(20), dp(20), dp(20), dp(12))
        }
        body.full(main)
        main.full(label(15, accent, true).apply {
            text = listOfNotNull(typeTitle(type), getString(R.string.filter_archived).takeIf { item.archived })
                .joinToString(" · ")
        })
        main.full(label(if (item.displayPrimary.length <= 12) 34 else 22, bold = true).apply {
            text = item.displayPrimary
            setTextIsSelectable(true)
        }, 6)
        val notes = record as? Recognition.Note
        val description = if (notes != null) listOfNotNull(
            notes.body?.takeUnless { it == item.displayPrimary },
            listOfNotNull(notes.date, notes.time).joinToString(" ").ifBlank { null }
        ) else listOfNotNull(item.displaySecondary, record?.moreInfo())
        description.filter { it.isNotBlank() }.forEach { value ->
            main.full(label(17, if (notes == null) muted else ink).apply {
                text = value
                setTextIsSelectable(true)
            }, 8)
        }
        if (record is Recognition.Ticket) item.eventTime?.let {
            main.full(label(16, accent).apply {
                text = DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
            }, 8)
        }
        val tools = LinearLayout(this)
        fun action(image: Int, title: Int, click: () -> Unit) {
            tools.addView(iconButton(image, title, click), LinearLayout.LayoutParams(0, touch, 1f))
        }
        action(Oui.drawable.ic_oui_copy_outline, R.string.action_copy) { copyEntity(item) }
        if (item.pinAt != null && item.pinAt <= System.currentTimeMillis()) {
            action(Oui.drawable.ic_oui_pin_off, R.string.action_unpin) {
                di.appScope.launch { di.router.stop(item.id, archive = false) }
            }
        } else {
            action(Oui.drawable.ic_oui_pin_outline, R.string.action_pin_now) { applyAction(item, SwipeAction.Pin) }
        }
        if (!item.archived && type != null) {
            action(Oui.drawable.ic_oui_inbox_outline, R.string.action_archive) { applyAction(item, SwipeAction.Archive) }
        }
        action(Oui.drawable.ic_oui_more, R.string.action_menu_title) { showActions(item) }
        main.full(tools, 12)

        item.codes().forEach { code ->
            val bitmap = withContext(Dispatchers.Default) { runCatching { QrRenderer.render(code, 720) }.getOrNull() }
            if (bitmap != null) {
                val qr = ImageView(this).apply {
                    contentDescription = getString(R.string.show_code)
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    maxWidth = dp(280)
                    maxHeight = dp(280)
                    setOnClickListener {
                        AlertDialog.Builder(context).setView(ImageView(context).apply {
                            adjustViewBounds = true
                            setImageBitmap(bitmap)
                        }).show()
                    }
                }
                body.addView(qr, LinearLayout.LayoutParams(-2, -2).apply {
                    topMargin = dp(16)
                    gravity = Gravity.CENTER_HORIZONTAL
                })
            }
        }
        item.screenshotPath?.let { path ->
            body.full(screenshot(path, full = true).apply {
                setOnClickListener {
                    AlertDialog.Builder(context).setView(screenshot(path, full = true)).show()
                }
            }, 16)
        }
        body.full(label(14, muted).apply {
            gravity = Gravity.CENTER
            text = getString(R.string.detail_created_at, DateUtils.formatDateTime(context, item.createdAt,
                DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME))
        }, 16)
    }

    private fun Recognition.moreInfo(): String = when (this) {
        is Recognition.Pickup -> listOfNotNull(product, price)
        is Recognition.Queue -> listOfNotNull(price)
        is Recognition.Voucher -> listOfNotNull(price)
        is Recognition.Express -> listOfNotNull(brand, address?.takeIf { station != null }, tracking, remark)
        is Recognition.Todo -> listOfNotNull(location, remark)
        is Recognition.Ticket -> listOfNotNull(
            gate?.let { getString(R.string.ticket_gate, it) }, theater,
            boardingTime?.let { getString(R.string.ticket_board_time, it) },
            departTime?.let { getString(R.string.ticket_flight_time, it) },
            carriageNo?.let { getString(R.string.ticket_carriage, it) },
            (trainSeatNo ?: seatNo ?: seats?.joinToString(", "))?.let { getString(R.string.ticket_seat, it) },
            price,
        )
        is Recognition.Note -> emptyList()
    }.joinToString(" · ")

    companion object {
        fun newInstance(id: String) = RecordDetailScreen().apply { arguments = bundleOf("id" to id) }
    }
}
