package homes.snaix.app.yank.domain.local

import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.rawTextBlob
import homes.snaix.app.yank.domain.time.EventClock
import org.junit.Test
import java.time.LocalDateTime

class LocalTicketsTest {
    private val now = LocalDateTime.of(2026, 12, 29, 17, 0)
    private val train = "上海虹桥 → 杭州东\n车次 G7315\n2026年12月29日 19：01 开\n检票口 12B\n05车 08F号"

    @Test fun stationPairGateAndSeat() {
        val ticket = LocalTickets.extract(train, now)
        assertThat(ticket).isEqualTo(Recognition.Ticket(
            trainNo = "G7315", trainDate = "2026-12-29", trainDepartTime = "19:01",
            fromStation = "上海虹桥", toStation = "杭州东", carriageNo = "05", trainSeatNo = "08F", gate = "12B",
        ))
        assertThat(ticket!!.rawTextBlob()).contains("08F")
    }

    @Test fun ocrMayJoinTheDayAndHour() {
        val ticket = LocalTickets.extract("车次G8216\n上海虹桥→南京南\n开车时间 2026-12-2919:36\n检票口16B\n05年08F号", now)
        assertThat(ticket?.trainDepartTime).isEqualTo("19:36")
        assertThat(ticket?.carriageNo).isNull()
    }

    @Test fun ticketTimeMustBelongToAValidUpcomingJourney() {
        for (input in listOf(train + "\n已退票", train + "\nG8123", train + "\n2027/01/01",
            train.replace("19：01", "09:01"), train.replace("12月29日", "2月30日"),
            train.replace("19：01", "24:70"), train.replace("19：01 开", "支付时间 20:01"),
            "2026-12-30 19:21开\n订单G2381", "备注：开车 2026-12-30 21:00",
            "机票\n航班 CA1234\n起飞时间 15:50")) {
            assertThat(LocalTickets.extract(input, now)).isNull()
        }
        assertThat(EventClock().toEpochMillis("2027-02-29", "12:00")).isNull()
        assertThat(EventClock().toEpochMillis("2027-02-28", "24:00")).isNull()
    }

    @Test fun flightUsesBoardingBeforeDeparture() {
        val text = "航班 MU 5123\nSHA → PEK\n2027/1/02\n登机时间 8:35\n起飞时间 09:10\n登机口 B28\n座位 16A"
        assertThat(LocalTickets.extract(text, now)).isEqualTo(Recognition.Ticket(
            flightNo = "MU5123", departDate = "2027-01-02", boardingTime = "08:35", departTime = "09:10",
            departureAirport = "SHA", arrivalAirport = "PEK", gate = "B28", seatNo = "16A",
        ))
    }

    @Test fun movieWithMultipleSeats() {
        val text = "电影票\n《云上的车站》\n开场 2026-12-29 20:00\n5号厅\n6排7座 6排8座"
        assertThat(LocalTickets.extract(text, now)).isEqualTo(Recognition.Ticket(
            date = "2026-12-29", time = "20:00", movie = "云上的车站", theater = "5号厅",
            seats = listOf("6排7座", "6排8座"),
        ))
    }
}
