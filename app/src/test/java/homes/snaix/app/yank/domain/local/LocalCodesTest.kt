package homes.snaix.app.yank.domain.local

import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.domain.schema.Recognition
import org.junit.Test

class LocalCodesTest {
    @Test fun readsChineseEnglishAndFullWidthDigits() {
        assertThat(LocalCodes.extract("取 餐 号：\nＢ ３１６\n取件码 2-5-0392\n排队号＃C042\n兑换码：888888"))
            .containsExactly(Recognition.Pickup("B316"), Recognition.Express("2-5-0392"),
                Recognition.Queue("C042"), Recognition.Voucher("888888")).inOrder()
        assertThat(LocalCodes.extract("Pickup code: P932\nQueue No. 008\nCollection code: 393829"))
            .containsExactly(Recognition.Pickup("P932"), Recognition.Queue("008"), Recognition.Express("393829"))
    }

    @Test fun doesNotGuessFromOrderPriceOrPhone() {
        assertThat(LocalCodes.extract("订单号 1234 手机尾号 3356 支付 ¥43.00 快递单号 01888312312")).isEmpty()
        assertThat(LocalCodes.extract("取件码：13800000000\n取餐号:12:30\n券码：29.50")).isEmpty()
    }

    @Test fun independentOrdersKeepUniqueCodes() {
        assertThat(LocalCodes.extract("取件码 0012\n取件码 0012\n取件码 02-07-0058"))
            .containsExactly(Recognition.Express("0012"), Recognition.Express("02-07-0058"))
    }
}
