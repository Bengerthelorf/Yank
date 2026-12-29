package homes.snaix.app.yank.domain.pin

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.data.db.HistoryEntity
import homes.snaix.app.yank.domain.schema.Recognition
import org.junit.Test

class PinNotificationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val builder = PinNotificationBuilder(context)
    private val pickup = Recognition.Pickup("A356")
    private val row = HistoryEntity("sample", "取餐", "A356", null, "A356", "{}", null, null,
        100L, null, 100_000L, notificationId = 4001, pinAt = 100L)

    @Test fun concealedHasNoLockScreenPayload() {
        val pin = PinNotificationBuilder(context) { true }.build(row, 4001, pickup, "test,QR", hide = true)
        assertThat(pin.visibility).isEqualTo(Notification.VISIBILITY_SECRET)
        assertThat(pin.publicVersion).isNull()
        assertThat(pin.contentIntent).isNotNull()
        assertThat(pin.deleteIntent).isNotEqualTo(pin.actions.single().actionIntent)
        assertThat(pin.flags and Notification.FLAG_ONGOING_EVENT).isNotEqualTo(0)
        assertThat(pin.getLargeIcon()).isNotNull()
        if (android.os.Build.VERSION.SDK_INT >= 36) assertThat(NotificationCompat.isRequestPromotedOngoing(pin)).isFalse()
    }

    @SdkSuppress(minSdkVersion = 36)
    @Test fun eligiblePublicNotificationsMeetSystemChecks() {
        val allowed = context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
        val actual = builder.build(row, 4012, pickup, null, hide = false)
        assertThat(NotificationCompat.isRequestPromotedOngoing(actual)).isEqualTo(allowed)
        val enabled = PinNotificationBuilder(context) { true }
        val public = enabled.build(row, 4001, pickup, null, hide = false)
        assertThat(NotificationCompat.isRequestPromotedOngoing(public)).isTrue()
        assertThat(public.hasPromotableCharacteristics()).isTrue()
        val ticket = enabled.build(row.copy(eventTime = 100_000L), 4002, Recognition.Ticket(trainNo = "G123"),
            null, hide = false, now = 30_000L)
        assertThat(ticket.hasPromotableCharacteristics()).isTrue()
        assertThat(NotificationCompat.isRequestPromotedOngoing(ticket)).isTrue()
        val parcel = enabled.build(row, 4003, Recognition.Express("12-3456"), null, hide = false)
        assertThat(NotificationCompat.isRequestPromotedOngoing(parcel)).isFalse()
    }
}
