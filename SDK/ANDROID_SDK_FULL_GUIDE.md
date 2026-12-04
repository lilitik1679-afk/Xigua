# Chery Android SDK (`v1.5.1`) 全量合订手册（Kotlin / Java + 国行三通道全协议 + 车型动态权限裁剪）

> **打包成品**：`dist/chery-android-sdk-1.5.1.aar`（`minSdk 26` · Java 11 字节码 `major 55` · Kotlin `2.0.0` 元数据 · 兼容 Kotlin `1.9.20`–`2.4+` & AGP `7/8/9` · 内置 R8/ProGuard 规则 · 零第三方 JSON 依赖）  
> **覆盖范围**：单包集成 **套一国行第 3 代雄狮 NTSP `platform=0`（43 条安全 `/asc/*` 远控 + 全量 `/asd/*` `/asp/*` `/ast/*` `/acs/*` `/uaas/user/*` `/app/v1/chargingpile/*` + BFF 账号/操作日志/完整收件箱/哨兵与智驾考试状态/首保与终身质保/充电地图/主题色/高阶智驾订阅状态）** + **套二 B 第 2 代雄狮 DTSP `platform=1`（`cloudrivechery.mychery.com` 免抓包原生 SHA-256 签名车况/权限/行程 + HTTPS 远控与 `remoteResult/find` 回执，含一键备车/预约备车/预约充电/行程开关等）** + **套二 A 智云 `v0300`（全 17 个 `serviceType`，含 `935` SIM 状态与 `1001` 车辆补充）** + **车型动态能力权限裁剪引擎（`VehicleCapabilities`，精细至 7 个座位各自的加热/通风、油混电分类、硬件选装与 `A00084` 自动指令裁剪）** + **官方数字钥匙 DeepLink 桥接** + **标准 Android 车机蓝牙离车查锁提醒**。

---

## 一、快速接入与全局初始化

### 1.1 引入依赖（任选一种）
- **方式 A（推荐，直接拖 `.aar`）**：将 `dist/chery-android-sdk-1.5.1.aar` 放入 `app/libs/`，在 `app/build.gradle.kts` 添加：
  ```kotlin
  dependencies {
      implementation(files("libs/chery-android-sdk-1.5.1.aar"))
      implementation("com.squareup.okhttp3:okhttp:4.12.0")
      implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
  }
  ```
- **方式 B（Gradle 源码子模块）**：将 `chery-sdk/` 复制进项目，`settings.gradle.kts` 中 `include(":chery-sdk")`，依赖 `implementation(project(":chery-sdk"))`。
- **可选权限**：SDK 清单已声明 `INTERNET`；仅当你调用 `CheryBluetoothMonitor`（车机蓝牙感知/离车忘锁提醒）时，需在宿主 App 清单补充 `<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />`（Android 12+ 动态申请）。

### 1.2 全局单例 + 启动预热（Kotlin / Java）
```kotlin
// Kotlin (Application.onCreate)
val sdk = CherySdk.create(this) // 自动启用 Android Keystore 硬件 AES-256-GCM 存 Token
CoroutineScope(Dispatchers.IO).launch { sdk.warmup() } // 启动预建 3 条 HTTP/2 长连接
```
```java
// Java (Application.onCreate) — 与 Kotlin 100% 方法对齐
CherySdkJava sdk = CherySdkJava.create(getApplicationContext());
sdk.warmup();
```

---

## 二、全量方法总览（`CherySdk` & `CherySdkJava` 一一对应）

