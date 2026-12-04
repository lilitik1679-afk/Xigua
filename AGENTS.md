# 瑞行（RuiXing）Android 车控项目规范（AGENTS.md）

本文件是本仓库的最高优先级项目规范。所有参与开发的 Agent 与开发者在新增或修改页面、组件、主题、动效、依赖或桌面小组件前，必须同时阅读本文件及项目专属 UI Design Skill：[rui-m3-expressive/SKILL.md](.agents/skills/rui-m3-expressive/SKILL.md)。

---

## 1. 项目定位与工程基线

- **应用名称**：瑞行（奇瑞原生 Android 极速车控 App + 高辨识度实时桌面小组件）
- **应用包名**：`com.example.ruichekong`
- **技术栈**：纯原生 Android（Kotlin + Jetpack Compose + **Material 3 Expressive (`1.5.0` 稳定版)** + `MaterialKolor SPEC_2025` 深浅/动态色引擎 + 系统原生中英文协调字体 `FontFamily.Default` + `AndroidLiquidGlass` 限定三类辅助控件 + Jetpack Glance Material 3 桌面小组件）
- **编译基线**：
  - Gradle Wrapper：`9.6.0` / AGP：`9.4.1` / Kotlin：`2.4.20`（见 `gradle/libs.versions.toml`）
  - `compileSdk = 37`、`targetSdk = 37`、`minSdk = 26`（同时满足 `chery-android-sdk-1.0.0.aar` 与 `FontVariation` 可变字体要求）
  - JVM 目标：`JavaVersion.VERSION_11`
  - 本地 Android SDK 路径：`local.properties` 指向 `D:\DevEnv\Android\Sdk`（切勿随意改写为 C 盘路径）

---

## 2. 核心依赖与选型规范

所有依赖必须统一通过 `gradle/libs.versions.toml` 管理，禁止在 `app/build.gradle.kts` 中硬编码版本号。

### 2.1 奇瑞原生车控 SDK（已接入）
- 成品包：`app/libs/chery-android-sdk-1.0.0.aar`（原始备份位于 `SDK/chery-android-sdk-1.0.0.aar`）
- 运行时依赖：`com.squareup.okhttp3:okhttp:4.12.0`、`org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0`
- 唯一访问入口：`RuiXingApp.from(context).cherySdk`

### 2.2 全局 UI 设计语言（Material 3 Expressive，强制严格遵守）
- **Compose BOM 与 Material 3**：`androidx.compose:compose-bom:2026.08.00` + 显式稳定版 `androidx.compose.material3:material3:1.5.0` + `androidx.graphics:graphics-shapes:1.1.0`（与本地 `android-37.0` SDK 完美匹配）
- **色彩引擎**：`com.materialkolor:material-kolor-material3:6.0.0`（支持 `SPEC_2025`、深浅色、纯黑 OLED、Android 12+ 动态壁纸取色及平滑过渡 `animateColorScheme`）
- **字体排版**：统一使用系统原生无衬线字体（`FontFamily.Default`，天然匹配系统 MiSans / HarmonyOS Sans / Noto Sans CJK，严禁引入仅含拉丁字形的异体可变字体割裂中英文混排）；所有数值开启 `tnum`；顶栏状态、右值与短按钮严格 `maxLines = 1, softWrap = false` 杜绝竖向/参差折行；车型名称通过 `extractVehicleModelName(vehicle.vehicleName)` 自动剥离年款与配置后缀只展示精简具体型号（如「风云 A9L」），严禁杜撰长英文代号。
- **根主题**：必须使用 `RuiTheme` 封装官方 `MaterialExpressiveTheme(colorScheme = ..., motionScheme = MotionScheme.expressive(), typography = ..., shapes = ...)`。
- **反 AI 味与组件规范**：严禁机械堆叠相同圆角卡片、严禁混入 Miuix / Material2；核心控件优先使用原生 M3E 表达性组件（`ButtonGroup`、`ToggleButton`、`SplitButtonLayout`、`SegmentedListItem`、`LinearWavyProgressIndicator`、`LoadingIndicator`、`MaterialShapes`、`Slider`）。详细规范见 [.agents/skills/rui-m3-expressive/SKILL.md](.agents/skills/rui-m3-expressive/SKILL.md)。

