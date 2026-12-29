package homes.snaix.app.yank.domain.pin

import homes.snaix.app.yank.domain.schema.Recognition

data class ProgressConfig(val percent: Int, val eventTime: Long)

object ProgressStyleMapper {
    fun configFor(r: Recognition, eventTime: Long?, pinTime: Long?, now: Long): ProgressConfig? {
        if (r !is Recognition.Ticket && r !is Recognition.Todo) return null
        if (eventTime == null || pinTime == null || eventTime <= pinTime || now >= eventTime) return null
        val fraction = (now - pinTime).toDouble() / (eventTime - pinTime)
        return ProgressConfig((fraction * 100).toInt().coerceIn(0, 100), eventTime)
    }

    fun isTimeSensitive(r: Recognition, eventTime: Long?, now: Long): Boolean = when (r) {
        is Recognition.Queue, is Recognition.Pickup -> true
        is Recognition.Ticket -> eventTime != null && eventTime - now in 1L..3_600_000L
        else -> false
    }
}
