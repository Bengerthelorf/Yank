package homes.snaix.app.yank.domain.local

import java.text.Normalizer

internal object CodeContext {
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .replace(Regex("[‐‑–—]"), "-")
        .replace(Regex("(?<=[一-龥])[ \\t]+(?=[一-龥])"), "")

    // Normalize visually equivalent labels only. Never correct or infer missing code digits.
    fun labels(text: String) = normalize(text)
        .replace('碼', '码').replace('號', '号').replace('兌', '兑').replace('換', '换')
        .replace('銷', '销').replace('隊', '队').replace('過', '过').replace('廢', '废')
        .replace('領', '领').replace('經', '经').replace('場', '场').replace('憑', '凭')

    private val inactive = Regex(
        """[已己巳](?:经)?(?:取消|作废|失效|过期|核销|使用|取件|取走|领取|退款|过号|结束|退票|退订)|""" +
            """尚?未生效|退款成功|退款完成|不再有效|仅供演示|示例|\b(?:expired|cancelled|canceled|refunded|redeemed|example)\b""",
        RegexOption.IGNORE_CASE,
    )

    // A status on an adjacent *separate* order must not suppress the current order.
    fun inactive(text: String, span: IntRange): Boolean {
        val start = text.lastIndexOf('\n', span.first - 1) + 1
        val end = text.indexOf('\n', span.last + 1).let { if (it < 0) text.length else it }
        if (inactive.containsMatchIn(text.substring(start, end))) return true
        val before = if (start <= 0) "" else text.substring(
            text.lastIndexOf('\n', start - 2) + 1, start - 1)
        val after = if (end == text.length) "" else text.substring(
            end + 1, text.indexOf('\n', end + 1).let { if (it < 0) text.length else it })
        return listOf(before, after).any { it.none(Char::isDigit) && inactive.containsMatchIn(it) }
    }

    fun containsInactive(text: String) = inactive.containsMatchIn(labels(text))

    private val otherQueue = Regex(
        """(?:当前|现在|正在|目前|上一位|下一位|叫号屏)\s*(?:(?:叫到|叫号|叫至|号码|服务号|就餐号)\s*)?[:#]?\s*$|""" +
            """(?:now serving|currently serving)\s*[:#]?\s*$""", RegexOption.IGNORE_CASE
    )
    fun otherQueue(before: String) = otherQueue.containsMatchIn(before)

    private val protected = Regex(
        """验证码|动态(?:口令|密码)|授权码|支付码|付款码|银行卡|登录码|安全码|一次性密码|""" +
            """\b(?:otp|passcode|password|verification code|security code|one.time code)\b""",
        RegexOption.IGNORE_CASE,
    )
    fun protected(text: String) = protected.containsMatchIn(text)

    fun readablePayload(value: String): Boolean {
        if (value.isBlank() || value.length > 2048) return false
        val normalized = value.trimStart().lowercase()
        return listOf("wifi:", "otpauth:", "otpauth-migration:", "fido:/", "dpp:", "weixin://wxpay/",
            "alipays://", "bitcoin:", "ethereum:", "upi://pay", "begin:vcard").none(normalized::startsWith)
    }
}
