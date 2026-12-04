package com.example.ruichekong

import com.chery.sdk.CheryMessage
import com.chery.sdk.ControlAction
import com.chery.sdk.MessagePage
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.SeatPosition as SdkSeatPosition
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.VehicleState
import com.example.ruichekong.data.CONFIRMED_CABIN_OVERLAY_TTL_MS
import com.example.ruichekong.data.CabinCapabilities
import com.example.ruichekong.data.CabinComfortState
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.NotificationCategory
import com.example.ruichekong.data.NotificationCenterState
import com.example.ruichekong.data.NotificationPageSlice
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.RuiNotificationItem
import com.example.ruichekong.data.STEERING_HEAT_DENIED_KEY
import com.example.ruichekong.data.SeatCapability
import com.example.ruichekong.data.SeatLayoutOverride
import com.example.ruichekong.data.SeatPosition
import com.example.ruichekong.data.SeatThermalMode
import com.example.ruichekong.data.SeatThermalState
import com.example.ruichekong.data.applyMarkReadOutcome
import com.example.ruichekong.data.cleanNotificationBody
import com.example.ruichekong.data.mapSdkMessagePage
import com.example.ruichekong.data.mergeCabinOverlayForControl
import com.example.ruichekong.data.mergeNotificationCategoryResult
import com.example.ruichekong.data.patchAirHintsWithCabinOverlay
import com.example.ruichekong.data.reconcileVehicleStateWithCabinOverlay
import com.example.ruichekong.data.sanitizeNotificationText
import com.example.ruichekong.data.sanitizeVehicleState
import com.example.ruichekong.data.parseAirStatusCabinSnapshot
import com.example.ruichekong.data.parseCarOperateRecords
import com.example.ruichekong.data.parseInboxMessageTypeCodes
import com.example.ruichekong.data.parseInboxMessages
import com.example.ruichekong.data.parseNotificationUnreadCount
import com.example.ruichekong.data.parseTspMessages
import com.example.ruichekong.data.resolveCabinCapabilities
import com.example.ruichekong.data.resolveVehicleControlCapabilities
import com.example.ruichekong.data.resolveWireControlAction
import com.example.ruichekong.data.seatChannelKey
import com.example.ruichekong.data.syncCabinComfortFromState
import com.example.ruichekong.ui.screens.climateTempFraction
import com.example.ruichekong.ui.screens.climateTempFromFraction
import com.example.ruichekong.ui.screens.climateThermalZoneLabel
import com.example.ruichekong.ui.screens.nextSeatThermalLevel
import com.example.ruichekong.ui.screens.resolveDefaultSelectedSeat
import com.example.ruichekong.ui.screens.snapClimateTempC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CabinAndNotificationTest {

    @Test
    fun parseAirStatusFiltersSentinelsAndExtractsSeats() {
        val payload = mapOf(
            "data" to mapOf(
                "mSeatHeating" to 2,
                "pSeatHeating" to 0,
                "blSeatHeating" to 255,
                "brSeatHeating" to "0xFF",
                "mSeatAiry" to 0,
                "pSeatAiry" to 1,
                "blSeatAiry" to 65535,
                "steeringWheelHeating" to 1,
                "backDefrosting" to 0,
                "airPurify" to 1,
            ),
        )
        val hints = parseAirStatusCabinSnapshot(payload)
        assertEquals(setOf(SeatPosition.Driver, SeatPosition.Passenger), hints.seatHeatPresent)
        assertEquals(setOf(SeatPosition.Driver, SeatPosition.Passenger), hints.seatVentPresent)
        assertEquals(2, hints.seatHeatLevels[SeatPosition.Driver])
        assertEquals(1, hints.seatVentLevels[SeatPosition.Passenger])
        assertTrue(hints.steeringHeatPresent)
        assertEquals(true, hints.steeringHeatOn)
        assertTrue(hints.rearDefrostPresent)
        assertEquals(false, hints.rearDefrostOn)
        assertTrue(hints.airPurifyPresent)
        assertEquals(true, hints.airPurifyOn)
    }

    @Test
    fun resolveCabinCapabilitiesUsesAirHintsAndSupportsSixSeatOverride() {
        val emptyState = VehicleState(
            vinKey = "test_vin",
            vinMasked = "LVVD*********1234",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-03 20:00:00",
            fetchedAtMs = 1_796_300_000_000L,
        )
        val airHints = parseAirStatusCabinSnapshot(
            mapOf(
                "mSeatHeating" to 0,
                "pSeatHeating" to 0,
                "mSeatAiry" to 0,
                "pSeatAiry" to 0,
            ),
        )
        val autoCaps = resolveCabinCapabilities(
            state = emptyState,
            permissions = emptyList(),
            isDemoMode = false,
            seatOverride = SeatLayoutOverride.Auto,
            airHints = airHints,
        )
        assertTrue(autoCaps.seat(SeatPosition.Driver).heat)
        assertTrue(autoCaps.seat(SeatPosition.Driver).vent)
        assertTrue(autoCaps.seat(SeatPosition.Passenger).heat)
        assertFalse(autoCaps.seat(SeatPosition.RearLeft).any)
        assertFalse(autoCaps.prefersSixSeatCanvas(CarModelPreset.FulwinA9L, SeatLayoutOverride.Auto))
        assertEquals("空调状态校验", autoCaps.sourceLabel)

        val sixCaps = resolveCabinCapabilities(
            state = emptyState,
            permissions = listOf(PermissionNode(code = "lock", id = "1", pid = "0", text = "锁车")),
            isDemoMode = false,
            seatOverride = SeatLayoutOverride.SixSeats,
            airHints = airHints,
        )
        assertTrue(sixCaps.seat(SeatPosition.ThirdLeft).heat)
        assertTrue(sixCaps.seat(SeatPosition.ThirdRight).heat)
        assertTrue(sixCaps.prefersSixSeatCanvas(CarModelPreset.Tiggo9, SeatLayoutOverride.SixSeats))

        val comfort = syncCabinComfortFromState(
            state = emptyState,
            airHints = parseAirStatusCabinSnapshot(mapOf("mSeatHeating" to 3, "airPurify" to 1)),
        )
        assertEquals(SeatThermalMode.Heat, comfort.seat(SeatPosition.Driver).mode)
        assertEquals(3, comfort.seat(SeatPosition.Driver).level)
        assertTrue(comfort.airPurifyOn)
    }

    @Test
    fun nextSeatThermalLevelCyclesThreeToZeroAndSwitchesCleanly() {
        assertEquals(3, nextSeatThermalLevel(SeatThermalState(), SeatThermalMode.Heat))
        assertEquals(2, nextSeatThermalLevel(SeatThermalState(SeatThermalMode.Heat, 3), SeatThermalMode.Heat))
        assertEquals(1, nextSeatThermalLevel(SeatThermalState(SeatThermalMode.Heat, 2), SeatThermalMode.Heat))
        assertEquals(0, nextSeatThermalLevel(SeatThermalState(SeatThermalMode.Heat, 1), SeatThermalMode.Heat))
        // 加热中直接点通风 → 从通风 3 档起步
        assertEquals(3, nextSeatThermalLevel(SeatThermalState(SeatThermalMode.Heat, 2), SeatThermalMode.Vent))
    }

    @Test
    fun notificationParsersHandleFormatsAndRedactPii() {
        assertEquals(5, parseNotificationUnreadCount(5))
        assertEquals(3, parseNotificationUnreadCount(mapOf("data" to mapOf("unReadCount" to "3"))))
        assertEquals(4, parseNotificationUnreadCount(mapOf("vehicleUnread" to 1, "systemUnread" to 3)))

        val tspPayload = mapOf(
            "records" to listOf(
                mapOf(
                    "id" to "t1",
                    "msgTitle" to "车门未关提醒",
                    "msgContent" to "车辆 LVVDB11B0PD123456 左前门未关，联系 13812345678",
                    "createTime" to "2026-12-03 20:15:00",
                    "isRead" to 0,
                ),
            ),
        )
        val alerts = parseTspMessages(tspPayload)
        assertEquals(1, alerts.size)
        assertEquals(NotificationCategory.VehicleAlert, alerts[0].category)
        assertFalse(alerts[0].isRead)
        assertFalse(alerts[0].content.contains("LVVDB11B0PD123456"))
        assertFalse(alerts[0].content.contains("13812345678"))
        assertTrue(alerts[0].content.contains("LVVD*********3456"))
        assertTrue(alerts[0].content.contains("138****5678"))

        val inboxPayload = mapOf(
            "data" to mapOf(
                "list" to listOf(
                    mapOf(
                        "messageId" to "m99",
                        "title" to "保养到期通知",
                        "content" to "请及时预约首保",
                        "readFlag" to "0",
                        "sendTime" to 1796300000000L,
                    ),
                ),
            ),
        )
        val inbox = parseInboxMessages(inboxPayload)
        assertEquals(1, inbox.size)
        assertTrue(inbox[0].canMarkRead)
        assertFalse(inbox[0].isRead)
        assertEquals("m99", inbox[0].id)

        val opPayload = mapOf(
            "rows" to listOf(
                mapOf(
                    "recordId" to "op1",
                    "operateName" to "远程开启空调",
                    "operateResult" to "success",
                    "operator" to "13987654321",
                    "operateTime" to "2026-12-03 19:30:00",
                ),
            ),
        )
        val ops = parseCarOperateRecords(opPayload)
        assertEquals(1, ops.size)
        assertEquals("成功", ops[0].statusTag)
        assertFalse(ops[0].content.contains("13987654321"))
        assertTrue(ops[0].content.contains("139****4321"))
    }

    @Test
    fun hidesUnpermittedSeatsAndFiltersFiveSeatZeroTemplateFlood() {
        val fiveSeatZeroState = VehicleState(
            vinKey = "vk_a9l",
            vinMasked = "LNNA*********2165",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-04 07:30:00",
            fetchedAtMs = 1_796_300_000_000L,
            seatHeating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_center" to 0, "rear_right" to 0),
            seatVentilating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_center" to 0, "rear_right" to 0),
        )

        // 1. 官方 ctlAirFSeat*（副驾使用 F 编码）+ ctlAirDSeat*：精准仅显示主副驾，隐藏全部后排
        val officialFrontPerms = listOf(
            PermissionNode("ctlAir", "1", "0", "空调"),
            PermissionNode("ctlAirDSeatHeating", "2", "1", "主驾加热"),
            PermissionNode("ctlAirFSeatHeating", "3", "1", "副驾加热"),
            PermissionNode("ctlAirDSeatVentilate", "4", "1", "主驾通风"),
            PermissionNode("ctlAirFSeatVentilate", "5", "1", "副驾通风"),
        )
        val officialCaps = resolveCabinCapabilities(fiveSeatZeroState, officialFrontPerms, isDemoMode = false)
        assertTrue(officialCaps.seat(SeatPosition.Driver).heat)
        assertTrue(officialCaps.seat(SeatPosition.Driver).vent)
        assertTrue(officialCaps.seat(SeatPosition.Passenger).heat)
        assertTrue(officialCaps.seat(SeatPosition.Passenger).vent)
        assertFalse(officialCaps.seat(SeatPosition.RearLeft).any)
        assertFalse(officialCaps.seat(SeatPosition.RearCenter).any)
        assertFalse(officialCaps.seat(SeatPosition.RearRight).any)

        // 2. 完整 ctl* 远控权限树且无任何座椅节点：所有 0 值模板座椅一律隐藏
        val noSeatCtlPerms = listOf(
            PermissionNode("ctlLock", "1", "0", "门锁"),
            PermissionNode("ctlAirOpen", "2", "0", "开启空调"),
            PermissionNode("ctlWindow", "3", "0", "车窗"),
        )
        val noSeatCaps = resolveCabinCapabilities(fiveSeatZeroState, noSeatCtlPerms, isDemoMode = false)
        assertFalse(noSeatCaps.hasAnySeatThermal)

        // 3. 仅返回 V_C_* 车况查询节点 + 5 座全 0 平台模板占位（含 rear_center=0）：过滤全部后排模板占位，仅留前排
        val statusOnlyPerms = listOf(
            PermissionNode("V_C_20205", "20205", "202", "车锁状态"),
            PermissionNode("V_C_20206", "20206", "202", "空调状态"),
        )
        val filteredCaps = resolveCabinCapabilities(fiveSeatZeroState, statusOnlyPerms, isDemoMode = false)
        assertTrue(filteredCaps.seat(SeatPosition.Driver).heat)
        assertTrue(filteredCaps.seat(SeatPosition.Passenger).vent)
        assertFalse(filteredCaps.seat(SeatPosition.RearLeft).any)
        assertFalse(filteredCaps.seat(SeatPosition.RearCenter).any)
        assertFalse(filteredCaps.seat(SeatPosition.RearRight).any)

        // 4. 云端拒权自动隐藏记录（deniedSeatChannels）在 Auto 模式下精准剔除无权通道
        val deniedCaps = resolveCabinCapabilities(
            state = fiveSeatZeroState,
            permissions = statusOnlyPerms,
            isDemoMode = false,
            deniedSeatChannels = setOf(
                seatChannelKey(SeatPosition.Passenger, SeatThermalMode.Vent),
                seatChannelKey(SeatPosition.Driver, SeatThermalMode.Vent),
            ),
        )
        assertTrue(deniedCaps.seat(SeatPosition.Driver).heat)
        assertFalse(deniedCaps.seat(SeatPosition.Driver).vent)
        assertTrue(deniedCaps.seat(SeatPosition.Passenger).heat)
        assertFalse(deniedCaps.seat(SeatPosition.Passenger).vent)
    }

    @Test
    fun keepsSteeringHeatOnStatusOnlyPermissionsAndRespectsDenial() {
        val state = VehicleState(
            vinKey = "vk_a9l",
            vinMasked = "LNNA*********2165",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-04 08:00:00",
            fetchedAtMs = 1_796_305_000_000L,
            steeringHeatOn = false,
            seatHeating = mapOf("driver" to 0, "passenger" to 0),
        )
        // 风云 A9L 类 39 个 V_C_* 只读状态节点：必须保留方向盘加热入口
        val statusOnlyPerms = listOf(
            PermissionNode("V_C_20205", "20205", "202", "车锁状态"),
            PermissionNode("V_C_20206", "20206", "202", "空调状态"),
        )
        val caps = resolveCabinCapabilities(state, statusOnlyPerms, isDemoMode = false)
        assertTrue(caps.steeringHeat)

        // 若云端返回明确 ctl* 权限树且无方向盘权限，则隐藏
        val explicitCtlWithoutSteering = listOf(
            PermissionNode("ctlLock", "1", "0", "门锁"),
            PermissionNode("ctlAirOpen", "2", "0", "开启空调"),
        )
        val noSteerCaps = resolveCabinCapabilities(state, explicitCtlWithoutSteering, isDemoMode = false)
        assertFalse(noSteerCaps.steeringHeat)

        // 若运行期收到 A00084 拒权，则在 Auto 模式下自动隐藏
        val deniedSteerCaps = resolveCabinCapabilities(
            state = state,
            permissions = statusOnlyPerms,
            isDemoMode = false,
            deniedSeatChannels = setOf(STEERING_HEAT_DENIED_KEY),
        )
        assertFalse(deniedSteerCaps.steeringHeat)
    }

    @Test
    fun mapsSentinelAndLegacySteeringWireActionsToOfficialProtocol() {
        // SDK 1.6.0 已原生修复三代哨兵、二代哨兵、二代方向盘加热与二代关窗，宿主直接透传强类型 ControlAction
        assertEquals(
            ControlAction.SentinelMode(true),
            resolveWireControlAction(PlatformKind.NTSP_V3, ControlAction.SentinelMode(true)),
        )
        assertEquals(
            ControlAction.SentinelMode(false),
            resolveWireControlAction(PlatformKind.NTSP_V3, ControlAction.SentinelMode(false)),
        )
        assertEquals(
            ControlAction.SentinelMode(true),
            resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.SentinelMode(true)),
        )
        assertEquals(
            ControlAction.SteeringWheelHeat(true),
            resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.SteeringWheelHeat(true)),
        )
        assertEquals(
            ControlAction.WindowClose,
            resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.WindowClose),
        )
        // 其他有独立用途的 Raw 调用仍原样保留
        val rawAction = ControlAction.Raw("/asc/v1/vc/custom", mapOf("k" to 1))
        assertEquals(rawAction, resolveWireControlAction(PlatformKind.NTSP_V3, rawAction))
    }

    @Test
    fun resolvesOfficialSentinelPermissionCodesForGen3AndGen2() {
        val baseV2State = VehicleState(
            vinKey = "vk_v2",
            vinMasked = "LNNB*********2938",
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-04 08:00:00",
            fetchedAtMs = 1_796_305_000_000L,
            sentinelMode = false,
        )
        // 二代无 00766 权限且未开启：不显示哨兵按钮
        val v2NoPerm = resolveVehicleControlCapabilities(
            state = baseV2State,
            permissions = emptyList(),
            powertrain = PowertrainType.PHEV,
            isDemoMode = false,
            vehiclePlatform = PlatformKind.LEGACY_TSP_V2,
        )
        assertFalse(v2NoPerm.sentinel)

        // 二代含官方 00766 权限码：开放哨兵入口
        val v2WithPerm = resolveVehicleControlCapabilities(
            state = baseV2State,
            permissions = listOf(PermissionNode("00766", "00766", "0", "")),
            powertrain = PowertrainType.PHEV,
            isDemoMode = false,
            vehiclePlatform = PlatformKind.LEGACY_TSP_V2,
        )
        assertTrue(v2WithPerm.sentinel)

        // 三代含官方 214 权限码：即使车况暂未回报也开放哨兵入口
        val v3WithPerm = resolveVehicleControlCapabilities(
            state = baseV2State.copy(platform = PlatformKind.NTSP_V3, sentinelMode = null),
            permissions = listOf(PermissionNode("214", "214", "0", "")),
            powertrain = PowertrainType.PHEV,
            isDemoMode = false,
            vehiclePlatform = PlatformKind.NTSP_V3,
        )
        assertTrue(v3WithPerm.sentinel)
    }

    @Test
    fun resolvesOfficialNumericSeatPermissionIdsAndSuppressesZeroRearVentFallback() {
        val fourSeatZeroState = VehicleState(
            vinKey = "vk_four_zero",
            vinMasked = "LNNA*********2165",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-04 09:00:00",
            fetchedAtMs = 1_796_310_000_000L,
            steeringHeatOn = false,
            seatHeating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
            seatVentilating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
        )

        // 1. 官方三代数字权限 ID：前排加热+通风 (20609..20612) + 后排加热 (21305/21306) + 方向盘 (20081)，无后排通风 (21307/21308)
        val numericPerms = listOf(
            PermissionNode("", "20609", "206", ""),
            PermissionNode("", "20610", "206", ""),
            PermissionNode("", "20611", "206", ""),
            PermissionNode("", "20612", "206", ""),
            PermissionNode("", "21305", "213", ""),
            PermissionNode("", "21306", "213", ""),
            PermissionNode("", "20081", "200", ""),
        )
        val numericCaps = resolveCabinCapabilities(fourSeatZeroState, numericPerms, isDemoMode = false)
        assertEquals("实车权限树", numericCaps.sourceLabel)
        assertTrue(numericCaps.steeringHeat)
        assertTrue(numericCaps.seat(SeatPosition.Driver).heat)
        assertTrue(numericCaps.seat(SeatPosition.Driver).vent)
        assertTrue(numericCaps.seat(SeatPosition.Passenger).heat)
        assertTrue(numericCaps.seat(SeatPosition.Passenger).vent)
        assertTrue(numericCaps.seat(SeatPosition.RearLeft).heat)
        assertTrue(numericCaps.seat(SeatPosition.RearRight).heat)
        assertFalse(numericCaps.seat(SeatPosition.RearLeft).vent)
        assertFalse(numericCaps.seat(SeatPosition.RearRight).vent)

        // 2. 官方二代数字 cmdCode（00800/00801/00805/00806 + 00718）：仅开放二代可映射的主驾加热通风与方向盘，绝不提供未映射的副驾/后排或自定义空调温度
        val gen2Perms = listOf(
            PermissionNode("00800", "00800", "0", ""),
            PermissionNode("00801", "00801", "0", ""),
            PermissionNode("00805", "00805", "0", ""),
            PermissionNode("00806", "00806", "0", ""),
            PermissionNode("00718", "00718", "0", ""),
        )
        val gen2Caps = resolveCabinCapabilities(
            state = fourSeatZeroState.copy(platform = PlatformKind.LEGACY_TSP_V2),
            permissions = gen2Perms,
            isDemoMode = false,
            vehiclePlatform = PlatformKind.LEGACY_TSP_V2,
        )
        assertTrue(gen2Caps.steeringHeat)
        assertTrue(gen2Caps.seat(SeatPosition.Driver).heat)
        assertTrue(gen2Caps.seat(SeatPosition.Driver).vent)
        assertFalse(gen2Caps.seat(SeatPosition.Passenger).any)
        assertFalse(gen2Caps.seat(SeatPosition.RearLeft).any)
        assertFalse(gen2Caps.seat(SeatPosition.RearRight).any)
        assertFalse(gen2Caps.supportsCustomClimateTemp)
        assertFalse(gen2Caps.quickCool)
        assertFalse(gen2Caps.frontDefrost)
        assertFalse(gen2Caps.rearDefrost)
        assertFalse(gen2Caps.airPurify)

        // 3. 仅有 V_C_* 只读节点 + 无 rear_center 的 4 座全 0 遥测（含 airHints 同样报 0）：绝不凭 0 值误显后排通风
        val statusOnlyPlusSentinel = listOf(
            PermissionNode("V_C_20205", "20205", "202", "车锁状态"),
            PermissionNode("214", "214", "0", "哨兵模式"),
        )
        val fourSeatZeroAirHints = parseAirStatusCabinSnapshot(
            mapOf(
                "mSeatHeating" to 0,
                "pSeatHeating" to 0,
                "blSeatHeating" to 0,
                "brSeatHeating" to 0,
                "mSeatAiry" to 0,
                "pSeatAiry" to 0,
                "blSeatAiry" to 0,
                "brSeatAiry" to 0,
            ),
        )
        val fallbackCaps = resolveCabinCapabilities(
            state = fourSeatZeroState,
            permissions = statusOnlyPlusSentinel,
            isDemoMode = false,
            airHints = fourSeatZeroAirHints,
        )
        assertTrue(fallbackCaps.seat(SeatPosition.Driver).heat)
        assertTrue(fallbackCaps.seat(SeatPosition.Driver).vent)
        assertTrue(fallbackCaps.seat(SeatPosition.Passenger).heat)
        assertTrue(fallbackCaps.seat(SeatPosition.Passenger).vent)
        assertTrue(fallbackCaps.seat(SeatPosition.RearLeft).heat)
        assertTrue(fallbackCaps.seat(SeatPosition.RearRight).heat)
        assertFalse(fallbackCaps.seat(SeatPosition.RearLeft).vent)
        assertFalse(fallbackCaps.seat(SeatPosition.RearRight).vent)
    }

    @Test
    fun notificationStateDistinguishesEmptyFromFailureAndProtectsMarkRead() {
        // 1. UnreadCountModel 不重复累加 totalUnreadCount，且支持 tsp-message/getUnread 布尔值
        val officialUnread = mapOf(
            "interactMessageUnreadCount" to 1,
            "systemMessageUnreadCount" to 2,
            "tradeMessageUnreadCount" to 0,
            "mutualAssistanceUnreadCount" to 0,
            "totalUnreadCount" to 3,
        )
        assertEquals(3, parseNotificationUnreadCount(officialUnread))
        assertEquals(1, parseNotificationUnreadCount(true))
        assertEquals(0, parseNotificationUnreadCount(false))

        // 2. 官方 MessageDetailsBean 反向 unread 字段与 MessageListBean messageTypeCode 提取
        val listBeanPayload = listOf(
            mapOf("messageTypeCode" to "SYSTEM_MESSAGE", "messageTypeName" to "系统通知", "title" to "欢迎使用", "unread" to 1),
            mapOf("messageTypeCode" to "TRADE_MESSAGE", "messageTypeName" to "服务通知", "title" to "工单完成", "unread" to 0),
        )
        assertEquals(listOf("SYSTEM_MESSAGE", "TRADE_MESSAGE"), parseInboxMessageTypeCodes(listBeanPayload))
        val parsedSummary = parseInboxMessages(listBeanPayload)
        assertEquals(2, parsedSummary.size)
        assertFalse(parsedSummary[0].isRead)
        assertTrue(parsedSummary[1].isRead)

        // 3. SDK 1.6.0 MessagePage 映射：脱敏手机号/VIN，区分可标记已读与分页 hasNext
        val sdkPage = MessagePage(
            items = listOf(
                CheryMessage(
                    id = "msg_1001",
                    title = "车门未锁提醒",
                    content = "车辆 LVVDB11B0PD123456 联系人 13812345678",
                    time = "2026-12-04 10:00:00",
                    read = false,
                ),
            ),
            pageNum = 1,
            hasNext = true,
        )
        val inboxSlice = mapSdkMessagePage(sdkPage, NotificationCategory.Inbox)
        assertEquals(1, inboxSlice.items.size)
        assertTrue(inboxSlice.hasNext)
        assertTrue(inboxSlice.items[0].canMarkRead)
        assertFalse(inboxSlice.items[0].isRead)
        assertFalse(inboxSlice.items[0].content.contains("LVVDB11B0PD123456"))
        assertFalse(inboxSlice.items[0].content.contains("13812345678"))
        assertTrue(inboxSlice.items[0].content.contains("LVVD*********3456"))
        assertTrue(inboxSlice.items[0].content.contains("138****5678"))

        val alertSlice = mapSdkMessagePage(sdkPage, NotificationCategory.VehicleAlert)
        assertFalse(alertSlice.items[0].canMarkRead)

        // 4. 明确区分「请求失败」与「成功为空」：失败时绝不显示成空列表无错误，也不会抹掉已有条目
        val failedEmpty = mergeNotificationCategoryResult(
            current = NotificationCenterState(),
            category = NotificationCategory.Inbox,
            result = Result.failure(IllegalStateException("网关 502")),
            append = false,
            errorFormatter = { it.message ?: "请求失败" },
        )
        assertTrue(failedEmpty.itemsFor(NotificationCategory.Inbox).isEmpty())
        assertEquals("网关 502", failedEmpty.errorFor(NotificationCategory.Inbox))
        assertFalse(NotificationCategory.Inbox in failedEmpty.loadedCategories)

        // 成功为空：清除错误并标记已加载，UI 才展示空态
        val successEmpty = mergeNotificationCategoryResult(
            current = failedEmpty,
            category = NotificationCategory.Inbox,
            result = Result.success(NotificationPageSlice(emptyList(), pageNum = 1, hasNext = false)),
            append = false,
            errorFormatter = { it.message ?: "请求失败" },
        )
        assertTrue(successEmpty.itemsFor(NotificationCategory.Inbox).isEmpty())
        assertNull(successEmpty.errorFor(NotificationCategory.Inbox))
        assertTrue(NotificationCategory.Inbox in successEmpty.loadedCategories)

        // 已有条目后刷新失败：保留既有条目并保留错误提示
        val withItem = mergeNotificationCategoryResult(
            current = successEmpty.copy(unreadCount = 1, inboxUnreadCount = 1),
            category = NotificationCategory.Inbox,
            result = Result.success(inboxSlice),
            append = false,
            errorFormatter = { it.message ?: "请求失败" },
        )
        assertEquals(1, withItem.inboxMessages.size)
        assertTrue(withItem.hasNextFor(NotificationCategory.Inbox))

        val failedRefresh = mergeNotificationCategoryResult(
            current = withItem,
            category = NotificationCategory.Inbox,
            result = Result.failure(IllegalStateException("网络超时")),
            append = false,
            errorFormatter = { it.message ?: "请求失败" },
        )
        assertEquals(1, failedRefresh.inboxMessages.size)
        assertEquals("网络超时", failedRefresh.errorFor(NotificationCategory.Inbox))

        // 分页加载更多：追加去重并推进页码
        val page2Slice = NotificationPageSlice(
            items = listOf(
                inboxSlice.items[0],
                RuiNotificationItem(
                    id = "msg_1002",
                    category = NotificationCategory.Inbox,
                    title = "第二页消息",
                    content = "服务提醒",
                    timeText = "12-04 09:00",
                    isRead = true,
                    canMarkRead = true,
                ),
            ),
            pageNum = 2,
            hasNext = false,
        )
        val afterPage2 = mergeNotificationCategoryResult(
            current = failedRefresh,
            category = NotificationCategory.Inbox,
            result = Result.success(page2Slice),
            append = true,
            errorFormatter = { it.message ?: "请求失败" },
        )
        assertEquals(2, afterPage2.inboxMessages.size)
        assertEquals(2, afterPage2.pageFor(NotificationCategory.Inbox))
        assertFalse(afterPage2.hasNextFor(NotificationCategory.Inbox))
        assertNull(afterPage2.errorFor(NotificationCategory.Inbox))

        // 5. 标记已读失败时绝不假报成功或扣减未读数；仅服务端确认成功后再更新
        val unreadItem = afterPage2.inboxMessages.first()
        val failedMarkRead = applyMarkReadOutcome(
            current = afterPage2,
            item = unreadItem,
            result = Result.failure(IllegalStateException("接口不可用")),
            errorFormatter = { it.message ?: "失败" },
        )
        assertFalse(failedMarkRead.inboxMessages.first().isRead)
        assertEquals(1, failedMarkRead.inboxUnreadCount)
        assertEquals(1, failedMarkRead.unreadCount)
        assertNotNull(failedMarkRead.errorFor(NotificationCategory.Inbox))
        assertTrue(failedMarkRead.errorFor(NotificationCategory.Inbox)!!.contains("标记已读失败"))

        val succeededMarkRead = applyMarkReadOutcome(
            current = failedMarkRead,
            item = unreadItem,
            result = Result.success(Unit),
            errorFormatter = { it.message ?: "失败" },
        )
        assertTrue(succeededMarkRead.inboxMessages.first().isRead)
        assertEquals(0, succeededMarkRead.inboxUnreadCount)
        assertEquals(0, succeededMarkRead.unreadCount)
        assertNull(succeededMarkRead.errorFor(NotificationCategory.Inbox))
    }

    @Test
    fun sanitizesHtmlCssDoubleEscapedAndJsonNotificationBodiesWithoutLeakingPii() {
        // 1. 完整 HTML + <style> CSS + <script> + 实体 + 手机号/VIN 脱敏
        val htmlNotice = """
            <!DOCTYPE html>
            <html>
            <head><style>body { color: #333; font-size: 14px; } .btn { display: block; }</style><script>alert(1)</script></head>
            <body>
                <!-- comment -->
                <div class="wrap">
                    <p style="font-weight:bold">尊敬的风云车主&nbsp;您好：</p>
                    <p>车辆&nbsp;LVVDB11B0PD123456&nbsp;已完成&ldquo;OTA 升级&rdquo;，客服热线 13812345678。<br/>感谢支持！</p>
                    <ul><li>优化充电功率显示</li><li>提升系统稳定性</li></ul>
                    <img src="https://cdn.chery.cn/banner.png" style="width:100%" />
                </div>
            </body>
            </html>
        """.trimIndent()
        val cleaned = sanitizeNotificationText(htmlNotice, preserveLineBreaks = true)
        assertFalse(cleaned.contains("<"))
        assertFalse(cleaned.contains("font-size"))
        assertFalse(cleaned.contains("alert(1)"))
        assertFalse(cleaned.contains("&nbsp;"))
        assertFalse(cleaned.contains("LVVDB11B0PD123456"))
        assertFalse(cleaned.contains("13812345678"))
        assertTrue(cleaned.contains("尊敬的风云车主 您好："))
        assertTrue(cleaned.contains("LVVD*********3456"))
        assertTrue(cleaned.contains("138****5678"))
        assertTrue(cleaned.contains("“OTA 升级”"))
        assertTrue(cleaned.contains("• 优化充电功率显示"))

        // 2. 双重转义 HTML（&amp;lt;p&amp;gt;）与截断标签碎片
        val doubleEscaped = "&amp;lt;p style=&amp;quot;color:red&amp;quot;&amp;gt;今晚 22:00 系统维护&amp;lt;/p&amp;gt;<span style=\"font"
        val cleanedEscaped = sanitizeNotificationText(doubleEscaped, preserveLineBreaks = false)
        assertEquals("今晚 22:00 系统维护", cleanedEscaped)

        // 3. JSON 封装正文提取人类可读文案（丢弃技术字段）
        val jsonBody = """{"type":"ACTIVITY","jumpUrl":"https://chery.cn/a","title":"春季保养礼遇","content":"<p>进站享免费检测</p>"}"""
        val cleanedJson = sanitizeNotificationText(jsonBody, preserveLineBreaks = true)
        assertFalse(cleanedJson.contains("jumpUrl"))
        assertFalse(cleanedJson.contains("{"))
        assertTrue(cleanedJson.contains("进站享免费检测"))
        assertTrue(cleanedJson.contains("春季保养礼遇"))

        // 4. 纯图 HTML 通知优雅兜底，绝不残留 <img 代码
        val imageOnly = """<p><img src="https://cdn.chery.cn/promo.jpg" width="750"/></p>"""
        val imgBody = cleanNotificationBody(imageOnly, fallbackTitle = "会员活动")
        assertEquals("图文通知（含图片排版内容）", imgBody)

        // 5. mapSdkMessagePage 端到端自动清洗 HTML 正文与标题
        val sdkPage = MessagePage(
            items = listOf(
                CheryMessage(
                    id = "html_1",
                    title = "<span>服务提醒&nbsp;</span>",
                    content = "<style>.a{color:red}</style><p>您的爱车已预约首保</p>",
                    time = "2026-12-04 13:00:00",
                    read = false,
                ),
            ),
            pageNum = 1,
            hasNext = false,
        )
        val mapped = mapSdkMessagePage(sdkPage, NotificationCategory.Inbox).items.single()
        assertEquals("服务提醒", mapped.title)
        assertEquals("您的爱车已预约首保", mapped.content)
    }

    @Test
    fun climateThermalSliderMathAndDefaultSeatFocusWorkAccurately() {
        // 1. 空调温控滑块 0.5°C 精准吸附与边界夹紧
        assertEquals(16.0, snapClimateTempC(12.0), 0.001)
        assertEquals(32.0, snapClimateTempC(38.0), 0.001)
        assertEquals(24.0, snapClimateTempC(24.12), 0.001)
        assertEquals(24.5, snapClimateTempC(24.38), 0.001)

        assertEquals(0.0f, climateTempFraction(16.0), 0.001f)
        assertEquals(0.5f, climateTempFraction(24.0), 0.001f)
        assertEquals(1.0f, climateTempFraction(32.0), 0.001f)
        assertEquals(16.0, climateTempFromFraction(-0.2f), 0.001)
        assertEquals(24.0, climateTempFromFraction(0.5f), 0.001)
        assertEquals(32.0, climateTempFromFraction(1.4f), 0.001)

        assertEquals("强冷", climateThermalZoneLabel(17.5))
        assertEquals("清凉", climateThermalZoneLabel(20.5))
        assertEquals("舒适", climateThermalZoneLabel(24.0))
        assertEquals("温暖", climateThermalZoneLabel(27.0))
        assertEquals("强暖", climateThermalZoneLabel(30.5))

        // 2. 座椅聚焦默认优先选择运行中的座位，其次首个具备能力的座位
        val caps = CabinCapabilities(
            seats = mapOf(
                SeatPosition.Driver to SeatCapability(heat = true, vent = true),
                SeatPosition.Passenger to SeatCapability(heat = true, vent = true),
            ),
        )
        assertEquals(SeatPosition.Driver, resolveDefaultSelectedSeat(caps, CabinComfortState()))
        val passengerActive = CabinComfortState(
            seats = mapOf(SeatPosition.Passenger to SeatThermalState(SeatThermalMode.Vent, 2)),
        )
        assertEquals(SeatPosition.Passenger, resolveDefaultSelectedSeat(caps, passengerActive))
        assertNull(resolveDefaultSelectedSeat(CabinCapabilities(), CabinComfortState()))
    }

    @Test
    fun seatVentilationActivePersistsAcrossStaleRtDataRawAliasesAndAirSync() {
        val t0 = 1_796_300_000_000L

        // 1. rtData 原始字段中的座椅通风别名（mSeatAiry / pSeatVentilationState / lSeatVentilateState2）自动补全，且 mSeatVentilateState2 不误吞主驾
        val rawState = VehicleState(
            vinKey = "v1",
            vinMasked = "LNNA*********2165",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-04 19:50:00",
            fetchedAtMs = t0,
            seatVentilating = mapOf("driver" to 0),
            rawRedacted = mapOf(
                "mSeatAiry" to 3,
                "pSeatVentilationState" to "2.0",
                "lSeatVentilateState2" to "1",
                "mSeatVentilateState2" to 0,
            ),
        )
        val cleaned = sanitizeVehicleState(rawState)
        assertEquals(3, cleaned.seatVentilating["driver"])
        assertEquals(2, cleaned.seatVentilating["passenger"])
        assertEquals(1, cleaned.seatVentilating["rear_left"])
        assertEquals(0, cleaned.seatVentilating["rear_mid"])

        // 2. rtData 报 0 而 /asd/v1/vehicle/air 已报通风 3 档：syncCabinComfortFromState 绝不被 0 ?: air 短路归零
        val staleRtZero = VehicleState(
            vinKey = "v1",
            vinMasked = "LNNA*********2165",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-04 19:50:00",
            fetchedAtMs = t0,
            seatHeating = mapOf("driver" to 0),
            seatVentilating = mapOf("driver" to 0),
        )
        val freshAirVent = parseAirStatusCabinSnapshot(
            payload = mapOf("mSeatAiry" to 3, "mSeatHeating" to 0),
            fetchedAtMs = t0 + 1_000L,
        )
        val comfortFromAir = syncCabinComfortFromState(staleRtZero, CabinComfortState(), freshAirVent)
        assertEquals(SeatThermalMode.Vent, comfortFromAir.seat(SeatPosition.Driver).mode)
        assertEquals(3, comfortFromAir.seat(SeatPosition.Driver).level)

        // 3. 点开座椅通风执行 SUCCESS 后，STATE_SYNCED 回读到滞后 0 值时保持开启态，再次点击正常降到 2 档；云端追平或超时后自动释放
        val ventAction = ControlAction.SeatThermal(
            position = SdkSeatPosition.DRIVER,
            mode = SdkSeatThermalMode.VENTILATION,
            level = 3,
            minutes = 15,
        )
        val overlay = mergeCabinOverlayForControl(
            existing = null,
            action = ventAction,
            preState = staleRtZero,
            nowMs = t0 + 2_000L,
        )
        assertNotNull(overlay)

        val (reconciledLag, remainingLag, preservedLag) = reconcileVehicleStateWithCabinOverlay(
            state = staleRtZero.copy(fetchedAtMs = t0 + 4_000L),
            overlay = overlay,
            nowMs = t0 + 4_000L,
        )
        assertEquals(3, reconciledLag.seatVentilating["driver"])
        assertNotNull(remainingLag)
        assertTrue(preservedLag.contains("vent:driver=3"))
        val patchedHints = patchAirHintsWithCabinOverlay(
            hints = parseAirStatusCabinSnapshot(mapOf("mSeatAiry" to 0), fetchedAtMs = t0),
            overlay = remainingLag,
            nowMs = t0 + 4_000L,
        )
        val syncedComfort = syncCabinComfortFromState(reconciledLag, CabinComfortState(), patchedHints)
        assertEquals(SeatThermalMode.Vent, syncedComfort.seat(SeatPosition.Driver).mode)
        assertEquals(3, syncedComfort.seat(SeatPosition.Driver).level)
        assertEquals(2, nextSeatThermalLevel(syncedComfort.seat(SeatPosition.Driver), SeatThermalMode.Vent))

        // 云端追平为 3 后自动释放覆盖层
        val (caughtUpState, remainingCaughtUp, preservedCaughtUp) = reconcileVehicleStateWithCabinOverlay(
            state = staleRtZero.copy(seatVentilating = mapOf("driver" to 3), fetchedAtMs = t0 + 10_000L),
            overlay = remainingLag,
            nowMs = t0 + 10_000L,
        )
        assertEquals(3, caughtUpState.seatVentilating["driver"])
        assertNull(remainingCaughtUp)
        assertTrue(preservedCaughtUp.isEmpty())

        // 超过 45s TTL 后完全尊重云端 0 值
        val (expiredState, remainingExpired, _) = reconcileVehicleStateWithCabinOverlay(
            state = staleRtZero.copy(fetchedAtMs = t0 + 2_000L + CONFIRMED_CABIN_OVERLAY_TTL_MS + 1_000L),
            overlay = overlay,
            nowMs = t0 + 2_000L + CONFIRMED_CABIN_OVERLAY_TTL_MS + 1_000L,
        )
        assertEquals(0, expiredState.seatVentilating["driver"])
        assertNull(remainingExpired)

        // 4. 连带保护：主驾加热 2 档直接切换通风 3 档，即便滞后帧仍报 heating=2/vent=0，也能干净切到通风 3 档且关闭加热
        val preHeatState = staleRtZero.copy(seatHeating = mapOf("driver" to 2), seatVentilating = mapOf("driver" to 0))
        val switchOverlay = mergeCabinOverlayForControl(null, ventAction, preHeatState, t0 + 5_000L)
        val (switchedState, _, _) = reconcileVehicleStateWithCabinOverlay(preHeatState, switchOverlay, t0 + 7_000L)
        assertEquals(0, switchedState.seatHeating["driver"])
        assertEquals(3, switchedState.seatVentilating["driver"])
        val switchedComfort = syncCabinComfortFromState(switchedState)
        assertEquals(SeatThermalMode.Vent, switchedComfort.seat(SeatPosition.Driver).mode)
        assertEquals(3, switchedComfort.seat(SeatPosition.Driver).level)
    }
}
