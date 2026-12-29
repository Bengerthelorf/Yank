package homes.snaix.app.yank.ui.records

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.doOnDetach
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import com.google.android.material.appbar.AppBarLayout
import dev.oneuiproject.oneui.layout.ToolbarLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.oneuiproject.oneui.R as Oui
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.common.*
import homes.snaix.app.yank.ui.theme.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

abstract class HistoryScreen : Fragment() {
    protected val host get() = requireActivity() as MainActivity
    protected val repo get() = host.di.historyRepo
    internal lateinit var rows: HistoryAdapter
    internal lateinit var empty: EmptyState
    internal lateinit var list: RecyclerView
    internal open fun addFilters(column: LinearLayout) {}
    internal abstract suspend fun collectRows()
    open val query: String? get() = null
    open fun search(text: String?) = Unit

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, state: Bundle?): View {
        val column = host.column()
        addFilters(column)
        val frame = FrameLayout(host)
        column.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        rows = HistoryAdapter(host)
        list = RecyclerView(host).apply {
            id = R.id.history_list
            layoutManager = LinearLayoutManager(context)
            adapter = rows
            clipToPadding = false
            val side = maxOf(context.dp(14), (resources.displayMetrics.widthPixels - context.dp(680)) / 2)
            setPaddingRelative(side, context.gap, side, context.dp(16))
        }
        empty = EmptyState(host).apply { isVisible = false }
        frame.addView(list)
        frame.addView(empty)
        return column
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // The scrolling container extends behind the footer while the title is expanded.
        val appBar = host.findViewById<ToolbarLayout>(R.id.toolbar_layout).appBarLayout
        val offset = AppBarLayout.OnOffsetChangedListener { bar, top ->
            val inset = (bar.totalScrollRange + top).coerceAtLeast(0)
            if ((empty.layoutParams as FrameLayout.LayoutParams).bottomMargin != inset) {
                empty.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = inset }
            }
        }
        appBar.addOnOffsetChangedListener(offset)
        appBar.doOnLayout { offset.onOffsetChanged(appBar, appBar.top) }
        view.doOnDetach { appBar.removeOnOffsetChangedListener(offset) }
        val swipes = SwipeActionsBox(rows::recordAt) { item, action -> host.applyAction(item, action) }
        ItemTouchHelper(swipes).attachToRecyclerView(list)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch { host.di.configRepo.swipes().collect { swipes.actions = it } }
                launch { collectRows() }
            }
        }
    }

    internal fun display(items: List<Row>) {
        list.isVisible = items.isNotEmpty()
        empty.isVisible = items.isEmpty()
        // RecyclerView anchors the old first item when a new item arrives above it.
        // Follow insertions only if the user was already at the very top.
        val previous = rows.currentList.firstOrNull()
        val pinnedToTop = previous != null && !list.canScrollVertically(-1)
        val current = list
        rows.submitList(items) {
            if (pinnedToTop && current.isAttachedToWindow && items.firstOrNull() != previous) {
                (current.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(0, 0)
            }
        }
    }
}

class RecordsScreen : HistoryScreen() {
    private val vm by lazy {
        ViewModelProvider(this, viewModelFactory { initializer { RecordsViewModel(repo) } })[RecordsViewModel::class.java]
    }
    private lateinit var tabs: RecordTabs
    override val query get() = vm.query.value
    override fun search(text: String?) = vm.setQuery(text)

    override fun addFilters(column: LinearLayout) {
        tabs = RecordTabs(host) {
            vm.setFilter(it)
            list.scrollToPosition(0)
        }
        tabs.isVisible = false
        // Leave space for the rounded One UI workspace mask around both end indicators.
        column.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = host.dp(16)
            marginEnd = host.dp(16)
        })
    }

    override suspend fun collectRows() {
        combine(vm.items, vm.types, vm.filter) { items, types, filter -> Triple(items, types, filter) }
            .collect { (items, types, filter) ->
                val any = types.isNotEmpty()
                tabs.isVisible = any
                if (any) tabs.bind(types, filter) else if (filter != RecordFilter.All) vm.setFilter(RecordFilter.All)
                display(items.map(Row::Item))
                if (items.isEmpty()) {
                    if (any && (filter != RecordFilter.All || query != null)) {
                        empty.show(Oui.drawable.ic_oui_list_search, R.string.empty_filter_title,
                            R.string.empty_filter_subtitle, R.string.clear_filter) {
                            host.endSearch()
                            tabs.reset()
                        }
                    } else {
                        empty.show(Oui.drawable.ic_oui_image_search, R.string.empty_records_title,
                            R.string.empty_records_subtitle, R.string.action_pick_image, host::pickImage)
                    }
                }
            }
    }
}
