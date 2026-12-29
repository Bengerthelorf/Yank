package homes.snaix.app.yank.ui.records

import android.content.Context
import com.google.android.material.tabs.TabLayout
import homes.snaix.app.yank.ui.theme.touch

internal class RecordTabs(context: Context, select: (RecordFilter) -> Unit) : TabLayout(context) {
    private var filters = emptyList<RecordFilter>()
    private var binding = false

    init {
        minimumHeight = context.touch
        seslSetSubTabStyle()
        tabGravity = GRAVITY_FILL
        tabMode = SESL_MODE_FIXED_AUTO
        addOnTabSelectedListener(object : OnTabSelectedListener {
            override fun onTabSelected(tab: Tab) {
                if (!binding) filters.getOrNull(tab.position)?.let(select)
            }
            override fun onTabReselected(tab: Tab) {
                if (!binding && tab.position != 0) reset()
            }
            override fun onTabUnselected(tab: Tab) = Unit
        })
    }

    // Keep the selected type while searching or archiving its last record.
    fun bind(types: List<String>, selected: RecordFilter) {
        val next = buildList {
            add(RecordFilter.All)
            RecordType.entries.forEach { type ->
                val filter = RecordFilter.ByType(type)
                if (type.discriminator in types || selected == filter) add(filter)
            }
            add(RecordFilter.Archived)
        }
        binding = true
        try {
            if (next != filters) {
                filters = next
                removeAllTabs()
                filters.forEach { addTab(newTab().setText(it.labelRes), false) }
            }
            val index = filters.indexOf(selected).coerceAtLeast(0)
            if (index != selectedTabPosition) selectTab(getTabAt(index))
        } finally {
            binding = false
        }
    }

    fun reset() { if (tabCount > 0) selectTab(getTabAt(0)) }
}
