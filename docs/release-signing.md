# 正式签名

从 0.2.0 beta.5 起，测试版用 Kilo 自己的正式密钥签名。beta.4 及更早的版本用的是这台 Mac 的调试密钥。

| 东西 | 位置 | 进仓库吗 |
|---|---|---|
| 正式密钥 | `~/.kilo/release.jks`，别名 `kilo` | 不进，备份在 1Password |
| 密钥密码 | macOS 钥匙串，服务名 `kilo-release-keystore` | 不进，备份在 1Password |
| 签名历史 | [`signing/kilo.lineage`](../signing/kilo.lineage) | 进。里面只有证书，以及调试密钥对正式证书的签名，没有私钥 |
| 调试密钥 | `~/.android/debug.keystore` | 不进 |

旧版的调试证书 SHA-256 是 `8a3372d8e5ba9a8f2aaab51375cc32165328d14563ce7f4a2f3ef7f6e6e28018`。

## 为什么测试者不用卸载重装

Android 9 起，APK 签名方案 v3 支持更换签名密钥：新 APK 带一份签名历史，里面由旧密钥给新密钥背书。手机上装的是旧密钥签的 Kilo 时，系统看到背书就把新 APK 当作正常更新，数据保留。

Kilo 的最低系统版本正好是 Android 9（minSdk 28），所以所有能装 Kilo 的手机都支持。

- 测试者直接下载 beta.5 覆盖安装即可。
- 新 APK 只签 v3，不签 v1/v2。v1/v2 必须用签名历史里最老的密钥签，只签 v3 以后打包就不再需要调试密钥。

### 调试构建

签名历史给调试密钥保留了「回退」能力，所以 debug 构建仍能覆盖安装在已经装了正式版的测试机上，数据保留。

公测前要收回这个能力。不收回的话，拿到这台 Mac 调试密钥的人也能签出能覆盖安装 Kilo 的包。

```bash
apksigner lineage --in signing/kilo.lineage --out signing/kilo.lineage \
    --signer --ks ~/.android/debug.keystore --ks-pass pass:android --ks-key-alias androiddebugkey --set-rollback false
```

- 收回时要用到调试密钥，所以在那之前别删 `~/.android/debug.keystore`。
- 收回之后 debug 构建就装不到正式版上了，届时给 debug 构建加 `applicationIdSuffix`，和正式版并存。

## 第一次设置

只做一次：

```bash
scripts/beta.sh init-key
```

它会：

1. 让你输入两次密码。
2. 生成 `~/.kilo/release.jks`（RSA 4096，有效期 100 年）。
3. 把密码存进钥匙串。
4. 用调试密钥和正式密钥写出 `signing/kilo.lineage`。

做完立刻把 `release.jks` 和密码一起存进 1Password。

**密钥丢了，或者重新生成了，已经装 Kilo 的人都只能卸载重装。** 脚本发现已有密钥或签名历史时会拒绝运行。

## 打测试版

```bash
scripts/beta.sh build
```

产物在 `androidApp/build/outputs/apk/beta/kilo-<版本>.apk`。

- 单独运行 `./gradlew :androidApp:assembleBeta` 得到的是未签名包，装不上。签名由脚本用 `apksigner` 完成，因为 AGP 不支持签名历史。
- 密码从钥匙串读取；设置了环境变量 `KILO_KS_PASS` 时用环境变量。
- 每个测试版都要在 [androidApp/build.gradle.kts](../androidApp/build.gradle.kts) 里递增 `versionCode` 和 `versionNameSuffix`。

## 压缩

release 和 beta 构建开了 R8 和资源压缩：

- 只压缩和优化，不混淆（`-dontobfuscate`）。代码是开源的，混淆没有意义，还会让测试者反馈里的崩溃堆栈没法读。
- 只打包 ARM 的原生库（arm64-v8a、armeabi-v7a）。x86 只用于模拟器，模拟器用 debug 构建。
- R8 规则在 [androidApp/proguard-rules.pro](../androidApp/proguard-rules.pro)。依赖库自带的规则会自动生效。
