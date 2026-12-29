package homes.snaix.app.yank.domain.local

import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.domain.schema.displayPrimary
import homes.snaix.app.yank.domain.schema.type
import kotlinx.serialization.json.*
import org.junit.Test

/** Only synthetic OCR fixtures are printed. This keeps the Android baseline identical to the APK. */
class SelectionBenchmarkTest {
    @Test fun benchmarkLocalExtractor() = evaluate("selection", 48)
    @Test fun freshCases() = evaluate("confirmation", 40)

    private fun evaluate(split: String, size: Int) {
        val cases = requireNotNull(javaClass.getResourceAsStream("/$split.jsonl"))
            .bufferedReader().use { it.readLines() }
        assertThat(cases.distinct()).hasSize(size)
        for (line in cases) {
            val sample = Json.parseToJsonElement(line).jsonObject
            val text = sample.getValue("text").jsonPrimitive.content
            val expected = sample.getValue("want").jsonObject
            // Freeze the historical label-only baseline separately from the status filter.
            val prediction = buildJsonObject {
                for ((record, _) in LocalCodes.labels(text)) put(record.displayPrimary(), record.type)
            }
            val current = buildJsonObject {
                for (record in LocalCodes.extract(text)) put(record.displayPrimary(), record.type)
            }
            if (sample.getValue("group").jsonPrimitive.content == "label") {
                assertThat(prediction).isEqualTo(expected)
                assertThat(current).isEqualTo(expected)
            }
            println("YANK_${split.uppercase()} " + JsonObject(sample + ("rules" to prediction) + ("active" to current)))
        }
    }
}