### 2.1 双协议登录、会话与车辆列表
| SDK 方法（Kotlin / Java 同名） | 底层协议与路径 | 说明 |
| :--- | :--- | :--- |
| `warmup()` | 预连 3 大域名 TLS + DNS | 启动瞬间消除首次点击冷启动耗时 |
| `sendSms(phone, extraParams, extraHeaders)` | `POST uaa2c/api/v1/common/mobile/sms` | 发送奇瑞 App 登录短信（预留人机滑块/校验票据透传位，向后兼容 `sendSms(phone)`） |
| `loginSms(phone, code)` | `mobile-code-login` + 并行(`getTspSdkToken`, `car-manage/list`) | 推荐登录方式，并行换票省 1 轮 RTT |
| `loginPassword(phone, password)` | `secret` → `token/secret/app` + 并行换票 | 密码双层 AES 登录，永不落盘明文密码 |
| `loginWithRefreshToken(rt, phone)` | `oauth/refresh-token` + 并行换票 | 复用已有 Refresh Token 静默登录 |
| `getVehicles(force)` | 并行拉取 NTSP + 智云名下车辆 | 自动识别 `platform=0` (`NTSP_V3`)、`platform=1` (`LEGACY_TSP_V2`) 与智云老车 |
| `sendZhiyunSms` / `loginZhiyunSms` / `loginZhiyunPassword` / `confirmZhiyunDeviceBind` | 智云 `v0300`: `920`/`921`/`105`/`101`/`107`/`108` | 遇 `0843` 自动触发发绑定短信并抛 `DeviceBindRequiredException` |
| `getZhiyunUserInfo` / `getZhiyunControlMenu` / `reportZhiyunDevice` / `refreshZhiyunSession` / `getZhiyunSimStatus` / `getZhiyunVehicleSupplement` / `sendZhiyunLegacyControl` | 智云 `v0300`: `112`/`969`/`1004`/`102`/`935`/`1001`/`125+970` | 覆盖智云全部 17 个 `serviceType` |
| `attachLegacyV2Capture(rawJson)` | 第 2 代 `cloudrivechery/cheryAppData/*` | 兼容无 `sdk_token` 场景的抓包回放；**已登录奇瑞账号的 `platform=1` 老车现已默认免抓包原生 SHA-256 签名直连，直接支持 `getState`/`getPermissions`/`getDailyDriveRecords`/`controlFlow` 与 `callLegacyV2Data`/`getLegacyV2MqttData`** |
| `logout()` / `close()` | 清空内存与 Keystore / 释放连接池 | 退出账号或销毁实例 |

### 2.2 极速车况、并行首页与权限树
| SDK 方法 | 底层路径 | 核心特性 |
| :--- | :--- | :--- |
| `getState(vin, mode, includeLocation)` | `/asd/v1/rt/data`（或智云 `911→910` / Gen-2） | `CacheMode.FAST`（15s 内 **<1ms** SWR 命中，15–120s 秒出旧值+后台静默刷）；`SingleFlight` 并发合并；112 字段 + 三排座椅 + 哨兵值清洗 + 极性归一化 + GCJ-02/WGS-84 双坐标 |
| `getDashboard(vin, mode, includeLocation, includePermissions, includeExtensions)` | HTTP/2 并行扇出多接口 | 并发拉车况 + 权限树 + 扩展 `/asd/`，总耗时由 `sum(t)` 降至 `max(t)`，且**零额外耗时内置返回 `capabilities: VehicleCapabilities`** |
| `getPermissions(vin, force)` | `/asd/v1/baseData/vehicle/permissions`（或 Gen-2 `permissionList`） | 24 小时本地缓存，自动递归展开子节点并解析 `enabled`/`state` 显式拒绝态 |
| **`getCapabilities(vin, forcePermissions, includeStateFallback)`** | 三通道权限树 + 遥测哨兵值融合解析 | **直接输出 UI 可绑定的 `VehicleCapabilities`**：<br>- `seats`: 精细到 7 个座位各自独立的 `heating` / `ventilation`、`hasFrontHeating` / `hasRearHeating` / `hasThirdRowHeating`、`heatingPositions` / `ventilationPositions` 与 `routeMode`（独立 `seatControl` vs 合并 `airControl` vs 二代）；<br>- `powertrain`: 自动识别 `BEV` / `PHEV` / `ICE`（纯油隐藏充电/电池预热，纯电隐藏发动机/油量）；<br>- 硬件选装布尔值：`sunroof`、`sunshade`、`tailgate`、`frontTrunk`、`steeringWheelHeat`、`fridge`、`petMode`、`sentinelMode` 等；<br>- 方法：`supports(action)`、`unsupportedReason(action)`、`adaptAction(action)`、`enabledControlKeys()`；<br>- 配合 `CheryConfig(autoAdaptControlToCapabilities = true)`（默认开启）自动直走最优座椅路由并裁剪 `QuickHeat`/`QuickCool` 未配备项防 `A00084`；可选 `enforceCapabilityCheck = true` 在发网前本地快速拦截不支持动作 |
| `resolveCapabilities(vehicle, permissions, state)` | 纯离线同步解析 | 无需联网，直接由已有权限节点与车况计算 `VehicleCapabilities` |

