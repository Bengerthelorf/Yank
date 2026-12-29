package homes.snaix.app.yank.ui.nav

import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.core.view.MenuProvider
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.SearchView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import com.google.android.material.bottomnavigation.BottomNavigationView
import dev.oneuiproject.oneui.R as Oui
import dev.oneuiproject.oneui.layout.ToolbarLayout
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.ui.common.newCode
import homes.snaix.app.yank.ui.common.newReminder
import homes.snaix.app.yank.ui.detail.RecordDetailScreen
import homes.snaix.app.yank.ui.notes.noteEditor
import homes.snaix.app.yank.ui.records.HistoryScreen
import homes.snaix.app.yank.ui.theme.icon

internal class YankNavGraph(private val host: MainActivity) {
    private val root = host.findViewById<ToolbarLayout>(R.id.toolbar_layout)
    private val bar = host.findViewById<BottomNavigationView>(R.id.navigation)
    private val manager = host.supportFragmentManager
    private var tab = TopDest.Records
    private var detail: String? = null
    private val expanded = mutableMapOf<TopDest, Boolean>()
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                root.isSearchMode -> endSearch()
                detail != null -> leaveDetail()
                else -> select(R.id.records)
            }
        }
    }

    fun start(state: Bundle?) {
        host.onBackPressedDispatcher.addCallback(host, back)
        tab = TopDest.forId(state?.getInt("tab") ?: R.id.records)
        detail = state?.getString("detail")
        TopDest.entries.forEach { expanded[it] = state?.getBoolean(it.name, true) ?: true }
        host.addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                if (detail == null) manager.primaryNavigationFragment?.let { menu.configureActions(it) }
            }
            override fun onMenuItemSelected(menuItem: MenuItem) = false
        })
        bar.selectedItemId = tab.id
        bar.setOnItemSelectedListener { item ->
            if (manager.isStateSaved) return@setOnItemSelectedListener false
            val target = TopDest.forId(item.itemId)
            if (target != tab || detail != null) {
                rememberPosition()
                tab = target
                detail = null
                render()
            }
            true
        }
        render()
        val search = state?.getString("search")
        val screen = manager.primaryNavigationFragment
        if (screen is HistoryScreen && search != null) {
            screen.search(search)
            beginSearch(screen)
        }
    }

    fun save(out: Bundle) {
        out.putInt("tab", tab.id)
        out.putString("detail", detail)
        if (root.isSearchMode) {
            out.putString("search", (manager.primaryNavigationFragment as? HistoryScreen)?.query.orEmpty())
        }
        if (detail == null && !root.isSearchMode) expanded[tab] = root.isExpanded
        expanded.forEach { (destination, value) -> out.putBoolean(destination.name, value) }
    }

    fun select(id: Int) {
        leaveDetail()
        bar.selectedItemId = id
    }

    private fun rememberPosition() {
        if (detail == null && !root.isSearchMode) expanded[tab] = root.isExpanded
        if (root.isSearchMode) root.endSearchMode()
    }

    fun showDetail(id: String) {
        if (manager.isStateSaved || detail == id) return
        rememberPosition()
        detail = id
        render()
    }

    fun leaveDetail() {
        if (detail == null || manager.isStateSaved) return
        detail = null
        render()
    }

    private fun render() {
        val id = detail
        val tag = if (id == null) tab.name else "detail/$id"
        val destination = manager.findFragmentByTag(tag) ?: if (id == null) tab.create()
            else RecordDetailScreen.newInstance(id)
        val transaction = manager.beginTransaction().setReorderingAllowed(true)
        manager.fragments.filter { it.id == R.id.destination && it !== destination }.forEach { other ->
            if (other is RecordDetailScreen) transaction.remove(other)
            else transaction.hide(other).setMaxLifecycle(other, Lifecycle.State.STARTED)
        }
        if (!destination.isAdded) transaction.add(R.id.destination, destination, tag)
        else transaction.show(destination)
        transaction.setMaxLifecycle(destination, Lifecycle.State.RESUMED)
            .setPrimaryNavigationFragment(destination).commitNow()
        back.isEnabled = id != null || tab != TopDest.Records
        bar.isVisible = id == null
        root.showNavigationButtonAsBack = id != null
        root.showNavigationButton = id != null
        root.setNavigationButtonTooltip(host.getString(R.string.back))
        root.setNavigationButtonOnClickListener { leaveDetail() }
        root.setTitle(host.getString(if (id != null) R.string.detail_title else tab.title))
        root.setExpanded(id == null && expanded[tab] != false, false)
        host.invalidateOptionsMenu()
    }

    private fun Menu.action(label: Int, image: Int, primary: Boolean = false, click: () -> Unit) {
        add(Menu.NONE, label, Menu.NONE, label).apply {
            icon = host.icon(image)
            setShowAsAction(if (primary || host.resources.configuration.screenWidthDp >= 360)
                MenuItem.SHOW_AS_ACTION_ALWAYS else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            setOnMenuItemClickListener { click(); true }
        }
    }

    private fun Menu.configureActions(screen: Fragment) {
        if (screen is HistoryScreen && tab != TopDest.Reminders) {
            action(R.string.search, Oui.drawable.ic_oui_search) { beginSearch(screen) }
        }
        when (tab) {
            TopDest.Records -> {
                action(R.string.action_pick_image, Oui.drawable.ic_oui_image_outline, click = host::pickImage)
                action(R.string.action_new_code, Oui.drawable.ic_oui_add, true, host::newCode)
            }
            TopDest.Notes -> action(R.string.action_new_note, Oui.drawable.ic_oui_edit, true) { host.noteEditor() }
            TopDest.Reminders -> action(R.string.action_new_reminder, Oui.drawable.ic_oui_add, true, host::newReminder)
            TopDest.Settings -> Unit
        }
    }

    fun endSearch() {
        if (root.isSearchMode) root.endSearchMode()
    }

    private fun beginSearch(screen: HistoryScreen) {
        expanded[tab] = root.isExpanded
        root.startSearchMode(object : ToolbarLayout.SearchModeListener {
            override fun onSearchModeToggle(searchView: SearchView, isActive: Boolean) {
                if (isActive) {
                    searchView.queryHint = host.getString(R.string.search)
                    searchView.setQuery(screen.query.orEmpty(), false)
                } else {
                    screen.search(null)
                }
            }
            override fun onQueryTextChange(newText: String): Boolean {
                screen.search(newText)
                return true
            }
            override fun onQueryTextSubmit(query: String): Boolean {
                WindowCompat.getInsetsController(host.window, root).hide(WindowInsetsCompat.Type.ime())
                return true
            }
        }, ToolbarLayout.SearchModeOnBackBehavior.DISMISS)
    }
}
