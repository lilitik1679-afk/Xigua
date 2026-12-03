package com.example.ruichekong.data

import com.chery.sdk.PlatformKind
import com.chery.sdk.TimingMetrics
import com.chery.sdk.TyreSnapshot
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState

/**
 * 未登录时用于 UI / 小组件演示体验的三动力示例数据（登录真实奇瑞账号后自动替换为实车数据）。
 */
object DemoVehicleFactory {

    fun vehicleFor(powertrain: PowertrainType): VehicleInfo = when (powertrain) {
        PowertrainType.PHEV -> VehicleInfo(
            vin = "LVVDB11B0PD000001",
            vinKey = "demo_phev_a9l",
            vinMasked = "LVVD*********0001",
            vehicleName = "风云 A9L",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )

        PowertrainType.BEV -> VehicleInfo(
            vin = "LVVDB11B0PD000002",
            vinKey = "demo_bev_e03",
            vinMasked = "LVVD*********0002",
            vehicleName = "奇瑞纯电版",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )

        PowertrainType.ICE -> VehicleInfo(
            vin = "LVVDB11B0PD000003",
            vinKey = "demo_ice_t9",
            vinMasked = "LVVD*********0003",
            vehicleName = "奇瑞燃油版",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )
    }

    fun stateFor(powertrain: PowertrainType, nowMs: Long = System.currentTimeMillis()): VehicleState {
        val baseDoors = mapOf(
            "fl" to false,
            "fr" to false,
            "rl" to false,
            "rr" to false,
            "trunk" to false,
            "hood" to false,
        )
        val baseWindows = mapOf(
            "fl" to "closed",
            "fr" to "closed",
            "rl" to "closed",
            "rr" to "closed",
        )
        val baseTyres = mapOf(
            "fl" to TyreSnapshot(bar = 2.5, kpa = 250, tempC = 26.0, alarm = null),
            "fr" to TyreSnapshot(bar = 2.5, kpa = 250, tempC = 26.0, alarm = null),
            "rl" to TyreSnapshot(bar = 2.4, kpa = 240, tempC = 25.0, alarm = null),
            "rr" to TyreSnapshot(bar = 2.5, kpa = 250, tempC = 25.0, alarm = null),
        )
        val timing = TimingMetrics(
            operation = "demo:preview",
            totalMs = 1L,
            upstreamMs = 0L,
            cacheHit = true,
            protocol = "h2",
        )

        return when (powertrain) {
            PowertrainType.PHEV -> VehicleState(
                vinKey = "demo_phev_a9l",
                vinMasked = "LVVD*********0001",
                platform = PlatformKind.NTSP_V3,
                dataTime = "演示数据",
                fetchedAtMs = nowMs,
                online = true,
                socPercent = 84,
                fuelPercent = 76,
                odometerKm = 6842.0,
                batteryTempC = 24.0,
                isCharging = true,
                dcGunConnected = true,
                remainingChargeMin = 18,
                packVoltageV = 386.4,
                packCurrentA = -84.2,
                packPowerKw = 32.5,
                dcStationPowerKw = 35.1,
                thermalAuxPowerKw = 2.6,
                evRangeDynKm = 178.0,
                evRangeWltcKm = 192.0,
                evRangeCltcKm = 216.0,
                fuelRangeKm = 1004.0,
                totalRangeKm = 1182.0,
                avgElecKwh100km = 13.8,
                avgFuelL100km = 4.3,
                afterChargeKm = 46.2,
                afterOilKm = 312.5,
                doorLocked = true,
                trunkLocked = true,
                engineRunning = false,
                sentinelMode = false,
                doorsOpen = baseDoors,
                windowsState = baseWindows,
                sunshadeOpeningPct = 0,
                acOn = false,
                cabinTempC = 23.5,
                acTargetTempC = 24.0,
                frontDefrostOn = false,
                rearDefrostOn = false,
                steeringHeatOn = false,
                seatHeating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
                seatVentilating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
                fridgeEquipped = true,
                fridgeTempC = 6.0,
                tyres = baseTyres,
                gcj02Lat = 31.2397,
                gcj02Lon = 121.4998,
                timing = timing,
            )

            PowertrainType.BEV -> VehicleState(
                vinKey = "demo_bev_e03",
                vinMasked = "LVVD*********0002",
                platform = PlatformKind.NTSP_V3,
                dataTime = "演示数据",
                fetchedAtMs = nowMs,
                online = true,
                socPercent = 78,
                fuelPercent = null,
                odometerKm = 12460.0,
                batteryTempC = 26.0,
                isCharging = true,
                dcGunConnected = true,
                remainingChargeMin = 24,
                packVoltageV = 692.0,
                packCurrentA = -112.0,
                packPowerKw = 77.5,
                dcStationPowerKw = 80.4,
                thermalAuxPowerKw = 2.9,
                evRangeDynKm = 442.0,
                evRangeWltcKm = 468.0,
                evRangeCltcKm = 530.0,
                fuelRangeKm = null,
                totalRangeKm = 442.0,
                avgElecKwh100km = 14.2,
                avgFuelL100km = null,
                afterChargeKm = 128.4,
                afterOilKm = null,
                doorLocked = true,
                trunkLocked = true,
                engineRunning = false,
                sentinelMode = true,
                doorsOpen = baseDoors,
                windowsState = baseWindows,
                sunshadeOpeningPct = 20,
                acOn = true,
                cabinTempC = 22.0,
                acTargetTempC = 22.5,
                frontDefrostOn = false,
                rearDefrostOn = false,
                steeringHeatOn = false,
                seatHeating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
                seatVentilating = mapOf("driver" to 0, "passenger" to 0),
                tyres = baseTyres,
                gcj02Lat = 31.2397,
                gcj02Lon = 121.4998,
                timing = timing,
            )

            PowertrainType.ICE -> VehicleState(
                vinKey = "demo_ice_t9",
                vinMasked = "LVVD*********0003",
                platform = PlatformKind.NTSP_V3,
                dataTime = "演示数据",
                fetchedAtMs = nowMs,
                online = true,
                socPercent = null,
                fuelPercent = 68,
                odometerKm = 18920.0,
                batteryTempC = null,
                isCharging = false,
                evRangeDynKm = null,
                evRangeWltcKm = null,
                evRangeCltcKm = null,
                fuelRangeKm = 540.0,
                totalRangeKm = 540.0,
                avgElecKwh100km = null,
                avgFuelL100km = 7.4,
                afterChargeKm = null,
                afterOilKm = 248.0,
                doorLocked = true,
                trunkLocked = true,
                engineRunning = false,
                doorsOpen = baseDoors,
                windowsState = baseWindows,
                acOn = false,
                cabinTempC = 25.0,
                acTargetTempC = 23.0,
                frontDefrostOn = false,
                rearDefrostOn = false,
                steeringHeatOn = null,
                seatHeating = mapOf("driver" to 0, "passenger" to 0),
                seatVentilating = emptyMap(),
                tyres = baseTyres,
                gcj02Lat = 31.2397,
                gcj02Lon = 121.4998,
                timing = timing,
            )
        }
    }

