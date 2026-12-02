# Kilo App Icon 资产包（A 系列）

当前 App 默认桌面图标已切换为 **A5（荧光绿底 × 墨黑切缝 K）**，直接生效于 `androidApp/src/main/res/`。本目录保留完整 A 系列矢量源文件与 Android VectorDrawable 资源，供后续支持「应用内切换图标」、iOS 端以及官网（`kilo.4l4.dev`）复用。

## 版本清单

| 代号 | 定位 | 视觉说明 | SVG 源文件 | Android Adaptive 前景 / 背景 |
| :--- | :--- | :--- | :--- | :--- |
| **A5** | **默认主图标** | 荧光绿渐变底（`#D7FF4F → #B5E520`）+ 墨黑 45° 空气切缝三段 K | `svg/kilo-a5-lime.svg` | 已启用：`androidApp/src/main/res/drawable/ic_launcher_{foreground,background,monochrome}.xml` |
| **A2** | **深色备选（推荐）** | 墨黑微光底（`#232730 → #101216`）+ 米白立柱 + 荧光绿 45° 切缝双翼 | `svg/kilo-a2-dark.svg` | `android/ic_launcher_a2_dark_foreground.xml` + `android/ic_launcher_dark_background.xml` |
| **A1** | 深色备选（极简锻造） | 墨黑微光底 + 连续折角荧光绿双翼与渐变折痕 | `svg/kilo-a1-forged.svg` | `android/ic_launcher_a1_forged_foreground.xml` + `android/ic_launcher_dark_background.xml` |
| **A3** | 深色备选（仪表能量环） | 墨黑微光底 + 今日页同源热量/燃脂外环 + 切角 K | `svg/kilo-a3-dial.svg` | `android/ic_launcher_a3_dial_foreground.xml` + `android/ic_launcher_dark_background.xml` |
| **A4** | 深色备选（AI 星芒） | 墨黑微光底 + 切角 K + 右侧凹槽嵌入 AI 四角星 | `svg/kilo-a4-spark.svg` | `android/ic_launcher_a4_spark_foreground.xml` + `android/ic_launcher_dark_background.xml` |
| **Mono** | Android 13+ 单色层 | 纯单色 45° 三段 K（A5 / A2 可直接共用） | `svg/kilo-monochrome.svg` | 已启用：`androidApp/src/main/res/drawable/ic_launcher_monochrome.xml` |

## 安全区与规范

- 所有 Android VectorDrawable 均基于 `108×108dp` Adaptive Icon 视口，前景居中缩放至安全圆（直径 `66dp`）内，在圆形（Pixel）、圆角矩形（ColorOS / iOS）与单色主题裁切下均不切边。
- `svg/*.svg` 使用 `viewBox="18 18 72 72"`（对应真实可见桌面裁切区，`1024×1024` 标称尺寸），可直接转 PNG 用于 iOS AppIcon 或官网 favicon。

## 后续接入「用户自选切换图标」的参考说明（给开发 agent）

1. 将所需备选 XML（如 `android/ic_launcher_a2_dark_foreground.xml`、`android/ic_launcher_dark_background.xml`）复制到 `androidApp/src/main/res/drawable/`，并在 `mipmap-anydpi-v26/` 新增对应的 `ic_launcher_<variant>.xml`（`monochrome` 可直接复用 `@drawable/ic_launcher_monochrome`）。
2. 在 `androidApp/src/main/AndroidManifest.xml` 中保持 `MainActivity` 始终 `enabled="true"`（移除其 `LAUNCHER` filter），为各图标声明 `<activity-alias android:targetActivity=".MainActivity">`（默认仅 A5 对应 alias 为 `enabled="true"`）。
3. 切换时注意 `androidApp/build.gradle.kts` 中 `applicationId = "app.kilo"` 与 `namespace = "app.kilo.android"` 不同，`ComponentName` 需构造为 `ComponentName(context.packageName, "app.kilo.android.<AliasName>")`；建议先启用新 alias 再禁用旧 alias，并在 `MainActivity.onStop()` 配合 `PackageManager.DONT_KILL_APP` 提交，避免前台切换时闪退。
