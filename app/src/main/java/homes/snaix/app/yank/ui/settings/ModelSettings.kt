package homes.snaix.app.yank.ui.settings

import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.Preference
import androidx.work.WorkInfo
import androidx.work.WorkManager
import homes.snaix.app.yank.MainActivity
import homes.snaix.app.yank.R
import homes.snaix.app.yank.domain.model.HubRef
import homes.snaix.app.yank.domain.model.ModelError
import homes.snaix.app.yank.domain.model.ModelInstallWorker
import homes.snaix.app.yank.domain.model.OnnxEngine
import homes.snaix.app.yank.ui.common.Editor
import homes.snaix.app.yank.ui.common.invalid
import homes.snaix.app.yank.ui.common.value
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Connection is initiated only from the positive button in the download form. */
internal class ModelSettings(
    private val host: MainActivity,
    private val owner: LifecycleOwner,
    private val download: Preference,
    private val assistant: Preference,
) {
    private val pack get() = host.di.modelPack
    private val config get() = host.di.configRepo
    private val wm = WorkManager.getInstance(host)
    private var current: WorkInfo? = null
    private var repository = ""

    fun bind() {
        assistant.isVisible = false
        download.isEnabled = false
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(wm.getWorkInfosForUniqueWorkFlow(ModelInstallWorker.WORK), config.modelRepository()) {
                        work, name -> (work.firstOrNull { !it.state.isFinished } ?: work.firstOrNull()) to name
                }.collect { (work, name) ->
                    current = work
                    repository = name
                    render()
                }
            }
        }
    }

    private suspend fun render() {
        val work = current
        val active = work != null && !work.state.isFinished
        val (ready, partial, engineOnly) = withContext(Dispatchers.IO) {
            // Don't wait on the installer lock while the user may need to pause a transfer.
            try {
                val available = !active && pack.directory() != null
                Triple(available, pack.downloaded(), !active && !available && pack.needsEngine())
            } catch (_: IOException) {
                Triple(false, pack.downloaded(), false)
            }
        }
        val percent = work?.progress?.getInt(ModelInstallWorker.PERCENT, -1)?.takeIf { it >= 0 }
            ?: (partial * 100 / pack.size).toInt()
        download.isEnabled = true
        assistant.isVisible = ready
        download.summary = when {
            ready -> host.getString(R.string.model_ready)
            work?.state == WorkInfo.State.RUNNING -> host.getString(R.string.model_progress, percent)
            active -> host.getString(R.string.model_waiting)
            engineOnly -> host.getString(R.string.model_engine_missing)
            work?.state == WorkInfo.State.FAILED -> host.getString(when (work.outputData.getString(ModelInstallWorker.ERROR)) {
                ModelError.STORAGE.name -> R.string.model_storage_error
                ModelError.INTEGRITY.name -> R.string.model_invalid
                ModelError.REPOSITORY.name -> R.string.model_missing
                else -> R.string.model_disconnected
            })
            partial == pack.size -> host.getString(R.string.model_invalid)
            partial > 0 -> host.getString(R.string.model_paused, percent)
            else -> host.getString(R.string.model_optional)
        }
        download.setOnPreferenceClickListener {
            when {
                active -> pause()
                ready -> remove()
                engineOnly -> addEngine()
                partial > 0 -> AlertDialog.Builder(host)
                    .setTitle(R.string.model_download).setMessage(download.summary)
                    .setPositiveButton(R.string.model_resume) { _, _ -> configure() }
                    .setNeutralButton(R.string.model_remove) { _, _ -> remove() }
                    .setNegativeButton(R.string.action_cancel, null).show()
                else -> configure()
            }
            true
        }
    }

    private fun addEngine() {
        AlertDialog.Builder(host)
            .setTitle(R.string.model_download).setMessage(R.string.model_engine_explanation)
            .setPositiveButton(R.string.model_fetch) { _, _ ->
                val ref = HubRef.parse(repository) ?: checkNotNull(HubRef.parse(OnnxEngine.REPO))
                ModelInstallWorker.enqueue(wm, ref)
            }
            .setNeutralButton(R.string.model_remove) { _, _ -> remove() }
            .setNegativeButton(R.string.action_cancel, null).show()
    }

    private fun configure() = with(Editor(host)) {
        hint(R.string.model_explanation)
        val field = field(R.string.model_repo_hint, repository)
        show(R.string.model_download, R.string.model_fetch) {
            val ref = HubRef.parse(field.value()) ?: return@show field.invalid(R.string.model_repo_error)
            owner.lifecycleScope.launch {
                config.setModelRepository(ref.display)
                ModelInstallWorker.enqueue(wm, ref)
            }
            true
        }
    }

    private fun pause() {
        AlertDialog.Builder(host).setTitle(R.string.model_pause).setMessage(R.string.model_pause_note)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.model_pause) { _, _ -> wm.cancelUniqueWork(ModelInstallWorker.WORK) }.show()
    }

    private fun remove() {
        AlertDialog.Builder(host).setTitle(R.string.model_remove).setMessage(R.string.model_remove_note)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.model_remove) { _, _ ->
                owner.lifecycleScope.launch {
                    download.isEnabled = false
                    try {
                        pack.remove()
                        current = null
                    } catch (_: IOException) {
                        host.snackbar(R.string.model_storage_error).show()
                    }
                    render()
                }
            }.show()
    }
}
