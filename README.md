# Yank · 上岛记

把取餐号、排队号、取件码和票券留在 Android 通知栏。Yank 默认在本机识别，首次打开就能选图、手动添加或从快捷面板截屏。无需账号、云端密钥或额外下载。

[下载最新 ARM64 安装包](https://github.com/Bengerthelorf/Yank/releases/latest) · [使用与评估说明](docs/local-model.md) · [构建与校验](docs/building.md)

## 怎么用

- 在「记录」选一张图片，或从相册分享一张图片到 Yank。外部分享会先询问，确认后始终在本机处理。也可以用右上角的加号录入号码或票券。
- 在「设置 → 添加到快捷面板」添加磁贴，或长按桌面图标选择识别。每次截屏都经过系统授权，只取一帧，随后结束投屏。受保护的页面可能无法截取。
- 点记录查看号码、原图和二维码，点复制图标取号。长按可编辑、钉住或移除通知、归档和删除。搜索支持原样匹配，已归档的记录单独查看。
- 在「笔记」保存文字，在「提醒」添加待办、选择时间和提前量。系统可能延后执行后台提醒。没有通知权限时仍可查看已保存的记录。
- 默认隐藏锁屏通知，默认在应用私有目录保留已保存记录的图片。两项都可在「设置 → 隐私与通知」中调整。允许锁屏显示后，Android 16 及以上的部分通知可以申请实时更新。最终的展示位置由系统决定。

## 识别方式

| 能力 | 工作方式 |
| --- | --- |
| 基础识别 | 随包提供中文与拉丁文字 OCR、二维码和条码读取。用本机规则处理明确标注的取餐、快递、排队和券码，以及日期、时间和场次清楚的单程车票、登机牌、电影票。没有明确结果时可转存文字为笔记或手动添加。 |
| 可选的 Qwen 0.5B | 在「设置 → 离线号码模型」手动下载模型和 ONNX Runtime 引擎，共约 293.46 MiB。模型只对图片里现有的号码分类，建议要勾选并保存才会钉住。 |
| 可选的云端识别 | 在「识别方式」中单独确认并配置 HTTPS 服务和密钥。开启后，主动选图或截屏会把图像发给所选服务，可能产生服务费用。下载模型或本机识别失败不会切换到云端。 |

从安装到第一次识别都不自动下载增强包。下载中、暂停或校验失败时，基础识别继续工作。HEIC、AVIF 由 Android 系统解码，遇到设备不支持的图片可改用 PNG 或 JPEG。

「设置 → 离线号码模型」已预填公开仓库 [Sniax/Yank-0.5B-ONNX](https://huggingface.co/Sniax/Yank-0.5B-ONNX)。点「下载」后在非计费网络上拉取，无需登录。升级时若已有校验通过的 0.1.0 模型，只需按提示补下约 13.08 MiB 的引擎。文件格式、校验、微调和局限见[离线模型说明](docs/local-model.md)。

## 开发

Kotlin、Android Views 和 One UI Design 8 / SESL。使用与 PikPak-Droid 相同的导航、主题与控件约定。数据使用 Room、DataStore 和 Android Keystore 支持的加密偏好存储，提醒与模型下载使用 WorkManager。支持 ARM64，最低 Android 8.0，目标 Android 16。测试版包名为 `homes.snaix.app.yank.qa`，与正式版数据隔离。

- [One UI 界面规范](docs/design.md)
- [构建和包检查](docs/building.md)
- [离线模型与评估](docs/local-model.md)
- [可选模型导出工具](tools/local-model/)

参考 [iOS 上岛记](https://apps.apple.com/cn/app/id6754898359) 的取号与快速查看流程。Android 侧使用标准通知和系统的[实时更新](https://developer.android.com/develop/ui/views/notifications/live-update)接口。
