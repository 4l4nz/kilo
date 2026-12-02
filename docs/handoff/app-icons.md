# 交接：Kilo 新 Logo 资产与「应用内切换图标」接入说明

> 给 Kilo 开发 agent 的简明交接文档。当前默认启动图标（A5）已最小化替换完成，本文档说明现状、资产位置，以及后续接入「用户自选切换图标」时的实现要点与避坑项。

---

## 1. 当前已完成（无需重做）

已将 Android 默认桌面图标由旧版细线 `K` 替换为 **A5（荧光绿渐变底 × 墨黑 45° 空气切缝 K）**，且仅修改图标资源文件，未改动任何 Kotlin 代码、`AndroidManifest.xml`、Gradle 配置或 `shared/` 模块：

| 状态 | 路径 | 说明 |
| :--- | :--- | :--- |
| 已修改 | `androidApp/src/main/res/drawable/ic_launcher_foreground.xml` | A5 前景（墨黑 45° 空气切缝三段 K，已按 `0.82` 缩放落在 Adaptive `66dp` 安全圆内） |
| 已新增 | `androidApp/src/main/res/drawable/ic_launcher_background.xml` | A5 荧光绿渐变底（`#D7FF4F → #B5E520`） |
| 已新增 | `androidApp/src/main/res/drawable/ic_launcher_monochrome.xml` | Android 13+ 主题单色层（实心三段 K，A5 与 A2 可共用） |
| 已修改 | `androidApp/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` | 指向上述三层 drawable |
| 已修改 | `androidApp/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml` | 同上 |

- 已通过 `./gradlew :androidApp:assembleDebug` 编译打包验证。
- `androidApp/src/main/res/values/colors.xml` 中的 `kilo_launcher_background` 与通知栏小图标 `shared/src/androidMain/res/drawable/ic_stat_kilo.xml` 均保持原样未动。

---

## 2. 预留的 A 系列图标资产

位于 `docs/brand/icons/`（不在任何 Gradle source set 中，不影响构建），详细说明见 `docs/brand/icons/README.md`：

- **Android 即插即用 VectorDrawable**（`docs/brand/icons/android/`）：
  - `ic_launcher_dark_background.xml` — 深炭墨黑径向微光底（`#232730 → #101216`，供 A1/A2/A3/A4 共用）
  - `ic_launcher_a2_dark_foreground.xml` — **A2 深色切缝 K（首选深色图标）**
  - `ic_launcher_a1_forged_foreground.xml` — A1 深色锻造 K
  - `ic_launcher_a3_dial_foreground.xml` — A3 仪表能量环 K（已按 `0.95` 缩放落在安全圆内）
  - `ic_launcher_a4_spark_foreground.xml` — A4 星芒嵌入式 K
- **通用矢量源文件**（`docs/brand/icons/svg/`，`viewBox="18 18 72 72"` / `1024×1024`，供 iOS、官网 `kilo.4l4.dev` 或应用内预览复用）：
  - `kilo-a5-lime.svg`、`kilo-a2-dark.svg`、`kilo-a1-forged.svg`、`kilo-a3-dial.svg`、`kilo-a4-spark.svg`、`kilo-monochrome.svg`

---

## 3. 后续实现「用户自选切换图标」的建议方案

目标：默认 **A5（荧光绿）**，至少提供 **A2（墨黑）** 供用户在「我的」设置页切换，按需可扩展接入 A1 / A3 / A4。

### 3.1 资源接入
1. 将需要开放的备选 XML 从 `docs/brand/icons/android/` 复制到 `androidApp/src/main/res/drawable/`。
2. 在 `androidApp/src/main/res/mipmap-anydpi-v26/` 为每个备选图标新增 `ic_launcher_<variant>.xml` 和 `ic_launcher_<variant>_round.xml`（`<monochrome>` 复用 `@drawable/ic_launcher_monochrome`；A1/A3/A4 若需要各自单色层可按对应 SVG 路径生成）。

