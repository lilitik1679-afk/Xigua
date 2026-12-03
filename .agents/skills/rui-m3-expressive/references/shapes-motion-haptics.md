# 形状、动效物理、触觉与无障碍规范（Shapes, Motion, Haptics & A11y）

## 1. 形状层次与形状反差

基于 `androidx.compose.material3` `1.5.0` 与 `androidx.graphics:graphics-shapes:1.1.0`（`MaterialShapes`）：

- **基础圆角 Token**（`MaterialTheme.shapes`）：
  - `extraSmall = 4.dp`（`SegmentedListItem` 组内相邻边）
  - `small = 8.dp`（紧凑微标签）
  - `medium = 14.dp`（按压形变目标圆角、输入框）
  - `large = 20.dp`（常规模块容器）
  - `largeIncreased = 24.dp`（`SegmentedListItem` 组首/尾外圆角）
  - `extraLarge = 28.dp`（主功能块）
  - `extraLargeIncreased = 32.dp`（`SegmentedListItem` 选中/按压形变圆角）
  - `extraExtraLarge = 48.dp`（`RuiLiquidDialog` 同心大圆角）
- **35 种表达性多边形（`MaterialShapes`）克制使用规范**：
  - 充电中状态徽章：`MaterialShapes.Cookie9Sided.toShape()` 或 `MaterialShapes.SoftBurst.toShape()`
  - 加载态：`LoadingIndicator` / `ContainedLoadingIndicator` 内置多边形连续形变
  - 2×2 桌面小组件雕塑底：`Cookie12Sided` / 柔和花瓣轮廓 Vector Drawable
  - **原则**：每屏同时出现的异形元素 ≤ 2 处，作为视觉焦点（Hero Accent），绝不把全屏按钮都做成奇怪形状。

## 2. 核心原生 M3E 交互组件用法

### 2.1 分段列表（`SegmentedListItem`）
所有车况明细（车门/空调/胎压/里程）与设置分组一律使用分段列表：
- 组内相邻间距：`Arrangement.spacedBy(ListItemDefaults.SegmentedGap)`（`2.dp`）
- 自动形状：`ListItemDefaults.segmentedShapes(index = i, count = count)`
- 容器底色：`MaterialTheme.colorScheme.surfaceContainer`（无外描边、零阴影）

### 2.2 控车操作组（`ButtonGroup` + `SplitButtonLayout`）
远程控车不堆普通矩形按钮，而是用 M3E 物理联动按钮组：
- 主控行采用 `ButtonGroup` / `SplitButtonLayout`：
  - **锁车/解锁**：`ToggleButton`（未锁态采用高强调 `primary` 提示落锁，已锁态为沉稳 `surfaceContainerHigh` / `secondaryContainer`）
  - **空调 SplitButton**：左侧大区一键按上次温度开关空调，右侧独立小箭头按钮展开温度/时长/除霜液态玻璃弹窗
  - **车窗 / 尾门寻车**：相邻配合按压挤压动效（`animateWidth(interactionSource)`）

### 2.3 波浪能量进度（`LinearWavyProgressIndicator`）
- 充电进行中：`amplitude = { 1f }`，以柔和低频波浪传达“能量持续注入”
- 停放/未充电：`amplitude = { 0f }`，平滑过渡为干净平直圆头进度条

## 3. 动效物理规范（`MotionScheme.expressive()`）

| 通道 | Fast | Default | Slow | 适用属性 |
| :--- | :--- | :--- | :--- | :--- |
| **Spatial（弹性可过冲）** | `damping=0.6, stiffness=800` | `damping=0.8, stiffness=380` | `damping=0.8, stiffness=200` | 位移、缩放、宽高、圆角形变、视差 |
| **Effects（阻尼 1.0 零过冲）** | `damping=1.0, stiffness=3800` | `damping=1.0, stiffness=1600` | `damping=1.0, stiffness=800` | 颜色、透明度、色调过渡 |

### 减弱动态效果（Reduced Motion）
读取 `Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f` 并提供 `LocalReducedMotion`：
- 为 `true` 时：禁用首页背景字视差、禁用波浪进度动画波动、自定义弹簧退化为 `snap()` 或极短纯淡入，确保前庭敏感用户零眩晕。

## 4. 触觉反馈规范（`RuiHaptics`）

封装统一 `LocalView.current.performHapticFeedback(...)` 助手：
- 温度滑块 `0.5°C` 刻度变化 → `CLOCK_TICK`
- 控车按钮 / 分段列表点击 → `CONTEXT_CLICK`
- 液态玻璃开关切换 → API 34+ `TOGGLE_ON` / `TOGGLE_OFF`（低版本 `KEYBOARD_TAP`）
- 控车云端受理 `ACCEPTED` / 执行成功 `SUCCESS` → API 30+ `CONFIRM`（低版本 `LONG_PRESS`）
- 控车失败 / 429 限流 / `CommandUncertainException` → API 30+ `REJECT`（低版本 `LONG_PRESS`）

## 5. 无障碍底线

- 任意可交互控件触控热区 ≥ `48.dp × 48.dp`；
- 所有图标按钮与自定义状态组件必须设置中文 `contentDescription` / `stateDescription`；
- 告警与状态变化必须同时具备「文案 + 图标 + 语义色 + 触觉」，绝不依赖单一感官通道。