### 2.3 全部 43 条安全远程车控（`controlFlow` / `submitControl` / `pollReceipt` / `controlAsync`）

调用方式：`sdk.controlFlow(vin, action).collect { ev -> ... }`（Java 用 `sdk.controlAsync(vin, action, listener)` 自动切主线程）。
- **零卡顿体验**：`<1s` 收到云端 `A00079` 立即发射 `ACCEPTED` + `ticket.optimisticPatch`，回执按 `0.8s→1.0s→1.2s→1.5s→2.0s→2.5s→3.0s` 前密后疏阶梯轮询，终态 `SUCCESS` 后 `+2s / +6s` 自动同步真车快照；超时抛 `CommandUncertainException` **绝不自动重发物理动作**。

| 分类 | `ControlAction` 强类型类 | 对应 `/asc/*` 路径 | 关键入参与说明 |
| :--- | :--- | :--- | :--- |
| **门锁与动力** | `Lock` / `Unlock` | `/asc/v1/vc/lockControl` | `lockType`: `"0"` 锁 / `"1"` 解锁 |
| | `BackLock(lock)` | `/asc/v1/vc/backLockControl` | 后门/尾门锁 |
| | `EngineStart(minutes)` / `EngineStop` | `/asc/v1/vc/engineControl` | `controlType`: `"1"`/`"0"`，`times`: `int` (1–60) |
| | `VehicleStart` / `TempStart(extra)` | `/asc/v1/vc/vehicleStartControl` / `/asc/v3/vc/temp/start` | 整车上电 / 临时启动 |
| **车门窗与灯具** | `WindowClose` / `WindowOpen` / `WindowVent` | `/asc/v1/vc/windowControl` | `controlType`: `"0"` 关 / `"1"` 开 / `"2"` 通风 |
| | `TailgateOpen` / `TailgateClose` | `/asc/v1/vc/tailgateControl` | `controlType`: `"1"`/`"0"` |
| | `FrontTrunk(open)` / `PoweredFrunk(open)` | `/asc/v1/vc/frontTrunkControl` / `/asc/v1/vc/powered/frunk` | 机械/电动前备厢 |
| | `GloveBox(password, extra)` | `/asc/v1/vc/gloveBoxControl` | 电子手套箱 |
| | `Skylight(mode, skylightType)` / `Sunshade(open)` | `/asc/v1/vc/skylightControl` / `/asc/v1/vc/sunshade` | `SkylightMode`: `CLOSE`/`OPEN`/`VENT` |
| | `FindCar(extra)` / `WelcomeLight(on)` / `LowBeam(on)` | `/asc/v1/vc/findCar` / `welcomeLightControl` / `low/beam` | 寻车闪灯鸣笛 / 迎宾灯 / 近光灯 |
| **空调与座椅（14 键 + 自动双路由）** | `Climate(turnOn, temperatureC, minutes, airType, frontDefrosting, backDefrosting, airPurify, seatThermal)` | `/asc/v1/vc/airControl` | `times` 自动转正整数字符串；支持同包附带座椅加热通风 |
| | **`SeatThermal(position, mode, level, minutes, routeViaAir, autoFallbackToAirOnNoPermission)`** | 优先 `/asc/v1/vc/seatControl`，遇 `A00084` 自动安全回退 `/asc/v1/vc/airControl` | 覆盖全部 7 座位（`m`/`p`/`bl`/`bm`/`br`/`thrLeft`/`thrRight`）× 加热(`SeatHeating`)/通风(`SeatAiry`) × `0..3` 档 |
| | `MultiSeatThermal(seats, ...)` | 同上（单包多座） | 批量控制多排座椅 |
| | `SteeringWheelHeat(turnOn, level, useLegacyControlType)` | `/asc/v1/vc/steeringWheelControl` | 方向盘加热 |
| | `FrontWindshield(turnOn, minutes)` / `RearWindowDefrost(turnOn, minutes)` | `/asc/v1/vc/frontWindshieldControl` / `/asc/v1/vc/rear/window/defrosting` | 前/后风挡加热除霜 |
| | `QuickCool(...)` / `QuickHeat(...)` | `/asc/v1/vc/coolingControl` / `/asc/v1/vc/heatingControl` | 使用 `duration`；仅传本车配备子项避免 `A00084` |
| **新能源充电与备车** | `ChargeStartStop(start)` / `ChargeDepth(50..100)` | `/asc/v1/vc/chargeStartStopControl` / `chargeDepthControl` | 启停充电 / 充电上限 SOC |
| | `ChargeAppoint(mainSwitch, plans)` | `/asc/v1/vc/chargeAppointControl` | 预约充电定时计划 |
| | `BatteryPackHeat(turnOn, startMinute)` / `BatteryKeep(turnOn)` | `/asc/v1/vc/batteryPackHeat` / `/asc/v3/vc/battery/keep` | 电池包预热 / 保电维护 |
| | `ChargingFlap(open)` / `ChargingGunUnlock` | `/asc/v1/vc/chargingFlapControl` / `chargingGunControl` | 充电口盖 / 解锁充电枪 |
| | `AppointmentTravel(mainSwitch, plans)` / `AirAppoint(params)` / `EasyTravel(params)` | `/asc/v1/vc/appointmentTravel` / `/asc/v3/vc/ac/appoint` / `/asc/v3/vc/easy/travel` | 预约出行 / 预约空调 / 一键备车 |
| **安防、唤醒与座舱硬件** | `SentinelMode(on)` / `SentinelBook(params)` / `TheftAlarmSwitch(on)` / `EagleEye(on)` | `/asc/v1/vc/sentinel/mode` / `sentinel/book` / `theftAlarm/setSwitch` / `eagle/eye` | 哨兵开关与预约 / 防盗报警 / 千里眼 |
| | `Wakeup` / `TriggerLocation` / `TriggerInspection` / `CheckLowVoltage` | `/asc/v1/vc/wakeup` / `vehicleLocation` / `/asc/v3/vc/inspection` / `/asc/v3/vc/voltage` | 唤醒 T-Box / 主动定位 / 远程体检 / 查低压电瓶 |
| | `PetMode(on)` / `FridgeDoor(open)` / `Refrigerator(on, targetTempC, mode)` | `/asc/v3/vc/pet/mode` / `/asc/v1/vc/fridge/door` / `/asc/v3/vc/refrigerator` | 宠物模式 / 冷暖箱门与控温 |
| **第 2 代专属扩展（`platform=1`）** | `StandbyVehicle(params)` / `ReservationStandbyVehicle(params)` / `ElectricTailControl(params)` / `OpenAirState(params)` / `TripSwitch(enabled, extra)` | `/cheryAppControl/vehicleRemoteControl/vehicleCommand/{standbyVehicle,reservationStandbyVehicle,electricTailControl,openAirState,tripSwitch}` | 仅供第 2 代雄狮 `platform=1` 车辆（三代同时兼容 `ChargeAppoint` 自动映射 `chargeAppint`、`SentinelMode` 映射 `sentinelSwitch`） |
| **万能扩展** | `Raw(kindOrPath, params)` | 任意安全 `/asc/v1/vc/*`、`/asc/v3/vc/*` 或第 2 代 `vehicleCommand/<cmd>` | 物理封禁 3 条 NTSP 与 2 条第 2 代 OTA 写入路径 |