### 2.3 Liquid Glass 辅助材质库（严格仅限三类控件）
- 仓库：[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)（`io.github.kyant0:backdrop:2.0.1` + `io.github.kyant0:shapes:1.2.1`）
- **不可突破边界**：**仅允许用于以下三类控件，普通按钮、卡片、顶栏、列表、进度条一律禁止使用**：
  1. 底部居中悬浮导航栏（`RuiLiquidBottomTabs`：`264.dp`、无外描边与暗边高光 `highlight = null`、带色散折射、深浅色自适应）
  2. 布尔开关（`RuiLiquidToggle`：仅采样独立叶节点 `canvasBackdrop`，激活轨道绑定 `colorScheme.primary`）
  3. 全局弹窗（`RuiLiquidDialog`：`48.dp` 同心大圆角、同窗口 `RuiOverlayHost` 渲染、深浅色自适应，内部操作按钮一律使用原生 M3E 按钮）

### 2.4 桌面小组件（Jetpack Glance Material 3）
- 坐标：`androidx.glance:glance-appwidget:1.2.0` + `androidx.glance:glance-material3:1.2.0`
- 使用 `GlanceTheme` 深浅/动态色、原生 Glance `Text` 和实车图。支持 `4×2` 主控卡、`4×1` 快捷条、`2×2` 实车卡及 `4×4` 详细车况。小尺寸优先留白和停车状态，能源与充电详情集中在 `4×4`。

---

## 3. 全局硬性视觉与交互红线

1. **全局 0 Emoji**：界面、弹窗、通知与桌面小组件严禁任何 Emoji，全部使用统一矢量线性/填充图标与简洁中文。
2. **全局 0 阴影**：严禁 `Modifier.shadow(...)`、`shadowElevation > 0.dp`、`android:elevation`；全部 `drawBackdrop(...)` 必须显式传入 `shadow = null, innerShadow = null`。层级通过 M3 五阶 Tonal Surface 与 `SegmentedListItem` `2dp` 缝隙表达。
3. **支持深浅双主题 + 纯黑 OLED + 动态取色**：严禁业务页面硬编码黑白色值，一律通过 `MaterialTheme.colorScheme.*` 语义配对并保证 WCAG AA 对比度（正文 ≥ 4.5:1，大字与图标 ≥ 3.0:1）。
4. **黑灰极简展厅首页与流畅性铁律**：车控首页采用黑灰石墨色调、左上精简型号、右侧入画奇瑞官网透明底前 3/4 棚拍车图（支持墨石黑/玄武灰切换与单次 720ms 官网同款驶入停稳动效）、对称 4 格控车栏、插混双大数卡（充电态左卡高亮绿条与剩余时间）及顶部临时浮层回执（日常零占位）；所有控车卡片与按钮具备 `ruiPressScale` 弹性缩放与水波纹；严禁在 `shellBackdrop` 内运行 120fps 后台无限循环动画或在静置态空转多通道 GPU 模糊着色器。
5. **物理弹簧 + 触觉反馈 + 减弱动态效果**：交互统一遵循 `MotionScheme.expressive()`（Spatial 弹性 / Effects 零过冲）与 `RuiHaptics`；开启系统移除动画时自动降级为无眩晕静态/淡入切换；所有可点击热区 ≥ `48.dp × 48.dp`。
6. **无递归双 Backdrop 铁律**：叶节点 `canvasBackdrop` 仅被页内 `RuiLiquidToggle` 读取；兄弟节点 `shellBackdrop` 仅被同级 `RuiLiquidBottomTabs` 与 `RuiOverlayHost` 读取。

---

## 4. 奇瑞 SDK 接入与车控安全铁律

