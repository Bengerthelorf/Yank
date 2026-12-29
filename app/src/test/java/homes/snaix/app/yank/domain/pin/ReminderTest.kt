package homes.snaix.app.yank.domain.pin

import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.codes
import homes.snaix.app.yank.domain.schema.storedCodes
import homes.snaix.app.yank.ui.reminders.remindersAt
import org.junit.Test

class ReminderTest {
    private val item = HistoryEntity("id", "取餐", "A36", null, "A36", "{}",
        null, null, createdAt = 0, eventTime = null, archiveAt = 300, pinAt = 10)

    @Test fun categoriesUsePinTimeAndIncludeUntimedCodes() {
        val upcoming = item.copy(id = "later", eventTime = 240, pinAt = 200)
        val rows = listOf(item, upcoming, item.copy(archived = true),
            item.copy(pinAt = null), item.copy(archiveAt = 100))
        val before = remindersAt(rows, 100)
        assertThat(before.active).containsExactly(item)
        assertThat(before.upcoming).containsExactly(upcoming)
        assertThat(remindersAt(rows, 200).active).containsExactly(upcoming, item).inOrder()
        assertThat(remindersAt(rows, 300).active).isEmpty()
    }

    @Test fun progressIsDeterminateOnlyForAnActualInterval() {
        val ticket = Recognition.Ticket(trainNo = "G1")
        assertThat(ProgressStyleMapper.configFor(ticket, 200, 100, 150)?.percent).isEqualTo(50)
        assertThat(ProgressStyleMapper.configFor(ticket, null, 100, 150)).isNull()
        assertThat(ProgressStyleMapper.configFor(ticket, 200, 100, 200)).isNull()
        assertThat(ProgressStyleMapper.configFor(Recognition.Pickup("A001"), 200, 100, 150)).isNull()
        assertThat(ProgressStyleMapper.isTimeSensitive(ticket, 3_600_001, 0)).isFalse()
        assertThat(ProgressStyleMapper.isTimeSensitive(ticket, 3_600_000, 0)).isTrue()
        assertThat(ProgressStyleMapper.isTimeSensitive(Recognition.Express("123"), null, 0)).isFalse()
    }

    @Test fun qrPayloadsAreNotSplitAtCommasAndOldRowsStillOpen() {
        val codes = listOf("https://example.test/?point=1,2", "A,B,C")
        assertThat(item.copy(zxingPayloads = codes.storedCodes()).codes()).isEqualTo(codes)
        assertThat(item.copy(zxingPayloads = "abc,xyz").codes()).containsExactly("abc", "xyz")
    }
}
