package homes.snaix.app.yank.domain.local

import homes.snaix.app.yank.domain.schema.Recognition

/** Match labelled values only. Order numbers, prices and phone suffixes are not pickup codes. */
object LocalCodes {
    private val label = Regex(
        """(取餐[码号]|取单号|取货号|取茶号|取杯号|取餐口令|取件[码号]|提货码|取货码|提取码|""" +
            """排队[号码]|排号|等位号|桌号|叫号|核销码|兑换码|券码|入场码|取票码|""" +
            """pickup\s*(?:code|number)|queue\s*(?:number|no\.?)|collection\s*code)""" +
            """\s*(?:是|为)?\s*[:#]?\s*([A-Z]{0,4}\s*\d[A-Z0-9]*(?:\s*-\s*[A-Z0-9]+)*)(?![A-Z0-9.:/-])""",
        RegexOption.IGNORE_CASE
    )

    internal data class Match(val record: Recognition, val active: Boolean)

    fun extract(text: String): List<Recognition> =
        labels(text).filter { it.active }.map { it.record }.distinct()

    internal fun labels(text: String): List<Match> {
        val input = CodeContext.labels(text)
        return label.findAll(input).mapNotNull { match ->
            val kind = match.groupValues[1].lowercase()
            val value = match.groupValues[2].replace(Regex("\\s+"), "").uppercase()
            if (value.length !in 2..24 || value.matches(Regex("1[3-9][0-9]{9}"))) return@mapNotNull null
            val record = when {
                kind.startsWith("取件") || kind in listOf("取货码", "提货码", "提取码") ||
                    kind.startsWith("collection") -> Recognition.Express(number = value)
                kind.startsWith("排") || kind.startsWith("queue") ||
                    kind in listOf("等位号", "桌号", "叫号") -> Recognition.Queue(number = value)
                kind in listOf("核销码", "兑换码", "券码", "入场码", "取票码") -> Recognition.Voucher(number = value)
                else -> Recognition.Pickup(number = value)
            }
            val previous = input.substring(maxOf(0, match.range.first - 30), match.range.first)
            val otherQueue = record is Recognition.Queue && CodeContext.otherQueue(previous)
            Match(record, !otherQueue && !CodeContext.inactive(input, match.range))
        }.toList()
    }
}
