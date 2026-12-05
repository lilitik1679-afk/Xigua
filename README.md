# 西瓜（Xigua）

奇瑞非官方原生 Android 车控 App 与 Jetpack Glance 桌面小组件（基于 Kotlin、Jetpack Compose 与 Material 3 Expressive 构建）。

> [!IMPORTANT]
> **UI 版权与来源标明要求（使用必读）**
>
> 本项目界面视觉系统、展厅车控布局、座舱温控交互及多尺寸桌面小组件设计均由本项目原创设计与打磨。
> **任何个人、团队或开源项目，若直接复用、移植、借鉴或基于本项目的 UI 设计、页面排版、小组件样式或自研交互组件进行二次开发，必须在以下显眼位置清晰标明来源：**
> 1. 目标仓库的 `README.md` 显著位置；
> 2. 应用内「关于」或致谢页面。
>
> **建议标明格式：**
> ```text
> UI 设计与组件来源：西瓜（Xigua） — https://github.com/lilitik1679-afk/Xigua（作者：lilitik1679-afk）
> ```
> 严禁移除本声明、严禁将本项目或二开产物用于商业盈利，亦严禁冒充奇瑞官方软件。

---

## 一、核心特性

- **极简展厅车控首页**：黑灰石墨展厅基调，内置奇瑞集团 45 款车型与多车漆外观切换，自动适配插混（`PHEV`）、纯电（`BEV`）与燃油（`ICE`）三动力卡片，内置免登录「演示模式」体验全部界面与交互。
- **座舱温控与座椅面板**：支持远程空调调温、前后除霜、一键速冷/速热、方向盘加热与多座位加热/通风档位切换。
- **行程助手与停车定位**：支持按日回看行程记录、展示高德公开瓦片路线轨迹图与行程详情上滑面板。
- **多尺寸 Jetpack Glance 桌面小组件**：提供 `4×2` 主控卡、`4×1` 快捷条与 `2×2` 实车卡，支持展厅实底、液态玻璃与纯透浮空材质、自定义不透明度与文字配色，并内置主 App 同源胶囊油/电量刻度条。
- **控车安全与隐私脱敏**：物理车控严格执行单发不重试（超时仅提供凭回执流水号查询），本地会话凭据通过 Android Keystore 加密存储，诊断日志自动脱敏 VIN、发动机号、车牌、手机号、坐标与令牌。

---

## 二、本项目调用的开源项目、依赖库与外部服务

本项目在开发与运行过程中直接依赖、参考或调用了以下项目与外部服务，在此完整列明并向各上游作者致谢：

### 2.1 车控协议 SDK（本地依赖）

| 名称 | 位置 / 版本 | 说明 |
| :--- | :--- | :--- |
| **Chery Android SDK**（非官方第三方协议库） | `app/libs/chery-android-sdk-1.6.0.aar` | 封装国行第 3 代雄狮 `NTSP_V3`、第 2 代雄狮 `LEGACY_TSP_V2` 与智云 `v0300` 的只读车况与安全远控通信，与奇瑞汽车官方无任何关联。 |

### 2.2 第三方开源项目与核心依赖

| 项目 / 库名称 | 坐标与版本 | 许可证 | 项目地址 | 在本项目中的用途 |
| :--- | :--- | :--- | :--- | :--- |
| **Jetpack Compose** | `androidx.compose:compose-bom:2026.08.00` | Apache-2.0 | https://developer.android.com/jetpack/compose | 全量原生声明式 UI、动画与自定义绘制 |
| **Material 3 Expressive** | `androidx.compose.material3:material3:1.5.0` | Apache-2.0 | https://m3.material.io/ | `MaterialExpressiveTheme`、`MotionScheme.expressive()` 与表达性组件体系 |
| **AndroidX Graphics Shapes** | `androidx.graphics:graphics-shapes:1.1.0` | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/graphics | Expressive 动态图形与微动效形状支撑 |
| **Jetpack Glance** | `androidx.glance:glance-appwidget:1.2.0` / `glance-material3:1.2.0` | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/glance | `4×2` / `4×1` / `2×2` 实时桌面小组件渲染与点击回调 |
| **MaterialKolor** | `com.materialkolor:material-kolor-material3:6.0.0` | MIT | https://github.com/jordond/MaterialKolor | `SPEC_2025` 深浅色、纯黑 OLED 与 Android 12+ 动态壁纸取色引擎 |
| **OkHttp** | `com.squareup.okhttp3:okhttp:4.12.0` | Apache-2.0 | https://github.com/square/okhttp | HTTP/2 连接池、网络请求与诊断抓包拦截层 |
| **Coil Compose** | `io.coil-kt:coil-compose:2.7.0` | Apache-2.0 | https://github.com/coil-kt/coil | 异步图片解码与内存/磁盘缓存 |
| **Kotlinx Coroutines** | `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0` | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines | 异步并发刷新、单飞合并与 `Flow` 控车回执事件流 |
| **Jetpack DataStore** | `androidx.datastore:datastore-preferences:1.3.0` | Apache-2.0 | https://developer.android.com/topic/libraries/architecture/datastore | 用户外观偏好、选车状态与小组件零空白快照持久化 |
| **Jetpack WorkManager** | `androidx.work:work-runtime-ktx:2.12.0` | Apache-2.0 | https://developer.android.com/topic/libraries/architecture/workmanager | 桌面小组件低频后台保鲜同步调度 |
| **AndroidX Core / Activity / Lifecycle** | `core-ktx:1.19.1` / `activity-compose:1.13.0` / `lifecycle-runtime-ktx:2.11.0` | Apache-2.0 | https://developer.android.com/jetpack/androidx | Android 系统能力兼容、Edge-to-Edge 与生命周期感知 |
| **JUnit 4 / AndroidX Test / Espresso** | `junit:4.13.2` / `androidx.test.ext:junit:1.3.0` / `espresso-core:3.7.0` | EPL-1.0 / Apache-2.0 | https://github.com/junit-team/junit4 | 本地 JVM 单元测试与仪器化测试 |
| **Gradle Foojay Toolchains Plugin** | `org.gradle.toolchains.foojay-resolver-convention:1.0.0` | Apache-2.0 | https://github.com/gradle/foojay-toolchains | Gradle JVM 工具链自动解析 |

