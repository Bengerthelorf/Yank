package homes.snaix.app.yank.ui.settings

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.repo.ConfigRepository
import homes.snaix.app.yank.domain.capture.messageRes
import homes.snaix.app.yank.domain.vlm.VlmClient
import homes.snaix.app.yank.domain.vlm.VlmConfig
import homes.snaix.app.yank.domain.vlm.VlmException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed class TestResult {
    data object Idle : TestResult()
    data object Running : TestResult()
    data object Ok : TestResult()
    data class Failed(val message: String) : TestResult()
}

class SettingsViewModel(
    private val ctx: Application,
    private val repo: ConfigRepository,
    private val vlm: VlmClient,
) : ViewModel() {

    private val _testState = MutableStateFlow<TestResult>(TestResult.Idle)
    val testState: StateFlow<TestResult> = _testState.asStateFlow()

    fun resetResult() { _testState.value = TestResult.Idle }

    fun testConnection() {
        viewModelScope.launch {
            _testState.value = TestResult.Running
            val snap = repo.observeVlmConfig().first()
            val key = snap.apiKey
            if (key.isNullOrBlank()) {
                _testState.value = TestResult.Failed(ctx.getString(R.string.test_error_no_key))
                return@launch
            }
            val bytes = ctx.assets.open("test_screenshot.png").use { it.readBytes() }
            val cfg = VlmConfig(snap.baseUrl, key, snap.model, snap.systemPrompt)
            val res = vlm.recognize(cfg, bytes, emptyList())
            _testState.value = res.fold(
                onSuccess = { items ->
                    if (items.isNotEmpty()) TestResult.Ok else TestResult.Failed(ctx.getString(R.string.test_error_bad_type))
                },
                onFailure = { e -> TestResult.Failed(ctx.getString((e as? VlmException)?.error.messageRes())) }
            )
        }
    }
}
