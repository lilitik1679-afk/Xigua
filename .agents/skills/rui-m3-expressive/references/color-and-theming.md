# 色彩与主题系统规范（Color & Theming）

## 1. 主题架构

瑞行基于 **`MaterialExpressiveTheme`**（`androidx.compose.material3:material3:1.5.0`）+ **`MaterialKolor`**（`com.materialkolor:material-kolor-material3:6.0.0`，采用 **`ColorSpec.SpecVersion.SPEC_2025`**）构建全自动深浅色、纯黑 OLED 与动态壁纸取色体系。

### 用户可控外观设置（持久化于 `RuiUserSettings`）
- **`ThemeMode`**：`System`（跟随系统，默认）/ `Light`（浅色）/ `Dark`（深色）
- **`ColorPaletteMode`**：
  - `BrandTitanium`（默认：**展厅钛灰 × 曜石青蓝**，种子色 `#2B466B`，搭配克制中低饱和度 `PaletteStyle.Neutral` / `PaletteStyle.TonalSpot`，展现精密汽车工业质感）
  - `DynamicWallpaper`（Android 12+ 跟随壁纸动态取色 Material You；Android 8–11 自动回落至 `BrandTitanium`）
- **`pureBlackDark`**：仅在深色模式下生效的纯黑 OLED 选项（`isAmoled = true`，背景压至 `#000000`，卡片容器保留 `#14171C` / `#1C2028` 层次而不发灰脏）

所有主题色切换统一经过 `animateColorScheme(...)` 平滑过渡（Effects 零过冲弹簧）。

## 2. 色彩角色使用铁律

严禁在业务页面硬编码 `Color(0xFF...)`，必须一律使用 `MaterialTheme.colorScheme.*` 语义配对：

| 语义角色 | 用途 | 必须配对的前景色 |
| :--- | :--- | :--- |
| `surface` | 页面最底层画布、BMW 车模主舞台背景 | `onSurface` / `onSurfaceVariant` |
| `surfaceContainerLowest` | 浅色模式高对比净面 / 小组件内嵌高亮层 | `onSurface` |
| `surfaceContainerLow` | 次级数据展示块底 | `onSurface` / `onSurfaceVariant` |
| `surfaceContainer` | `SegmentedListItem` 常规行底、数据统计卡底 | `onSurface` / `onSurfaceVariant` |
| `surfaceContainerHigh` | 未激活按钮底、输入框底、滑块未填充轨 | `onSurface` |
| `surfaceContainerHighest` | 首页车模背后超大字体底色参考、开关关闭态轨道 | `onSurfaceVariant` |
| `primary` | 主操作激活按钮、波浪进度条、开关开启态轨道 | `onPrimary` |
| `primaryContainer` | 选中状态胶囊、SplitButton 激活态、核心徽章底 | `onPrimaryContainer` |
| `secondaryContainer` | 次级激活芯片、未主强调的辅助容器 | `onSecondaryContainer` |
| `tertiary` / `tertiaryContainer` | **限定语义**：仅用于充电中/能量回收/极速在线状态强调 | `onTertiary` / `onTertiaryContainer` |
| `error` / `errorContainer` | 车门未关、胎压偏低、429 限流、`CommandUncertainException` | `onError` / `onErrorContainer` |

## 3. 边缘到边缘（Edge-to-Edge）系统栏同步

`MainActivity` 必须响应当前有效 `isDarkTheme` 动态刷新 `enableEdgeToEdge(...)`：
- 浅色主题：`SystemBarStyle.light(TRANSPARENT, TRANSPARENT)`（深色状态栏/导航栏图标）
- 深色主题：`SystemBarStyle.dark(TRANSPARENT)`（浅色状态栏/导航栏图标）

## 4. 对比度红线（WCAG AA）

- 常规正文（< 18sp）：对比度 ≥ `4.5:1`
- 大字（≥ 18sp 粗体 / ≥ 24sp 常规）及关键交互图标/边框：对比度 ≥ `3.0:1`
- 首页车模背后装饰性超大背景字（`HeroBackdrop`）属于氛围层而非主信息读数，不作为唯一信息载体（真实车型名与续航数值在清晰前景另行高对比呈现），透明度严格控制在浅色 `0.10–0.13`、深色 `0.12–0.16`。