### 2.3 设计理念参考项目

| 项目名称 | 许可证 | 项目地址 | 参考说明 |
| :--- | :--- | :--- | :--- |
| **AndroidLiquidGlass** | Apache-2.0 | https://github.com/Kyant0/AndroidLiquidGlass | 本项目底部悬浮导航栏、滑块开关与同窗玻璃弹窗（`ui/components/glass`）在液态玻璃质感与交互分层上参考了该项目的交互理念（当前代码已为纯 Jetpack Compose 独立实现，无运行时依赖，特此注明致谢）。 |

### 2.4 运行时调用的外部在线接口与公开资料

- **高德地图公开瓦片接口**（`*.is.autonavi.com/appmaptile`）：仅在展示停车位置缩略图与行程路线预览时加载地图底图瓦片。
- **奇瑞车联网接口与公开车型资料**：仅在用户主动选择登录个人账号时与奇瑞云端通信；项目中涉及的品牌名称、车型名称与外观资料均归奇瑞汽车股份有限公司及其旗下品牌原权利人所有。

---

## 三、环境要求与本地构建

- **编译工具链**：Gradle `9.6.0` · AGP `9.4.1` · Kotlin `2.4.20` · JDK `11`
- **Android SDK**：`compileSdk = 37` · `targetSdk = 37` · `minSdk = 26`
- 在项目根目录创建 `local.properties` 并配置本机 `sdk.dir` 后执行：

```bash
# 运行本地单元测试
./gradlew :app:testDebugUnitTest --no-daemon

# 构建 Release 安装包（输出位于 app/build/outputs/apk/release/app-release.apk）
./gradlew :app:assembleRelease --no-daemon
```

---

## 四、免责声明与安全提示

### 01 · 非官方声明
「西瓜」为个人发起的非官方开源/技术交流项目，与奇瑞汽车股份有限公司及其旗下品牌（奇瑞、风云、星途、星纪元、捷途、iCAR 等）无任何官方合作、授权、赞助或隶属关系。项目中涉及的品牌标识、车型名称与外观资料均归原权利人所有，仅作学习与展示用途。

### 02 · 账号安全红线（重点提示）
请勿轻易使用任何第三方车控 App 登录您的真实奇瑞账号，日常用车及账号管理请优先使用奇瑞官方 App。  
本项目内置免登录「演示模式」，建议仅通过演示模式体验界面与交互。如您仍自行选择在本项目或其他任意第三方车控 App 中输入并登录真实奇瑞账号（含密码、短信验证码或智云账号），即视为您充分知晓并自愿承担全部风险。凡因使用第三方车控 App 登录账号所引发的任何问题——包括但不限于账号异常、风控限流、登录互踢、功能受限、封号、凭据泄露、数据异常或第三方客户端造成的衍生风险——本项目及开发者均不承担任何直接或连带责任。

### 03 · 技术特性说明（不构成安全保证）
本项目不架设任何账号中转服务器，本地会话凭据仅通过 Android 系统 Keystore 加密保存于用户设备。但该设计仅用于降低本地暴露面，不代表本项目具备官方级安全背书，亦无法避免奇瑞服务端协议变更、接口失效或风控策略触发所带来的影响。

### 04 · 远程车控与人身财产安全
远程解锁、开关车窗/透气、开启尾门、远程启停、空调及座舱温控等均属于直接影响实车状态的物理控制操作。受网络延迟、云端回执异常或车端状态不同步影响，指令存在延迟、失败或状态回显滞后的可能。请务必在确认车辆周边环境安全的前提下谨慎操作，切勿将其用于安全关键场景；因远程控车导致的车辆损坏、财物遗失、进雨进水、电瓶亏电或其他人身与财产损失，均由使用者自行承担。

### 05 · 合法合规与停止使用
本项目仅供个人技术学习与研究，严禁用于商业用途、恶意抓包、高频请求接口或任何违反法律法规及车企服务协议的行为。如原权利人认为本项目存在侵权或不当之处，请联系开发者，核实后将第一时间下架或删除相关内容。继续下载、安装、编译或使用本项目，即表示您已完整阅读并无条件同意本免责声明；若不同意，请立即停止使用并卸载。
