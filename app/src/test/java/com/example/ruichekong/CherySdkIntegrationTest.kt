package com.example.ruichekong

import com.chery.sdk.CapabilitySource
import com.chery.sdk.CheryConfig
import com.chery.sdk.CherySdk
import com.chery.sdk.ControlAction
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.PowertrainKind
import com.chery.sdk.SeatPosition as SdkSeatPosition
import com.chery.sdk.SeatRouteMode
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import com.chery.sdk.crypto.CheryCrypto
import com.chery.sdk.storage.InMemorySessionStore
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.SeatPosition
import com.example.ruichekong.data.resolveCabinCapabilities
import com.example.ruichekong.data.resolveVehicleControlCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CherySdkIntegrationTest {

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
}
