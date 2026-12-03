# Jetpack Glance 实车桌面小组件规范

桌面小组件使用高清透明底实车图、原生文字与圆角瓷砖控车键。停车状态用文字表达，车图周围保留留白，不做紧凑堆叠。已取消 `4×4` 规格。

## 1. 核心视觉与技术规范

- **100% 原生 Glance 矢量文字**：全部数字与中文一律使用原生 `androidx.glance.text.Text`，绝不使用离屏 Bitmap 画糊边文字。
- **展厅底**：`2×2` / `4×2` 使用 `rui_widget_showroom_bg`（浅色银白、深色石墨渐变 + 0.75dp 细边，零阴影）；纯黑 OLED 用 `rui_widget_oled_bg`；壁纸动态色用 `GlanceTheme` 动态色板并以 `widgetBackground` 着色。`4×1` 长条保持原 `rui_widget_card_bg`。
- **瓷砖控车键**：以 `rui_widget_tile_bg` 着色，静置 `secondaryContainer`（OLED 用 `widget_oled_tile`），开启态用 `primary` + `onPrimary`。`GlanceTheme.colors` 只有标准 `ColorProviders` 角色，没有 `surfaceContainer*`。
- **精简型号**：通过 `extractVehicleModelName` 在快照写入与读取时双向清洗。
- **应用内预览**与桌面共用 `WidgetCard`，点预览打开车控；桌面选择器预览使用 `android:previewLayout`（`res/layout/widget_preview_*.xml`，Android 12+）。

## 2. 三种响应式形态规格（`SizeMode.Responsive`，最多 16 个断点）

| 规格 | 布局结构 | 核心信息与交互 |
| :--- | :--- | :--- |
| **`4×2` 主控卡** | 左：车名、续航大数、锁与车窗；右：整车与更新时间；底：最多 4 枚图标瓷砖。 | 回执暂时代替车名；整卡打开车控。 |
| **`4×1` 快捷条** | 续航下方一条停车状态，车图两侧留白，右端两至三个快捷键。 | 按钮热区至少 `48dp`。 |
| **`2×2` 实车卡** | 车名与状态点、整车、续航、一行停车状态。 | 整卡打开车控。 |

## 3. 快捷控车槽位（共 10 项，桌面最多同时选 4 项）

`QuickControlSlot`：锁车/解锁、空调、关窗、开窗透气、尾门（开/关）、寻车、哨兵模式、前挡除霜、方向盘加热、启停充电。

- 开关类槽位按当前车况取反：锁、空调、尾门、哨兵、前挡除霜、方向盘加热、启停充电，由 `WidgetCommand.forSlot(slot, snapshot)` 决定实际指令。
- 旧版本已保存的槽位 id（`lock_toggle` / `climate` / `windows` / `tailgate` / `find_car`）保持不变。
- 高危确认（开启「控车前确认」时）仍只拦截 `Unlock` 与 `OpenTailgate`，由桌面提示去车控页确认。
- 每项都有 24dp 线性矢量图标：`ic_widget_*`。

## 4. 添加与负一屏

- 小组件均为**标准 `AppWidgetProvider`**，`widgetCategory="home_screen"`，**不加** `miuiWidget` 等厂商私有元数据（未过审的私有标记会被澎湃OS 隐藏）。
- 小米澎湃OS / MIUI：负一屏点「+」→ 搜索 → 底部「安卓小部件」→ 选瑞行小组件。
- ColorOS 速览、OriginOS 负一屏、鸿蒙负一屏只收录厂商审核的卡片，侧载应用放主桌面即可。

## 5. 数据同步与安全红线

1. **冷启动零空白**：从 `RuiPreferencesStore.loadWidgetSnapshot()` 秒读 `CachedWidgetSnapshot` 渲染；快照只含非敏感字段（脱敏车架号、无坐标）。
2. **单发控车**由 `RuiWidgetControlAction` 登记至一次性 WorkManager 任务，复用 `VehicleRepository` 的发送和回执处理；回执不确定或被限流时桌面显示对应状态。
3. **后台持续同步（应用被清理后依然工作）**：
   - 通道：WorkManager 周期任务（≥ 15 分钟）、`AlarmManager.setAndAllowWhileIdle` 维护窗闹钟自续链、开机/升级恢复（`RuiWidgetBootReceiver`）、桌面 `onEnabled/onUpdate` 自检。
   - 闸门 `evaluateWidgetSyncDecision`：云端限流冷却（持久化）优先阻断；手动 15 秒防连点；自动通道要求开启后台同步且桌面确有小组件，60 秒防撞，按新鲜度（周期/闹钟取间隔 80% 且不少于 10 分钟，桌面重载/开机 5 分钟）决定是否请求。
   - 遇 `RateLimitException` 持久化冷却并顺延唤醒，不重试；遇 `AuthExpiredException` 提示重新登录，不重试；其余异常最多重试 2 次。
   - 后台只请求不含定位的车况；冷进程唤醒只读本地缓存，界面真正打开时才预热连接与大图并刷新车况。
4. **保活设置**：「小组件」页提供「后台自动同步」开关、刷新间隔与「后台保活权限」入口（引导忽略电池优化）。
