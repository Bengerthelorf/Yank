package homes.snaix.app.yank.domain.local

import homes.snaix.app.yank.domain.schema.Recognition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Ask a classifier about at most three unlabelled spans from the current image. */
internal object CodeSuggestions {
    private val pattern = Regex(
        """(?<![A-Z0-9-])(?:[A-Z]{1,4}[ \t]*)?\d[A-Z0-9]*(?:[ \t]*-[ \t]*[A-Z0-9]+)*(?![A-Z0-9-])""",
        RegexOption.IGNORE_CASE,
    )
    private val excluded = Regex("""1[3-9]\d{9}|\d{4}-\d{1,2}-\d{1,2}|\d{12,}""")
    private val distractor = Regex(
        """(?:订单[号编号]*|运单号?|单号|物流编号|(?:手机)?尾号|电话|手机号[码]?|积分|""" +
            """价格|实付|支付|合计|小票|窗口|¥|[$]|order(?: no\.?)?|phone|window)\s*[:#]?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val units = Regex("""^\s*(?:分钟|小时|秒钟?|桌|位|个|元|件|天|日|月|年|楼|层|排|座|%|折)""")
    private val beforeSeparator = Regex("""\d[.:/]$""")
    private val afterSeparator = Regex("""^[.:/]\d""")

    data class Candidate(val value: String, val markedText: String)

    fun candidates(text: String, known: Set<String>): List<Candidate> {
        val input = CodeContext.labels(text).replace('【', '(').replace('】', ')')
        if (CodeContext.protected(input)) return emptyList()
        return pattern.findAll(input).mapNotNull { match ->
            val value = match.value.filterNot(Char::isWhitespace).uppercase()
            if (value.length !in 2..24 || value in known || excluded.matches(value) ||
                CodeContext.inactive(input, match.range)) return@mapNotNull null
            val before = input.substring(maxOf(0, match.range.first - 54), match.range.first)
            val end = match.range.last + 1
            val after = input.substring(end, minOf(end + 54, input.length))
            if (CodeContext.otherQueue(before) || beforeSeparator.containsMatchIn(before) ||
                afterSeparator.containsMatchIn(after) ||
                distractor.containsMatchIn(before) || units.containsMatchIn(after)) return@mapNotNull null
            Candidate(value, before + "【" + match.value + "】" + after)
        }.distinctBy { it.value }.take(3).toList()
    }

    suspend fun suggest(text: String, known: Set<String>, open: suspend () -> CodeModel?): List<Recognition> {
        val spans = candidates(text, known)
        if (spans.isEmpty()) return emptyList()
        try {
            return open()?.use { classifier ->
                spans.mapNotNull { span ->
                    currentCoroutineContext().ensureActive()
                    val p = classifier.scores(span.markedText)
                    if (p.size != 5 || p.any { !it.isFinite() }) return@mapNotNull null
                    val label = p.indices.maxBy { p[it] }
                    if (p[label] !in .90f..1f) return@mapNotNull null
                    when (label) {
                        1 -> Recognition.Pickup(span.value)
                        2 -> Recognition.Express(span.value)
                        3 -> Recognition.Queue(span.value)
                        4 -> Recognition.Voucher(span.value)
                        else -> null
                    }
                }
            }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyList() // Preserve local results even if the model cannot be loaded.
        } catch (_: LinkageError) {
            return emptyList() // Incompatible native library. Never fall back to a cloud provider.
        }
    }
}
