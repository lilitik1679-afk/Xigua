package com.example.ruichekong

import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.CacheMode
import com.chery.sdk.CapabilitySource
import com.chery.sdk.CheryConfig
import com.chery.sdk.CherySdk
import com.chery.sdk.CommandUncertainException
import com.chery.sdk.ControlAction
import com.chery.sdk.ControlEventType
import com.chery.sdk.MessageFolder
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.PowertrainKind
import com.chery.sdk.SeatPosition as SdkSeatPosition
import com.chery.sdk.SeatRouteMode
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.SessionBundle
import com.chery.sdk.TransportException
import com.chery.sdk.UnsupportedPlatformException
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import com.chery.sdk.crypto.CheryCrypto
import com.chery.sdk.json.StrictJson
import com.chery.sdk.storage.InMemorySessionStore
import com.chery.sdk.transport.CheryHttpTransport
import com.chery.sdk.transport.RawHttpResponse
import com.example.ruichekong.data.ControlProgressState
import com.example.ruichekong.data.NotificationCategory
import com.example.ruichekong.data.NotificationCenterState
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.SeatPosition
import com.example.ruichekong.data.applyMarkReadOutcome
import com.example.ruichekong.data.classifyControlAuthFailure
import com.example.ruichekong.data.formatUncertainControlMessage
import com.example.ruichekong.data.isRemoteControlSupported
import com.example.ruichekong.data.mapSdkMessagePage
import com.example.ruichekong.data.mergeNotificationCategoryResult
import com.example.ruichekong.data.resolveCabinCapabilities
import com.example.ruichekong.data.resolveVehicleControlCapabilities
import com.example.ruichekong.data.resolveWireControlAction
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class CherySdkIntegrationTest {

    private data class CapturedHttpCall(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val queryParams: Map<String, String>,
        val bodyText: String,
        val allowConnectionRetry: Boolean,
    )

    private class FakeCheryTransport(
        private val responder: (CapturedHttpCall) -> RawHttpResponse,
    ) : CheryHttpTransport {
        val calls = CopyOnWriteArrayList<CapturedHttpCall>()

        override suspend fun requestJson(
            method: String,
            url: String,
            headers: Map<String, String>,
            queryParams: Map<String, String>,
            bodyBytes: ByteArray?,
            readTimeoutMs: Long?,
            operation: String,
            allowConnectionRetry: Boolean,
        ): RawHttpResponse {
            val call = CapturedHttpCall(
                method = method,
                url = url,
                headers = headers,
                queryParams = queryParams,
                bodyText = bodyBytes?.toString(Charsets.UTF_8).orEmpty(),
                allowConnectionRetry = allowConnectionRetry,
            )
            calls += call
            return responder(call)
        }

        override suspend fun warmup(hosts: List<String>): Map<String, Long> = emptyMap()
        override fun tripRateLimit(url: String, retryAfterMs: Long?) = Unit
        override fun clearRateLimits() = Unit
        override fun close() = Unit
    }

    private fun sampleSession(
        appAccessToken: String = "app_token_demo",
        sdkToken: String = "sdk_token_demo",
        sdkUserId: String = "uid_demo_001",
    ): SessionBundle = SessionBundle(
        deviceId = "dev_test_001",
        appAccessToken = appAccessToken,
        refreshToken = if (appAccessToken.isNotBlank()) "refresh_token_demo" else "",
        sdkToken = sdkToken,
        sdkUserId = sdkUserId,
        sdkTokenExpireMs = System.currentTimeMillis() + 7L * 24 * 3_600_000L,
    )

    private fun vehicle(vin: String, name: String, platformRaw: String, platform: PlatformKind, supportControl: Boolean) =
        VehicleInfo(
            vin = vin,
            vinKey = CheryCrypto.vinHash(vin),
            vinMasked = CheryCrypto.maskVin(vin),
            vehicleName = name,
            platformRaw = platformRaw,
            platform = platform,
            vehicleTypeId = "1001",
            authMethods = listOf(1, 2),
            supportControl = supportControl,
        )

    @Test
    fun sdkInstantiatesAndExposesCoreApis() {
        val config = CheryConfig()
        config.validateHttps()

        val sdk = CherySdk(
            config = config,
            sessionStore = InMemorySessionStore(),
        )
        try {
            assertFalse(sdk.session.hasNtspSdk)
            assertFalse(sdk.session.hasZhiyun)
            assertTrue(sdk.session.deviceId.isNotBlank())

            val sampleVin = "LVVDB11B0PD000001"
            assertEquals("LVVD*********0001", CheryCrypto.maskVin(sampleVin))
            assertEquals(16, CheryCrypto.vinHash(sampleVin).length)

            val action = ControlAction.Climate(turnOn = true, temperatureC = 24.0, minutes = 15)
            assertNotNull(action)
            val seatHeat = ControlAction.SeatThermal(
                position = SdkSeatPosition.DRIVER,
                mode = SdkSeatThermalMode.HEATING,
                level = 3,
                autoFallbackToAirOnNoPermission = true,
            )
            assertEquals("driver", seatHeat.position.stateKey)
            assertNotNull(ControlAction.SteeringWheelHeat(turnOn = true))
            assertNotNull(ControlAction.RearWindowDefrost(turnOn = true, minutes = 15))
            assertNotNull(ControlAction.QuickCool(turnOn = true))
            assertNotNull(ControlAction.QuickHeat(turnOn = true))
            assertNotNull(ControlAction.FindCar())
            // SDK 1.3.0 / 1.4.0：桌面快捷控车及第 2 代原生直连指令都能正常构造
            assertNotNull(ControlAction.SentinelMode(turnOn = true))
            assertNotNull(ControlAction.FrontWindshield(turnOn = true, minutes = 15))
            assertNotNull(ControlAction.ChargeStartStop(start = true))
            assertNotNull(ControlAction.WindowVent)
            assertNotNull(ControlAction.TailgateClose)
            assertNotNull(ControlAction.EngineStart(minutes = 10))
            assertNotNull(ControlAction.EngineStop)
            assertNotNull(ControlAction.StandbyVehicle(turnOn = true))
            assertNotNull(ControlAction.ElectricTailControl(state = "1"))
            assertNotNull(ControlAction.OpenAirState(turnOn = true))
            assertNotNull(ControlAction.TripSwitch(enabled = true))
            assertNotNull(ControlAction.ChargeAppoint(mainSwitch = true, plans = emptyList()))

            // SDK 1.5.0 / 1.5.1：能力矩阵、权限树显式禁用态、空调合并座椅直发适配及抗弱网默认传输参数
            assertTrue(config.autoAdaptControlToCapabilities)
            assertFalse(config.enforceCapabilityCheck)
            assertFalse(config.bypassSystemProxy)
            assertEquals(15_000L, config.connectTimeoutMs)
            assertEquals(20_000L, config.readTimeoutMs)
            assertEquals(15_000L, config.writeTimeoutMs)
            assertEquals(1L, config.keepAliveMinutes)
            assertEquals(30_000L, config.dnsCacheTtlMs)
            val vehicle = VehicleInfo(
                vin = sampleVin,
                vinKey = CheryCrypto.vinHash(sampleVin),
                vinMasked = CheryCrypto.maskVin(sampleVin),
                vehicleName = "风云 A9L",
                platformRaw = "0",
                platform = PlatformKind.NTSP_V3,
                supportControl = true,
            )
            val perms = listOf(
                PermissionNode("ctlLock", "201", "0", "门锁", enabled = true),
                PermissionNode("ctlAir", "206", "0", "空调", enabled = true),
                PermissionNode("ctlAirDSeatHeating", "20609", "206", "主驾座椅加热", enabled = true),
                PermissionNode("ctlAirFSeatHeating", "20610", "206", "副驾座椅加热", enabled = true),
                PermissionNode("ctlAirDSeatVentilate", "20611", "206", "主驾座椅通风", enabled = true),
                PermissionNode("ctlAirFSeatVentilate", "20612", "206", "副驾座椅通风", enabled = true),
                PermissionNode("ctlBLSeatHeating", "21305", "213", "二排左加热", enabled = true),
                PermissionNode("ctlBRSeatHeating", "21306", "213", "二排右加热", enabled = true),
                PermissionNode("ctlBLSeatVentilate", "21307", "213", "二排左通风", enabled = false),
                PermissionNode("ctlBRSeatVentilate", "21308", "213", "二排右通风", enabled = false),
                PermissionNode("ctlSteeringWheelHeatingOn", "20081", "200", "方向盘加热", enabled = true),
            )
            val state = VehicleState(
                vinKey = vehicle.vinKey,
                vinMasked = vehicle.vinMasked,
                platform = PlatformKind.NTSP_V3,
                dataTime = "2026-12-04 09:40:00",
                fetchedAtMs = 1_796_310_000_000L,
                socPercent = 78,
                fuelPercent = 64,
                seatHeating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
                seatVentilating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
            )
            val sdkCaps = sdk.resolveCapabilities(vehicle, perms, state)
            assertEquals(CapabilitySource.PERMISSION_TREE, sdkCaps.source)
            assertEquals(PowertrainKind.PHEV, sdkCaps.powertrain)
            assertTrue(sdkCaps.seats.hasFrontHeating)
            assertTrue(sdkCaps.seats.hasFrontVentilation)
            assertTrue(sdkCaps.seats.hasRearHeating)
            assertFalse(sdkCaps.seats.hasRearVentilation)
            assertTrue(sdkCaps.steeringWheelHeat)
            assertFalse(sdkCaps.fridge)

            val adaptedDriverHeat = sdkCaps.adaptAction(seatHeat) as ControlAction.SeatThermal
            assertEquals(SeatRouteMode.BUNDLED_AIR_API, sdkCaps.seats.get(SdkSeatPosition.DRIVER)?.routeMode)
            assertTrue(adaptedDriverHeat.routeViaAir)

            // 脱敏摘要不含明文 VIN
            val summary = sdkCaps.toSummaryMap()
            assertEquals(vehicle.vinMasked, summary["vinMasked"])
            assertFalse(summary.toString().contains(sampleVin))

            // 接入 App 侧 resolveCabinCapabilities / resolveVehicleControlCapabilities
            val appCabinCaps = resolveCabinCapabilities(
                state = state,
                permissions = perms,
                isDemoMode = false,
                vehiclePlatform = PlatformKind.NTSP_V3,
                sdkCapabilities = sdkCaps,
            )
            assertEquals("实车权限树", appCabinCaps.sourceLabel)
            assertTrue(appCabinCaps.seat(SeatPosition.Driver).heat)
            assertTrue(appCabinCaps.seat(SeatPosition.Driver).vent)
            assertTrue(appCabinCaps.seat(SeatPosition.RearLeft).heat)
            assertFalse(appCabinCaps.seat(SeatPosition.RearLeft).vent)
            assertFalse(appCabinCaps.seat(SeatPosition.RearRight).vent)
            assertTrue(appCabinCaps.steeringHeat)

            val appControlCaps = resolveVehicleControlCapabilities(
                state = state,
                permissions = perms,
                powertrain = PowertrainType.PHEV,
                isDemoMode = false,
                vehiclePlatform = PlatformKind.NTSP_V3,
                sdkCapabilities = sdkCaps,
            )
            assertTrue(appControlCaps.lock)
            assertTrue(appControlCaps.climate)
            assertTrue(appControlCaps.steeringHeat)
            assertFalse(appControlCaps.sentinel)
        } finally {
            sdk.close()
        }
    }

    @Test
    fun migratedFourControlPatchesSubmitOnceWithExactSdk160WirePayloads() = runBlocking {
        val gen3Vin = "LVVDB11B0PD000003"
        val gen2Vin = "LVVDB11B0PD000002"
        val store = InMemorySessionStore().apply { save(sampleSession()) }
        val transport = FakeCheryTransport { call ->
            when {
                call.url.contains("app-lioncloud.mychery.com/asc/v1/vc/") -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("code" to "A00079", "message" to "ok", "body" to emptyMap<String, Any?>()),
                    elapsedMs = 12L,
                    protocol = "h2",
                    url = call.url,
                )
                call.url.contains("cloudrivechery.mychery.com/cheryAppControl/vehicleRemoteControl/vehicleCommand/") -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("resultCode" to "200", "resultMessage" to "ok", "data" to mapOf("seq" to "seq_v2_001")),
                    elapsedMs = 15L,
                    protocol = "h2",
                    url = call.url,
                )
                else -> throw AssertionError("Unexpected URL during control test: ${call.url}")
            }
        }
        val sdk = CherySdk(config = CheryConfig(), sessionStore = store, transport = transport)
        try {
            sdk.registerVehicle(vehicle(gen3Vin, "风云 A9L", "0", PlatformKind.NTSP_V3, supportControl = true))
            sdk.registerVehicle(vehicle(gen2Vin, "艾瑞泽 8", "1", PlatformKind.LEGACY_TSP_V2, supportControl = true))

            // 1) 三代哨兵模式：恢复强类型直传，单次提交且 controlType 为整数 1
            val g3Action = resolveWireControlAction(PlatformKind.NTSP_V3, ControlAction.SentinelMode(true))
            assertEquals(ControlAction.SentinelMode(true), g3Action)
            val g3Ticket = sdk.submitControl(gen3Vin, g3Action)
            assertTrue(g3Ticket.canQueryReceipt)
            assertEquals(1, transport.calls.size)
            val g3Call = transport.calls[0]
            assertFalse(g3Call.allowConnectionRetry)
            assertTrue(g3Call.url.endsWith("/asc/v1/vc/sentinel/mode"))
            val g3Body = StrictJson.parseObject(g3Call.bodyText)
            assertEquals(1L, (g3Body["controlType"] as Number).toLong())

            // 2) 二代哨兵模式：恢复强类型直传，单次提交且 switchState 为整数 1
            val g2SentAction = resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.SentinelMode(true))
            assertEquals(ControlAction.SentinelMode(true), g2SentAction)
            val g2SentTicket = sdk.submitControl(gen2Vin, g2SentAction)
            assertTrue(g2SentTicket.canQueryReceipt)
            assertEquals(2, transport.calls.size)
            val g2SentCall = transport.calls[1]
            assertFalse(g2SentCall.allowConnectionRetry)
            assertTrue(g2SentCall.url.endsWith("/vehicleCommand/sentinelSwitch"))
            val g2SentInner = StrictJson.parseObject(StrictJson.parseObject(g2SentCall.bodyText)["data"] as String)
            assertEquals(1L, (g2SentInner["switchState"] as Number).toLong())

            // 3) 二代方向盘加热：恢复强类型直传，单次提交且 switchState 为整数 1
            val g2SteerAction = resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.SteeringWheelHeat(true))
            assertEquals(ControlAction.SteeringWheelHeat(true), g2SteerAction)
            sdk.submitControl(gen2Vin, g2SteerAction)
            assertEquals(3, transport.calls.size)
            val g2SteerCall = transport.calls[2]
            assertFalse(g2SteerCall.allowConnectionRetry)
            assertTrue(g2SteerCall.url.endsWith("/vehicleCommand/steeringWheelHeat"))
            val g2SteerInner = StrictJson.parseObject(StrictJson.parseObject(g2SteerCall.bodyText)["data"] as String)
            assertEquals(1L, (g2SteerInner["switchState"] as Number).toLong())

            // 4) 二代关窗：恢复强类型直传，单次提交且 windowState 为 "0"
            val g2WinAction = resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.WindowClose)
            assertEquals(ControlAction.WindowClose, g2WinAction)
            sdk.submitControl(gen2Vin, g2WinAction)
            assertEquals(4, transport.calls.size)
            val g2WinCall = transport.calls[3]
            assertFalse(g2WinCall.allowConnectionRetry)
            assertTrue(g2WinCall.url.endsWith("/vehicleCommand/windowState"))
            val g2WinInner = StrictJson.parseObject(StrictJson.parseObject(g2WinCall.bodyText)["data"] as String)
            assertEquals("0", g2WinInner["windowState"])

            // 5) 独立用途的 Raw 指令保留原样单次提交
            val rawCustom = resolveWireControlAction(
                PlatformKind.NTSP_V3,
                ControlAction.Raw("/asc/v1/vc/customAction", mapOf("customFlag" to 2)),
            )
            assertTrue(rawCustom is ControlAction.Raw)
            sdk.submitControl(gen3Vin, rawCustom)
            assertEquals(5, transport.calls.size)
            assertTrue(transport.calls[4].url.endsWith("/asc/v1/vc/customAction"))
            assertFalse(transport.calls[4].allowConnectionRetry)
        } finally {
            sdk.close()
        }
    }

    @Test
    fun coldStartRoutesGen2AndGen3FromAccountVehiclesAndSeparatesZhiyun() = runBlocking {
        val gen3Vin = "LVVDB11B0PD000013"
        val gen2Vin = "LVVDB11B0PD000012"
        val zhiyunVin = "LVVDB11B0PD000019"
        var failGen3State = false
        var failGen3Perms = false

        val transport = FakeCheryTransport { call ->
            when {
                call.url.contains("car-manage/list") -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf(
                        "status" to 200,
                        "data" to listOf(
                            mapOf(
                                "vin" to gen3Vin,
                                "vehicleName" to "风云 A9L",
                                "platform" to "0",
                                "vehicleTypeId" to "200",
                                "supportControl" to true,
                            ),
                            mapOf(
                                "vin" to gen2Vin,
                                "vehicleName" to "艾瑞泽 8",
                                "platform" to "1",
                                "vehicleTypeId" to "100",
                                "supportControl" to true,
                            ),
                        ),
                    ),
                    elapsedMs = 10L,
                    protocol = "h2",
                    url = call.url,
                )
                call.url.contains("app-lioncloud.mychery.com/asd/v1/rt/data") -> {
                    if (failGen3State) throw TransportException("mock rt/data timeout")
                    RawHttpResponse(
                        statusCode = 200,
                        data = mapOf(
                            "code" to "000000",
                            "body" to mapOf("vin" to gen3Vin, "soc" to 82, "oilLevel" to 60, "dataTime" to "2026-12-04 12:00:00"),
                        ),
                        elapsedMs = 10L,
                        protocol = "h2",
                        url = call.url,
                    )
                }
                call.url.contains("app-lioncloud.mychery.com/asd/v1/baseData/vehicle/permissions") -> {
                    if (failGen3Perms) throw TransportException("mock perms timeout")
                    RawHttpResponse(
                        statusCode = 200,
                        data = mapOf(
                            "code" to "000000",
                            "body" to listOf(mapOf("code" to "ctlLock", "id" to "201", "pid" to "0", "text" to "门锁")),
                        ),
                        elapsedMs = 10L,
                        protocol = "h2",
                        url = call.url,
                    )
                }
                call.url.contains("cloudrivechery.mychery.com/cheryAppData/vehicleRealtimeData/getVehicleConditionData") -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf(
                        "resultCode" to "200",
                        "data" to mapOf("vin" to gen2Vin, "fuelLevel" to 55, "enduranceMileage" to 420),
                    ),
                    elapsedMs = 10L,
                    protocol = "h2",
                    url = call.url,
                )
                call.url.contains("cloudrivechery.mychery.com/cheryAppData/baseData/vehicle/permissionList") -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf(
                        "resultCode" to "200",
                        "data" to listOf(mapOf("cmdCode" to "00701", "name" to "闭锁")),
                    ),
                    elapsedMs = 10L,
                    protocol = "h2",
                    url = call.url,
                )
                else -> throw AssertionError("Unexpected URL during cold-start test: ${call.url}")
            }
        }

        // 1) 全账号冷启动（空 vehiclesByVin）：自动从账号车辆列表判定 platform=0 与 platform=1
        val accountStore = InMemorySessionStore().apply { save(sampleSession()) }
        val sdk = CherySdk(config = CheryConfig(), sessionStore = accountStore, transport = transport)
        try {
            val gen2Overview = sdk.getVehicleOverview(gen2Vin, mode = CacheMode.LIVE, includePermissions = true)
            assertEquals(PlatformKind.LEGACY_TSP_V2, gen2Overview.vehicle.platform)
            assertNotNull(gen2Overview.state)
            assertTrue(transport.calls.any { it.url.contains("cloudrivechery.mychery.com/cheryAppData/vehicleRealtimeData/getVehicleConditionData") })

            val gen3Overview = sdk.getVehicleOverview(gen3Vin, mode = CacheMode.LIVE, includePermissions = true)
            assertEquals(PlatformKind.NTSP_V3, gen3Overview.vehicle.platform)
            assertNotNull(gen3Overview.state)
            assertTrue(transport.calls.any { it.url.contains("app-lioncloud.mychery.com/asd/v1/rt/data") })
        } finally {
            sdk.close()
        }

        // 2) getVehicleOverview 单项失败：车况失败时仍返回权限且保留 state 错误；权限失败时 permissions == null（区别于空权限）
        failGen3State = true
        val freshStateFailSdk = CherySdk(
            config = CheryConfig(),
            sessionStore = InMemorySessionStore().apply { save(sampleSession()) },
            transport = transport,
        )
        try {
            val stateFailedOverview = freshStateFailSdk.getVehicleOverview(gen3Vin, mode = CacheMode.LIVE, includePermissions = true)
            assertNull(stateFailedOverview.state)
            assertTrue(stateFailedOverview.errors["state"] is TransportException)
            assertNotNull(stateFailedOverview.permissions)
        } finally {
            freshStateFailSdk.close()
        }

        failGen3State = false
        failGen3Perms = true
        val freshPermFailSdk = CherySdk(
            config = CheryConfig(),
            sessionStore = InMemorySessionStore().apply { save(sampleSession()) },
            transport = transport,
        )
        try {
            val permFailedOverview = freshPermFailSdk.getVehicleOverview(gen3Vin, mode = CacheMode.LIVE, includePermissions = true)
            assertNotNull(permFailedOverview.state)
            assertNull(permFailedOverview.permissions)
            assertTrue(permFailedOverview.errors["permissions"] is TransportException)
        } finally {
            freshPermFailSdk.close()
        }

        // 3) 仅持有 sdkToken（模拟桌面小组件冷启动且无车辆列表）：绝不从 Token 猜代际，必须先 registerVehicle
        val widgetStore = InMemorySessionStore().apply {
            save(sampleSession(appAccessToken = "", sdkToken = "sdk_only_tok", sdkUserId = "uid_widget"))
        }
        val widgetSdk = CherySdk(config = CheryConfig(), sessionStore = widgetStore, transport = transport)
        try {
            try {
                widgetSdk.getVehicleOverview(gen2Vin, mode = CacheMode.LIVE, includePermissions = false)
                fail("Expected UnsupportedPlatformException before registerVehicle when appAccessToken is absent")
            } catch (_: UnsupportedPlatformException) {
                // expected: never guess generation from token
            }
            widgetSdk.registerVehicle(vehicle(gen2Vin, "艾瑞泽 8", "1", PlatformKind.LEGACY_TSP_V2, supportControl = true))
            val widgetOverview = widgetSdk.getVehicleOverview(gen2Vin, mode = CacheMode.LIVE, includePermissions = false)
            assertEquals(PlatformKind.LEGACY_TSP_V2, widgetOverview.vehicle.platform)
            assertNotNull(widgetOverview.state)

            // 4) 智云 v0300 单独处理：即使可读菜单也不支持统一远控
            val zhiyunVehicle = vehicle(zhiyunVin, "瑞虎 7 智云", "zhiyun", PlatformKind.ZHIYUN_V0300, supportControl = false)
            assertFalse(zhiyunVehicle.isRemoteControlSupported)
            widgetSdk.registerVehicle(zhiyunVehicle)
            try {
                widgetSdk.submitControl(zhiyunVin, ControlAction.Lock)
                fail("Expected UnsupportedPlatformException for Zhiyun v0300")
            } catch (_: UnsupportedPlatformException) {
                // expected
            }
        } finally {
            widgetSdk.close()
        }
    }

    @Test
    fun handlesMissingSeqUncertainReceiptPermissionDeniedAndGen2Param401() = runBlocking {
        val gen2Vin = "LVVDB11B0PD000022"
        var mode = "missing_seq"
        val transport = FakeCheryTransport { call ->
            when (mode) {
                "missing_seq" -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("resultCode" to "200", "resultMessage" to "ok", "data" to emptyMap<String, Any?>()),
                    elapsedMs = 10L,
                    protocol = "h2",
                    url = call.url,
                )
                "param_401" -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("resultCode" to "401", "resultMessage" to "请求参数格式不正确"),
                    elapsedMs = 10L,
                    protocol = "h2",
                    url = call.url,
                )
                else -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("resultCode" to "200", "resultMessage" to "ok", "data" to mapOf("seq" to "seq_ok")),
                    elapsedMs = 10L,
                    protocol = "h2",
                    url = call.url,
                )
            }
        }
        val sdk = CherySdk(
            config = CheryConfig(),
            sessionStore = InMemorySessionStore().apply { save(sampleSession()) },
            transport = transport,
        )
        try {
            val gen2 = vehicle(gen2Vin, "艾瑞泽 8", "1", PlatformKind.LEGACY_TSP_V2, supportControl = true)
            sdk.registerVehicle(gen2)

            // 1) 缺 seq：抛出 CommandUncertainException 且 canQueryReceipt == false，绝不自动重发，也不提示「仅查回执」
            val missingSeqErr = try {
                sdk.submitControl(gen2Vin, ControlAction.Lock)
                throw AssertionError("Expected CommandUncertainException when seq is missing")
            } catch (e: CommandUncertainException) {
                e
            }
            assertEquals(1, transport.calls.size)
            assertFalse(missingSeqErr.ticket.canQueryReceipt)
            val progressNoSeq = ControlProgressState(
                actionLabel = "锁车",
                uncertain = true,
                ticket = missingSeqErr.ticket,
                message = formatUncertainControlMessage(canQueryReceipt = missingSeqErr.ticket.canQueryReceipt),
            )
            assertFalse(progressNoSeq.canQueryReceipt)
            assertTrue(progressNoSeq.message.contains("请刷新车况"))
            assertFalse(progressNoSeq.message.contains("仅查回执"))
            assertTrue(formatUncertainControlMessage(canQueryReceipt = true).contains("仅查回执"))

            // pollReceiptFlow 对缺 seq 票据立即返回 TIMEOUT 且不发起网络请求
            val events = sdk.pollReceiptFlow(missingSeqErr.ticket).toList()
            assertEquals(1, events.size)
            assertEquals(ControlEventType.TIMEOUT, events[0].type)
            assertEquals(0, events[0].pollCount)
            assertEquals(1, transport.calls.size)

            // 2) 二代 401 参数格式拒绝：SDK 1.6.0 抛 BusinessRejectedException（非 AuthExpiredException），宿主不误导登出
            mode = "param_401"
            val paramErr = try {
                sdk.submitControl(gen2Vin, ControlAction.Climate(turnOn = true, temperatureC = 24.0, minutes = 15))
                throw AssertionError("Expected BusinessRejectedException for Gen-2 401 param format error")
            } catch (e: BusinessRejectedException) {
                e
            }
            assertEquals("401", paramErr.code)
            val classified = classifyControlAuthFailure(paramErr, ControlAction.Climate(true), PlatformKind.LEGACY_TSP_V2)
            assertTrue(classified.isParamFormatRejected)
            assertFalse(classified.userMessage.contains("重新登录"))

            // 3) A00084 / A08980 均标记 isPermissionDenied == true
            assertTrue(BusinessRejectedException("A00084", "无操作权限", "/asc/v1/vc/sentinel/mode").isPermissionDenied)
            assertTrue(BusinessRejectedException("A08980", "无权限", "/asc/v1/vc/seatControl").isPermissionDenied)

            // 4) 二代边界校验：拒绝 WindowOpen 与 EngineStart(minutes=10)，放行 EngineStart(minutes=15)
            mode = "ok"
            try {
                sdk.submitControl(gen2Vin, ControlAction.WindowOpen)
                fail("Expected UnsupportedPlatformException for Gen-2 WindowOpen")
            } catch (_: UnsupportedPlatformException) {
                // expected
            }
            try {
                sdk.submitControl(gen2Vin, ControlAction.EngineStart(minutes = 10))
                fail("Expected UnsupportedPlatformException for Gen-2 EngineStart(minutes=10)")
            } catch (_: UnsupportedPlatformException) {
                // expected
            }
            val startTicket = sdk.submitControl(gen2Vin, ControlAction.EngineStart(minutes = 15))
            assertTrue(startTicket.accepted)
            assertTrue(startTicket.canQueryReceipt)
        } finally {
            sdk.close()
        }
    }

    @Test
    fun messageCenterUsesSdk160SappDomainAndDistinguishesEmptyFailureAndMarkRead() = runBlocking {
        var inboxMode = "empty"
        var markReadShouldFail = true
        val transport = FakeCheryTransport { call ->
            assertTrue("Message API must use mobile-consumer-sapp.chery.cn, got ${call.url}", call.url.startsWith("https://mobile-consumer-sapp.chery.cn/"))
            assertFalse("Legacy mobile-consumer.chery.cn domain must never be called", call.url.contains("https://mobile-consumer.chery.cn/"))
            when {
                call.url.contains("web/message/inbox/pagingToC") -> when (inboxMode) {
                    "empty" -> RawHttpResponse(
                        statusCode = 200,
                        data = mapOf("status" to 200, "data" to mapOf("records" to emptyList<Any>(), "total" to 0)),
                        elapsedMs = 10L,
                        protocol = "h2",
                        url = call.url,
                    )
                    "one_item" -> RawHttpResponse(
                        statusCode = 200,
                        data = mapOf(
                            "status" to 200,
                            "data" to mapOf(
                                "records" to listOf(
                                    mapOf(
                                        "id" to "m_sapp_1",
                                        "title" to "系统维护通知",
                                        "content" to "今晚 23:00 例行维护",
                                        "createTime" to "2026-12-04 12:00:00",
                                        "isRead" to 0,
                                    ),
                                ),
                                "total" to 1,
                            ),
                        ),
                        elapsedMs = 10L,
                        protocol = "h2",
                        url = call.url,
                    )
                    else -> throw TransportException("mock message gateway failure")
                }
                call.url.contains("web/message/getInboxMessageUnreadCount") -> RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("status" to 200, "data" to mapOf("totalUnreadCount" to 1)),
                    elapsedMs = 10L,
                    protocol = "h2",
                    url = call.url,
                )
                call.url.contains("web/message/readInboxMessage") -> {
                    if (markReadShouldFail) {
                        RawHttpResponse(
                            statusCode = 200,
                            data = mapOf("status" to 500, "message" to "服务端暂不可用"),
                            elapsedMs = 10L,
                            protocol = "h2",
                            url = call.url,
                        )
                    } else {
                        RawHttpResponse(
                            statusCode = 200,
                            data = mapOf("status" to 200, "data" to true),
                            elapsedMs = 10L,
                            protocol = "h2",
                            url = call.url,
                        )
                    }
                }
                else -> throw AssertionError("Unexpected message URL: ${call.url}")
            }
        }

        val sdk = CherySdk(
            config = CheryConfig(),
            sessionStore = InMemorySessionStore().apply { save(sampleSession()) },
            transport = transport,
        )
        try {
            // 1) 成功为空 -> 清除错误并标记已加载
            val emptyRes = runCatching { mapSdkMessagePage(sdk.getMessagePage(MessageFolder.INBOX, 1, 20), NotificationCategory.Inbox) }
            assertTrue(emptyRes.isSuccess)
            val emptyState = mergeNotificationCategoryResult(
                current = NotificationCenterState(),
                category = NotificationCategory.Inbox,
                result = emptyRes,
                append = false,
                errorFormatter = { it.message ?: "失败" },
            )
            assertTrue(emptyState.inboxMessages.isEmpty())
            assertNull(emptyState.errorFor(NotificationCategory.Inbox))
            assertTrue(NotificationCategory.Inbox in emptyState.loadedCategories)

            // 2) 请求失败 -> 区分于空态，记录错误且不覆盖已有数据
            inboxMode = "fail"
            val failRes = runCatching { mapSdkMessagePage(sdk.getMessagePage(MessageFolder.INBOX, 1, 20), NotificationCategory.Inbox) }
            assertTrue(failRes.isFailure)
            val failedInitial = mergeNotificationCategoryResult(
                current = NotificationCenterState(),
                category = NotificationCategory.Inbox,
                result = failRes,
                append = false,
                errorFormatter = { it.message ?: "失败" },
            )
            assertTrue(failedInitial.inboxMessages.isEmpty())
            assertNotNull(failedInitial.errorFor(NotificationCategory.Inbox))
            assertFalse(NotificationCategory.Inbox in failedInitial.loadedCategories)

            // 3) 正常加载一条未读消息 + 读取未读数，验证标记已读失败时不改已读态、成功后再更新
            inboxMode = "one_item"
            val unread = sdk.getMessageUnreadCount(MessageFolder.INBOX)
            assertEquals(1, unread)
            val loadedRes = runCatching { mapSdkMessagePage(sdk.getMessagePage(MessageFolder.INBOX, 1, 20), NotificationCategory.Inbox) }
            val loadedState = mergeNotificationCategoryResult(
                current = failedInitial.copy(unreadCount = unread, inboxUnreadCount = unread),
                category = NotificationCategory.Inbox,
                result = loadedRes,
                append = false,
                errorFormatter = { it.message ?: "失败" },
            )
            val item = loadedState.inboxMessages.single()
            assertFalse(item.isRead)
            assertTrue(item.canMarkRead)

            val markFailRes = runCatching { sdk.markInboxMessageRead(item.id) }
            assertTrue(markFailRes.isFailure)
            val afterMarkFail = applyMarkReadOutcome(loadedState, item, markFailRes) { it.message ?: "失败" }
            assertFalse(afterMarkFail.inboxMessages.single().isRead)
            assertEquals(1, afterMarkFail.inboxUnreadCount)
            assertNotNull(afterMarkFail.errorFor(NotificationCategory.Inbox))

            markReadShouldFail = false
            val markOkRes = runCatching { sdk.markInboxMessageRead(item.id) }
            assertTrue(markOkRes.isSuccess)
            val afterMarkOk = applyMarkReadOutcome(afterMarkFail, item, markOkRes) { it.message ?: "失败" }
            assertTrue(afterMarkOk.inboxMessages.single().isRead)
            assertEquals(0, afterMarkOk.inboxUnreadCount)
            assertNull(afterMarkOk.errorFor(NotificationCategory.Inbox))
        } finally {
            sdk.close()
        }
    }
}