### 3.2 Manifest 与 `<activity-alias>`
- 在 `androidApp/src/main/AndroidManifest.xml` 中：
  - 保留 `.MainActivity` 始终 `android:enabled="true"`，**移除其身上的 `MAIN/LAUNCHER` intent-filter**（切勿把真实 Activity 本身作为可禁用项，否则会破坏任务栈与显式跳转）。
  - 为每个图标声明 `<activity-alias android:targetActivity=".MainActivity" android:exported="true">`，仅默认入口（如 `.LauncherLime` → A5）设 `android:enabled="true"`，其余（如 `.LauncherDark` → A2）设 `android:enabled="false"`。
  - `<application android:icon>` 继续保留 `@mipmap/ic_launcher`（A5），作为系统设置与应用信息的默认图标。

### 3.3 关键避坑点
1. **`applicationId` 与 `namespace` 不同**：`androidApp/build.gradle.kts` 中 `applicationId = "app.kilo"`，而 `namespace = "app.kilo.android"`。构造 `ComponentName` 时必须使用：
   ```kotlin
   ComponentName(context.packageName, "app.kilo.android.LauncherLime")
   ```
   不能写成 `"${context.packageName}.LauncherLime"`，否则找不到组件。建议由 `KiloApplication` 传入 alias 类名到 `androidPlatformModule`，避免 `shared` 耦合 `androidApp`。
2. **防切换瞬间闪退 / 杀进程**：
   - 切换顺序必须是**先 `ENABLE` 新 alias，再 `DISABLE` 旧 alias**，避免任意时刻无有效 `LAUNCHER`。
   - 建议点击切换时先更新内存态/UI，推迟到 `MainActivity.onStop()`（用户按 Home 回到桌面时）再调用 `setComponentEnabledSetting(..., PackageManager.DONT_KILL_APP)`，彻底避免前台切换时被系统（尤其是 ColorOS）杀进程。
3. **单一事实源**：直接从 `PackageManager.getComponentEnabledSetting(...)` 读取当前生效图标，**不要**把图标状态存进 Room `SettingDao`，避免「清除所有数据」后数据库与桌面图标状态不一致。
4. **现有唤起点兼容性**：已排查全仓，`AndroidWorkoutNotifier.kt`、`AndroidReminders.kt`、`TodayWidget.kt` 均通过 `packageManager.getLaunchIntentForPackage(packageName)` 动态查入口，无硬编码 `MainActivity`，无需修改。
5. **首次覆盖升级预期**：旧版桌面快捷方式绑定的是 `.MainActivity`，切到双 alias 后首次覆盖安装时，部分 ROM 桌面旧快捷方式可能会消失一次，从抽屉重新拖出后即可稳定切换。

### 3.4 UI 与 KMP 架构建议
- 沿用项目现有 `Reminders` / `SystemActions` 模式：在 `shared/src/commonMain` 定义 `AppIconStyle` 枚举与 `AppIconController` 接口，在 `shared/src/androidMain` 实现并通过 `AndroidModule.kt` 注入 Koin。
- 在 `SettingsScreen.kt` 新增「外观 → 应用图标」入口，弹窗内用 Compose 绘制或展示 A5 / A2 缩略预览卡片，并注明「返回桌面后图标将更新」。
- 不建议自动跟随系统深色模式频繁切换 alias（容易导致桌面图标位置重置或反复刷新缓存）。

---

## 4. 验收检查项

- [ ] `./gradlew :androidApp:assembleDebug` 与 `./gradlew :shared:testDebugUnitTest` 通过
- [ ] 真机（ColorOS / 原生 Android）从 A5 切到 A2 再切回 A5：App 不闪退，返回桌面后图标正确刷新
- [ ] 切换图标后，训练常驻通知、每日提醒通知、桌面小组件点击均可正常唤起对应页面
- [ ] 「清除所有数据」后，设置页显示的当前图标仍与桌面实际图标一致
- [ ] Android 13+ 开启桌面「主题图标」时，单色剪影正常无遮挡
