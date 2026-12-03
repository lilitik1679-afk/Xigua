# 液态玻璃辅助控件共生规范（Liquid Glass Auxiliary Boundary）

## 1. 不可突破的三控件边界

`Kyant0/AndroidLiquidGlass`（`io.github.kyant0:backdrop:2.0.1`）在瑞行中定位为**克制的触感辅助材质**，**严格仅限以下 3 类控件使用**，普通按钮、卡片、顶栏、列表、芯片、进度条一律禁止使用：

1. **底部悬浮 Tab 栏（`RuiLiquidBottomTabs`）**
2. **布尔开关控件（`RuiLiquidToggle`）**
3. **全局同窗口弹窗（`RuiLiquidDialog`）**（弹窗内部的操作按钮必须使用原生 M3E `Button` / `FilledTonalButton` / `TextButton`，绝不对按钮叠加液态玻璃）

## 2. 零递归双 Backdrop 分层铁律

为了根治 `RenderNode` / `GraphicsLayer` 自引用递归崩溃，主壳体 `RuiAppShell` 必须严格维持四层兄弟结构：

- **Layer 1（叶节点纯色底）**：`Box(.layerBackdrop(canvasBackdrop).background(colorScheme.surface))` → 通过 `LocalRuiBackdrop` 仅供给页面内的 `RuiLiquidToggle` 使用。
- **Layer 2（主内容层）**：`Box(.layerBackdrop(shellBackdrop).background(colorScheme.surface))` → 承载当前 Tab 页面内容。
- **Layer 3（兄弟悬浮底栏）**：`RuiLiquidBottomTabs(backdrop = shellBackdrop)` → 居中 `264.dp`，实景折射页面滚动内容。
- **Layer 4（兄弟同窗口浮层宿主）**：`RuiOverlayHost` → 承载 `RuiLiquidDialog(backdrop = shellBackdrop)`，与主屏共享同一窗口，零跨窗崩溃。

## 3. 深浅色自适应光学参数（锁定官方折射系数 + 零阴影）

全部 `drawBackdrop` 必须显式传入 `shadow = null, innerShadow = null`，并保持 `chromaticAberration = true, depthEffect = true`：

| 控件 | 浅色模式面层（Light） | 深色模式面层（Dark） | 高光与描边 |
| :--- | :--- | :--- | :--- |
| **`RuiLiquidBottomTabs` 底槽** | `surfaceContainerLowest @ 0.46` | `surfaceContainerHigh @ 0.56` | `highlight = null`（严禁加外描边与暗边高光） |
| **`RuiLiquidBottomTabs` 滑块** | 静息 `onSurface @ 0.10` / 按压 `@ 0.03` | 静息 `onSurface @ 0.16` / 按压 `@ 0.06` | `highlight = null` |
| **`RuiLiquidToggle`** | 激活轨 `colorScheme.primary`；关闭轨 `surfaceContainerHighest`；滑块纯白按压通透 `1 - p` | 激活轨 `colorScheme.primary`；关闭轨 `surfaceContainerHighest`；滑块 `onPrimary` 亮雾按压通透 `1 - p` | `highlight = null` |
| **`RuiLiquidDialog`** | `surfaceContainerLowest @ 0.68`，遮罩 `scrim @ 0.24` | `surfaceContainer @ 0.76`，遮罩 `scrim @ 0.46` | `Highlight.Plain`（API 31+）；`RoundedRectangle(48.dp)` |

## 4. 低版本 Android 分级降级（`minSdk 26`）

- **API 33+**：完整 `blur` + `lens(..., chromaticAberration = true, depthEffect = true)`
- **API 31–32**：启用 `blur` + 轻白/深炭雾层
- **API 26–30**：自动回退为高不透明度 `surfaceContainerLowest`（浅色 `@ 0.94`）/ `surfaceContainerHigh`（深色 `@ 0.94`）+ 极细 `0.5dp` `outlineVariant` 描边，零崩溃、零阴影。
