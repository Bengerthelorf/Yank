package homes.snaix.app.yank.domain.capture

import android.content.Context
import android.graphics.Bitmap
import homes.snaix.app.yank.R
import homes.snaix.app.yank.data.db.Source
import homes.snaix.app.yank.data.repo.ConfigRepository
import homes.snaix.app.yank.domain.local.CodeContext
import homes.snaix.app.yank.domain.local.CodeSuggestions
import homes.snaix.app.yank.domain.local.QwenCodeModel
import homes.snaix.app.yank.domain.model.ModelPack
import homes.snaix.app.yank.domain.schema.displayPrimary
import homes.snaix.app.yank.domain.local.LocalCodes
import homes.snaix.app.yank.domain.local.LocalTickets
import homes.snaix.app.yank.domain.local.LocalRecognizer
import homes.snaix.app.yank.domain.routing.ResultEvent
import homes.snaix.app.yank.domain.routing.Router
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.vlm.VlmClient
import homes.snaix.app.yank.domain.vlm.VlmConfig
import homes.snaix.app.yank.domain.vlm.VlmError
import homes.snaix.app.yank.domain.vlm.VlmException
import homes.snaix.app.yank.domain.zxing.ZxingDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

sealed class PipelineOutcome {
    data class Success(val events: List<ResultEvent>) : PipelineOutcome()
    // Held in process memory only. No record, image file or pin until confirmation.
    class Review(
        val image: Bitmap,
        val payloads: List<String>,
        val matches: List<Recognition>,
        val suggestions: List<Recognition>,
        val source: Source,
    ) : PipelineOutcome() {
        val items = matches + suggestions
        val selected = BooleanArray(items.size) { it < matches.size }
    }
    data class Failure(val message: Int, val draft: String? = null) : PipelineOutcome()
}

class CapturePipeline internal constructor(
    private val context: Context,
    private val zxing: ZxingDecoder,
    private val vlm: VlmClient,
    private val router: Router,
    private val configRepo: ConfigRepository,
    private val modelPack: ModelPack,
    private val local: LocalRecognizer = LocalRecognizer(),
) {
    // A tile capture may overlap a picker import. Never allocate two model sessions at once.
    private val inference = Mutex()

    suspend fun process(bitmap: Bitmap, source: Source, localOnly: Boolean = false): PipelineOutcome = withContext(Dispatchers.Default) {
        val payloads = zxing.decodeAll(bitmap).map { it.text }.filter(CodeContext::readablePayload).distinct()
        val png by lazy {
            encode(bitmap)
        }
        val results = if (!localOnly && configRepo.cloudRecognition().first()) {
            val snap = configRepo.snapshot()
            val key = snap.apiKey ?: return@withContext PipelineOutcome.Failure(R.string.capture_no_api_key)
            val cfg = VlmConfig(snap.baseUrl, key, snap.model, snap.systemPrompt)
            vlm.recognize(cfg, png, payloads).getOrElse {
                val error = (it as? VlmException)?.error
                return@withContext PipelineOutcome.Failure(error.messageRes(), (error as? VlmError.Parse)?.raw)
            }
        } else {
            val text = try {
                local.read(bitmap)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (payloads.isEmpty()) return@withContext PipelineOutcome.Failure(R.string.local_reader_failed)
                ""
            }
            val ticket = LocalTickets.extract(text)
            val matches = LocalCodes.extract(text) + listOfNotNull(ticket)
            // Keep one-tap capture instant for a labelled code, barcode or ticket.
            val canSuggest = ticket == null && (source == Source.IMAGE_PICK ||
                (source == Source.SCREENSHOT && matches.isEmpty() && payloads.isEmpty()))
            if (canSuggest && modelPack.installed() && configRepo.codeModelEnabled().first()) {
                val suggestions = inference.withLock {
                    CodeSuggestions.suggest(text, matches.map { it.displayPrimary() }.toSet()) {
                        modelPack.directory()?.let(::QwenCodeModel)
                    }
                }
                if (suggestions.isNotEmpty()) {
                    return@withContext PipelineOutcome.Review(bitmap, payloads, matches, suggestions, source)
                }
            }
            matches.ifEmpty {
                if (payloads.isEmpty() || CodeContext.containsInactive(text) || CodeContext.protected(text)) {
                    return@withContext PipelineOutcome.Failure(
                        R.string.local_no_code, text.takeIf { it.isNotBlank() }
                    )
                }
                payloads.map { Recognition.Voucher(number = it) }
            }
        }
        save(results, payloads, source) { png }
    }

    internal suspend fun confirm(review: PipelineOutcome.Review): PipelineOutcome = withContext(Dispatchers.Default) {
        val results = review.items.filterIndexed { i, _ -> review.selected[i] }
        val codes = if (review.items.size == 1) review.payloads else {
            val selected = results.map { it.displayPrimary() }.toSet()
            review.payloads.filter { it in selected }
        }
        save(results, codes, review.source) { encode(review.image) }
    }

    private fun encode(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use { out ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        out.toByteArray()
    }

    private suspend fun save(
        results: List<Recognition>, payloads: List<String>, source: Source, image: () -> ByteArray,
    ): PipelineOutcome = withContext(Dispatchers.IO) {
        if (results.isEmpty()) return@withContext PipelineOutcome.Failure(R.string.result_parse_failure_message)
        val path = if (configRepo.screenshotRetention().first()) {
            val dir = File(context.filesDir, "screenshots").apply { mkdirs() }
            File(dir, "${UUID.randomUUID()}.png").apply { writeBytes(image()) }.absolutePath
        } else null
        PipelineOutcome.Success(router.route(results, path, payloads, source))
    }
}

fun VlmError?.messageRes(): Int = when (this) {
    VlmError.NoApiKey -> R.string.capture_no_api_key
    VlmError.NoNetwork -> R.string.error_no_network
    VlmError.Timeout -> R.string.error_timeout
    is VlmError.Http -> when (code) {
        401, 403 -> R.string.error_api_key_invalid
        429 -> R.string.error_rate_limited
        else -> R.string.result_transport_failure_message
    }
    is VlmError.Parse -> R.string.result_parse_failure_message
    else -> R.string.result_recognize_failed
}
