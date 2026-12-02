# Kilo

记饮食、训练和体重的 Android 健身 App。拍张照或说一句话，AI 帮你记饮食；训练有完整的渐进超负荷；体重可以直接从小米 S400 体脂秤读取。没有账号，所有记录只存在你的手机上。

*Kilo is an Android fitness app for diet, training and weight. Log meals from a photo or a sentence with
the AI model of your choice, train with progressive overload, and read a Xiaomi S400 scale over Bluetooth.
No account; everything stays on the phone. The app has a Chinese and an English interface.*

官网：<https://kilo.4l4.dev>

## 功能

- **饮食**：拍照或输入文字，AI 识别出食物和份量，确认后记入；1,088 种带图片的常见食物，可以按分类浏览、搜索，支持多种份量；饮水记录。
- **AI 助手**：在对话里记饮食、饮水、体重和训练，每条都先出确认卡片，记错了可以撤销；也可以问某天吃了多少、体重趋势怎么样。
- **训练**：5,600 多个动作；训练计划、渐进超负荷、RIR/RPE、超级组、递减组、金字塔组；1RM 估算和进步图表；可以导入 openGym 的备份。
- **身体**：体重趋势和体成分；小米 S400 蓝牙直连、openScale、Health Connect。
- **其他**：今日热量预算、提醒、桌面小组件、导出与恢复、中文 / English、kg / lb、千卡 / 千焦。

## 下载

在 [Releases](https://github.com/4l4nz/kilo/releases) 下载最新的 APK，需要 Android 9 或以上。新版本直接覆盖安装，记录会保留。

## AI 模型

Kilo 不自带模型服务，需要填你自己的 API Key。内置的预设有 Google Gemini、Anthropic Claude、OpenAI、DeepSeek、通义千问、豆包、智谱、Kimi、硅基流动、OpenRouter 和 xAI，其他 OpenAI 兼容接口也可以自定义。

Key 加密保存在手机上（Android Keystore），请求从手机直接发给你选的服务商。

## 隐私

- 没有账号，也没有 Kilo 自己的服务器。所有记录存在手机本地的数据库里。
- 只有你配置的 AI 服务商会收到你发给 AI 的文字和照片。
- Health Connect 和 openScale 只读取，不写回。

## 构建

```bash
./gradlew :androidApp:assembleDebug        # APK 在 androidApp/build/outputs/apk/debug/
./gradlew :androidApp:installDebug         # 安装到连着的手机（需要打开 USB 调试）
./gradlew :shared:testDebugUnitTest        # 单元测试
```

在 `local.properties` 里用 `sdk.dir` 指向 Android SDK。正式发布的 APK 由 `scripts/beta.sh build` 签名，签名密钥不在仓库里，见 [docs/release-signing.md](docs/release-signing.md)。

```
shared/       Kotlin Multiplatform 模块（目前只有 Android，iOS 之后加）
  commonMain/   domain（能量计算、训练、体重秤）、data（Room、仓库）、ai（模型客户端）、ui（Compose）
  androidMain/  Room、Keystore 密钥存储、蓝牙、Health Connect、openScale、通知和小组件
androidApp/   Android 外壳（Application、MainActivity、图标）
food-lib/     食物库的数据、来源和构建脚本
docs/         产品文档和开发记录
```

## 许可证

Kilo 以 [GNU AGPL v3.0 或更新版本](LICENSE) 发布。其中的训练逻辑和动作库来自 [openGym](https://github.com/DuarteSantos8/openGym)（AGPL-3.0），S400 体脂算法来自 [openScale](https://github.com/oliexdev/openScale)（GPL-3.0）。所有第三方代码、数据和素材的来源见 [NOTICE.md](NOTICE.md)。

许可证不包括 Kilo 的名称和图标：分发修改版时请换成你自己的。
