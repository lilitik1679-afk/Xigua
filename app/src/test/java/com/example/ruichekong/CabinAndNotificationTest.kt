package com.example.ruichekong

import com.chery.sdk.AuthExpiredException
import com.chery.sdk.CheryConfig
import com.chery.sdk.ControlAction
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.VehicleState
import com.example.ruichekong.data.BffMessageHttpException
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CheryMessageClient
import com.example.ruichekong.data.NotificationCategory
import com.example.ruichekong.data.OFFICIAL_CONSUMER_BFF_BASE
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.STEERING_HEAT_DENIED_KEY
import com.example.ruichekong.data.SeatLayoutOverride
import com.example.ruichekong.data.SeatPosition
import com.example.ruichekong.data.SeatThermalMode
import com.example.ruichekong.data.SeatThermalState
import com.example.ruichekong.data.isBffEnvelopeOrMethodMismatch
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
import com.example.ruichekong.ui.screens.nextSeatThermalLevel
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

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
        // 三代 NTSP_V3 哨兵模式：controlType 必须为 Int 1 / 0（对齐官方 C0185bfg_n）
        val ntspOn = resolveWireControlAction(PlatformKind.NTSP_V3, ControlAction.SentinelMode(true)) as ControlAction.Raw
        assertEquals("/asc/v1/vc/sentinel/mode", ntspOn.kindOrPath)
        assertEquals(1, ntspOn.params["controlType"])
        assertTrue(ntspOn.params["controlType"] is Int)

        val ntspOff = resolveWireControlAction(PlatformKind.NTSP_V3, ControlAction.SentinelMode(false)) as ControlAction.Raw
        assertEquals("/asc/v1/vc/sentinel/mode", ntspOff.kindOrPath)
        assertEquals(0, ntspOff.params["controlType"])
        assertTrue(ntspOff.params["controlType"] is Int)

        // 二代 LEGACY_TSP_V2 哨兵模式与方向盘加热：键名必须为 switchState（对齐官方 dtsp_j）
        val v2Sentinel = resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.SentinelMode(true)) as ControlAction.Raw
        assertEquals("sentinelSwitch", v2Sentinel.kindOrPath)
        assertEquals(1, v2Sentinel.params["switchState"])

        val v2Steering = resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.SteeringWheelHeat(true)) as ControlAction.Raw
        assertEquals("steeringWheelHeat", v2Steering.kindOrPath)
        assertEquals(1, v2Steering.params["switchState"])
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

        // 2. 官方二代数字 cmdCode（00800/00801/00805/00806 + 00718）：精准识别仅前排加热通风与方向盘加热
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
        assertFalse(gen2Caps.seat(SeatPosition.RearLeft).any)
        assertFalse(gen2Caps.seat(SeatPosition.RearRight).any)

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
    fun officialMessageClientEncryptsParamsAndParsesOfficialModels() {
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

        // 3. HTTP 200 业务码异常触发回退判定
        assertTrue(isBffEnvelopeOrMethodMismatch(BffMessageHttpException(200, "404", "not found")))

        // 4. CheryMessageClient 官方 encryptFlag + encryptParam 加密与 status=802 过期识别
        val keyBytes = CheryConfig().bodyKeyBytes()
        var capturedUrl: String? = null
        var capturedEncryptFlag: String? = null
        var capturedEncryptParam: String? = null
        var responseJson = """{"status":200,"data":{"totalUnreadCount":2}}"""
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrl = req.url.toString()
                capturedEncryptFlag = req.header("encryptFlag")
                capturedEncryptParam = req.url.queryParameter("encryptParam")
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(responseJson.toResponseBody("application/json; charset=UTF-8".toMediaType()))
                    .build()
            })
            .build()

        val client = CheryMessageClient(
            baseUrl = OFFICIAL_CONSUMER_BFF_BASE,
            bodyKeyBytes = keyBytes,
            client = mockHttp,
        )
        val payload = client.request(
            path = "web/message/getInboxMessageUnreadCount",
            method = "GET",
            accessToken = "tok_demo_123",
            query = mapOf("type" to "2"),
            encrypted = true,
        )
        assertEquals(2, parseNotificationUnreadCount(payload))
        assertTrue(capturedUrl!!.startsWith("$OFFICIAL_CONSUMER_BFF_BASE/web/message/getInboxMessageUnreadCount"))
        assertEquals("true", capturedEncryptFlag)
        assertNotNull(capturedEncryptParam)

        // 验证 encryptParam 可用同一密钥正确还原官方明文查询串
        val rawBytes = Base64.getDecoder().decode(capturedEncryptParam!!.replace('-', '+'))
        val iv = rawBytes.copyOfRange(0, 16)
        val cipherBytes = rawBytes.copyOfRange(16, rawBytes.size)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
        val plainQuery = String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        assertEquals("access_token=tok_demo_123&terminal=3&type=2", plainQuery)

        // 验证 status=802 精确映射为 AuthExpiredException
        responseJson = """{"status":802,"message":"token expired"}"""
        try {
            client.request(
                path = "web/message/getMessage",
                method = "GET",
                accessToken = "tok_expired",
                encrypted = true,
            )
            fail("Expected AuthExpiredException on status=802")
        } catch (_: AuthExpiredException) {
            // expected
        }

        // 5. 验证 GET 读通道遇到首次 EOFException 会自动 HTTP/1.1 自愈重试 1 次，而 POST 写通道绝不自动重试
        var getAttempts = 0
        val flakyGetHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                getAttempts++
                if (getAttempts == 1) {
                    throw java.io.EOFException("stale socket closed by peer")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"status":200,"data":{"totalUnreadCount":4}}""".toResponseBody("application/json; charset=UTF-8".toMediaType()))
                    .build()
            })
            .build()
        val flakyClient = CheryMessageClient(
            baseUrl = OFFICIAL_CONSUMER_BFF_BASE,
            bodyKeyBytes = keyBytes,
            client = flakyGetHttp,
        )
        val recovered = flakyClient.request(
            path = "web/message/getInboxMessageUnreadCount",
            method = "GET",
            accessToken = "tok_demo_123",
            query = mapOf("type" to "2"),
            encrypted = true,
        )
        assertEquals(2, getAttempts)
        assertEquals(4, parseNotificationUnreadCount(recovered))

        var postAttempts = 0
        val flakyPostHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor {
                postAttempts++
                throw java.io.EOFException("post connection reset")
            })
            .build()
        val flakyPostClient = CheryMessageClient(
            baseUrl = OFFICIAL_CONSUMER_BFF_BASE,
            bodyKeyBytes = keyBytes,
            client = flakyPostHttp,
        )
        try {
            flakyPostClient.request(
                path = "web/message/readInboxMessage",
                method = "POST",
                accessToken = "tok_demo_123",
                query = mapOf("type" to "1"),
                body = emptyMap(),
                encrypted = true,
            )
            fail("Expected EOFException on POST without auto-retry")
        } catch (_: java.io.EOFException) {
            assertEquals(1, postAttempts)
        }
    }
}
