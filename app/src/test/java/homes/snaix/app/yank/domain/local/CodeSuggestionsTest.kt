package homes.snaix.app.yank.domain.local

import com.google.common.truth.Truth.assertThat
import homes.snaix.app.yank.domain.schema.Recognition
import kotlinx.coroutines.test.runTest
import org.junit.Test

class CodeSuggestionsTest {
    @Test fun onlyActiveCodesSurvive() {
        val input = "已取消订单 取餐号 6301\n还在制作 取餐号 6307\n取件码 0132 已取件\n取件码 0899 待取件"
        assertThat(LocalCodes.extract(input)).containsExactly(Recognition.Pickup("6307"), Recognition.Express("0899"))
        assertThat(LocalCodes.extract("已核销\n券码 K9178")).isEmpty()
        assertThat(LocalCodes.extract("取餐号 3718\n订单已取消")).isEmpty()
        assertThat(LocalCodes.extract("未核销\n券码 K9178")).containsExactly(Recognition.Voucher("K9178"))
        assertThat(LocalCodes.extract("Expired\nQueue no. C123")).isEmpty()
        assertThat(LocalCodes.extract("示例：取件码 0044")).isEmpty()
    }

    @Test fun statusAndCurrentCallSurviveCommonOcrVariants() {
        val text = "排队成功\n当前叫到 A061\n您的号码 A073"
        assertThat(CodeSuggestions.candidates(text, emptySet()).map { it.value }).containsExactly("A073")
        assertThat(LocalCodes.extract("正在叫号 B051\n排队号 B093")).containsExactly(Recognition.Queue("B093"))
        assertThat(LocalCodes.extract("订单己取消\n取餐码 7031")).isEmpty()
        assertThat(LocalCodes.extract("本週通兌\n兌換碼 W7N3")).containsExactly(Recognition.Voucher("W7N3"))
    }

    @Test fun rejectSensitiveBarcodes() {
        for (value in listOf("", " WIFI:T:WPA;S:Demo;P:placeholder;;", "otpauth://totp/demo", "fido:/123", "DPP:K:demo")) {
            assertThat(CodeContext.readablePayload(value)).isFalse()
        }
        assertThat(CodeContext.readablePayload("YANK-TICKET,0008")).isTrue()
    }

    @Test fun rejectedCandidatesNeverLoadWeights() = runTest {
        for (input in listOf("验证码 567123", "订单号 5467\n手机尾号 6789", "已退款\n券码 382901",
            "取餐码 0123\n预计 15 分钟\n¥36.00", "13800000000 2027-11-28 18:37")) {
            val result = CodeSuggestions.suggest(input, setOf("0123")) {
                throw AssertionError("No inference expected")
            }
            assertThat(result).isEmpty()
        }
    }

    @Test fun marksOnlyTheOriginalSpanAndCapsCandidates() {
        val hits = CodeSuggestions.candidates("请报 Ｋ７１９, 柜台 4", emptySet())
        assertThat(hits.single()).isEqualTo(CodeSuggestions.Candidate("K719", "请报 【K719】, 柜台 4"))
        assertThat(CodeSuggestions.candidates("A11 A11 A12 A13 A14 A15", setOf("A12")).map { it.value })
            .containsExactly("A11", "A13", "A14").inOrder()
    }

    @Test fun confidenceThresholdDoesNotGenerateOrReplaceACode() = runTest {
        var closed = false
        val results = CodeSuggestions.suggest("A011 A012 A013 A014", setOf("A011")) {
            object : CodeModel {
                override fun scores(markedText: String) = when {
                    "【A012】" in markedText -> floatArrayOf(.05f, .95f, 0f, 0f, 0f)
                    "【A013】" in markedText -> floatArrayOf(.02f, 0f, .89f, .09f, 0f)
                    else -> floatArrayOf(.99f, .01f, 0f, 0f, 0f)
                }
                override fun close() { closed = true }
            }
        }
        assertThat(closed).isTrue()
        assertThat(results).containsExactly(Recognition.Pickup("A012"))
        assertThat(CodeSuggestions.suggest("A015", emptySet()) { error("unavailable") }).isEmpty()
    }
}