### 2.4 雄狮扩展业务、车机日程、场景魔方、智驾路径、电子围栏、驾驶记录、SIM、私桩与 BFF/Mall
| 业务分类 | SDK 方法（Kotlin / Java 同名） | 对应路径 |
| :--- | :--- | :--- |
| **车况子状态与车辆档案** | `getChargePlans` / `getChargeDepth` / `getTravelPlans` / `getBatteryHeatConfig` / `getInspectionReport` / `getAirStatus` / `getSentinelStatus` / `getTheftStatus` / `getLocationSnapshot` / `getEasyTravelList` / `setEasyTravelOperation` / `getBindList` / `getBindData` / `getPrivacyAuthStatus` / `getVehicleOriginState` / `getVehicleDetailNtsp` / `getEmergencyContact`（只读）/ `getExamVehicleSeries` | `/asd/v1/vehicle/{charge,charge/depth,travel,batteryPackHeat,inspection,air,theft,location,origin}`、`/asd/v1/sub/sentinel`、`/asd/easy/travel/*`、`/asd/v1/baseData/bind/*`、`/asd/vehicleManage/v1/{vehicle/detail,emergency/query}`、`/deuas/user-exam/series`、`/ast/v1/csc/huUser/privacy/checkAuthStatus` |
| **车机日程同步** | `getVehicleSchedules` / `addVehicleSchedule` / `getVehicleScheduleStatus` / `saveVehicleScheduleStatus` / `syncVehicleSchedules` / `searchVehicleSchedules` | `/uaas/user/{getScheduleList,addSchedule,queryScheduleStatus,saveScheduleStatus,syncSchedule,searchScheduleByTitle}` |
| **驾驶记录与分析** | `getDriveRecordState` / `setDriveRecordSwitch` / `getLastDriveRecord` / `getLastDriveDetail` / `getDriveAnalysis` / `getDriveRecords` / `getDailyDriveRecords(vin, day)` / `deleteDriveRecords` / `deleteDriveReports` | `/asd/v1/vehicle/drive/{record/state,record/set,record/last,record/last/detail,analysis,record,record/day,record/delete,report/del}`（第 2 代自动路由 `cloudrivechery` 日行程） |
| **定位设置与围栏 CRUD** | `getLocationSetting` / `setLocationSwitch` / `setPositionSwitch` / `getGeofences` / `getGeofenceWarnRecords` / `createGeofence` / `toggleGeofence` / `deleteGeofence` | `/asd/v1/location/{set/query,set,position/set}`、`/asp/v1/ef/{select,insert,stateChange,delete}`、`/asd/v1/vehicle/fence/warn/record` |
| **导航一键发车** | `sendDestinationToCar(vin, lonGcj02, latGcj02, poiName, address)` | `/asp/v1/sendToCar` |
| **OTA 状态（仅只读）** | `getOtaVersion` / `getOtaProcess` / `getOtaUpgradePlan` / `getOtaUpgradeDetail` | `/asd/v1/ota/{lion/version/query,lion/process/query,upgrade/plan,upgrade/detail}` |
| **场景魔方 QuestCube** | `getSceneCubeList` / `getSceneCubeOsConfig` / `getSceneCubeSquare` / `addSceneCube` / `updateSceneCube` / `deleteSceneCube` / `getSceneCubeShareCode` / `getSceneCubeShareDetail` | `/ast/v1/mc/{list,os/config,square/list,add,update,del,share/code,share/detail}` |
| **高阶智驾记忆路径** | `getAutoDrivePaths` / `getAutoDrivePathDetail` / `modifyAutoDrivePath` / `sortAutoDrivePaths` / `deleteAutoDrivePath` | `/ast/v1/auto/drive/path/{list,detail,modify,sort,del}` |
| **SIM / 千里眼 / 私桩** | `getSimState` / `getRncStatus` / `getSentinelBoxDetail` / `applyClairvoyanceRoom` / `getChargingPiles` | `/acs/sim/v1/state/query`、`/ast/v1/rnc/status`、`/ast/v1/sbx/box/detail`、`/ast/clairvoyance/room/apply`、`/app/v1/chargingpile/queryList` |
| **大 App BFF 账号、审计、收件箱、考试与养车** | `getUserProfile` / `getVehicleDetailSimple` / `setDefaultVehicle` / `getVehicleCoverImages` / `getTspVehicleInfo` / `getTspUserInfoV2` / `isFirstMaintenance` / `getLifetimeBenefits` / `getInsuranceJumpUrl` / `getChargeMapVehicles` / `getChargingStationApply` / `getCarOperateRecords` / `getVehicleSharedRecords`（只读）/ `getTspMessages` / `getUnreadTspMessageCount` / `getInboxMessages` / `getInboxUnreadCount` / `markInboxMessageRead` / `checkRemoteCheckStatus` / `getSentryExamStatus` / `getUserExamList` / `getUserExamDetail` / `savePreferredTemperature` / `getOpenSomeFuncState` / `setOpenSomeFunc` / `getPoiSearchHistory` / `addPoiSearchHistory` / `clearPoiSearchHistory` / `getPrivateChargingPileType` | `web/user/current/details`、`web/chery/car-service/{v2/car-manage/detail-simple,car-manage/*,car-carshare/getOperateRecordList,tsp-message/*,car-poisearch/*,owner/*,Insurance/getJumpUrl,car-temperature/*,car-opensomefunc/*}`、`web/car-service/lifetime/user/alllist`、`web/chargingStation/getUserChargingStationApply`、`web/message/*`、`external/user-exam/{findSentryMode,list,detail}` |
| **Mall 只读车辆主题色与高阶智驾订阅** | `getVehicleThemeColor` / `getSmartDriveStatus` / `getSmartDriveItems` / `getSmartDriveProgress` | `mall-app.chery.cn`: `api/v1/app/vehicle/vehicleThemeColor`、`api/v1/app/item/driver/{queryCurrentAppDriverItemStatus,queryItemsByVin,smartDriveProgressDetail}` |
| **通用安全入口** | `callNtsp(path, vin, extraParams)` / `callBff(path, method, query, body, encrypted)` / `callLegacyV2Data(endpoint, vin, extraParams)` / `getLegacyV2MqttData(vin)` | 物理封禁密码/授权写入/解绑/注销/考试提交/OTA 写入 |