1. **全局单实例**：始终通过 `RuiXingApp.from(context).cherySdk` 访问，禁止另建实例。
2. **控车单发不重试（最高安全红线）**：
   - 物理车控统一通过 `VehicleRepository.executeControl` → `cherySdk.controlFlow(vin, action)`；
   - 捕获 `CommandUncertainException` **严禁自动重发物理车控**，必须展示不确定告警并提供携带 `err.ticket` 的「仅查回执」入口；
   - 收到 `ACCEPTED` 立即应用乐观态，随 `INTERMEDIATE` → `SUCCESS`/`FAILED` → `STATE_SYNCED` 对齐真车状态。
3. **429 限流红线**：捕获 `RateLimitException` 严禁绕过或高频重试，明确展示冷却提示。
4. **极速刷新策略**：首屏/回前台用 `CacheMode.FAST`（<1ms SWR）；主动下拉或点刷新用 `CacheMode.LIVE`；多数据并行用 `getDashboard(...)`。
5. **隐私与凭据安全**：禁止明文展示或持久化密码、完整 17 位 VIN、完整手机号、Token 或精确经纬度；保留 `backup_rules.xml` 与 `data_extraction_rules.xml` 对 `chery_sdk_secure_vault.xml` 的排除。
6. **三动力 & 双协议兼容**：UI 自动适配插混（`PHEV`）/ 纯电（`BEV`）/ 燃油（`ICE`），并根据 `VehicleInfo.platform` 与 `supportControl` 动态区分 `NTSP_V3` 控车与智云/老车只读态。

---

## 5. 桌面小组件同步与冷启动规范

1. **零空白双持久化**：保持 `RuiPreferencesStore` 持久化当前选中 `VehicleInfo` 与 `CachedWidgetSnapshot`；进程重建后先 `sdk.registerVehicle(...)` 再请求云端。
2. **低频保鲜与双向同步**：保持 `RuiWidgetSyncWorker`（间隔 ≥ 15 分钟，`NetworkType.CONNECTED`）；主 App 每次刷新、控车 `STATE_SYNCED`、更改主题或小组件设置后同步写入快照并调用 `RuiCarWidgetUpdater.requestUpdate(context)`。

---

## 6. 交付前必检清单

- [ ] 全改动范围内 **0 个 Emoji**、**0 处阴影**、**0 处 Miuix 残留**、`drawBackdrop` 仅在三类玻璃组件内且 `shadow = null, innerShadow = null`。
- [ ] 浅色、深色、纯黑 OLED、动态取色均严格使用 `MaterialTheme.colorScheme.*`，系统栏图标色同步自适应，底部滚动列表预留 `navigationBarsPadding() + 96.dp`。
- [ ] 物理控车未出现自动重试，未泄露明文 VIN / Token / 手机号 / 坐标；小组件同步链路零回归。
- [ ] 根目录运行单测与构建全部通过：
  ```powershell
  [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false); .\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --no-daemon
  ```
- [ ] 已按「版本号与 Git 提交规范」更新 App 版本号（若构建新版本 APK）并完成 Git 提交与推送。

---

## 7. 版本号与 Git 提交规范（强制）

1. **每次修改必须 Git 提交并推送**：
   - 每次修改代码并通过检查/单测后，**必须**执行 `git commit` 提交本次改动，并在网络/代理可用时同步 `git push` 到 GitHub 远端（仅当用户在单次请求中明确说明「不要 commit / push」时例外）。
   - 提交前核对 `git status` 与 diff，严禁把无关未完成文件、明文凭据或临时调试残留混入提交；若远端推送因本地代理/网络失败，必须保留本地提交并明确汇报原始错误。
2. **每次构建新版本必须更新版本号**：
   - 每次构建新的可安装版本 APK（尤其是交付给用户真机试用的 R 版 `:app:assembleRelease`）前，**必须递增** `app/build.gradle.kts` 中的 App 版本号：`versionCode` 严格递增（如 `10200 → 10201`），`versionName` 同步更新（如 `1.2.0 → 1.2.1`）。
   - **严禁将奇瑞 SDK 版本号与 App 版本号混淆**；交付安装包时需同时给出新版本号与默认构建输出目录下的原文件名 APK 路径。
