package homes.snaix.app.yank.domain.local

import homes.snaix.app.yank.domain.schema.Recognition
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Only a single unambiguous, upcoming journey or screening can start a local countdown. */
internal object LocalTickets {
    private val date = Regex("""(?<!\d)(20\d\d)\s*[-./年]\s*(\d{1,2})\s*[-./月]\s*(\d{1,2})日?(?!\d)""")
    private val clock = Regex("""(?<!\d)([01]?\d|2[0-3])\s*:\s*([0-5]\d)(?!\d)""")
    private val train = Regex("""(?<![A-Z0-9])([GDCZTKYS]\s*\d{1,4})(?![A-Z0-9])""", RegexOption.IGNORE_CASE)
    private val flight = Regex("""(?<![A-Z0-9])((?:[A-Z][A-Z0-9]|[0-9][A-Z])\s*\d{3,4})(?![A-Z0-9])""", RegexOption.IGNORE_CASE)
    private val trainLabel = Regex("车次|检票口|车厢|火车票|高铁票|开车时间|列车")
    private val flightLabel = Regex("航班|登机牌|登机口|起飞时间|BOARDING PASS", RegexOption.IGNORE_CASE)
    private val filmLabel = Regex("放映|影厅|影院|电影票|观影|开场")
    private val route = Regex("""([一-龥A-Z]{2,12})\s*(?:→|➜|[-—]{1,2}>?|至)\s*([一-龥A-Z]{2,12})""")
    private val seat = Regex("""(?:座位[号]?|座号|座席|车厢?)\s*:?\s*(\d{1,3}[A-FHJK]?)号?""", RegexOption.IGNORE_CASE)
    private val gate = Regex("""(?:检票口|登机口|GATE)\s*:?\s*([A-Z]?\d{1,3}[A-Z]?)""", RegexOption.IGNORE_CASE)
    private val theater = Regex("""([A-Z0-9]{1,3}号?(?:影厅|厅))""")
    private val movieSeat = Regex("""\d{1,3}排\d{1,3}座""")
    private val movie = Regex("""《([^》\n]{1,50})》|(?:影片|片名|电影名称)\s*:\s*([^\n]{1,50})""")
    private val carriage = Regex("""(\d{1,2})车(?:厢)?""")
    private val boarding = Regex("""(?:登机时间|开始登机|boarding time)\s*:?\s*$""", RegexOption.IGNORE_CASE)
    private val departure = Regex("""(?:发车|开车|出发|起飞|开场|放映|场次|departure|departs?)(?:时间)?\s*:?\s*$""", RegexOption.IGNORE_CASE)

    fun extract(text: String, now: LocalDateTime = LocalDateTime.now()): Recognition.Ticket? {
        // OCR can place a two-digit day and a two-digit hour in one run.
        val input = CodeContext.normalize(text).replace(
            Regex("""(20\d{2}[-./]\d{1,2}[-./]\d{2})(?=[0-2]\d:\d{2})"""), "$1 "
        )
        if (CodeContext.containsInactive(input) || CodeContext.protected(input)) return null
        val isTrain = trainLabel.containsMatchIn(input)
        val isFlight = flightLabel.containsMatchIn(input)
        val isFilm = filmLabel.containsMatchIn(input)
        if (listOf(isTrain, isFlight, isFilm).count { it } != 1) return null

        val dates = date.findAll(input).map { match ->
            val (year, month, day) = match.destructured
            try { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) } catch (_: DateTimeException) { null }
        }.distinct().toList()
        val day = dates.singleOrNull() ?: return null
        // Drop the date only for matching clock labels such as "开车时间 2027-02-01 09:05".
        val timed = date.replace(input, " ")
        val times = clock.findAll(timed).map { match ->
            val prefix = timed.substring(maxOf(0, match.range.first - 18), match.range.first)
            val suffix = timed.substring(match.range.last + 1).trimStart()
            val time = LocalTime.of(match.groupValues[1].toInt(), match.groupValues[2].toInt())
            when {
                boarding.containsMatchIn(prefix) -> "board" to time
                departure.containsMatchIn(prefix) || suffix.startsWith("开") -> "start" to time
                else -> "other" to time
            }
        }.distinct().toList()
        val starts = times.filter { it.first == "start" }
        val boards = times.filter { it.first == "board" }
        if (starts.size > 1 || boards.size > 1) return null
        val board = if (isFlight) boards.singleOrNull()?.second else null
        val start = starts.singleOrNull()?.second
        val whenToShow = board ?: start ?: return null
        if (!day.atTime(whenToShow).isAfter(now) || (board != null && start != null && board > start)) return null
        val stationPair = route.findAll(input).singleOrNull()
        val from = stationPair?.groupValues?.get(1)
        val to = stationPair?.groupValues?.get(2)
        fun Regex.one(): String? = findAll(input).map { it.groupValues[1].replace(" ", "").uppercase() }
            .distinct().singleOrNull()
        return when {
            isTrain -> Recognition.Ticket(
                trainNo = train.one() ?: return null,
                fromStation = from, toStation = to, trainDate = day.toString(),
                trainDepartTime = whenToShow.toString(), gate = gate.one(),
                carriageNo = carriage.one(), trainSeatNo = seat.one(),
            )
            isFlight -> Recognition.Ticket(
                flightNo = flight.one() ?: return null,
                departureAirport = from, arrivalAirport = to, departDate = day.toString(),
                boardingTime = board?.toString(), departTime = start?.toString(),
                gate = gate.one(), seatNo = seat.one(),
            )
            else -> {
                val title = movie.findAll(input).map { it.groupValues[1].ifEmpty { it.groupValues[2] }.trim() }
                    .distinct().singleOrNull()?.takeIf(String::isNotBlank) ?: return null
                Recognition.Ticket(movie = title, date = day.toString(), time = whenToShow.toString(),
                    theater = theater.one(), seats = movieSeat.findAll(input).map { it.value }.distinct().toList()
                        .takeIf { it.isNotEmpty() })
            }
        }
    }
}
