package homes.snaix.app.yank.domain.local

import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.displayPrimary
import homes.snaix.app.yank.domain.schema.type
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import homes.snaix.app.yank.YankApp
import org.junit.Assume.assumeNotNull
import org.junit.Test

class OnDevicePolicyTest {
    private class Counts {
        var exact = 0
        var tp = 0
        var fp = 0
        var fn = 0
        fun add(want: Set<Pair<String, String>>, items: List<Recognition>) {
            val actual = items.map { it.displayPrimary() to it.type }.toSet()
            if (actual == want) exact++
            tp += actual.intersect(want).size
            fp += (actual - want).size
            fn += (want - actual).size
        }
        override fun toString() = "exact=$exact tp=$tp fp=$fp fn=$fn"
    }

    @Test fun compareFilteredRulesAgainstReviewCandidates() = runBlocking {
        evaluate("confirmation", 40)
    }

    @Test fun syntheticImageAudit() = runBlocking {
        evaluate("audit", 24)
        evaluate("audit", 24, render = true)
    }

    @Test fun independentImageValidation() = runBlocking {
        evaluate("validation", 32, render = true)
    }

    private fun draw(text: String, index: Int): Bitmap {
        val dark = index % 3 == 2
        val image = Bitmap.createBitmap(1280, 810, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.WHITE else Color.BLACK
            textSize = if (index % 2 == 0) 53f else 66f
        }
        Canvas(image).apply {
            drawColor(if (dark) Color.rgb(35, 36, 39) else Color.WHITE)
            for ((line, value) in text.lines().withIndex()) {
                check(paint.measureText(value) < image.width - 104)
                drawText(value, 52f, 154f + 196 * line, paint)
            }
        }
        return image
    }

    private suspend fun evaluate(name: String, count: Int, render: Boolean = false) {
        val runner = InstrumentationRegistry.getInstrumentation()
        val cases = runner.context.assets.open("$name.jsonl").bufferedReader().use { it.readLines() }
        assertThat(cases).hasSize(count)
        fun emit(text: String) = runner.sendStatus(0, Bundle().apply { putString("stream", "\n$text\n") })
        val reader = LocalRecognizer()
        val rules = Counts()
        val combined = Counts()
        val pack = (runner.targetContext.applicationContext as YankApp).di.modelPack.directory()
        assumeNotNull(pack)
        QwenCodeModel(requireNotNull(pack)).use { model ->
            // Reuse one session for the benchmark. Production closes it at the end of each image.
            val shared = object : CodeModel by model { override fun close() = Unit }
            for ((index, line) in cases.withIndex()) {
                val page = JSONObject(line)
                val clean = page.getString("text")
                val text = if (render) {
                    val image = draw(clean, index)
                    try { reader.read(image) } finally { image.recycle() }
                } else clean
                val labels = page.getJSONObject("want")
                val want = labels.keys().asSequence().map { it to labels.getString(it) }.toSet()
                val matched = LocalCodes.extract(text)
                val known = matched.map { it.displayPrimary() }.toSet()
                val suggested = CodeSuggestions.suggest(text, known) { shared }
                assertThat(suggested.map { it.displayPrimary() }.intersect(known)).isEmpty()
                rules.add(want, matched)
                combined.add(want, matched + suggested)
                // Only data from the synthetic test APK is printed here.
                if (name != "confirmation") {
                    fun List<Recognition>.pairs() = map { it.displayPrimary() to it.type }
                    emit("split=$name case=$index render=$render text=" + text.replace('\n', '|') +
                        " want=$want rules=" + matched.pairs() + " suggestions=" + suggested.pairs())
                }
            }
        }
        emit("Split=$name render=$render Active rules $rules With suggestions $combined")
        if (name == "confirmation") {
            assertThat(combined.tp).isGreaterThan(rules.tp)
            assertThat(combined.fp).isAtMost(rules.fp)
        }
    }
}
