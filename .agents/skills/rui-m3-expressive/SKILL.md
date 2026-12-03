---
name: rui-m3-expressive
description: >-
  瑞行（RuiXing）奇瑞原生 Android 车控 App 与 Jetpack Glance 桌面小组件的专属 Material 3 Expressive（M3E）设计系统与实现规范。
  在设计、新增、重构或评审瑞行任意页面、弹窗、主题、动效、图表或桌面小组件前必须阅读并严格遵守本 Skill。
---

# 瑞行（RuiXing）Material 3 Expressive UI Design Skill

本 Skill 是瑞行车控 App 与桌面小组件的唯一视觉与交互设计真源，基于 **Google Material 3 Expressive（Jetpack Compose Material 3 `1.5.0` 稳定版）**、**原生中文协调排版**、**无车图纯净数据座舱主页**、**三类限定液态玻璃辅助控件** 与 **小米/特斯拉极客风实车桌面小组件** 构建。

## 渐进式参考手册（按任务加载）

- 色彩、深浅色、纯黑 OLED 与 MaterialKolor `SPEC_2025` 动态取色 → [color-and-theming.md](./references/color-and-theming.md)
- 原生中英文协调排版、防折行与精简型号解析规范 → [typography-and-bmw-hero.md](./references/typography-and-bmw-hero.md)
- 35 种 MaterialShapes、SegmentedListItem、触感按压缩放与触觉/无障碍 → [shapes-motion-haptics.md](./references/shapes-motion-haptics.md)
- 液态玻璃严格三控件边界、静置零开销优化与无递归双 Backdrop 铁律 → [liquid-glass-boundary.md](./references/liquid-glass-boundary.md)
- Jetpack Glance 4×2 / 4×1 / 2×2 / 4×4 实车小组件规范与同步要求 → [glance-widget-spec.md](./references/glance-widget-spec.md)

---

## 一、核心设计哲学与六条硬性红线

1. **黑灰极简展厅主页（右侧入画实车 + 对称四格控车 + 插混双大数卡）**：左上展示精简型号与轻状态，右侧切入奇瑞官网前 3/4 棚拍实车图（附单次 720ms 减速驶入停稳动效，支持墨石黑/玄武灰切换）；下方承接对称 4 格控车栏（已上锁/空调/尾门/寻车）与两张单主数轻单位数据卡（日常突出纯电与综合续航，实际充电时左卡自动切换绿条与剩余时间），执行回执仅以顶部临时浮层出现不固定占位。
2. **零阴影与五阶色阶秩序**：全应用 `shadowElevation = 0.dp`（显式零投影，所有 `drawBackdrop` 必须 `shadow = null, innerShadow = null`），层级依靠 M3 五阶 Tonal Surface 与 `SegmentedListItem` 2dp 缝隙区分。
3. **全局零 Emoji**：所有界面文案、弹窗、状态栏与桌面小组件严禁出现 Emoji，一律使用统一矢量图标 + 简洁中文。
4. **即时触感动画与 120fps 流畅性铁律**：
   - 每个可点击控车卡/按钮必须绑定 `ruiPressScale` 弹簧按压缩放 + M3 水波纹 + `RuiHaptics` 触觉反馈 + 执行中内联 `LoadingIndicator`；
   - 严禁在 `shellBackdrop` 内容树中挂 120fps 后台无限循环动画（如持续自转或无限波浪）；
   - `RuiLiquidToggle` 与 `RuiLiquidBottomTabs` 放大层在静置态必须零冗余着色器开销，仅在按压/滑动时激活折射；
   - `MainActivity` 根部仅监听 `ThemeConfig`（三项主题字段），严禁在 `RuiTheme` 上方收集全量高频 `uiState`。
5. **原生中文协调排版与严苛防折行**：全应用统一使用系统原生 `FontFamily.Default` + `tnum`；顶栏状态、右值与短按钮严格 `maxLines = 1, softWrap = false`；四轮胎压使用独立 4 列等宽仪表条。
6. **精简真实车型型号直显**：通过 `extractVehicleModelName(vehicle.vehicleName)` 自动剥离年款、配置版型与排量冗余后缀，只保留具体型号（如「风云 A9L」「瑞虎 8 PRO」），绝不杜撰英文代号。

---

## 二、组件选型决策树（强制遵守）

| UI 场景 | 必须采用的组件 | 严禁的错误做法 |
| :--- | :--- | :--- |
| 全局主题与动效 | `RuiTheme` → `MaterialExpressiveTheme(colorScheme, motionScheme, typography, shapes)` | 在 `RuiTheme` 外部订阅全量高频 `uiState` 或每帧跑 36 路全局色表动画 |
| 底部导航栏 | `RuiLiquidBottomTabs`（居中 `264.dp`、无边无暗高光、静置单通道折射、按压激活透镜放大） | 给 Tab 栏加外描边/暗高光，或在静置态空转 3 通道 AGSL 着色器 |
| 布尔开关（Toggle） | `RuiLiquidToggle`（采样零离屏层 `rememberCanvasBackdrop`、静置零着色器、消费自身点击防双触发） | 普通按钮套液态玻璃、不透明态仍跑 8dp blur、或 `scaleY=0` 奇异矩阵 |
| 弹窗（Dialog） | `RuiLiquidDialog`（`48.dp` 同心大圆角、同窗口 `RuiOverlayHost` + `SideEffect` 同步）；内部按钮全为原生 M3E 按钮 | 组合阶段直接写快照状态，或在弹窗按钮叠液态玻璃 |
| 远程控车矩阵 | 双主控大卡（锁车 + 空调双区）+ 四格圆角方格，统一挂 `ruiPressScale` + `ripple()` + 状态色过渡 | 无按压反馈的死板按钮或实验性挤压布局导致折行/卡顿 |
| 车况列表与设置分组 | 四轮胎压 4 列等宽网格 + M3E 原生 `SegmentedListItem`（短标题单行、简短说明） | 长句挤进窄列折成 3 行 |
| 桌面小组件 | 小米/特斯拉极客风 `GlanceTheme` + 100% 原生清晰 Glance `Text` + 可视化细能源条 + 实车图 + 1~4 键控车坞 | 用 Bitmap 画糊边文字、破坏 DataStore 快照或绕过单发不重试控车逻辑 |

---

## 三、业务与奇瑞 SDK 安全底线（不可突破）

1. **三动力全系兼容**：自动适配插混（PHEV）、纯电（BEV）、燃油（ICE）。
2. **双协议兼容**：仅 `NTSP_V3 && supportControl`（或演示模式）允许物理控车；智云 / 老车优雅只读。
3. **控车单发不重试**：捕获 `CommandUncertainException` 严禁自动重发物理控车，保留 `ticket` 提供「仅查回执」；遇 `RateLimitException` 提示冷却不绕过。
4. **隐私与凭据安全**：绝不暴露完整 17 位 VIN、完整手机号、明文密码、Token 或精确经纬度。
5. **桌面小组件同步零回归**：保留 `RuiPreferencesStore`、`CachedWidgetSnapshot`、`RuiWidgetSyncWorker` 与 `RuiWidgetControlAction` 链路。
