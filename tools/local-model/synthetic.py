"""Small reproducible training split. No screenshots, device logs or benchmark examples."""
import random

# Each string marks exactly one candidate. Extra numbers in the same string are distractors.
TEMPLATES = [
    [
        "验证码【{}】十分钟内有效", "物流单号【{}】\n已拣货", "订单号【{}】\n取单号 Q91",
        "手机尾号【{}】\n取件码 7-062", "请核对支付流水【{}】", "您前面有【{}】组客人",
        "取餐号【{}】已作废", "包裹已领取，取件码【{}】不再有效", "已核销的券码【{}】",
        "排队号【{}】已过号，请重新排队", "示例 兑换码【{}】", "已取消\n取餐号【{}】",
        "快递查询：运单【{}】", "收件号码【{}】", "本月累计【{}】积分", "核销码【{}】已过期",
        "已取件\n取货码【{}】", "满【{}】减 5", "取件码【{}】已失效\n最新取件码 94-125",
        "Order number 【{}】", "支付码【{}】", "订单已退款，取杯号【{}】",
        "已退票\n取票码【{}】", "提货站编码【{}】",
    ],
    [
        "美食广场 自取单\n取餐号【{}】", "饮品完成啦，凭【{}】领取奶茶", "取杯号【{}】",
        "请到出餐口报【{}】领餐", "【{}】\n请留意取餐叫号", "窗口自取 饮品号【{}】\n单号 85903",
        "早餐待取，请出示号码【{}】", "堂食 取餐码【{}】\n预计 8 分钟", "取茶号【{}】\n制作中",
        "Pickup code 【{}】", "餐品已打包，报【{}】取走", "订单号 20945\n取单号【{}】",
    ],
    [
        "货架取件码【{}】", "请凭【{}】至前台领取包裹", "取货号【{}】\n快递代收点",
        "快件入柜\n【{}】\n取件请输密码", "驿站自提，凭号码【{}】领取", "包裹领取码【{}】",
        "物流已到，请报【{}】取件", "快递到了！自取口令【{}】", "运单号 91824，取件号【{}】",
        "Collection code 【{}】", "快递柜开门密码【{}】", "旧码已过期，新取件码【{}】",
    ],
    [
        "中桌 排队号【{}】", "轮到【{}】入座，请到前台", "预排号码【{}】\n小桌等候中",
        "取号成功【{}】\n还需等位 15 分钟", "等位号【{}】", "请注意叫号，【{}】准备",
        "等待叫号\n【{}】", "当前排队号码【{}】\n前方 6 位", "Queue No. 【{}】",
        "请【{}】号顾客前往服务台办理业务", "您的排号是【{}】", "排位号【{}】\n前面 8 桌",
    ],
    [
        "券码【{}】", "请出示【{}】兑换礼品", "核销码为【{}】\n未使用", "凭此码兑换\n【{}】",
        "请向工作人员报【{}】验票", "待使用\n团购码【{}】", "店内兑换凭证【{}】",
        "凭【{}】兑换套餐", "请在验票机输入入场码【{}】", "可用兑换码【{}】",
        "请在收银台出示核销数字【{}】", "影票机取票码【{}】",
    ],
]


def examples():
    rng = random.Random(731)
    for label, templates in enumerate(TEMPLATES):
        for template in templates:
            for _ in range(5):
                digits = "".join(rng.choices("0123456789", k=rng.randint(3, 8)))
                code = rng.choice([digits, rng.choice("ABCDEJKMXY") + digits[:3],
                                   str(rng.randint(1, 9)) + "-" + digits[:4], digits[:4]])
                yield template.format(code), label


def paired_examples():
    """Classify both spans of the same context. Codes are independent of the label."""
    rng = random.Random(7821)
    def code():
        digits = "".join(rng.choices("0123456789", k=8))
        return rng.choice([digits[:rng.randint(3, 8)], rng.choice("ABCDFHJKLSXY") + digits[:3],
                           digits[:1] + "-" + digits[1:5], digits[:1] + "-" + digits[1:2] + "-" + digits[2:6]])
    def phrase(label):
        return rng.choice(TEMPLATES[label]).replace("【{}】", rng.choice(["{}", "：{}", " {}", "\n{}", "#{}"]))
    def pair(left, right, a, b):
        first, second = code(), code()
        sep = rng.choice(["\n", "\n\n", "，", "   ", "。\n"])
        yield (left.format("【" + first + "】") + sep + right.format(second)), a
        yield (left.format(first) + sep + right.format("【" + second + "】")), b
    distractors = ["订单号码 {}", "手机尾号 {}", "物流单号 {}", "前方还有 {} 桌", "等待 {} 分钟",
                   "编号 {}", "流水号 {}", "实付款 {} 元", "货架编号 {}", "剩余 {} 位",
                   "优惠金额 {} 元", "柜机序号 {}", "验证码 {}", "Order {}", "应付 {} 元",
                   "取餐码 {} 已取消", "已使用 券码 {}", "旧件 提货码 {} 已过期", "电话 {}"]
    yield from examples()
    for kind in range(1, 5):
        for i in range(130):
            other = rng.choice(distractors)
            main = phrase(kind)
            if i % 2 == 0:
                yield from pair(main, other, kind, 0)
            else:
                yield from pair(other, main, 0, kind)
        for i in range(48):
            second = rng.choice([1, 2, 3, 4])
            yield from pair(phrase(kind), phrase(second), kind, second)