    fun energyHistoryFor(powertrain: PowertrainType): List<EnergyChartPoint> = when (powertrain) {
        PowertrainType.PHEV -> listOf(
            EnergyChartPoint("周一", 14.6f),
            EnergyChartPoint("周二", 13.4f),
            EnergyChartPoint("周三", 15.1f),
            EnergyChartPoint("周四", 12.9f),
            EnergyChartPoint("周五", 14.1f),
            EnergyChartPoint("周六", 13.2f),
            EnergyChartPoint("周日", 13.8f),
        )

        PowertrainType.BEV -> listOf(
            EnergyChartPoint("周一", 15.2f),
            EnergyChartPoint("周二", 14.0f),
            EnergyChartPoint("周三", 14.8f),
            EnergyChartPoint("周四", 13.6f),
            EnergyChartPoint("周五", 14.5f),
            EnergyChartPoint("周六", 13.9f),
            EnergyChartPoint("周日", 14.2f),
        )

        PowertrainType.ICE -> listOf(
            EnergyChartPoint("周一", 7.8f),
            EnergyChartPoint("周二", 7.2f),
            EnergyChartPoint("周三", 8.1f),
            EnergyChartPoint("周四", 7.0f),
            EnergyChartPoint("周五", 7.5f),
            EnergyChartPoint("周六", 7.1f),
            EnergyChartPoint("周日", 7.4f),
        )
    }

    fun chargingCurveFor(powertrain: PowertrainType): List<EnergyChartPoint> = when (powertrain) {
        PowertrainType.PHEV -> listOf(
            EnergyChartPoint("20%", 36f),
            EnergyChartPoint("40%", 38f),
            EnergyChartPoint("60%", 36f),
            EnergyChartPoint("75%", 34f),
            EnergyChartPoint("84%", 32.5f),
        )

        PowertrainType.BEV -> listOf(
            EnergyChartPoint("20%", 112f),
            EnergyChartPoint("40%", 108f),
            EnergyChartPoint("60%", 94f),
            EnergyChartPoint("70%", 84f),
            EnergyChartPoint("78%", 77.5f),
        )

        PowertrainType.ICE -> emptyList()
    }
}
