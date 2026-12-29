# 离线号码模型

## 安装与使用

Yank 的独立 ARM64 安装包包含[基础文字识别](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)、ZXing、号码和票券规则。断网且从未下载增强包时，可以选图、分享或截屏，识别明确号码并存入记录、钉住通知。上下文不足时可把识别到的文字存为笔记。基础流程不启动 ONNX，也不会因增强包缺失自动改用云端。

APK 只保留小模型所需的 Kotlin 分词代码、Java 接口和 `libonnxruntime4j_jni.so` 桥接库。Qwen 权重、分词表和 ONNX Runtime 1.32.0 的 `libonnxruntime.so` 独立分发。应用安装、首次运行、识别失败和升级都不会主动拉取这些文件。HEIC、AVIF 用系统解码，设备不支持时可改用 PNG 或 JPEG。

1. 打开「设置 → 离线号码模型」。默认预填 [Sniax/Yank-0.5B-ONNX](https://huggingface.co/Sniax/Yank-0.5B-ONNX)。模型下载器接受 `owner/repo` 或 `https://huggingface.co/owner/repo`，默认读取 `main`。要固定本版模型，填写 `Sniax/Yank-0.5B-ONNX@15e60f0c0e436adfed0ae5e7755ddf732bd0aea3`。引擎始终使用 APK 固定的来源。已有 0.1.0 版三个完整模型文件时，确认后仅补充约 13.08 MiB 的引擎。
2. 按「下载」后，WorkManager 等待非计费网络和足够可用空间。可暂停、续传、校验和重试。中断时基础识别保持可用。下载请求无需登录，不附带云端服务密钥、截图或识别内容。仓库和版本的约定参考 [Hugging Face Hub 文件下载](https://huggingface.co/docs/huggingface_hub/en/package_reference/file_download)。
3. 安装完成后，「本机小模型辅助」默认开启，可单独关闭。选图或分享图片时，模型补充可能遗漏的号码。快捷截屏已找到明确标签、条码或票券时跳过模型。仅有模型候选时，通知提示用户在 2 分钟内打开核对。建议默认未勾选，只有手动选择并保存才会写入。
4. 设置中可以确认移除模型、引擎和下载中的文件。已保存的记录不受影响。云端识别是另一项独立设置，开启后主动选图和截屏会走所选服务。外部图片分享始终只在本机识别。

## 分发约定

[公开仓库](https://huggingface.co/Sniax/Yank-0.5B-ONNX/tree/15e60f0c0e436adfed0ae5e7755ddf732bd0aea3)在 [v1 模型文件](https://huggingface.co/Sniax/Yank-0.5B-ONNX/tree/f1dc79fe1f4fe47c5a60b648cebff2d6f7fb5ba5)基础上加入 [ARM64 引擎、许可和第三方声明](https://huggingface.co/Sniax/Yank-0.5B-ONNX/tree/15e60f0c0e436adfed0ae5e7755ddf732bd0aea3/runtime/1.32.0)。三个模型文件的 SHA-256 保持不变。Android 项目、实验目录、训练适配器和 APK 均未上传。原版 Qwen 仓库的文件布局和权重与此导出不同。

| 仓库相对路径 | 字节 | 用途 |
| --- | ---: | --- |
| `yank/merges.bin` | 2,423,492 | 字节对编码、固定前后缀 |
| `yank/embeddings.bin` | 85,084,160 | 四位输入词向量及缩放参数 |
| `yank/selector.onnx` | 206,498,678 | 四位 Transformer、LoRA、五分类输出和固定指令缓存 |
| `runtime/1.32.0/arm64-v8a/libonnxruntime.so.gz` | 13,713,465 | ONNX Runtime 引擎，解压后 36,307,784 字节 |
| **完整下载** | **307,719,795** | **约 293.46 MiB** |
| **安装后** | **330,314,114** | **约 315.01 MiB，不计文件系统开销** |

[下载器](../app/src/main/java/homes/snaix/app/yank/domain/model/HuggingFaceSource.kt)只跟随 Hugging Face 相关 HTTPS 主机的有限次重定向，检查长度和分段范围。服务端忽略 Range 返回完整文件时从头写入。已校验的其他文件可继续复用。模型保存在应用私有的 `noBackupFilesDir/recognition/`。暂存目录以 `.partial` 结尾。

[客户端清单](../app/src/main/java/homes/snaix/app/yank/domain/model/ModelPack.kt)固定了三个模型文件的长度和 SHA-256。[引擎加载器](../app/src/main/java/homes/snaix/app/yank/domain/model/OnnxEngine.kt)另外固定引擎的提交号、路径、压缩前后长度和 SHA-256。可编辑仓库和构建参数 `-PyankModelRepo=owner/repo@提交号` 只影响三个模型文件。更换权重、格式或引擎需要更新客户端校验信息并重新构建。

引擎安装时先验证压缩包，限定解压长度，在写入内容前将私有临时文件设为只读，解压后再次核验。全部文件通过校验才原子切换到 `qwen-0.5b-v1`。新进程首次使用前重新校验，按绝对路径加载引擎，再启动 JNI。安装期间需要临时容纳压缩包和解压文件。此实现用于独立分发，参考 [Android 动态代码加载风险与防护](https://developer.android.com/privacy-and-security/risks/dynamic-code-loading)和 [Android 14 只读文件要求](https://developer.android.com/about/versions/14/behavior-changes-14#safer-dynamic-code-loading)。

## 为什么用分类模型

[Qwen2.5-0.5B-Instruct](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct)总计约 4.9 亿参数，去掉嵌入层约 3.6 亿。Yank 从 OCR 文本中取出最多三个待判断号码，给出前后各最多 54 个字符的上下文。每次只判断一个已存在的号码属于无关、取餐、快递、排队或券码。模型不能补写 OCR 漏掉的数字。条件明确的标签规则优先。过滤订单、价格、常见验证码、过期状态与屏幕上正在叫的其他号码。非无关类别分数达到 0.90 才进入核对页，分数未作概率校准。

模型基于 [MLX 四位版本](https://huggingface.co/mlx-community/Qwen2.5-0.5B-Instruct-4bit/tree/a5339a4131f135d0fdc6a5c8b5bbed2753bbe0f3)。只在最后 6 层的 query 和 value 投影上训练 rank 8、scale 4 的 LoRA，共更新 135,168 个参数。AdamW 学习率 0.0001，批量 4，2 轮共 892 步，模型和抽样种子 930。最终适配器训练用 1,784 条合成候选标注，含 640 条无关号码。这个数字统计的是候选，部分来自同一段文字。没有用个人截图或用户操作训练。

[Android 端实现](../app/src/main/java/homes/snaix/app/yank/domain/local/QwenCodeModel.kt)按需映射文件，CPU 双线程处理，同一张图片共用一个会话，处理结束关闭。导出图只缓存固定指令的 61 个 token，不缓存上一次识别的用户内容。模型加载失败时继续保留基础结果。

## 评估结果与边界

按整张图的 **号码和类别集合完全相同** 计一次正确，漏掉或多出一个号码都算该图错误。TP、FP 和 FN 另按号码与类别对计数。含建议指将所有达到门槛的建议并入候选集合，未模拟用户审核，也不代表最终保存的准确率。

| 阶段 | 输入 | 仅规则整张正确 | 规则加建议整张正确 | 仅规则 TP / FP / FN | 加建议 TP / FP / FN |
| --- | --- | ---: | ---: | ---: | ---: |
| 开发选型，早期规则 | 48 条文本 | 27 | 36 | 31 / 7 / 14 | 41 / 8 / 4 |
| 首次复验，早期规则 | 40 条文本 | 20 | 27 | 24 / 8 / 12 | 31 / 8 / 5 |
| 增加状态过滤后的回归 | 同 40 条文本 | 28 | 35 | 24 / 0 / 12 | 31 / 0 / 5 |
| 首次整图检查 | 24 张合成图 | 11 | 14 | 12 / 1 / 12 | 16 / 2 / 8 |
| 修复后回归 | 同 24 张合成图 | 14 | 18 | 14 / 0 / 10 | 18 / 0 / 6 |
| 冻结后新增验证 | **32 张合成图** | **21** | **25** | **16 / 0 / 11** | **20 / 0 / 7** |

开发表中独立使用未经微调的五分类输出只答对 5/48，首轮 360 条模板标注的 LoRA 为 16/48，1,784 条配对训练后为 31/48。配对版在最初 40 条复验文本上单独使用仍有 19 个误报，只答对 21/40。这也是保留明确标签优先、候选过滤和人工确认的原因。

首次整图检查发现 OCR 把「已取消」读作「己取消」，模型也会把当前叫到的号码当作用户本人的号码。修复时加入字形和上下文过滤。40 条复验文本和 24 张合成图都已用于改进代码，同批重测属于回归结果。

最后 [32 张合成图的输入](../app/src/test/resources/validation.jsonl)在规则、模型和 0.90 门槛固定后另行编写。每组 8 张，分别为明确标签、上下文、无目标和混合号码，合计 27 个目标。按规则与加建议的顺序，四组整图命中分别为 7 → 7、0 → 2、8 → 8、6 → 8。Android 16 ARM64 模拟器用 Canvas 生成深浅底图片，实际运行 ML Kit 和下载版 ONNX 模型。测试按选图时的候选策略执行。快捷截屏在已找到明确号码时直接处理，不继续查找补充号码。

- 「东区箱柜已收到您的包裹 / 开柜请按875291」由模型补出快递码 875291。
- 「外带订单18061 / 取餐码J532 / 甜品另报S376 领取」规则取出 J532，模型补出 S376，订单号没有入选。
- 「咖啡可以取了 / 到吧台说2725 就好」仍然漏掉 2725。另一张图中「取茶号 T23」被 OCR 读成「E)AST23」，两种方案都没有取到正确号码。

全部训练与评估只使用合成样本。最后一批只有 8 张无目标图，不能据此推断线上误报率。不同字号、压缩、应用排版和语言都可能改变结果。这里没有测试真实个人订单、验证码或商户扫码成功率。

### 导出一致性与开销

在 40 条复验文本派生的 62 个候选上，桌面 ONNX 与 MLX 的最大分数类别 62/62 一致。相同导出图在 Android ARM64 模拟器上 62/62 的分词与分类一致，最大分数绝对差约 0.000016。开发期间对相同图的单次模拟器测试中，固定前缀缓存将单候选处理的中位数从约 1.04 秒降到 0.79 秒，P95 约 1.50 秒。该轮会话创建约 6.29 秒，未计 OCR、下载、首次文件校验和 UI。会话内连续运行候选的耗时不能当作用户选图到出结果的延迟，也没有代表三星真机速度。

[完整安装测试](../app/src/androidTest/java/homes/snaix/app/yank/domain/model/HubInstallTest.kt)通过本地文件模拟服务器响应。在累计 4,520,644 字节时中断，半包不可用。重启安装器后跳过已验证的分词表，从词向量第 2,097,152 字节续传，完成后核验全包并实际推理。此项测试不连接公网。

## 复验和重新导出

Android 应用无 Python 依赖。以下是开发机上的离线实验步骤，适用 Apple Silicon。实验环境使用 Python 3.13、MLX 0.33.0、mlx-lm 0.32.2、Transformers 5.27.1、NumPy 2.6.0、ONNX 1.24.0、ONNX Runtime 1.32.0 和 safetensors 0.8.0。先准备上文固定版本的本地 MLX 检查点，并完成[本机构建检查](building.md)。训练、导出和校验使用已核实的外置盘目录，以下路径变量由调用方设置。

- `WEIGHTS` 指向含模型、分词器和配置的 MLX 目录。
- `RUN` 指向新实验的空目录。输出均使用新文件名，避免覆盖已验证的导出。
- `APP_OUT` 指向 Gradle 的 app 模块输出目录。先运行 `:app:testDebugUnitTest` 生成 `SelectionBenchmarkTest` 的 JUnit XML。这个 XML 只包含合成用例。早期结果见本地留存日志，重跑时规则来自当前代码。
- `AAR` 指向 [ONNX Runtime Android 1.32.0 的 AAR](https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.32.0/onnxruntime-android-1.32.0.aar)，`ORT_NOTICES` 指向[同版本的第三方声明](https://raw.githubusercontent.com/microsoft/onnxruntime/v1.32.0/ThirdPartyNotices.txt)。[引擎打包工具](../tools/local-model/package_runtime.py)离线验证这两个输入、MIT 许可和解压前后摘要。本次使用 CPython 3.13.18 和 zlib 1.2.12，其他压缩库版本可能改变 gzip 字节。

```sh
tools=tools/local-model
xml="$APP_OUT/test-results/testDebugUnitTest/TEST-homes.snaix.app.yank.domain.local.SelectionBenchmarkTest.xml"
export HF_HUB_OFFLINE=1 HF_HUB_DISABLE_TELEMETRY=1
python3 -B "$tools/probe.py" "$WEIGHTS" "$xml" "$RUN/selection.jsonl" --paired --train "$RUN/adapter.safetensors"
python3 -B "$tools/probe.py" "$WEIGHTS" "$xml" "$RUN/confirm.jsonl" --split confirmation --adapter "$RUN/adapter.safetensors"
python3 -B "$tools/export.py" "$WEIGHTS" "$RUN/adapter.safetensors" "$RUN/base"
python3 -B "$tools/cache_prompt.py" "$RUN/base" "$RUN/cached"
python3 -B "$tools/verify.py" "$WEIGHTS" "$RUN/cached" "$RUN/confirm.jsonl" "$RUN/android-tokens.jsonl"
python3 -B "$tools/package_hub.py" "$RUN/cached" "$RUN/huggingface"
python3 -B "$tools/package_runtime.py" "$AAR" "$ORT_NOTICES" "$RUN/huggingface"
(cd "$RUN/huggingface" && shasum -a 256 -c SHA256SUMS)
```

若只想复现导出，可复用留存的 `artifacts/experiments/qwen-yank-pairs.safetensors`，跳过训练。重新训练或变更运行库可能产生不同的权重和二进制。在审核新结果和更新客户端版本前，[打包脚本](../tools/local-model/package_hub.py)拒绝与当前清单不一致的文件。上述命令不上传任何内容。

### 不连接公网验证安装

在一台只含合成数据的 ARM64 模拟器上安装 debug APK 和对应的 androidTest APK。下面的命令只在所指定的 QA 模拟器内准备四个文件作为 HTTP 响应数据。测试把下载结果写到自己的临时目录，不改动已安装的增强包。准备好输入后再运行这项测试，否则测试会跳过。

```sh
qa=homes.snaix.app.yank.qa
adb -s "$QA_EMULATOR" shell run-as "$qa" mkdir -p cache/hub-fixture
for file in merges.bin embeddings.bin selector.onnx; do
    adb -s "$QA_EMULATOR" shell -T "run-as $qa sh -c 'cat > cache/hub-fixture/$file'" < "artifacts/huggingface/yank/$file"
done
adb -s "$QA_EMULATOR" shell -T "run-as $qa sh -c 'cat > cache/hub-fixture/libonnxruntime.so.gz'" < artifacts/huggingface/runtime/1.32.0/arm64-v8a/libonnxruntime.so.gz
adb -s "$QA_EMULATOR" shell am instrument -w -e class homes.snaix.app.yank.domain.model.HubInstallTest "$qa.test/androidx.test.runner.AndroidJUnitRunner"
```

### 公开仓库验证

0.1.2 在没有安装历史的 Android 16 ARM64 模拟器上断网安装精简测试包。分享带标签的「取餐码 A356」后，记录与通知均出现。分享「取饮品请看电子屏，号码是 X354」仅提示可转存笔记。用户点击下载，接入非计费网络装好增强包后再次断网，同一张图出现取餐建议 X354，默认不选择。另用已装 0.1.0 模型的同包名、同签名测试版覆盖升级，补充引擎后原有分词表、向量和 ONNX 图的文件编号、修改时间和摘要均未改变。带增强包复测的 29 项 Android 测试全部通过，32 张合成图的整图结果仍为 21 张和 25 张。

本次加入的 4 个引擎文件已匿名回读，压缩包从第 8,388,608 字节续传，收到 HTTP 206。拼接后和解压后的 SHA-256 均与 APK 内的清单一致。另在空目录从原始 AAR 重新打包，`runtime/` 下四个文件与发布文件逐字节一致。

最初的 0.1.0 版本在开发机上匿名下载了当时公开仓库的全部 8 个文件，逐个与本地原件比对 SHA-256，全部一致。对 `yank/embeddings.bin` 在第 2,097,152 字节处断开后按客户端的规则跟随 HTTPS 重定向，收到 HTTP 206 和 `Content-Range: bytes 2097152-85084159/85084160`，拼接后的文件与客户端清单一致。

0.1.0 版在新建的 Android 16 ARM64 模拟器上通过设置页从公开仓库下载，分别在 29% 和 56% 暂停。第二次恢复时，`selector.onnx` 从 79,160,291 字节继续增长。安装后在应用目录里核验三个文件的 SHA-256，再关闭该模拟器的 Wi-Fi 和移动数据，确认无默认网络。断网复测中 27 项 Android 测试全部通过，32 张合成图的整图命中仍为基础识别 21 张、含建议 25 张。没有用真实订单进行评估。
