package com.example.ruichekong

import com.chery.sdk.CheryConfig
import com.chery.sdk.CherySdk
import com.chery.sdk.ControlAction
import com.chery.sdk.SeatPosition as SdkSeatPosition
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.crypto.CheryCrypto
import com.chery.sdk.storage.InMemorySessionStore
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
        } finally {
            sdk.close()
        }
    }
}