---

## 三、数字钥匙与蓝牙组件（`com.chery.sdk.bridge`）

1. **`CheryOfficialBridge`**：
   - `isOfficialAppInstalled(context)`
   - `openOfficialDigitalKey(context)` → `chery://com.digitalmall.chery/digital_key_home`（官方无感蓝牙钥匙 & RPA 遥控泊车）
   - `openOfficialMyCar(context)` → `chery://com.digitalmall.chery/my_car`
   - `openOfficialApp(context)`
   - `getDigitalKeyCapabilityBoundary()`
2. **`CheryBluetoothMonitor`**（系统普通车机蓝牙只读感知，**不是**蓝牙钥匙、不能蓝牙开锁）：
   - `hasBluetoothConnectPermission(context)`
   - `listPairedCarDevices(context, nameKeywords, macWhitelist)`
   - `observeCarBluetooth(context, nameKeywords, macWhitelist): Flow<CarBluetoothEvent>`
   - `watchLeaveCarLockReminder(context, sdk, vin, delayAfterDisconnectMs = 15_000L)`（离车断连车机蓝牙 15s 后自动走云端查锁车/关窗）

---

## 四、高敏安全红线（SDK 已物理封禁）
- **OTA 刷机写入**：NTSP `/asc/v1/vc/upgrade`、`/asc/v1/vc/appointUpgrade`、`/asc/v3/vc/lion/ota` 与第 2 代 `upgrading`、`setUpgradePlan`
- **控车密码、车辆绑定与授权写入**：`/asd/v1/password/*`、`/asd/vehicleAuthorization/*`、`/asd/vehicleManage/*` 写入（仅放行只读 `vehicle/detail` 与 `emergency/query`）、`/asv/*`、BFF `changePassword`/`changePhone`/`cancellation`/`add|delete|modifyVehicleSharedRecord`/`portalVehicleUnbinding`/`vehicleBindPortal`/`empower/code/`/`ble-authorized/` 与安全考试提交 `external/user-exam/finish`
- **近场 BLE 私有数字钥匙**：受银基 `libingeek-security-engine.so` + 雄狮 `libcarkey.so` + 手机 TEE/SE 硬件证书保护，不提供绕过实现。
