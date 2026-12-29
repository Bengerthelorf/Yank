package homes.snaix.app.yank.ui.common

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import homes.snaix.app.yank.AppContainer
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.Source
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.capture.PipelineOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal sealed interface PinRequest {
    data class Image(val uri: Uri, val localOnly: Boolean = false) : PinRequest
    data class Repin(val id: String) : PinRequest
    data class Manual(val record: Recognition) : PinRequest
}

/** Keep in-flight work and a temporary retry grant across configuration changes only. */
class ImageImport(private val di: AppContainer) : ViewModel() {
    val busy = MutableStateFlow(false)
    val review = MutableStateFlow<PipelineOutcome.Review?>(null)
    val failure = MutableStateFlow<PipelineOutcome.Failure?>(null)
    val sharedImage = MutableStateFlow<Uri?>(null)
    private var lastImage: PinRequest.Image? = null

    // Survive a configuration change in the system permission prompt without keeping an Activity.
    internal var pending: PinRequest? = null

    internal fun continueRequest() {
        val request = pending
        pending = null
        when (request) {
            is PinRequest.Image -> process(request)
            is PinRequest.Repin -> di.appScope.launch { di.router.repin(request.id) }
            is PinRequest.Manual -> save(request.record)
            null -> Unit
        }
    }

    internal fun save(record: Recognition) {
        di.appScope.launch {
            val events = di.router.route(listOf(record), null, emptyList(), Source.MANUAL)
            di.captureOutcomeBus.emit(PipelineOutcome.Success(events))
        }
    }

    fun clear() {
        lastImage = null
        review.value = null
        failure.value = null
    }

    internal fun process(request: PinRequest.Image? = lastImage) {
        if (request == null || busy.value || review.value != null) return
        lastImage = request
        runImport { di.imagePickPipeline.process(request.uri, request.localOnly) }
    }

    fun confirm(item: PipelineOutcome.Review) {
        if (review.value !== item || busy.value || item.selected.none { it }) return
        review.value = null
        runImport { di.capturePipeline.confirm(item) }
    }

    private fun runImport(process: suspend () -> PipelineOutcome) {
        failure.value = null
        busy.value = true
        viewModelScope.launch {
            try {
                when (val outcome = process()) {
                    is PipelineOutcome.Review -> review.value = outcome
                    is PipelineOutcome.Success -> {
                        clear()
                        di.captureOutcomeBus.emit(outcome)
                    }
                    is PipelineOutcome.Failure -> failure.value = outcome
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure.value = PipelineOutcome.Failure(R.string.result_recognize_failed)
            } finally {
                busy.value = false
            }
        }
    }
}
