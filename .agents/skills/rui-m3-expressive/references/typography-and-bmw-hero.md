# 排版体系、车型型号精简与纯净座舱布局规范

## 1. 系统原生中英文协调字体

- **唯一字体族**：全应用统一使用 `FontFamily.Default`（天然匹配系统 MiSans / HarmonyOS Sans / OPPO Sans / Noto Sans CJK），绝不引入仅含拉丁字形的异体可变字体割裂中英文混排。
- **字重与数字**：正文 `Normal (400)`、列表标题与按钮 `Medium (500)`、页面标题与次级大数 `SemiBold (600)`、主续航大数 `Bold (700)`；所有数值样式开启 `fontFeatureSettings = "tnum"`，数值与单位同行 `Modifier.alignByBaseline()`。

## 2. 精简车型型号提取规范（`extractVehicleModelName`）

- 奇瑞 `chery-android-sdk-1.0.0.aar` 的 `VehicleInfo.vehicleName` 优先读取车端返回的 `vehicleName`（含年款与配置后缀，如「奇瑞风云A9L 2025款 260伯牙奢享版」），SDK 未单独拆分 `seriesName` 字段。
- 界面展示（主车控顶栏、车列表主标题、桌面小组件）统一通过 `extractVehicleModelName(vehicle.vehicleName)` 剥离年款（`2025款`）、括号备注、母品牌前缀（仅在后接明确车系名时）、排量/驱式/版型后缀，只展示简洁真实型号（如「风云 A9L」「风云 T9」「瑞虎 8 PRO」「星纪元 ES」），绝不杜撰长英文代号。

## 3. 纯净数据座舱主页与防折行铁律

1. **取消宝马背景大字与主屏车图**：主车控页专注极速控车与高清晰度数据展示（顶栏精简型号 + 30dp 数据座舱主卡 + 双主控大卡 + 四格快捷控车 + 控车回执条 + 四轮胎压 4 列仪表 + 分段车况列表 + 充电/能耗折线图）。
2. **顶栏绝不竖排**：左列型号 `Modifier.weight(1f)` 单行省略，右列「状态点 + 同步时间（`maxLines = 1, softWrap = false`）+ 48dp 刷新钮」不挤压。
3. **列表精简单行**：`SegmentedListItem` 标题 4–6 字单行省略、右值单行锁死；四轮胎压用独立 4 列等宽网格呈现。
4. **即时触感交互与静置零空转**：每个控车卡与方格必须具备 `ruiPressScale` 按压弹性缩放 + 水波纹 + 触觉反馈；页面静置时严禁运行 120fps 无限旋转或波浪循环动画，避免拖慢 `shellBackdrop` 渲染管线。
