# 构建和检查 Yank

## 准备

使用 JDK 21、Android SDK Platform 37.1、Build Tools 36.0.0 和项目的 Gradle 9.7.1 wrapper。AGP 9.3.2、Kotlin 2.4.10、KSP 2.3.16，版本见[依赖目录](../gradle/libs.versions.toml)。One UI Design 与 SESL 从 GitHub Packages 读取。首次解析依赖需要用环境变量提供 `ONEUI_MAVEN_USER` 和有只读包权限的 `ONEUI_MAVEN_TOKEN`。凭证不要写入源码、命令行参数或 APK。构建不需要 Hugging Face 凭证和模型文件。

在使用外置盘的开发环境中，构建前先核实源码、输出、SDK、JDK、Gradle 和 Kotlin 缓存、依赖下载、用户目录与编译临时目录都在已挂载的外置盘。检查实际路径和设备号，尤其留意符号链接。目标目录可通过 `YANK_BUILD_ROOT` 调整。指定时各模块输出在 `$YANK_BUILD_ROOT/<模块名>`。本机临时目录包括 `TMPDIR` 和 Java 的 `java.io.tmpdir`。使用工作区构建入口或本项目 wrapper。

## 构建与测试

```sh
sh ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
sh ./gradlew :app:assemblePreview :app:assembleRelease :app:lintPreview :app:lintRelease
sh ./gradlew :app:lintVitalPreview :app:lintVitalRelease :app:test
```

最后一条单独运行两个精简版本的致命问题检查和项目已注册的单元测试。当前 `:app:test` 只包含 `:app:testDebugUnitTest`。R8 和资源压缩结果要用下方的编译包检查验证。

依赖已缓存时可加 `--offline`。测试版包名为 `homes.snaix.app.yank.qa`，可用 `YANK_TEST_KEYSTORE` 指定兼容的测试密钥。交付可安装测试版时使用 `preview`，继承正式版的 R8 和资源压缩，禁用调试。`debug` 用于仪器测试和 `run-as`，体积更大。正式版 `homes.snaix.app.yank` 默认未签名。构建不会发布或上传。

在隔离的 ARM64 测试设备上用 `sh ./gradlew :app:connectedDebugAndroidTest` 验证 Room 迁移、通知、路由、OCR 与条码。涉及小模型的测试在本机未安装模型和引擎时会跳过。复核这些测试需在同一测试包中先安装已验证的增强包，按[安装测试说明](local-model.md#不连接公网验证安装)准备四个文件，保留应用数据并确认仪器测试日志包含 `Split=validation render=true`、`Split=confirmation` 和 `On-device scores`。测试只使用合成图片与文字。

## 编译包检查

```sh
out=app/build
if [ -n "${YANK_BUILD_ROOT:-}" ]; then out="$YANK_BUILD_ROOT/app"; fi
bt="$ANDROID_HOME/build-tools/36.0.0"
python3 -B tools/check-apk.py --tools "$bt" --qa "$out/outputs/apk/debug/app-debug.apk"
python3 -B tools/check-apk.py --tools "$bt" --preview "$out/outputs/apk/preview/app-preview.apk"
python3 -B tools/check-apk.py --tools "$bt" --unsigned "$out/outputs/apk/release/app-release-unsigned.apk"
```

[检查工具](../tools/check-apk.py)读取编译后的 Manifest、资源表和重命名后的主题 XML，核对 SESL、包名和版本。逐个检查原生库的 ARM64 架构和 16 KiB 加载段对齐，同时检查 APK 对齐、异常 ZIP 空间、基础 OCR、DEX 中可反射调用的 ML Kit 无参构造方法和 JNI 桥。精简包上限为 20,000,000 字节。所有版本均排除可选权重、完整 ONNX Runtime 引擎和额外 HEIC、AVIF 解码库。两种测试包还需通过签名验证。对已签名的正式包必须省略 `--unsigned`，另对照发行证书和版本连续性。

用最终的 `preview` 安装包在无应用数据、断网的模拟器实测。验证选图或分享能将「取餐码 A356」保存并钉住，只有模糊上下文的 X354 不自动入库。开启非计费网络并完成下载后，再断网使用相同图片，确认模型建议默认未勾选。另在保留旧版模型的模拟器上覆盖安装，检查下载仅补充推理引擎。

- 改版本时同步更新两个 `oneui_theme_meta.xml`，保留 [R8 资源保留规则](../app/src/main/res/raw/yank_theme_keep.xml)。
- 模型独立分发。[项目配置](../gradle.properties)默认预填 `Sniax/Yank-0.5B-ONNX`。可用 `-PyankModelRepo=owner/repo@完整提交号` 指定其他公开仓库，或用 `-PyankModelRepo=` 构建不预填仓库的版本。预填不会自动下载。可执行引擎始终绑定 APK 内的固定版本、地址和两个校验值，不跟随模型仓库设置。更新 ORT 时须同步核对 AAR、JNI、压缩包和解压产物。文件与版本检查见[离线模型说明](local-model.md)。
- 交付时核对[交互验收](design.md)、测试结果和签名。调试签名、未签名正式包、模拟器通知不代表已通过正式发布和三星实机验证。

## 核验正式安装包

在同一目录中放入 GitHub Release 的 APK 和 `SHA256SUMS.txt`，在安装前执行以下命令。首个正式版本 0.1.2 的签名证书 SHA-256 为 `9b366fcbdad45004a02879ec8e57229a8065804baa626ad42e3519d6e3790962`。后续版本需核对签名连续性。正式版与测试版的包名、签名和数据目录相互独立。

```sh
shasum -a 256 -c SHA256SUMS.txt
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --verbose --print-certs Yank-0.1.2-arm64-v8a.apk
```
