package homes.snaix.app.yank.ui.settings

import android.app.NotificationManager
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import homes.snaix.app.yank.Defaults
import homes.snaix.app.yank.BuildConfig
import homes.snaix.app.yank.ui.theme.*
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.repo.VlmConfigSnapshot
import homes.snaix.app.yank.domain.vlm.VlmProvider
import homes.snaix.app.yank.trigger.YankTileService
import homes.snaix.app.yank.ui.common.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.net.URI

class SettingsScreen : PreferenceFragmentCompat() {
    private val main get() = requireActivity() as MainActivity
    private val repo get() = main.di.configRepo
    private val vm by lazy {
        ViewModelProvider(this, viewModelFactory {
            initializer { SettingsViewModel(main.application, repo, main.di.vlmClient) }
        })[SettingsViewModel::class.java]
    }
    private lateinit var test: Preference
    private lateinit var provider: Preference
    private lateinit var model: Preference
    private lateinit var key: Preference
    private lateinit var cloudOptions: PreferenceCategory
    private lateinit var snap: VlmConfigSnapshot

    override fun onCreatePreferences(state: Bundle?, rootKey: String?) {
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
    }

    private fun group(title: Int) = PreferenceCategory(requireContext()).also {
        it.setTitle(title)
        it.isIconSpaceReserved = false
        preferenceScreen.addPreference(it)
    }

    private fun PreferenceCategory.row(title: Int, note: String? = null, click: (Preference) -> Unit): Preference {
        val pref = Preference(requireContext()).apply {
            setTitle(title)
            summary = note
            isPersistent = false
            isIconSpaceReserved = false
            setOnPreferenceClickListener { click(it); true }
        }
        addPreference(pref)
        return pref
    }

    private fun PreferenceCategory.toggle(title: Int, note: Int, initial: Boolean, save: suspend (Boolean) -> Unit): Preference {
        return SwitchPreferenceCompat(requireContext()).apply {
            setTitle(title)
            setSummary(note)
            isPersistent = false
            isIconSpaceReserved = false
            isChecked = initial
            setOnPreferenceChangeListener { _, value ->
                lifecycleScope.launch { save(value as Boolean) }
                true
            }
        }.also { addPreference(it) }
    }

