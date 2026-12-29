package homes.snaix.app.yank.domain.schema

import homes.snaix.app.yank.data.db.HistoryEntity
import kotlinx.serialization.encodeToString

// V1 stored comma-separated payloads. JSON preserves URLs and other codes containing commas.
fun List<String>.storedCodes(): String? = takeIf { it.isNotEmpty() }?.let {
    RecognitionJson.encodeToString(it)
}

fun HistoryEntity.codes(): List<String> = zxingPayloads?.let { raw ->
    runCatching { RecognitionJson.decodeFromString<List<String>>(raw) }
        .getOrElse { raw.split(',') }
        .filter { it.isNotBlank() }
}.orEmpty()

fun HistoryEntity.recognition() =
    runCatching { RecognitionJson.decodeFromString<Recognition>(rawJson) }.getOrNull()