    private fun select(title: Int, options: List<String>, selected: Int, change: (Int) -> Unit) {
        AlertDialog.Builder(main).setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, index ->
                dialog.dismiss()
                change(index)
            }
            .setNegativeButton(R.string.action_cancel, null).show()
    }

    override fun onViewCreated(view: View, state: Bundle?) {
        super.onViewCreated(view, state)
        viewLifecycleOwner.lifecycleScope.launch {
            val cloud = repo.cloudRecognition().first()
            snap = repo.snapshot()
            val first = group(R.string.section_recognition)
            var enabled = cloud
            val modes = listOf(getString(R.string.local_mode), getString(R.string.cloud_mode))
            first.row(R.string.recognition_mode, modes[if (cloud) 1 else 0]) { pref ->
                fun setMode(value: Boolean) {
                    enabled = value
                    cloudOptions.isVisible = value
                    pref.summary = modes[if (value) 1 else 0]
                    lifecycleScope.launch { repo.setCloudRecognition(value) }
                }
                select(R.string.recognition_mode, modes, if (enabled) 1 else 0) { index ->
                    if (index == 0) setMode(false)
                    else if (!enabled) AlertDialog.Builder(main)
                        .setTitle(R.string.cloud_mode).setMessage(R.string.cloud_notice)
                        .setPositiveButton(R.string.action_continue) { _, _ -> setMode(true) }
                        .setNegativeButton(R.string.action_cancel, null).show()
                }
            }
            val downloads = first.row(R.string.model_download) {}
            val assistant = first.toggle(R.string.model_assistance, R.string.model_tip,
                repo.codeModelEnabled().first(), repo::setCodeModelEnabled)
            ModelSettings(main, viewLifecycleOwner, downloads, assistant).bind()
            first.row(R.string.action_add_qs_tile, getString(R.string.shortcut_tip)) { addTile() }
            cloudOptions = group(R.string.section_api).apply { isVisible = enabled }
            configureCloud()
            val privacy = group(R.string.section_behavior)
            val notifications = privacy.row(R.string.notification_settings) { main.notificationSettings() }
            val promotion = if (Build.VERSION.SDK_INT >= 36) privacy.row(R.string.live_updates) {
                try {
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, main.packageName))
                } catch (_: android.content.ActivityNotFoundException) { main.notificationSettings() }
            } else null
            privacy.toggle(R.string.settings_lock_hide, R.string.lock_tip, repo.lockHide().first()) {
                repo.setLockHide(it)
                main.di.router.redrawPins()
            }
            privacy.toggle(R.string.settings_keep_screenshot, R.string.screenshot_tip, repo.screenshotRetention().first(),
                repo::setScreenshotRetention)

            val appearance = group(R.string.appearance)
            val modesForTheme = ThemeMode.entries.map { getString(it.title) }
            appearance.row(R.string.appearance_mode, getString(main.themeMode.title)) { pref ->
                select(R.string.appearance_mode, modesForTheme, main.themeMode.ordinal) { index ->
                    val mode = ThemeMode.entries[index]
                    pref.summary = getString(mode.title)
                    main.themeMode = mode
                    main.delegate.localNightMode = mode.nightMode
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                if (main.hasOneUiPalette()) {
                    appearance.row(R.string.system_colors, getString(R.string.samsung_colors_hint)) {}
                        .isSelectable = false
                } else {
                    appearance.toggle(R.string.system_colors, R.string.system_colors_hint, main.useSystemColors) {
                        main.useSystemColors = it
                        main.recreate()
                    }
                }
            }

            val behavior = group(R.string.section_swipe)
            val labels = SwipeAction.entries.map { getString(it.labelRes) }
            suspend fun gesture(left: Boolean) {
                val title = if (left) R.string.settings_swipe_left else R.string.settings_swipe_right
                val stored = (if (left) repo.swipeLeftKey() else repo.swipeRightKey()).first()
                var chosen = SwipeAction.fromKey(stored)?.ordinal ?: 0
                behavior.row(title, labels[chosen]) { pref ->
                    select(title, labels, chosen) { index ->
                        chosen = index
                        pref.summary = labels[index]
                        val name = SwipeAction.entries[index].name
                        lifecycleScope.launch { if (left) repo.setSwipeLeftKey(name) else repo.setSwipeRightKey(name) }
                    }
                }
            }
            gesture(true)
            gesture(false)
            val tags = listOf("system", "zh-CN", "en")
            val languages = listOf(getString(R.string.lang_system), getString(R.string.lang_zh), getString(R.string.lang_en))
            var locale = tags.indexOf(repo.localeTag().first()).coerceAtLeast(0)
            group(R.string.section_general).row(R.string.section_language, languages[locale]) { pref ->
                select(R.string.section_language, languages, locale) { index ->
                    locale = index
                    pref.summary = languages[index]
                    lifecycleScope.launch { repo.setLocaleTag(tags[index]) }
                }
            }

            group(R.string.about_yank).row(R.string.design_title, BuildConfig.VERSION_NAME) {
                AlertDialog.Builder(main).setTitle(R.string.design_title).setMessage(R.string.design_body)
                    .setPositiveButton(R.string.action_ok, null).show()
            }

            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                fun status(on: Boolean) = getString(if (on) R.string.enabled else R.string.disabled)
                notifications.summary = status(main.notificationsEnabled())
                if (Build.VERSION.SDK_INT >= 36) {
                    promotion?.summary = status(main.getSystemService(NotificationManager::class.java).canPostPromotedNotifications())
                }
                vm.testState.collect { result ->
                    test.isEnabled = result !is TestResult.Running
                    test.summary = when (result) {
                        TestResult.Idle -> getString(R.string.test_notice)
                        TestResult.Running -> getString(R.string.test_running)
                        TestResult.Ok -> getString(R.string.test_ok)
                        is TestResult.Failed -> result.message
                    }
                }
            }
        }
    }

    private fun configureCloud() {
        provider = cloudOptions.row(R.string.settings_provider) {
            val presets = VlmProvider.entries
            val names = presets.map { it.displayName } + getString(R.string.settings_provider_custom)
            val current = VlmProvider.fromBaseUrl(snap.baseUrl)
            select(R.string.settings_provider, names, current?.ordinal ?: presets.size) { index ->
                val preset = presets.getOrNull(index)
                if (preset == null) editEndpoint()
                else updateEndpoint(preset.baseUrl, preset.capableModel)
            }
        }
        model = cloudOptions.row(R.string.settings_model) {
            val preset = VlmProvider.fromBaseUrl(snap.baseUrl)
            if (preset == null) editEndpoint() else {
                val names = listOf(preset.fastModel, preset.capableModel).distinct()
                select(R.string.settings_model, names + getString(R.string.settings_provider_custom),
                    names.indexOf(snap.model).let { if (it < 0) names.size else it }) { index ->
                    if (index == names.size) editEndpoint() else updateEndpoint(preset.baseUrl, names[index])
                }
            }
        }
        key = cloudOptions.row(R.string.settings_api_key) {
            with(Editor(main)) {
                val input = field(R.string.settings_api_key, secret = true)
                show(R.string.settings_api_key) {
                    repo.setApiKey(snap.baseUrl, input.value().ifBlank { null })
                    refresh()
                    true
                }
            }
        }
        cloudOptions.row(R.string.settings_base_url, snap.baseUrl) { editEndpoint() }.also { it.key = "endpoint" }
        cloudOptions.row(R.string.settings_system_prompt) {
            with(Editor(main)) {
                val prompt = field(R.string.settings_system_prompt, snap.systemPrompt, lines = 6)
                show(R.string.settings_system_prompt) {
                    val value = prompt.value().ifBlank { Defaults.SYSTEM_PROMPT }
                    lifecycleScope.launch { repo.setSystemPrompt(value); refresh() }
                    true
                }
            }
        }
        cloudOptions.row(R.string.action_restore_default) {
            AlertDialog.Builder(main).setMessage(R.string.reset_prompt_confirm)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_restore_default) { _, _ ->
                    lifecycleScope.launch { repo.resetSystemPrompt(); refresh() }
                }.show()
        }
        test = cloudOptions.row(R.string.action_test_connection) { vm.testConnection() }
        bind()
    }

    private fun bind() {
        provider.summary = VlmProvider.fromBaseUrl(snap.baseUrl)?.displayName ?: getString(R.string.settings_provider_custom)
        model.summary = snap.model
        key.summary = getString(if (snap.apiKey == null) R.string.test_error_no_key else R.string.key_set)
        findPreference<Preference>("endpoint")?.summary = snap.baseUrl
    }

    private fun refresh() {
        vm.resetResult()
        lifecycleScope.launch { snap = repo.snapshot(); bind() }
    }

    private fun updateEndpoint(url: String, name: String) {
        lifecycleScope.launch { repo.setProvider(url, name); refresh() }
    }

    private fun editEndpoint() = with(Editor(main)) {
        val url = field(R.string.settings_base_url, snap.baseUrl)
        val modelName = field(R.string.settings_model, snap.model)
        show(R.string.settings_provider_custom) {
            val uri = runCatching { URI(url.value()) }.getOrNull()
            if (uri == null || uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null ||
                uri.query != null || uri.fragment != null) return@show url.invalid(R.string.invalid_endpoint)
            if (modelName.value().isBlank()) return@show modelName.invalid(R.string.field_required)
            updateEndpoint(url.value(), modelName.value())
            true
        }
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            main.getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(main, YankTileService::class.java), getString(R.string.qs_tile_label),
                Icon.createWithResource(main, R.drawable.ic_yank_tile), main.mainExecutor
            ) { result ->
                if (isAdded && result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                    main.snackbar(R.string.tile_exists).show()
                }
            }
        } else AlertDialog.Builder(main).setMessage(R.string.tile_manual)
            .setPositiveButton(R.string.action_ok, null).show()
    }
}
