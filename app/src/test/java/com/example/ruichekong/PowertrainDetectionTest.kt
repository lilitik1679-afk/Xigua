package com.example.ruichekong

import com.chery.sdk.AuthExpiredException
import com.chery.sdk.CommandTicket
import com.chery.sdk.CommandUncertainException
import com.chery.sdk.ControlAction
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.SeatPosition as SdkSeatPosition
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.TransportException
import com.chery.sdk.TyreSnapshot
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import com.example.ruichekong.data.CabinComfortState
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CarModelSeries
import com.example.ruichekong.data.CarPaintStyle
import com.example.ruichekong.data.DemoVehicleFactory
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.QuickControlSlot
import com.example.ruichekong.data.RangeStandard
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.RuiUserSettings
import com.example.ruichekong.data.SeatLayoutOverride
import com.example.ruichekong.data.SeatPosition
import com.example.ruichekong.data.SeatThermalMode
import com.example.ruichekong.data.SeatThermalState
import com.example.ruichekong.data.classifyControlAuthFailure
import com.example.ruichekong.data.classifyUncertainControlException
import com.example.ruichekong.data.detectPowertrain
import com.example.ruichekong.data.effectiveTyreBar
import com.example.ruichekong.data.effectiveWidgetSlots
import com.example.ruichekong.data.evaluatePostControlSyncMessage
import com.example.ruichekong.data.extractBestModelNameFromDetailPayload
import com.example.ruichekong.data.extractVehicleModelName
import com.example.ruichekong.data.extractVehicleModelYear
import com.example.ruichekong.data.formatControlFailureMessage
import com.example.ruichekong.data.formatRelativeSyncTime
import com.example.ruichekong.data.formatSdkTokenExpiryHint
import com.example.ruichekong.data.formatVehicleSyncStatus
import com.example.ruichekong.data.inferPowertrainHintFromVehicle
import com.example.ruichekong.data.isLegacyV2TailgateUnavailable
import com.example.ruichekong.data.isRemoteControlSupported
import com.example.ruichekong.data.matchCarModelPreset
import com.example.ruichekong.data.needsDetailModelEnrichment
import com.example.ruichekong.data.parseJwtExpiryEpochMs
import com.example.ruichekong.data.parseLegacyV2Permissions
import com.example.ruichekong.data.parseLegacyV2SunroofLabel
import com.example.ruichekong.data.parseZhiyunAuthorityPermissions
import com.example.ruichekong.data.primaryRangeKm
import com.example.ruichekong.data.resolvedEvRangeStandard
import com.example.ruichekong.data.resolveCabinCapabilities
import com.example.ruichekong.data.resolveCarModelPreset
import com.example.ruichekong.data.resolveVehicleControlCapabilities
import com.example.ruichekong.data.resolveVehicleDisplayName
import com.example.ruichekong.data.resolveVehicleIdentity
import com.example.ruichekong.data.resolveWireControlAction
import com.example.ruichekong.data.sanitizeVehicleState
import com.example.ruichekong.data.shouldUpgradeVehicleModelName
import com.example.ruichekong.data.summarizeTyresState
import com.example.ruichekong.data.syncCabinComfortFromState
import com.example.ruichekong.data.widgetSnapshotOf
import com.example.ruichekong.ui.components.RuiMiniMapMath
import com.example.ruichekong.ui.components.RuiMiniMapSpec
import com.example.ruichekong.data.summarizeWindowsState
import com.example.ruichekong.widget.formatWidgetControlFailureNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowertrainDetectionTest {

    @Test
    fun detectsAllThreePowertrainsAccurately() {
        val phev = DemoVehicleFactory.stateFor(PowertrainType.PHEV)
        val bev = DemoVehicleFactory.stateFor(PowertrainType.BEV)
        val ice = DemoVehicleFactory.stateFor(PowertrainType.ICE)

        assertEquals(PowertrainType.PHEV, detectPowertrain(phev))
        assertEquals(PowertrainType.BEV, detectPowertrain(bev))
        assertEquals(PowertrainType.ICE, detectPowertrain(ice))

        assertEquals(1182, phev.primaryRangeKm(PowertrainType.PHEV, RangeStandard.Dynamic))
        assertEquals(442, bev.primaryRangeKm(PowertrainType.BEV, RangeStandard.Dynamic))
        assertEquals(468, bev.primaryRangeKm(PowertrainType.BEV, RangeStandard.Wltc))
        assertEquals(530, bev.primaryRangeKm(PowertrainType.BEV, RangeStandard.Cltc))
        assertEquals(540, ice.primaryRangeKm(PowertrainType.ICE, RangeStandard.Dynamic))
    }

    @Test
    fun formatsRelativeSyncTimeCleanlyWithoutEmoji() {
        val now = 1_700_000_000_000L
        assertEquals("刚刚更新", formatRelativeSyncTime(now - 10_000L, now))
        assertEquals("5 分钟前", formatRelativeSyncTime(now - 300_000L, now))
        assertEquals("2 小时前", formatRelativeSyncTime(now - 7_200_000L, now))
    }

    @Test
    fun extractsConciseVehicleModelNamesFromCheryStrings() {
        assertEquals("风云 A9L", extractVehicleModelName("风云A9L 2025款 260伯牙奢享版"))
        assertEquals("风云 A9L", extractVehicleModelName("奇瑞风云A9L 2026款 超长续航旗舰版"))
        assertEquals("风云 T9", extractVehicleModelName("风云T9 2025款 120长续航版 标准型 5座"))
        assertEquals("瑞虎 8 PRO", extractVehicleModelName("瑞虎8 PRO 2024款 290T 两驱巅峰版"))
        assertEquals("星纪元 ES", extractVehicleModelName("星途星纪元ES 2025款 Pro高速智驾版"))
        assertEquals("艾瑞泽 8", extractVehicleModelName("艾瑞泽8 2024款 高能版 2.0T 劲"))
        assertEquals("山海 T2", extractVehicleModelName("捷途山海T2 2024款 C-DM 208km 四驱版"))
        assertEquals("iCAR V23", extractVehicleModelName("iCAR V23 2025款 401两驱进阶版"))
        assertEquals("风云 A9L", extractVehicleModelName("风云 A9L"))
        assertEquals("奇瑞纯电版", extractVehicleModelName("奇瑞纯电版"))
        // 奇瑞云端内部研发代号识别（如实车返回的 E01_普通_2023 车型）
        assertEquals("风云 A9L", extractVehicleModelName("E01_普通_2023 车型"))
        assertEquals("风云 A9L", extractVehicleModelName("E01_普通_2023"))
        assertEquals("风云 A9L", extractVehicleModelName("e01"))
        assertEquals("星纪元 ES", extractVehicleModelName("E03_普通_2024 车型"))
        assertEquals("星纪元 ET", extractVehicleModelName("E0Y_2024_四驱"))
        assertEquals("X99", extractVehicleModelName("X99_普通_2023 车型"))
    }

    @Test
    fun resolvesCustomVehicleDisplayNameWithFallback() {
        val vehicle = VehicleInfo(
            vin = "LVVD0000000000001",
            vinKey = "vk_a9l",
            vinMasked = "LVVD*********0001",
            vehicleName = "E01_普通_2023 车型",
            platformRaw = "ntsp_v3",
            platform = PlatformKind.NTSP_V3,
            vehicleTypeId = "1001",
            authMethods = listOf(1),
            supportControl = true,
            plateMasked = "皖B***01",
        )
        assertEquals("风云 A9L", resolveVehicleDisplayName(vehicle, emptyMap()))
        assertEquals("我的风云 A9L", resolveVehicleDisplayName(vehicle, mapOf("vk_a9l" to "我的风云 A9L")))
    }

    @Test
    fun supportsEightStudioPaintsAndCabinThermalStateTransitions() {
        assertEquals(8, CarPaintStyle.entries.size)
        assertEquals(
            listOf("墨石黑", "玄武灰", "星瀚银", "珠光白", "极光绿", "宝石蓝", "车厘子红", "高定紫"),
            CarPaintStyle.entries.map { it.label },
        )
        assertTrue(CarModelPreset.entries.all { it.supportsCustomPaint })

        val idle = CabinComfortState()
        assertFalse(idle.hasAnyActive)

        val heated = idle.copy(seats = mapOf(SeatPosition.Driver to SeatThermalState(SeatThermalMode.Heat, 3)))
        assertTrue(heated.hasAnyActive)
        assertTrue(heated.hasAnySeatActive)
        assertEquals(SeatThermalMode.Heat, heated.seat(SeatPosition.Driver).mode)
        assertEquals(3, heated.seat(SeatPosition.Driver).level)

        val vented = heated.copy(seats = mapOf(SeatPosition.Driver to SeatThermalState(SeatThermalMode.Vent, 2)))
        assertEquals(SeatThermalMode.Vent, vented.seat(SeatPosition.Driver).mode)
        assertEquals(2, vented.seat(SeatPosition.Driver).level)

        val cleared = vented.copy(seats = mapOf(SeatPosition.Driver to SeatThermalState(SeatThermalMode.Off, 0)))
        assertFalse(cleared.hasAnyActive)
        assertTrue(cleared.copy(steeringHeatOn = true).hasAnyActive)
        assertTrue(cleared.copy(rearDefrostOn = true).hasAnyActive)
    }

    @Test
    fun resolvesPerVehicleSeatAndAuxCapabilitiesAccurately() {
        // 1. 插混旗舰演示车：四座加热 + 四座通风 + 方向盘加热
        val phevCaps = resolveCabinCapabilities(
            state = DemoVehicleFactory.stateFor(PowertrainType.PHEV),
            permissions = emptyList(),
            isDemoMode = true,
        )
        assertTrue(phevCaps.seat(SeatPosition.Driver).heat)
        assertTrue(phevCaps.seat(SeatPosition.Driver).vent)
        assertTrue(phevCaps.seat(SeatPosition.RearLeft).heat)
        assertTrue(phevCaps.seat(SeatPosition.RearLeft).vent)
        assertTrue(phevCaps.steeringHeat)

        // 2. 不对称配置（纯电示例）：四座加热，但仅前排通风，后排无通风
        val bevCaps = resolveCabinCapabilities(
            state = DemoVehicleFactory.stateFor(PowertrainType.BEV),
            permissions = emptyList(),
            isDemoMode = true,
        )
        assertTrue(bevCaps.seat(SeatPosition.Driver).vent)
        assertTrue(bevCaps.seat(SeatPosition.RearLeft).heat)
        assertFalse(bevCaps.seat(SeatPosition.RearLeft).vent)
        assertFalse(bevCaps.seat(SeatPosition.RearRight).vent)

        // 3. 基础燃油配置：仅前排加热，无通风、无后排、无方向盘加热
        val iceCaps = resolveCabinCapabilities(
            state = DemoVehicleFactory.stateFor(PowertrainType.ICE),
            permissions = emptyList(),
            isDemoMode = true,
        )
        assertTrue(iceCaps.seat(SeatPosition.Driver).heat)
        assertFalse(iceCaps.seat(SeatPosition.Driver).vent)
        assertFalse(iceCaps.seat(SeatPosition.RearLeft).any)
        assertFalse(iceCaps.steeringHeat)

        // 4. 实车权限树 + 实时运行中档位（>0）补充同步，默认 0 值绝不越权误显
        val realState = VehicleState(
            vinKey = "vk_real",
            vinMasked = "LVVD*********9999",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-02 11:00:00",
            fetchedAtMs = 1_700_000_000_000L,
            seatHeating = mapOf("driver" to 2, "passenger" to 0, "rear_right" to 0),
            seatVentilating = mapOf("driver" to 0, "passenger" to 3, "rear_left" to 0),
            steeringHeatOn = true,
            rearDefrostOn = false,
        )
        val perms = listOf(
            PermissionNode(code = "air_purify", id = "1", pid = "0", text = "座舱空气净化"),
            PermissionNode(code = "blSeatHeating", id = "2", pid = "0", text = "二排左座椅加热"),
        )
        val realCaps = resolveCabinCapabilities(realState, perms, isDemoMode = false)
        assertTrue(realCaps.seat(SeatPosition.Driver).heat)
        assertFalse(realCaps.seat(SeatPosition.Driver).vent)
        assertTrue(realCaps.seat(SeatPosition.Passenger).vent)
        assertTrue(realCaps.seat(SeatPosition.RearLeft).heat)
        assertFalse(realCaps.seat(SeatPosition.RearLeft).vent)
        assertFalse(realCaps.seat(SeatPosition.RearRight).any)
        assertTrue(realCaps.steeringHeat)
        assertTrue(realCaps.airPurify)

        val synced = syncCabinComfortFromState(realState)
        assertEquals(SeatThermalMode.Heat, synced.seat(SeatPosition.Driver).mode)
        assertEquals(2, synced.seat(SeatPosition.Driver).level)
        assertEquals(SeatThermalMode.Vent, synced.seat(SeatPosition.Passenger).mode)
        assertEquals(3, synced.seat(SeatPosition.Passenger).level)
        assertTrue(synced.steeringHeatOn)
    }

    @Test
    fun frontOnlyPermissionsIgnoreZeroRearTelemetryAndNonSeatNodes() {
        // 典型「仅前排加热/通风」车型：rtData 对后排也填了默认 0，且权限树包含车窗通风/电池加热等干扰项
        val frontOnlyState = VehicleState(
            vinKey = "vk_front_only",
            vinMasked = "LVVD*********1234",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-02 12:00:00",
            fetchedAtMs = 1_700_000_000_000L,
            seatHeating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
            seatVentilating = mapOf("driver" to 0, "passenger" to 0, "rear_left" to 0, "rear_right" to 0),
            steeringHeatOn = false,
            frontDefrostOn = false,
            rearDefrostOn = false,
        )
        val frontOnlyPerms = listOf(
            PermissionNode(code = "frontSeatHeat", id = "1", pid = "0", text = "前排座椅加热"),
            PermissionNode(code = "frontSeatVent", id = "2", pid = "0", text = "前排座椅通风"),
            PermissionNode(code = "window_vent", id = "3", pid = "0", text = "车窗通风"),
            PermissionNode(code = "battery_heat", id = "4", pid = "0", text = "动力电池加热"),
            PermissionNode(code = "front_windshield", id = "5", pid = "0", text = "前挡除霜"),
        )

        val caps = resolveCabinCapabilities(frontOnlyState, frontOnlyPerms, isDemoMode = false)
        assertTrue(caps.seat(SeatPosition.Driver).heat)
        assertTrue(caps.seat(SeatPosition.Driver).vent)
        assertTrue(caps.seat(SeatPosition.Passenger).heat)
        assertTrue(caps.seat(SeatPosition.Passenger).vent)
        assertFalse(caps.seat(SeatPosition.RearLeft).any)
        assertFalse(caps.seat(SeatPosition.RearRight).any)
        assertFalse(caps.steeringHeat)
        assertTrue(caps.frontDefrost)

        // 风云 A9L 实车典型场景：权限树无独立座椅节点（合并走 airControl），rtData 仅报前排关闭态 0 -> 必须正常显示前排！
        val airMergedPerms = listOf(
            PermissionNode(code = "airControl", id = "1", pid = "0", text = "远程空调"),
            PermissionNode(code = "window_vent", id = "2", pid = "0", text = "天窗翘起通风"),
            PermissionNode(code = "battery_heat", id = "3", pid = "0", text = "电池预热加热"),
        )
        val a9lFrontOnlyRtState = frontOnlyState.copy(
            seatHeating = mapOf("driver" to 0, "passenger" to 0),
            seatVentilating = mapOf("driver" to 0, "passenger" to 0),
        )
        val a9lCaps = resolveCabinCapabilities(a9lFrontOnlyRtState, airMergedPerms, isDemoMode = false)
        assertTrue(a9lCaps.seat(SeatPosition.Driver).heat)
        assertTrue(a9lCaps.seat(SeatPosition.Driver).vent)
        assertTrue(a9lCaps.seat(SeatPosition.Passenger).heat)
        assertTrue(a9lCaps.seat(SeatPosition.Passenger).vent)
        assertFalse(a9lCaps.seat(SeatPosition.RearLeft).any)
        assertFalse(a9lCaps.seat(SeatPosition.RearRight).any)

        // 既无座椅权限、rtData 也无座椅键（基础低配车型）-> 非座椅权限绝不误判座椅
        val noSeatState = frontOnlyState.copy(seatHeating = emptyMap(), seatVentilating = emptyMap())
        val noSeatCaps = resolveCabinCapabilities(noSeatState, airMergedPerms, isDemoMode = false)
        assertFalse(noSeatCaps.hasAnySeatThermal)

        // 单车覆写：强锁「仅前排」可过滤 4 座遥测中的后排；强锁「前后四座」可补齐四座
        val forcedFront = resolveCabinCapabilities(
            state = frontOnlyState,
            permissions = airMergedPerms,
            isDemoMode = false,
            seatOverride = SeatLayoutOverride.FrontOnly,
        )
        assertTrue(forcedFront.seat(SeatPosition.Driver).heat)
        assertFalse(forcedFront.seat(SeatPosition.RearLeft).any)

        val forcedFour = resolveCabinCapabilities(
            state = noSeatState,
            permissions = airMergedPerms,
            isDemoMode = false,
            seatOverride = SeatLayoutOverride.FourSeats,
        )
        assertTrue(forcedFour.seat(SeatPosition.Driver).heat)
        assertTrue(forcedFour.seat(SeatPosition.RearRight).vent)
    }

    @Test
    fun computesMiniMapTilePlacementsAccuratelyAroundMarkerAnchor() {
        val lat = 31.2397
        val lon = 121.4998
        val plan = RuiMiniMapMath.computeTilePlan(lat = lat, lon = lon)
        assertTrue(plan.size in 4..9)

        // 验证停驻坐标精确落在画布 (OutputWidthPx * MarkerFractionX, OutputHeightPx * MarkerFractionY)
        val (fx, fy) = RuiMiniMapMath.latLonToFractionalTile(lat, lon, RuiMiniMapSpec.Zoom)
        val markerX = RuiMiniMapSpec.OutputWidthPx * RuiMiniMapSpec.MarkerFractionX
        val markerY = RuiMiniMapSpec.OutputHeightPx * RuiMiniMapSpec.MarkerFractionY
        val containing = plan.firstOrNull { tile ->
            markerX >= tile.leftPx && markerX <= tile.leftPx + tile.sizePx &&
                markerY >= tile.topPx && markerY <= tile.topPx + tile.sizePx
        }
        assertTrue(containing != null)
        assertEquals(kotlin.math.floor(fx).toInt(), containing!!.tx)
        assertEquals(kotlin.math.floor(fy).toInt(), containing.ty)
    }

    @Test
    fun homeMapStylesAreCompleteAndUseTheRightTileLayers() {
        val styles = com.example.ruichekong.data.HomeMapStyle.entries
        assertEquals(
            listOf(
                com.example.ruichekong.data.HomeMapStyle.ShowroomSlate,
                com.example.ruichekong.data.HomeMapStyle.Satellite,
            ),
            styles,
        )
        assertEquals("默认", com.example.ruichekong.data.HomeMapStyle.ShowroomSlate.label)
        assertEquals("卫星实景", com.example.ruichekong.data.HomeMapStyle.Satellite.label)
        assertEquals(
            com.example.ruichekong.data.HomeMapStyle.ShowroomSlate,
            com.example.ruichekong.data.RuiUserSettings().homeMapStyle,
        )

        val road = com.example.ruichekong.ui.components.RuiMiniMapTileCache.buildTileUrls(100, 50, 16, satellite = false)
        val sat = com.example.ruichekong.ui.components.RuiMiniMapTileCache.buildTileUrls(100, 50, 16, satellite = true)
        assertTrue(road.isNotEmpty() && road.all { it.contains("style=7") })
        assertTrue(sat.isNotEmpty() && sat.all { it.contains("style=6") })
        assertTrue(sat.all { it.contains("x=100") && it.contains("y=50") && it.contains("z=16") })

        // 验证预烘焙的左/底羽化曲线：左边缘与底边缘完全透明，锚点区完全不透明
        assertEquals(0f, com.example.ruichekong.ui.components.horizontalFeatherAlpha(0f, satellite = false), 0.001f)
        assertEquals(0f, com.example.ruichekong.ui.components.horizontalFeatherAlpha(0.10f, satellite = true), 0.001f)
        assertEquals(1f, com.example.ruichekong.ui.components.horizontalFeatherAlpha(0.80f, satellite = false), 0.001f)
        assertEquals(1f, com.example.ruichekong.ui.components.horizontalFeatherAlpha(0.80f, satellite = true), 0.001f)
        assertEquals(1f, com.example.ruichekong.ui.components.verticalFeatherAlpha(0.48f), 0.001f)
        assertTrue(com.example.ruichekong.ui.components.verticalFeatherAlpha(0.44f) > 0.99f)
        assertEquals(0f, com.example.ruichekong.ui.components.verticalFeatherAlpha(1f), 0.001f)
        // 验证 2D 左下柔角衰减：停车标点区保持 1.0 清晰，左下过渡区比直角乘法更柔和
        val markerAlpha = com.example.ruichekong.ui.components.cornerFeatherAlpha(
            com.example.ruichekong.ui.components.RuiMiniMapSpec.MarkerFractionX,
            com.example.ruichekong.ui.components.RuiMiniMapSpec.MarkerFractionY,
            satellite = false,
        )
        assertEquals(1f, markerAlpha, 0.001f)
        val rectCorner = com.example.ruichekong.ui.components.horizontalFeatherAlpha(0.35f, false) *
            com.example.ruichekong.ui.components.verticalFeatherAlpha(0.76f)
        val softCorner = com.example.ruichekong.ui.components.cornerFeatherAlpha(0.35f, 0.76f, false)
        assertTrue(softCorner < rectCorner)
        assertEquals(0f, com.example.ruichekong.ui.components.cornerFeatherAlpha(0f, 1f, true), 0.001f)
    }

    @Test
    fun summarizesWindowVentilationSeparatelyFromOpenWindows() {
        for (partial in listOf(emptyMap(), mapOf("fl" to "closed"), mapOf("fl" to "unknown", "fr" to "closed"))) {
            assertFalse(summarizeWindowsState(partial).isAllClosed)
            assertEquals("车窗状态未知", summarizeWindowsState(partial).label)
        }
        val allClosed = summarizeWindowsState(
            mapOf("fl" to "closed", "fr" to "closed", "rl" to "closed", "rr" to "closed"),
        )
        assertTrue(allClosed.isAllClosed)
        assertFalse(allClosed.isVentOnly)
        assertEquals(0, allClosed.openCount)
        assertEquals(0, allClosed.ventCount)

        val allVent = summarizeWindowsState(
            mapOf("fl" to "vent", "fr" to "vent", "rl" to "vent", "rr" to "vent"),
        )
        assertTrue(allVent.isVentOnly)
        assertFalse(allVent.isAllClosed)
        assertEquals(0, allVent.openCount)
        assertEquals(4, allVent.ventCount)

        val mixed = summarizeWindowsState(
            mapOf("fl" to "open", "fr" to "vent", "rl" to "closed", "rr" to "VENT"),
        )
        assertFalse(mixed.isVentOnly)
        assertFalse(mixed.isAllClosed)
        assertEquals(1, mixed.openCount)
        assertEquals(2, mixed.ventCount)
    }

    @Test
    fun matchesOfficialCheryCarModelsAndHonorsManualOverrides() {
        assertEquals(45, CarModelPreset.entries.size)
        assertEquals(CarModelPreset.entries.size, CarModelPreset.entries.map { it.id }.toSet().size)
        assertEquals(CarModelSeries.entries.toSet(), CarModelPreset.entries.map { it.series }.toSet())

        // 瑞虎 8 PRO 全口径核验（含内部代号、无空格、大小写混合、新能源/冠军版后缀、英文名）
        val tiggo8ProNames = listOf(
            "T18FL3_普通_2022 车型",
            "T18FL3E_普通_2023 车型",
            "T18FL3PHEV_2023",
            "T18PRO_普通_2023",
            "T18P_2023",
            "瑞虎8PRO 2023款 290T 两驱浩瀚版",
            "奇瑞瑞虎8 Pro 2024款 冠军版 390T 四驱巅峰版",
            "瑞虎8 PRO新能源 2023款 100km 冠军版",
            "瑞虎8PRO冠军版",
            "Tiggo 8 Pro",
        )
        for (raw in tiggo8ProNames) {
            assertEquals("Failed car model match for $raw", CarModelPreset.Tiggo8Pro, matchCarModelPreset(raw))
        }
        assertEquals("瑞虎 8 PRO", extractVehicleModelName("T18FL3_普通_2022 车型"))
        assertEquals("瑞虎 8 PRO", extractVehicleModelName("瑞虎8PRO 2023款 290T 两驱浩瀚版"))
        assertEquals("瑞虎 8 PRO", extractVehicleModelName("2025款 瑞虎8 PRO 290T 两驱浩瀚版"))
        assertEquals("瑞虎 8 PRO", extractVehicleModelName("瑞虎8 PRO新能源 2023款 100km 冠军版"))
        assertEquals("星途 ET5", extractVehicleModelName("星途 ET5 2026款 四驱版"))
        assertEquals("捷途 X70 PLUS", extractVehicleModelName("捷途X70 PLUS 2025款 冠军版"))

        // 车名为自定义昵称时，仍能通过 vehicleTypeId 识别出瑞虎 8 PRO
        val customNamedT8Pro = VehicleInfo(
            vin = "LVVDB11B0PD888888",
            vinKey = "vk_t8pro",
            vinMasked = "LVVD*********8888",
            vehicleName = "我的爱车",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            vehicleTypeId = "T18FL3",
            supportControl = true,
        )
        assertEquals(CarModelPreset.Tiggo8Pro, resolveCarModelPreset(customNamedT8Pro))

        // 云端 detail-simple 载荷提取与智能升级（T18 / 未知工装串 -> 瑞虎 8 PRO；分离 modelYear 字段自动合并）
        val detailPayload = mapOf(
            "data" to mapOf(
                "vehicleName" to "T18_普通_2022 车型",
                "seriesName" to "瑞虎8 PRO",
                "modelName" to "2023款 瑞虎8 PRO 290T 两驱浩瀚版",
            ),
        )
        val extractedDetail = extractBestModelNameFromDetailPayload(detailPayload)
        assertEquals(CarModelPreset.Tiggo8Pro, matchCarModelPreset(extractedDetail))
        assertTrue(shouldUpgradeVehicleModelName("T18_普通_2022 车型", extractedDetail))
        assertTrue(shouldUpgradeVehicleModelName("SQR6471", extractedDetail))
        assertFalse(shouldUpgradeVehicleModelName("瑞虎8 PRO", "瑞虎8"))

        val splitYearPayload = mapOf(
            "data" to mapOf(
                "seriesName" to "星途瑶光 C-DM",
                "modelYear" to "2025",
            ),
        )
        val extractedSplitYear = extractBestModelNameFromDetailPayload(splitYearPayload)
        assertEquals("2025款 星途瑶光 C-DM", extractedSplitYear)
        assertTrue(shouldUpgradeVehicleModelName("星途瑶光 C-DM", extractedSplitYear))
        assertEquals(2025, extractVehicleModelYear(extractedSplitYear))
        assertEquals(CarModelPreset.ExeedYaoguangCdm, matchCarModelPreset(extractedSplitYear))

        // 全系 45 款官网车型、星途/捷途子品牌、内部研发代号与年款区分核验
        assertEquals(CarModelPreset.FulwinA9L, matchCarModelPreset("E01_普通_2023 车型"))
        assertEquals(CarModelPreset.FulwinA9L, matchCarModelPreset("风云A9L 2026款 260伯牙奢享版"))
        assertEquals(CarModelPreset.FulwinA9, matchCarModelPreset("E02_2025"))
        assertEquals(CarModelPreset.FulwinA9, matchCarModelPreset("风云A9 激光雷达版"))
        assertEquals(CarModelPreset.FulwinT11, matchCarModelPreset("奇瑞风云T11 2027款 旗舰版"))
        assertEquals(CarModelPreset.FulwinT9L, matchCarModelPreset("风云T9L 四驱智驾版"))
        assertEquals(CarModelPreset.FulwinT9, matchCarModelPreset("T28_2024"))
        assertEquals(CarModelPreset.FulwinT9, matchCarModelPreset("风云T9 2024款 120标准型"))
        assertEquals(CarModelPreset.FulwinT9LongRange, matchCarModelPreset("风云T9 2025款 220长续航版"))
        assertEquals(CarModelPreset.FulwinT9LongRange, matchCarModelPreset("风云T9 2026款 旗舰版"))
        assertEquals(CarModelPreset.FulwinT7, matchCarModelPreset("风云T7 2026款"))

        // 星途 · 星纪元 7 款官方车型
        assertEquals(CarModelPreset.XingjiyuanES, matchCarModelPreset("E03_2025"))
        assertEquals(CarModelPreset.XingjiyuanES, matchCarModelPreset("星途星纪元ES 2025款"))
        assertEquals(CarModelPreset.XingjiyuanET, matchCarModelPreset("E0Y_2025"))
        assertEquals(CarModelPreset.XingjiyuanET, matchCarModelPreset("星纪元 ET 增程四驱"))
        assertEquals(CarModelPreset.ExeedEt5, matchCarModelPreset("E05_2026"))
        assertEquals(CarModelPreset.ExeedEt5, matchCarModelPreset("星途 ET5 2026款"))
        assertEquals(CarModelPreset.ExeedLanyueCdm, matchCarModelPreset("M36TPHEV_2025"))
        assertEquals(CarModelPreset.ExeedLanyueCdm, matchCarModelPreset("星途揽月 C-DM 2025款"))
        assertEquals(CarModelPreset.ExeedYaoguangCdm, matchCarModelPreset("M38TPHEV_2025"))
        assertEquals(CarModelPreset.ExeedYaoguangCdm, matchCarModelPreset("星途瑶光 C-DM 电四驱"))
        assertEquals(CarModelPreset.ExeedYaoguang, matchCarModelPreset("M38T_2024"))
        assertEquals(CarModelPreset.ExeedYaoguang, matchCarModelPreset("星途瑶光 2025款 400T"))
        assertEquals(CarModelPreset.ExeedLingyun, matchCarModelPreset("M31TFL2_2025"))
        assertEquals(CarModelPreset.ExeedLingyun, matchCarModelPreset("星途凌云 2025款 400T"))

        // 捷途 · 山海 9 款官方车型
        assertEquals(CarModelPreset.JetourTraveler, matchCarModelPreset("T1J_2025"))
        assertEquals(CarModelPreset.JetourTraveler, matchCarModelPreset("捷途旅行者 2026款 2.0TD"))
        assertEquals(CarModelPreset.JetourTravelerCdm, matchCarModelPreset("T1P_2025"))
        assertEquals(CarModelPreset.JetourTravelerCdm, matchCarModelPreset("捷途山海T2 2025款 C-DM"))
        assertEquals(CarModelPreset.JetourTravelerCdm, matchCarModelPreset("捷途旅行者 C-DM"))
        assertEquals(CarModelPreset.JetourShanhaiT1, matchCarModelPreset("T2J_2025"))
        assertEquals(CarModelPreset.JetourShanhaiT1, matchCarModelPreset("捷途山海T1 2025款"))
        assertEquals(CarModelPreset.JetourShanhaiL7Plus, matchCarModelPreset("捷途山海L7 PLUS 2025款"))
        assertEquals(CarModelPreset.JetourFreedom, matchCarModelPreset("捷途自由者 2025款 2.0TD"))
        assertEquals(CarModelPreset.JetourX70Plus, matchCarModelPreset("F01_2025"))
        assertEquals(CarModelPreset.JetourX70Plus, matchCarModelPreset("捷途X70 PLUS 2025款"))
        assertEquals(CarModelPreset.JetourX70L, matchCarModelPreset("捷途X70L 2026款"))
        assertEquals(CarModelPreset.JetourX90, matchCarModelPreset("X90PRO_2025"))
        assertEquals(CarModelPreset.JetourX90, matchCarModelPreset("全新捷途X90 2025款"))
        assertEquals(CarModelPreset.JetourDasheng, matchCarModelPreset("T1DFL_2025"))
        assertEquals(CarModelPreset.JetourDasheng, matchCarModelPreset("捷途大圣 2025款"))

        assertEquals(CarModelPreset.Tiggo9X, matchCarModelPreset("瑞虎9X 2026款 四驱旗舰"))
        assertEquals(CarModelPreset.Tiggo9, matchCarModelPreset("T26_普通_2024 车型"))
        assertEquals(CarModelPreset.Tiggo9, matchCarModelPreset("全新一代瑞虎9 2026款"))
        assertEquals(CarModelPreset.Tiggo8Plus, matchCarModelPreset("T18D_普通_2024"))
        assertEquals(CarModelPreset.Tiggo8Plus, matchCarModelPreset("瑞虎8 PLUS 智驾版"))
        assertEquals(CarModelPreset.Tiggo8Plus, matchCarModelPreset("瑞虎8L 2025款 2.0T"))
        assertEquals(CarModelPreset.Tiggo8Leopard, matchCarModelPreset("第五代瑞虎8 豹款"))
        assertEquals(CarModelPreset.Tiggo8Tiger, matchCarModelPreset("第五代瑞虎8 虎款"))
        assertEquals(CarModelPreset.Tiggo8Tiger, matchCarModelPreset("瑞虎8 2026款 旗舰型"))
        assertEquals(CarModelPreset.Tiggo8Zhuoyue, matchCarModelPreset("T18_普通_2021 车型"))
        assertEquals(CarModelPreset.Tiggo8Zhuoyue, matchCarModelPreset("瑞虎8 卓越版"))
        assertEquals(CarModelPreset.Tiggo7L, matchCarModelPreset("瑞虎7L 2026款"))
        assertEquals(CarModelPreset.Tiggo7Plus, matchCarModelPreset("瑞虎7 PLUS 2025款"))
        assertEquals(CarModelPreset.Tiggo7Gaoneng, matchCarModelPreset("T1EJ_2024"))
        assertEquals(CarModelPreset.Tiggo7Gaoneng, matchCarModelPreset("瑞虎7 高能版"))
        assertEquals(CarModelPreset.Tiggo7, matchCarModelPreset("全新瑞虎7 卓越版"))
        assertEquals(CarModelPreset.Tiggo5Yundong, matchCarModelPreset("瑞虎5 运动版"))
        assertEquals(CarModelPreset.Tiggo5xZhuoyue, matchCarModelPreset("瑞虎5x 卓越版"))
        assertEquals(CarModelPreset.Tiggo5x, matchCarModelPreset("瑞虎5x 高能版"))

        assertEquals(CarModelPreset.Arrizo8Pro, matchCarModelPreset("艾瑞泽8 PRO 2027款"))
        assertEquals(CarModelPreset.Arrizo8, matchCarModelPreset("M1E_2024"))
        assertEquals(CarModelPreset.Arrizo8, matchCarModelPreset("M1E-PHEV_2024"))
        assertEquals(CarModelPreset.Arrizo7, matchCarModelPreset("全新艾瑞泽7"))
        assertEquals(CarModelPreset.Arrizo5, matchCarModelPreset("艾瑞泽5 卓越版"))
        assertEquals(CarModelPreset.Arrizo5, matchCarModelPreset("M1D_2022"))

        assertEquals(CarModelPreset.Qq3, matchCarModelPreset("全新QQ3"))
        assertEquals(CarModelPreset.QqXiaoMaYi, matchCarModelPreset("S51_2024"))
        assertEquals(CarModelPreset.QqXiaoMaYi, matchCarModelPreset("奇瑞小蚂蚁 2025款"))
        assertEquals(CarModelPreset.QqDuoMi, matchCarModelPreset("QQ多米 405舒享型"))
        assertEquals(CarModelPreset.QqBingQiLin, matchCarModelPreset("QQ冰淇淋 2025款"))
        assertEquals(CarModelPreset.QqBingQiLin, matchCarModelPreset("EC1_2024"))
        assertEquals(CarModelPreset.FulwinA9L, matchCarModelPreset("未知新车型"))

        // 三动力演示车对应不同代表官方车图 + 单车手动覆写优先并同步到小组件快照
        val iceDemo = DemoVehicleFactory.vehicleFor(PowertrainType.ICE)
        assertEquals(CarModelPreset.Tiggo9, resolveCarModelPreset(iceDemo))
        assertEquals(
            CarModelPreset.XingjiyuanES,
            resolveCarModelPreset(DemoVehicleFactory.vehicleFor(PowertrainType.BEV)),
        )
        val overriddenSettings = RuiUserSettings(
            carModelOverrides = mapOf(iceDemo.vinKey to CarModelPreset.Arrizo8Pro),
        )
        assertEquals(
            CarModelPreset.Arrizo8Pro,
            resolveCarModelPreset(iceDemo, modelOverrides = overriddenSettings.carModelOverrides),
        )
        val snap = widgetSnapshotOf(iceDemo, DemoVehicleFactory.stateFor(PowertrainType.ICE), overriddenSettings, isDemo = true)
        assertEquals(CarModelPreset.Arrizo8Pro, snap.carModel)
    }

    @Test
    fun extractsPreciseVehicleModelYearFromCommercialNamesAndVinFallback() {
        // 1. 商用显式年款、MY 代号、两位数简称年款
        assertEquals(2026, extractVehicleModelYear("风云A9L 2026款 260伯牙奢享版"))
        assertEquals(2025, extractVehicleModelYear("25款 瑞虎9 旗舰版"))
        assertEquals(2026, extractVehicleModelYear("M1E26MY_16T"))
        assertEquals(2023, extractVehicleModelYear("T18FL323MY_16T_730DHB"))
        assertEquals(2024, extractVehicleModelYear("星途瑶光 2024年款"))

        // 2. 工程立项年（E01_普通_2023 车型）遇实车 2025 年 VIN 第 10 位 'S' 时，以更新的实车生产年款为准
        assertEquals(2025, extractVehicleModelYear("E01_普通_2023 车型", vin = "LVVDB11B0SD000001"))
        assertEquals(2026, extractVehicleModelYear("E01_普通_2023车型年", vin = "LVVDB11B0TD000001"))
        assertEquals(2023, extractVehicleModelYear("E01_普通_2023 车型", vin = "LVVD*********0001"))

        // 3. 名称无年款时安全回退 VIN 第 10 位（跳过脱敏星号与 DEMO 占位符）
        assertEquals(2024, extractVehicleModelYear("瑞虎8 PRO", vin = "LVVDB11B0RD000001"))
        assertEquals(null, extractVehicleModelYear("瑞虎8 PRO", vin = "DEMO_PHEV_0000001"))
        assertEquals(null, extractVehicleModelYear("瑞虎8 PRO", vin = "LVVD*********0001"))

        // 4. 完整识别结果（结合 VIN 年款与年款敏感车型自动匹配）
        val a9l2025 = VehicleInfo(
            vin = "LVVDB11B0SD123456",
            vinKey = "vk_a9l_25",
            vinMasked = "LVVD*********3456",
            vehicleName = "E01_普通_2023 车型",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )
        val identity = resolveVehicleIdentity(a9l2025)
        assertEquals("风云 A9L", identity.modelName)
        assertEquals(2025, identity.modelYear)
        assertEquals("2025款 风云 A9L", identity.labelWithYear)
        assertEquals(CarModelPreset.FulwinA9L, identity.autoMatchedPreset)

        // 2026 年生产的 T28（风云 T9）结合 VIN 第 10 位 'T' 自动匹配新款长续航图
        val t92026 = a9l2025.copy(
            vin = "LVVDB11B0TD654321",
            vinKey = "vk_t9_26",
            vehicleName = "T28_普通_2024 车型",
        )
        val t9Identity = resolveVehicleIdentity(t92026)
        assertEquals(2026, t9Identity.modelYear)
        assertEquals("2026款 风云 T9", t9Identity.labelWithYear)
        assertEquals(CarModelPreset.FulwinT9LongRange, t9Identity.autoMatchedPreset)
    }

    @Test
    fun distinguishesIcePhevAndBevWithoutPlaceholderMisclassification() {
        val tiggo8ProIceVehicle = VehicleInfo(
            vin = "LVVDB11B0PD000801",
            vinKey = "vk_t8pro_ice",
            vinMasked = "LVVD*********0801",
            vehicleName = "T18FL3_普通_2022 车型",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )
        assertEquals(PowertrainType.ICE, inferPowertrainHintFromVehicle(tiggo8ProIceVehicle))

        // 1. 纯油瑞虎 8 PRO：rtData 填了 "0" 占位电量/电续航，且低压电瓶 12.6V -> 绝不能误判成混动
        val iceWithZeroPlaceholders = VehicleState(
            vinKey = "vk_t8pro_ice",
            vinMasked = "LVVD*********0801",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-03 10:00:00",
            fetchedAtMs = 1_700_000_000_000L,
            socPercent = 0,
            evRangeDynKm = 0.0,
            evRangeWltcKm = 0.0,
            packVoltageV = 12.6,
            fuelPercent = 64,
            fuelRangeKm = 520.0,
            totalRangeKm = 520.0,
            avgFuelL100km = 7.8,
            doorLocked = true,
            rawRedacted = mapOf("electricitySurplus" to "0", "oilSurplus" to "64", "fuelMileage" to "520"),
        )
        assertEquals(
            PowertrainType.ICE,
            detectPowertrain(iceWithZeroPlaceholders, permissions = emptyList(), vehicle = tiggo8ProIceVehicle),
        )

        // 2. 纯电车（如全新 QQ3）：SDK 把 mileageSurplus 回退填进 fuelRangeKm -> 绝不能误判成带油箱插混
        val qq3Vehicle = VehicleInfo(
            vin = "LVVDB11B0PD000303",
            vinKey = "vk_qq3",
            vinMasked = "LVVD*********0303",
            vehicleName = "全新 QQ3",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )
        assertEquals(PowertrainType.BEV, inferPowertrainHintFromVehicle(qq3Vehicle))
        val bevWithMileageSurplusFallback = VehicleState(
            vinKey = "vk_qq3",
            vinMasked = "LVVD*********0303",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-03 10:00:00",
            fetchedAtMs = 1_700_000_000_000L,
            socPercent = 82,
            evRangeDynKm = 320.0,
            fuelPercent = null,
            fuelRangeKm = 320.0,
            totalRangeKm = 320.0,
            rawRedacted = mapOf("electricitySurplus" to "82", "mileageSurplus" to "320"),
        )
        assertEquals(
            PowertrainType.BEV,
            detectPowertrain(bevWithMileageSurplusFallback, permissions = emptyList(), vehicle = qq3Vehicle),
        )

        // 3. 插混瑞虎 8 PRO 新能源（即便电量暂时耗尽至 0%，有高压包/充电权限或新能源标识仍准确判为 PHEV）
        val tiggo8ProPhevVehicle = tiggo8ProIceVehicle.copy(
            vinKey = "vk_t8pro_phev",
            vehicleName = "瑞虎8 PRO新能源 2023款",
        )
        assertEquals(PowertrainType.PHEV, inferPowertrainHintFromVehicle(tiggo8ProPhevVehicle))
        val depletedPhev = iceWithZeroPlaceholders.copy(
            vinKey = "vk_t8pro_phev",
            packVoltageV = 345.0,
        )
        assertEquals(
            PowertrainType.PHEV,
            detectPowertrain(depletedPhev, permissions = emptyList(), vehicle = tiggo8ProPhevVehicle),
        )
    }

    @Test
    fun hidesUnsupportedVehicleControlsAndFiltersWidgetSlots() {
        val iceVehicle = VehicleInfo(
            vin = "LVVDB11B0PD000801",
            vinKey = "vk_t8pro_ice",
            vinMasked = "LVVD*********0801",
            vehicleName = "瑞虎8 PRO 2023款 290T",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )
        val iceState = VehicleState(
            vinKey = "vk_t8pro_ice",
            vinMasked = "LVVD*********0801",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-03 10:00:00",
            fetchedAtMs = 1_700_000_000_000L,
            socPercent = 0,
            fuelPercent = 70,
            fuelRangeKm = 580.0,
            doorLocked = true,
            // 模拟未配备方向盘加热与哨兵但 CAN 上报默认 false 的纯油车型
            steeringHeatOn = false,
            sentinelMode = false,
        )
        val basicIcePermissions = listOf(
            PermissionNode(code = "lockControl", id = "1", pid = "0", text = "远程解闭锁"),
            PermissionNode(code = "airControl", id = "2", pid = "0", text = "远程空调"),
            PermissionNode(code = "windowControl", id = "3", pid = "0", text = "远程车窗"),
            PermissionNode(code = "findCar", id = "4", pid = "0", text = "寻车闪灯鸣笛"),
        )

        val caps = resolveVehicleControlCapabilities(
            state = iceState,
            permissions = basicIcePermissions,
            powertrain = PowertrainType.ICE,
            isDemoMode = false,
        )
        assertTrue(caps.lock)
        assertTrue(caps.climate)
        assertTrue(caps.windows)
        assertTrue(caps.windowVent)
        assertTrue(caps.findCar)
        assertFalse(caps.tailgate)
        assertFalse(caps.steeringHeat)
        assertFalse(caps.sentinel)
        assertFalse(caps.frontDefrost)
        assertFalse(caps.chargeControl)
        assertFalse(caps.tyres)

        // 小组件槽位自动剔除纯油车不支持的充电/哨兵/方向盘加热，并补齐该车真实支持的功能
        val filtered = effectiveWidgetSlots(
            preferred = listOf(
                QuickControlSlot.LockToggle,
                QuickControlSlot.ChargeToggle,
                QuickControlSlot.Sentinel,
                QuickControlSlot.SteeringHeat,
            ),
            supported = caps.supportedSlots,
        )
        assertEquals(
            listOf(
                QuickControlSlot.LockToggle,
                QuickControlSlot.Climate,
                QuickControlSlot.Windows,
                QuickControlSlot.FindCar,
            ),
            filtered,
        )

        // 快照对纯油车彻底清理占位电量与充电槽位
        val iceSnap = widgetSnapshotOf(
            vehicle = iceVehicle,
            state = iceState,
            settings = RuiUserSettings(),
            isDemo = false,
            permissions = basicIcePermissions,
        )
        assertEquals(PowertrainType.ICE, iceSnap.powertrain)
        assertEquals(null, iceSnap.socPercent)
        assertFalse(iceSnap.isCharging)
        assertFalse(QuickControlSlot.ChargeToggle in iceSnap.supportedSlots)
        assertFalse(QuickControlSlot.Sentinel in iceSnap.supportedSlots)
        assertFalse(QuickControlSlot.SteeringHeat in iceSnap.supportedSlots)
        assertFalse(QuickControlSlot.Tailgate in iceSnap.supportedSlots)

        // 演示燃油车也不显示方向盘加热、哨兵、充电
        val demoIceCaps = resolveVehicleControlCapabilities(
            state = DemoVehicleFactory.stateFor(PowertrainType.ICE),
            permissions = emptyList(),
            powertrain = PowertrainType.ICE,
            isDemoMode = true,
        )
        assertFalse(demoIceCaps.steeringHeat)
        assertFalse(demoIceCaps.sentinel)
        assertFalse(demoIceCaps.chargeControl)

        // 演示插混旗舰车具备全部 6 项控车与 10 项小组件槽位
        val demoPhevCaps = resolveVehicleControlCapabilities(
            state = DemoVehicleFactory.stateFor(PowertrainType.PHEV),
            permissions = emptyList(),
            powertrain = PowertrainType.PHEV,
            isDemoMode = true,
        )
        assertTrue(demoPhevCaps.steeringHeat)
        assertTrue(demoPhevCaps.sentinel)
        assertTrue(demoPhevCaps.chargeControl)
        assertEquals(10, demoPhevCaps.supportedSlots.size)
    }

    @Test
    fun preservesAllControlsOnRealFulwinA9LWithPartialPermissionsAndOffStates() {
        val a9lState = VehicleState(
            vinKey = "vk_a9l_real",
            vinMasked = "LVVD*********9999",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-03 11:00:00",
            fetchedAtMs = 1_700_000_000_000L,
            socPercent = 72,
            fuelPercent = 65,
            evRangeDynKm = 152.0,
            fuelRangeKm = 820.0,
            totalRangeKm = 972.0,
            packVoltageV = 382.0,
            doorLocked = true,
            trunkLocked = true,
            acOn = false,
            // 实车平时关闭态（false 而非 null），绝不能因权限树缺节点或词条差异而隐藏
            steeringHeatOn = false,
            sentinelMode = false,
            frontDefrostOn = false,
            windowsState = mapOf("fl" to "closed", "fr" to "closed", "rl" to "closed", "rr" to "closed"),
            tyres = mapOf(
                "fl" to TyreSnapshot(bar = null, kpa = 245, tempC = 22.0, alarm = "0"),
                "fr" to TyreSnapshot(bar = null, kpa = 245, tempC = 22.0, alarm = "0"),
                "rl" to TyreSnapshot(bar = null, kpa = 240, tempC = 21.0, alarm = "0"),
                "rr" to TyreSnapshot(bar = null, kpa = 240, tempC = 21.0, alarm = "0"),
            ),
        )
        // 情况 1：权限树只匹配到 3 个基础中文节点（不含哨兵/方向盘/尾门/寻车/充电）
        val partialPerms = listOf(
            PermissionNode(code = "01", id = "1", pid = "0", text = "远程开锁"),
            PermissionNode(code = "02", id = "2", pid = "0", text = "远程空调"),
            PermissionNode(code = "03", id = "3", pid = "0", text = "远程控窗"),
        )
        val caps = resolveVehicleControlCapabilities(
            state = a9lState,
            permissions = partialPerms,
            powertrain = PowertrainType.PHEV,
            isDemoMode = false,
        )
        assertTrue(caps.lock)
        assertTrue(caps.climate)
        assertTrue(caps.tailgate)
        assertTrue(caps.findCar)
        assertTrue(caps.windows)
        assertTrue(caps.windowVent)
        assertTrue(caps.steeringHeat)
        assertTrue(caps.sentinel)
        assertTrue(caps.frontDefrost)
        assertTrue(caps.chargeControl)
        assertTrue(caps.tyres)

        // 情况 2：权限树只返回 1-2 个节点（未覆盖全车），不应触发裁切
        val sparsePerms = listOf(PermissionNode(code = "01", id = "1", pid = "0", text = "门锁"))
        val sparseCaps = resolveVehicleControlCapabilities(
            state = a9lState,
            permissions = sparsePerms,
            powertrain = PowertrainType.PHEV,
            isDemoMode = false,
        )
        assertEquals(10, sparseCaps.supportedSlots.size)
    }

    @Test
    fun sanitizesZhiyunFuelCarTelemetryAndPreventsFalsePhevClassification() {
        val arrizo8Vehicle = VehicleInfo(
            vin = "LVVDB11B0PD000888",
            vinKey = "vk_arrizo8_zy",
            vinMasked = "LVVD*********0888",
            vehicleName = "艾瑞泽8 2024款 1.6T 驰",
            platformRaw = "zhiyun-v0300",
            platform = PlatformKind.ZHIYUN_V0300,
            supportControl = false,
        )

        // 模拟智云燃油车常见脏数据：12V电瓶88%填进electricitySurplus、kPa胎压、休眠0.0胎压、-40°C占位温度、255.0L油耗、0%占位油量+480km续航、1e6微度坐标
        val dirtyZhiyunState = VehicleState(
            vinKey = "vk_arrizo8_zy",
            vinMasked = "LVVD*********0888",
            platform = PlatformKind.ZHIYUN_V0300,
            dataTime = "2026-12-03 11:20:00",
            fetchedAtMs = 1_700_000_000_000L,
            socPercent = 88,
            bmsState = "1",
            isCharging = true,
            fuelPercent = 0,
            fuelRangeKm = 480.0,
            totalRangeKm = 480.0,
            odometerKm = 12345.0,
            avgFuelL100km = 255.0,
            afterOilKm = 0.0,
            cabinTempC = -40.0,
            windowsState = mapOf("fl" to "closed", "fr" to "closed", "rl" to "code:255", "rr" to "unknown"),
            tyres = mapOf(
                "fl" to TyreSnapshot(bar = 235.0, kpa = null, tempC = 25.0, alarm = "0"),
                "fr" to TyreSnapshot(bar = null, kpa = 240, tempC = 25.0, alarm = "0"),
                "rl" to TyreSnapshot(bar = 0.0, kpa = 0, tempC = null, alarm = "255"),
                "rr" to TyreSnapshot(bar = 2.4, kpa = null, tempC = 24.0, alarm = "0"),
            ),
            gcj02Lat = 31230416.0,
            gcj02Lon = 121473701.0,
        )

        val cleaned = sanitizeVehicleState(dirtyZhiyunState)

        // 艾瑞泽 8 智云纯燃油车绝不被 12V electricitySurplus/bmsState 误判为插混
        assertEquals(PowertrainType.ICE, detectPowertrain(cleaned, emptyList(), arrizo8Vehicle))
        // 脏哨兵值全部精准清洗
        assertEquals(null, cleaned.fuelPercent)
        assertEquals(null, cleaned.avgFuelL100km)
        assertEquals(null, cleaned.afterOilKm)
        assertEquals(null, cleaned.cabinTempC)
        assertEquals(480.0, cleaned.fuelRangeKm)
        assertEquals(31.230416, cleaned.gcj02Lat!!, 0.00001)
        assertEquals(121.473701, cleaned.gcj02Lon!!, 0.00001)
        // 车窗去除 code:255 / unknown 占位，仅保留有效上报；未凑齐四窗时不贸然宣称「车窗已关」
        assertEquals(mapOf("fl" to "closed", "fr" to "closed"), cleaned.windowsState)
        assertFalse(summarizeWindowsState(cleaned.windowsState).isAllClosed)
        // 胎压自动把 235.0 kPa -> 2.35 bar、kpa=240 -> 2.4 bar、剔除 0.0 休眠轮，不再误报 0.0 bar 偏低
        assertEquals(2.35, effectiveTyreBar(cleaned.tyres["fl"])!!, 0.001)
        assertEquals(2.4, effectiveTyreBar(cleaned.tyres["fr"])!!, 0.001)
        assertEquals(null, cleaned.tyres["rl"])
        assertEquals(2.4, effectiveTyreBar(cleaned.tyres["rr"])!!, 0.001)
        val tyreSummary = summarizeTyresState(cleaned.tyres)
        assertFalse(tyreSummary.hasAlert)
        assertEquals(2.35, tyreSummary.minBar!!, 0.001)

        // 全四轮 255 CAN 占位胎压应被整体识别并隐藏，绝不显示 255.0 bar
        val all255State = dirtyZhiyunState.copy(
            tyres = mapOf(
                "fl" to TyreSnapshot(bar = 255.0, kpa = null, tempC = null, alarm = null),
                "fr" to TyreSnapshot(bar = 255.0, kpa = null, tempC = null, alarm = null),
                "rl" to TyreSnapshot(bar = 255.0, kpa = null, tempC = null, alarm = null),
                "rr" to TyreSnapshot(bar = 255.0, kpa = null, tempC = null, alarm = null),
            ),
        )
        assertTrue(sanitizeVehicleState(all255State).tyres.isEmpty())
    }

    @Test
    fun handlesRealArrizo8ZhiyunLogTyreUnitAndGenericNameUpgrade() {
        // 还原真实艾瑞泽 8 智云日志：tyreUnit="kPa" + 四轮 251/259/244/236 写入 TyreSnapshot.bar
        val realArrizo8State = VehicleState(
            vinKey = "vk_arrizo8_real",
            vinMasked = "LVVD*********8794",
            platform = PlatformKind.ZHIYUN_V0300,
            dataTime = "2026-12-03 12:28:50",
            fetchedAtMs = 1_796_272_130_000L,
            fuelPercent = 87,
            fuelRangeKm = 755.0,
            totalRangeKm = 755.0,
            odometerKm = 37308.0,
            avgFuelL100km = 6.6,
            doorLocked = true,
            acOn = false,
            frontDefrostOn = false,
            tyres = mapOf(
                "fl" to TyreSnapshot(bar = 251.0, kpa = null, tempC = 32.0, alarm = "0"),
                "fr" to TyreSnapshot(bar = 259.0, kpa = null, tempC = 35.0, alarm = "0"),
                "rl" to TyreSnapshot(bar = 244.0, kpa = null, tempC = 30.0, alarm = "0"),
                "rr" to TyreSnapshot(bar = 236.0, kpa = null, tempC = null, alarm = "0"),
            ),
            rawRedacted = mapOf("tyreUnit" to "kPa", "oilSurplus" to "87", "mileageSurplus" to "755"),
        )
        val cleaned = sanitizeVehicleState(realArrizo8State)
        assertEquals(2.51, cleaned.tyres["fl"]?.bar!!, 0.001)
        assertEquals(2.59, cleaned.tyres["fr"]?.bar!!, 0.001)
        assertEquals(2.44, cleaned.tyres["rl"]?.bar!!, 0.001)
        assertEquals(2.36, cleaned.tyres["rr"]?.bar!!, 0.001)
        val summary = summarizeTyresState(cleaned.tyres)
        assertFalse(summary.hasAlert)
        assertEquals("2.4–2.6", summary.displayLabel)

        // psi 单位亦应精准换算
        val psiState = realArrizo8State.copy(
            tyres = mapOf("fl" to TyreSnapshot(bar = 36.0, kpa = null, tempC = 28.0, alarm = "0")),
            rawRedacted = mapOf("tyreUnit" to "psi"),
        )
        assertEquals(2.482, sanitizeVehicleState(psiState).tyres["fl"]?.bar!!, 0.01)

        // 「智云车辆 #1」属于通用占位名（score=0），可被真实车型名或中文车名自动升级
        assertTrue(shouldUpgradeVehicleModelName("智云车辆 #1", "艾瑞泽8 2024款"))
        assertTrue(shouldUpgradeVehicleModelName("智云车辆 #1", "某奇瑞新车型"))
        assertEquals(
            "艾瑞泽8",
            extractBestModelNameFromDetailPayload(mapOf("userInfo" to mapOf("carModel" to "艾瑞泽8"))),
        )

        // 千里眼（eagle_eye 360拍照）不应误判为哨兵模式
        val eagleOnlyPerms = listOf(
            PermissionNode("lock", "1", "0", "远程锁车"),
            PermissionNode("airControl", "2", "0", "远程空调"),
            PermissionNode("window", "3", "0", "远程车窗"),
            PermissionNode("eagle_eye", "4", "0", "千里眼"),
        )
        val eagleCaps = resolveVehicleControlCapabilities(
            state = realArrizo8State,
            permissions = eagleOnlyPerms,
            powertrain = PowertrainType.ICE,
            isDemoMode = false,
        )
        assertFalse(eagleCaps.sentinel)
    }

    @Test
    fun switchesRangeStandardsConsistentlyAcrossPhevBevAndFallback() {
        val phev = DemoVehicleFactory.stateFor(PowertrainType.PHEV)
        assertEquals(1182, phev.primaryRangeKm(PowertrainType.PHEV, RangeStandard.Dynamic))
        assertEquals(1196, phev.primaryRangeKm(PowertrainType.PHEV, RangeStandard.Wltc))
        assertEquals(1220, phev.primaryRangeKm(PowertrainType.PHEV, RangeStandard.Cltc))
        assertEquals(RangeStandard.Dynamic, phev.resolvedEvRangeStandard(RangeStandard.Dynamic))
        assertEquals(RangeStandard.Wltc, phev.resolvedEvRangeStandard(RangeStandard.Wltc))
        assertEquals(RangeStandard.Cltc, phev.resolvedEvRangeStandard(RangeStandard.Cltc))

        // 小组件快照随设置切换 CLTC 同步更新纯电续航与综合续航
        val cltcSnap = widgetSnapshotOf(
            vehicle = DemoVehicleFactory.vehicleFor(PowertrainType.PHEV),
            state = phev,
            settings = RuiUserSettings(rangeStandard = RangeStandard.Cltc),
            isDemo = true,
        )
        assertEquals(216, cltcSnap.evRangeKm)
        assertEquals(1220, cltcSnap.primaryRangeKm)

        // 若某车型仅上报动态与 WLTC，未上报 CLTC，选择 CLTC 时应平滑回退至 WLTC 且口径标签如实反映
        val noCltcPhev = phev.copy(evRangeCltcKm = null)
        assertEquals(RangeStandard.Wltc, noCltcPhev.resolvedEvRangeStandard(RangeStandard.Cltc))
        assertEquals(1196, noCltcPhev.primaryRangeKm(PowertrainType.PHEV, RangeStandard.Cltc))

        // 默认首次进入软件尚未弹窗授权
        assertFalse(RuiUserSettings().startupPermissionPrompted)
    }

    @Test
    fun recoversZhiyunPhevElectricityMileageSplitFuelRangeAndParses969Permissions() {
        val fulwinA8Vehicle = VehicleInfo(
            vin = "LNNA1234567898715",
            vinKey = "vk_a8_zy",
            vinMasked = "LNNA*********8715",
            vehicleName = "M1EPHEV_SQRH4J15_1DHT_豪华型_100KM",
            platformRaw = "zhiyun-v0300",
            platform = PlatformKind.ZHIYUN_V0300,
            supportControl = false,
        )
        assertEquals("风云 A8", extractVehicleModelName(fulwinA8Vehicle.vehicleName))
        assertEquals(CarModelPreset.Arrizo8, matchCarModelPreset(fulwinA8Vehicle.vehicleName))

        // 还原真实智云插混（风云 A8）日志：electricitymileage="87"、mileageSurplus="404"、averageFuel="0.1"、tyreUnit="kPa"
        val rawA8State = VehicleState(
            vinKey = "vk_a8_zy",
            vinMasked = "LNNA*********8715",
            platform = PlatformKind.ZHIYUN_V0300,
            dataTime = "2026-12-03 14:26:24",
            fetchedAtMs = 1_796_279_184_000L,
            socPercent = 82,
            fuelPercent = 26,
            evRangeDynKm = null,
            fuelRangeKm = 404.0,
            totalRangeKm = 404.0,
            odometerKm = 25305.0,
            avgFuelL100km = 0.1,
            doorLocked = true,
            acOn = false,
            tyres = mapOf(
                "fl" to TyreSnapshot(bar = 235.0, kpa = null, tempC = 20.0, alarm = "0"),
                "fr" to TyreSnapshot(bar = 235.0, kpa = null, tempC = 20.0, alarm = "0"),
                "rl" to TyreSnapshot(bar = 242.0, kpa = null, tempC = 19.0, alarm = "0"),
                "rr" to TyreSnapshot(bar = 242.0, kpa = null, tempC = 19.0, alarm = "0"),
            ),
            rawRedacted = mapOf(
                "electricitySurplus" to "82",
                "electricitymileage" to "87",
                "oilSurplus" to "26",
                "mileageSurplus" to "404",
                "averageFuel" to "0.1",
                "tyreUnit" to "kPa",
            ),
        )
        val cleaned = sanitizeVehicleState(rawA8State)
        assertEquals(87.0, cleaned.evRangeDynKm!!, 0.01)
        assertEquals(404.0, cleaned.totalRangeKm!!, 0.01)
        assertEquals(317.0, cleaned.fuelRangeKm!!, 0.01)
        assertEquals(0.1, cleaned.avgFuelL100km!!, 0.001)
        assertEquals(2.35, cleaned.tyres["fl"]?.bar!!, 0.001)
        assertEquals(PowertrainType.PHEV, detectPowertrain(cleaned, emptyList(), fulwinA8Vehicle))

        // 验证解析智云 969 远程监控菜单：state="0" 生效，state="1" 忽略，忽略非远程监控子树
        val zhiyun969 = mapOf(
            "authoriy" to mapOf(
                "id" to "-2",
                "text" to "顶级节点",
                "state" to "0",
                "children" to listOf(
                    mapOf(
                        "id" to "1",
                        "parentId" to "-1",
                        "text" to "远程监控",
                        "state" to "0",
                        "children" to listOf(
                            mapOf("id" to "9", "parentId" to "1", "text" to "门锁控制", "state" to "0", "children" to emptyList<Any>()),
                            mapOf("id" to "10", "parentId" to "1", "text" to "空调控制", "state" to "0", "children" to emptyList<Any>()),
                            mapOf("id" to "128", "parentId" to "1", "text" to "车窗控制开关", "state" to "0", "children" to emptyList<Any>()),
                            mapOf("id" to "127", "parentId" to "1", "text" to "尾门控制开关", "state" to "1", "children" to emptyList<Any>()),
                        ),
                    ),
                    mapOf(
                        "id" to "22",
                        "parentId" to "-1",
                        "text" to "我的主页",
                        "state" to "0",
                        "children" to listOf(
                            mapOf("id" to "35", "parentId" to "22", "text" to "我的账户-车控密码", "state" to "0", "children" to emptyList<Any>()),
                        ),
                    ),
                ),
            ),
        )
        val perms = parseZhiyunAuthorityPermissions(zhiyun969)
        assertEquals(3, perms.size)
        assertTrue(perms.any { it.text == "门锁控制" })
        assertTrue(perms.any { it.text == "空调控制" })
        assertTrue(perms.any { it.text == "车窗控制开关" })
        assertFalse(perms.any { it.text == "尾门控制开关" })
        assertFalse(perms.any { it.text.contains("车控密码") })
    }

    @Test
    fun legacyTspV2Sdk130UnlocksRemoteControlAndFiltersUnmappedActions() {
        val legacyPhev = VehicleInfo(
            vin = "LNNA1234567898715",
            vinKey = "vk_a8_v2",
            vinMasked = "LNNA*********8715",
            vehicleName = "M1EPHEV_豪华型",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        val legacyReadOnly = legacyPhev.copy(supportControl = false)
        val zhiyunVehicle = legacyPhev.copy(platform = PlatformKind.ZHIYUN_V0300, supportControl = false)

        assertTrue(legacyPhev.isRemoteControlSupported)
        assertTrue(RuiUiState(isDemoMode = false, selectedVehicle = legacyPhev).canRemoteControl)
        assertFalse(legacyReadOnly.isRemoteControlSupported)
        assertFalse(RuiUiState(isDemoMode = false, selectedVehicle = legacyReadOnly).canRemoteControl)
        assertFalse(zhiyunVehicle.isRemoteControlSupported)
        assertFalse(RuiUiState(isDemoMode = false, selectedVehicle = zhiyunVehicle).canRemoteControl)

        // 二代平台（platform=1）插混车况与权限码（doorState / airState / liftgateOperateState / backrestCushionAir）
        val rawV2State = VehicleState(
            vinKey = "vk_a8_v2",
            vinMasked = "LNNA*********8715",
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 15:20:00",
            fetchedAtMs = 1_796_282_400_000L,
            socPercent = 82,
            fuelPercent = 26,
            evRangeDynKm = null,
            fuelRangeKm = 404.0,
            totalRangeKm = 404.0,
            doorLocked = true,
            acOn = false,
            frontDefrostOn = false,
            rearDefrostOn = false,
            steeringHeatOn = false,
            windowsState = mapOf("fl" to "closed", "fr" to "closed"),
            rawRedacted = mapOf(
                "electricitySurplus" to "82",
                "electricitymileage" to "87",
                "oilSurplus" to "26",
                "mileageSurplus" to "404",
            ),
        )
        val cleaned = sanitizeVehicleState(rawV2State)
        assertEquals(87.0, cleaned.evRangeDynKm!!, 0.01)
        assertEquals(317.0, cleaned.fuelRangeKm!!, 0.01)
        assertEquals(PowertrainType.PHEV, detectPowertrain(cleaned, emptyList(), legacyPhev))

        val v2Perms = listOf(
            PermissionNode(code = "doorState", id = "1", pid = "0", text = ""),
            PermissionNode(code = "airState", id = "2", pid = "0", text = ""),
            PermissionNode(code = "liftgateOperateState", id = "3", pid = "0", text = ""),
            PermissionNode(code = "windowState", id = "4", pid = "0", text = ""),
            PermissionNode(code = "findCar", id = "5", pid = "0", text = ""),
            PermissionNode(code = "seatHeating", id = "6", pid = "0", text = "主驾座椅加热"),
            PermissionNode(code = "backrestCushionAir", id = "7", pid = "0", text = "主驾通风"),
            PermissionNode(code = "oneClickHeating", id = "8", pid = "0", text = "一键制热"),
            PermissionNode(code = "quick_cool", id = "9", pid = "0", text = "一键降温"),
            PermissionNode(code = "frontWindshield", id = "10", pid = "0", text = "前除霜"),
            PermissionNode(code = "rearWindowDefrost", id = "11", pid = "0", text = "后除霜"),
        )
        val controlCaps = resolveVehicleControlCapabilities(cleaned, v2Perms, PowertrainType.PHEV, isDemoMode = false)
        assertTrue(controlCaps.lock)
        assertTrue(controlCaps.climate)
        assertTrue(controlCaps.tailgate)
        assertTrue(controlCaps.windows)
        assertTrue(controlCaps.findCar)
        assertTrue(controlCaps.chargeControl)
        assertFalse(controlCaps.frontDefrost)

        val cabinCaps = resolveCabinCapabilities(cleaned, v2Perms, isDemoMode = false)
        assertTrue(cabinCaps.seats[SeatPosition.Driver]?.heat == true)
        assertTrue(cabinCaps.seats[SeatPosition.Driver]?.vent == true)
        assertTrue(cabinCaps.quickHeat)
        assertFalse(cabinCaps.frontDefrost)
        assertFalse(cabinCaps.rearDefrost)
        assertFalse(cabinCaps.quickCool)
    }

    @Test
    fun enablesRemoteEngineStartAccuratelyForIceAndExcludesBevAndStatusOnlyPerms() {
        // 1. 艾瑞泽 8 二代实车（permissions=[] 且 engineRunning=false）开启远程启动
        val arrizo8IceState = VehicleState(
            vinKey = "vk_arr8_ice",
            vinMasked = "LVVD*********1097",
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 16:09:37",
            fetchedAtMs = 1_796_285_377_000L,
            fuelPercent = 46,
            fuelRangeKm = 403.0,
            totalRangeKm = 403.0,
            doorLocked = true,
            engineRunning = false,
            acOn = false,
        )
        val iceCaps = resolveVehicleControlCapabilities(
            state = arrizo8IceState,
            permissions = emptyList(),
            powertrain = PowertrainType.ICE,
            isDemoMode = false,
        )
        assertTrue(iceCaps.engineStart)
        assertTrue(QuickControlSlot.EngineStart in iceCaps.supportedSlots)

        // 2. 风云 A9L 插混仅含只读「发动机状态」权限时，不误开远程启动按钮
        val statusOnlyPerms = listOf(
            PermissionNode(code = "V_C_20204", id = "1", pid = "0", text = "发动机状态"),
            PermissionNode(code = "V_C_20205", id = "2", pid = "0", text = "车锁状态"),
            PermissionNode(code = "V_C_20206", id = "3", pid = "0", text = "空调状态"),
            PermissionNode(code = "V_C_20208", id = "4", pid = "0", text = "车窗状态"),
        )
        val phevCaps = resolveVehicleControlCapabilities(
            state = arrizo8IceState.copy(platform = PlatformKind.NTSP_V3, socPercent = 64, evRangeDynKm = 119.0),
            permissions = statusOnlyPerms,
            powertrain = PowertrainType.PHEV,
            isDemoMode = false,
        )
        assertFalse(phevCaps.engineStart)

        // 3. 纯电车绝不显示远程启动发动机
        val bevCaps = resolveVehicleControlCapabilities(
            state = DemoVehicleFactory.stateFor(PowertrainType.BEV),
            permissions = listOf(PermissionNode(code = "engineControl", id = "2", pid = "1", text = "发动机控制")),
            powertrain = PowertrainType.BEV,
            isDemoMode = false,
        )
        assertFalse(bevCaps.engineStart)
    }

    @Test
    fun mapsLegacyV2WindowCloseToZeroAndFormatsCrypticReceiptCodes() {
        // SDK 1.6.0 已原生修复二代关窗 windowState="0"，宿主恢复直接透传强类型 ControlAction.WindowClose
        assertEquals(ControlAction.WindowClose, resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.WindowClose))
        assertEquals(ControlAction.WindowClose, resolveWireControlAction(PlatformKind.NTSP_V3, ControlAction.WindowClose))
        assertEquals(ControlAction.WindowVent, resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.WindowVent))
        val customRaw = ControlAction.Raw("customCommand", mapOf("mode" to "1"))
        assertEquals(customRaw, resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, customRaw))

        // 原始回执码 `[1] 1` 转为清晰中文，保留有语义中文错误
        assertEquals("一键关窗执行失败，请检查车辆状态后重试", formatControlFailureMessage("一键关窗", "[1] 1"))
        assertEquals("一键关窗执行失败，请检查车辆状态后重试", formatControlFailureMessage("一键关窗", ""))
        assertEquals("车门未关闭，无法执行", formatControlFailureMessage("一键关窗", "车门未关闭，无法执行"))
        assertEquals(
            "当前车型暂不支持该项远控",
            formatControlFailureMessage(
                "开启哨兵模式",
                "dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/sentinelSwitch 令牌失效 (401): 请求参数格式不正确",
            ),
        )
        assertEquals(
            "二代平台空调协议参数待适配，请暂用奇瑞官方 App",
            formatControlFailureMessage(
                "开启空调 22.0°C",
                "dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/airState 令牌失效 (401): 请求参数格式不正确",
            ),
        )
        assertEquals(
            "二代平台远程启停协议参数待适配，请暂用奇瑞官方 App",
            formatControlFailureMessage(
                "远程熄火",
                "dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/engineState 令牌失效 (401): 请求参数格式不正确",
            ),
        )
    }

    @Test
    fun keeps26MyArrizo8IceAsIceWithReadOnlyChargeStatusPermsAndHidesLegacyV2SentinelOnFulwinT9() {
        // 实车日志 1：26 款艾瑞泽 8 纯油（M1E_26MY_ICE_豪华型_中国，NTSP_V3）带通用 V_C_10211~10213 只读充电状态权限
        val arrizo826My = VehicleInfo(
            vin = "LVVD1234567897363",
            vinKey = "vk_arr8_26my",
            vinMasked = "LVVD*********7363",
            vehicleName = "M1E_26MY_ICE_豪华型_中国",
            platformRaw = "0",
            platform = PlatformKind.NTSP_V3,
            supportControl = true,
        )
        val ntspReadOnlyPerms = listOf(
            PermissionNode(code = "V_C_10201", id = "1", pid = "0", text = "剩余油量"),
            PermissionNode(code = "V_C_10203", id = "2", pid = "0", text = "剩余电量"),
            PermissionNode(code = "V_C_10205", id = "3", pid = "0", text = "车锁状态"),
            PermissionNode(code = "V_C_10211", id = "4", pid = "0", text = "充电枪连接状态"),
            PermissionNode(code = "V_C_10212", id = "5", pid = "0", text = "充电状态"),
            PermissionNode(code = "V_C_10213", id = "6", pid = "0", text = "剩余充电时长"),
            PermissionNode(code = "V_C_20204", id = "7", pid = "0", text = "发动机状态"),
            PermissionNode(code = "V_C_20206", id = "8", pid = "0", text = "空调状态"),
            PermissionNode(code = "V_C_20207", id = "9", pid = "0", text = "电动尾门状态"),
            PermissionNode(code = "V_C_20208", id = "10", pid = "0", text = "车窗状态"),
        )
        val arrizoRawState = VehicleState(
            vinKey = "vk_arr8_26my",
            vinMasked = "LVVD*********7363",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-03 07:02:17",
            fetchedAtMs = 1_796_286_000_000L,
            socPercent = null,
            fuelPercent = 29,
            evRangeDynKm = null,
            fuelRangeKm = 269.0,
            totalRangeKm = 269.0,
            odometerKm = 5143.0,
            avgFuelL100km = null,
            doorLocked = true,
            engineRunning = true,
            acOn = false,
            rawRedacted = mapOf(
                "oilSurplus" to "29",
                "mileageSurplus" to "269",
                "avgFuel" to "7.3",
                "engineState" to "1",
            ),
        )
        val cleanedArr8 = sanitizeVehicleState(arrizoRawState)
        assertEquals(7.3, cleanedArr8.avgFuelL100km!!, 0.01)
        val arr8Pt = detectPowertrain(cleanedArr8, ntspReadOnlyPerms, arrizo826My)
        assertEquals(PowertrainType.ICE, arr8Pt)
        val arr8Caps = resolveVehicleControlCapabilities(cleanedArr8, ntspReadOnlyPerms, arr8Pt, isDemoMode = false)
        assertFalse(arr8Caps.chargeControl)
        assertTrue(arr8Caps.engineStart)

        // 实车日志 2：风云 T9（T28PHEV_SQRH4J15豪华型，LEGACY_TSP_V2）隐藏未适配的哨兵模式入口
        val fulwinT9 = VehicleInfo(
            vin = "LNNB1234567898290",
            vinKey = "vk_t9_v2",
            vinMasked = "LNNB*********8290",
            vehicleName = "T28PHEV_SQRH4J15豪华型",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        val t9RawState = VehicleState(
            vinKey = "vk_t9_v2",
            vinMasked = "LNNB*********8290",
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 16:30:49",
            fetchedAtMs = 1_796_286_649_000L,
            socPercent = 32,
            fuelPercent = 20,
            evRangeDynKm = 29.0,
            fuelRangeKm = 270.0,
            totalRangeKm = 270.0,
            packVoltageV = 353.9,
            doorLocked = true,
            acOn = false,
            sentinelMode = false,
            rawRedacted = mapOf(
                "electricitySurplus" to "32",
                "electricitymileage" to "29",
                "oilSurplus" to "20",
                "mileageSurplus" to "270",
                "sentinelMode" to "0",
            ),
        )
        val cleanedT9 = sanitizeVehicleState(t9RawState)
        assertEquals(29.0, cleanedT9.evRangeDynKm!!, 0.01)
        assertEquals(241.0, cleanedT9.fuelRangeKm!!, 0.01)
        assertEquals(270.0, cleanedT9.totalRangeKm!!, 0.01)
        val t9Pt = detectPowertrain(cleanedT9, emptyList(), fulwinT9)
        assertEquals(PowertrainType.PHEV, t9Pt)
        val t9Caps = resolveVehicleControlCapabilities(cleanedT9, emptyList(), t9Pt, isDemoMode = false)
        assertFalse(t9Caps.sentinel)
        assertTrue(t9Caps.chargeControl)
    }

    @Test
    fun mapsT28PhevAndM1eModelsAndGatesLegacyV2CapsBeforeFirstStateArrives() {
        val fulwinT9 = VehicleInfo(
            vin = "LNNB1234567898290",
            vinKey = "vk_t9_v2",
            vinMasked = "LNNB*********8290",
            vehicleName = "T28PHEV_SQRH4J15豪华型",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        assertEquals("风云 T9", extractVehicleModelName(fulwinT9.vehicleName))
        assertEquals(CarModelPreset.FulwinT9, resolveCarModelPreset(fulwinT9))

        val fulwinA8 = VehicleInfo(
            vin = "LNNA1234567898715",
            vinKey = "vk_a8_v2",
            vinMasked = "LNNA*********8715",
            vehicleName = "M1EPHEV_豪华型",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        assertEquals("风云 A8", extractVehicleModelName(fulwinA8.vehicleName))
        assertEquals(CarModelPreset.Arrizo8, resolveCarModelPreset(fulwinA8))

        val arrizo8 = VehicleInfo(
            vin = "LVVD1234567891097",
            vinKey = "vk_arr8_v2",
            vinMasked = "LVVD*********1097",
            vehicleName = "M1E_SQRF4J16C_730DHB_豪华型1",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        assertEquals("艾瑞泽 8", extractVehicleModelName(arrizo8.vehicleName))
        assertEquals(CarModelPreset.Arrizo8, resolveCarModelPreset(arrizo8))

        // 首次拉车况超时（state == null）时，仍应按 vehicle.platform 隐藏二代平台未映射的除霜/哨兵入口
        val coldCaps = resolveVehicleControlCapabilities(
            state = null,
            permissions = emptyList(),
            powertrain = PowertrainType.ICE,
            isDemoMode = false,
            vehiclePlatform = arrizo8.platform,
        )
        assertFalse(coldCaps.frontDefrost)
        assertFalse(coldCaps.sentinel)
        assertTrue(coldCaps.engineStart)
        val coldCabinCaps = resolveCabinCapabilities(
            state = null,
            permissions = emptyList(),
            isDemoMode = false,
            vehiclePlatform = arrizo8.platform,
        )
        assertFalse(coldCabinCaps.frontDefrost)
        assertFalse(coldCabinCaps.rearDefrost)
    }

    @Test
    fun reconcilesT28PhevHhMileageAndZeroFuelPlaceholderWithoutShowingZeroKm() {
        val fulwinT9 = VehicleInfo(
            vin = "LNNB1234567893867",
            vinKey = "vk_t9_3867",
            vinMasked = "LNNB*********3867",
            vehicleName = "T28PHEV_SQRH4J15豪华型",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        // 实车日志 A：mileageSurplus="0"（车端未报燃油续航占位），oilSurplus="66"，electricitymileage="87"，hhMileage=87
        val zeroFuelRawState = VehicleState(
            vinKey = "vk_t9_3867",
            vinMasked = "LNNB*********3867",
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 17:09:49",
            fetchedAtMs = 1_796_288_989_000L,
            socPercent = 86,
            fuelPercent = 66,
            evRangeDynKm = 87.0,
            fuelRangeKm = 0.0,
            totalRangeKm = 0.0,
            packVoltageV = 395.3,
            doorLocked = false,
            rawRedacted = mapOf(
                "electricitySurplus" to "86",
                "oilSurplus" to "66",
                "dynamicMileage" to "87",
                "electricitymileage" to "87",
                "mileageSurplus" to "0",
                "hhMileage" to 87,
            ),
        )
        val cleanedZeroFuel = sanitizeVehicleState(zeroFuelRawState)
        assertEquals(87.0, cleanedZeroFuel.evRangeDynKm!!, 0.01)
        assertEquals(null, cleanedZeroFuel.fuelRangeKm)
        assertEquals(87.0, cleanedZeroFuel.totalRangeKm!!, 0.01)
        assertEquals(PowertrainType.PHEV, detectPowertrain(cleanedZeroFuel, emptyList(), fulwinT9))
        assertEquals(87, cleanedZeroFuel.primaryRangeKm(PowertrainType.PHEV, RangeStandard.Dynamic))

        // 实车日志 B：mileageSurplus="270" + electricitymileage="29" = hhMileage=299，mileageSurplus 确认为纯燃油续航、hhMileage 为综合续航
        val splitConfirmedState = VehicleState(
            vinKey = "vk_t9_8290",
            vinMasked = "LNNB*********8290",
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 16:56:38",
            fetchedAtMs = 1_796_288_198_000L,
            socPercent = 32,
            fuelPercent = 20,
            evRangeDynKm = 29.0,
            fuelRangeKm = 270.0,
            totalRangeKm = 270.0,
            packVoltageV = 353.9,
            doorLocked = true,
            rawRedacted = mapOf(
                "electricitySurplus" to "32",
                "oilSurplus" to "20",
                "dynamicMileage" to "29",
                "electricitymileage" to "29",
                "mileageSurplus" to "270",
                "hhMileage" to 299,
            ),
        )
        val cleanedSplit = sanitizeVehicleState(splitConfirmedState)
        assertEquals(29.0, cleanedSplit.evRangeDynKm!!, 0.01)
        assertEquals(270.0, cleanedSplit.fuelRangeKm!!, 0.01)
        assertEquals(299.0, cleanedSplit.totalRangeKm!!, 0.01)
        assertEquals(299, cleanedSplit.primaryRangeKm(PowertrainType.PHEV, RangeStandard.Dynamic))
    }

    @Test
    fun prefersVehicleReportedChargingPowerOverPackEstimateWhileCharging() {
        val fulwinT9 = VehicleInfo(
            vin = "LNNB1234567892938",
            vinKey = "vk_t9_2938",
            vinMasked = "LNNB*********2938",
            vehicleName = "T28PHEV_SQRH4J15舒适型",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        // 实车日志 20:47:09：交流慢充下发 chargingPower="6.4"，母线估算 packPowerKw=6.15（偏低 0.25 kW）
        val chargingFrame1 = VehicleState(
            vinKey = fulwinT9.vinKey,
            vinMasked = fulwinT9.vinMasked,
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 20:47:07",
            fetchedAtMs = 1_796_302_029_000L,
            socPercent = 80,
            fuelPercent = 8,
            evRangeDynKm = 77.0,
            fuelRangeKm = 0.0,
            totalRangeKm = 0.0,
            packVoltageV = 386.8,
            packCurrentA = -15.9,
            packPowerKw = 6.15,
            dcStationPowerKw = null,
            isCharging = true,
            acGunConnected = true,
            dcGunConnected = false,
            remainingChargeMin = 51,
            rawRedacted = mapOf(
                "chargingFlag" to "1",
                "chargingState" to "3",
                "chargingGun" to "1",
                "fastChargingGunState" to "0",
                "chargingPower" to "6.4",
                "totalVoltage" to "386.8",
                "totalCurrent" to "-15.9",
                "remainingCharge" to "51",
                "electricitySurplus" to "80",
                "oilSurplus" to "8",
                "electricitymileage" to "77",
                "mileageSurplus" to "0",
                "hhMileage" to 77,
            ),
        )
        val cleaned1 = sanitizeVehicleState(chargingFrame1)
        assertEquals(6.4, cleaned1.dcStationPowerKw!!, 0.001)
        assertEquals(6.15, cleaned1.packPowerKw!!, 0.001)
        assertFalse(cleaned1.dcGunConnected)
        assertTrue(cleaned1.acGunConnected)

        val snapshot = widgetSnapshotOf(
            vehicle = fulwinT9,
            state = cleaned1,
            settings = RuiUserSettings(),
            isDemo = false,
            permissions = emptyList(),
        )
        assertEquals(6.4, snapshot.chargingPowerKw!!, 0.001)
        assertTrue(snapshot.isCharging)
        assertFalse(snapshot.dcGunConnected)

        // 实车日志 20:47:45：chargingPower="6.3" vs packPowerKw=5.93
        val cleaned2 = sanitizeVehicleState(
            chargingFrame1.copy(
                packVoltageV = 387.4,
                packCurrentA = -15.3,
                packPowerKw = 5.927,
                rawRedacted = chargingFrame1.rawRedacted + ("chargingPower" to "6.3"),
            ),
        )
        assertEquals(6.3, cleaned2.dcStationPowerKw!!, 0.001)

        // 非充电态绝不误读 chargingPower
        val idle = sanitizeVehicleState(
            chargingFrame1.copy(
                isCharging = false,
                dcStationPowerKw = null,
                rawRedacted = mapOf("chargingPower" to "6.4"),
            ),
        )
        assertEquals(null, idle.dcStationPowerKw)

        // 交流慢充遇到 0xFF(255) 占位值或 0 时回退至原有 packPowerKw；直流快充 255 kW 正常放行
        val acSentinel = sanitizeVehicleState(
            chargingFrame1.copy(
                dcStationPowerKw = null,
                dcGunConnected = false,
                rawRedacted = mapOf("chargingPower" to "255"),
            ),
        )
        assertEquals(null, acSentinel.dcStationPowerKw)
        val dcFast = sanitizeVehicleState(
            chargingFrame1.copy(
                dcStationPowerKw = 240.0,
                dcGunConnected = true,
                rawRedacted = mapOf("chargingPower" to "255"),
            ),
        )
        assertEquals(255.0, dcFast.dcStationPowerKw!!, 0.001)
    }

    @Test
    fun cleansStaleOfflineEngineRunningAndMatchesFullLegacyIceModelCatalog() {
        val tiggo8Pro23 = VehicleInfo(
            vin = "LVTD1234567890914",
            vinKey = "vk_t18fl3_0914",
            vinMasked = "LVTD*********0914",
            vehicleName = "T18FL323MY_16T_730DHB_标准型",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            vehicleTypeId = "5668509",
            supportControl = true,
        )
        assertEquals("瑞虎 8 PRO", extractVehicleModelName(tiggo8Pro23.vehicleName))
        assertEquals(CarModelPreset.Tiggo8Pro, resolveCarModelPreset(tiggo8Pro23))
        assertEquals(PowertrainType.ICE, inferPowertrainHintFromVehicle(tiggo8Pro23))

        // 实车日志 LVTD*********0914：18:25 行驶中进地库断网，20:50 仍滞留 online=0 / engineState=1 / speedCar=13.8
        val staleGarageFrame = VehicleState(
            vinKey = tiggo8Pro23.vinKey,
            vinMasked = tiggo8Pro23.vinMasked,
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 18:25:10",
            fetchedAtMs = 1_796_302_223_000L,
            online = false,
            fuelPercent = 61,
            fuelRangeKm = 301.0,
            totalRangeKm = 301.0,
            odometerKm = 13610.0,
            speedKmh = 13.8,
            avgFuelL100km = 9.3,
            doorLocked = true,
            engineRunning = true,
            acOn = false,
            rawRedacted = mapOf(
                "online" to "0",
                "engineState" to "1",
                "speedCar" to "13.8",
                "doorLock" to "0",
                "time" to "2026-12-03 18:25:10",
                "systemDatetime" to "2026-12-03 20:50:23",
            ),
        )
        val cleaned = sanitizeVehicleState(staleGarageFrame)
        assertEquals(false, cleaned.engineRunning)
        assertEquals("离线 · 18:25", formatVehicleSyncStatus(cleaned))
        val caps = resolveVehicleControlCapabilities(cleaned, emptyList(), PowertrainType.ICE, isDemoMode = false)
        assertTrue(caps.engineStart)
        assertFalse(caps.chargeControl)
        assertFalse(caps.sentinel)
        assertFalse(caps.frontDefrost)

        // 跨天离线帧直接展示月日+时间
        val crossDayOffline = staleGarageFrame.copy(
            dataTime = "2026-12-01 17:52:37",
            rawRedacted = mapOf("online" to "0", "systemDatetime" to "2026-12-03 15:53:05"),
        )
        assertEquals("离线 · 12-01 17:52", formatVehicleSyncStatus(crossDayOffline))

        // 实时在线发动机运行中绝不误清
        val liveRunning = sanitizeVehicleState(
            staleGarageFrame.copy(
                online = true,
                dataTime = "2026-12-03 20:50:18",
                rawRedacted = mapOf("online" to "1", "systemDatetime" to "2026-12-03 20:50:23"),
            ),
        )
        assertEquals(true, liveRunning.engineRunning)

        // 奇瑞老燃油车及全系 <CODE><YY>MY 直连命名与经典老车代号全覆盖核验
        data class ModelCase(
            val raw: String,
            val expectedName: String,
            val expectedPreset: CarModelPreset,
            val expectedHint: PowertrainType,
        )
        val cases = listOf(
            ModelCase("M1E23MY_16T_730DHB_雅", "艾瑞泽 8", CarModelPreset.Arrizo8, PowertrainType.ICE),
            ModelCase("M1E26MYICE_豪华型", "艾瑞泽 8", CarModelPreset.Arrizo8, PowertrainType.ICE),
            ModelCase("M1E24MYPHEV_100KM", "风云 A8", CarModelPreset.Arrizo8, PowertrainType.PHEV),
            ModelCase("M1D22MY_15T_CVT_小泽", "艾瑞泽 5 PLUS", CarModelPreset.Arrizo5, PowertrainType.ICE),
            ModelCase("M1A20MY_15L_MT", "艾瑞泽 5", CarModelPreset.Arrizo5, PowertrainType.ICE),
            ModelCase("M16_2018_手动致领版", "艾瑞泽 7", CarModelPreset.Arrizo7, PowertrainType.ICE),
            ModelCase("T1821MY_16T_7DCT_鲲鹏版", "瑞虎 8", CarModelPreset.Tiggo8Zhuoyue, PowertrainType.ICE),
            ModelCase("T18FL4_2025_标准型", "瑞虎 8 PLUS", CarModelPreset.Tiggo8Plus, PowertrainType.ICE),
            ModelCase("T18D_2025_20T_8AT", "瑞虎 8L", CarModelPreset.Tiggo8Plus, PowertrainType.ICE),
            ModelCase("T1E23MY_15T_CVT_超能版", "瑞虎 7", CarModelPreset.Tiggo7, PowertrainType.ICE),
            ModelCase("T1EFL23MY_16T_7DCT", "瑞虎 7 PLUS", CarModelPreset.Tiggo7Plus, PowertrainType.ICE),
            ModelCase("T1922MY_15L_CVT_英雄版", "瑞虎 5x", CarModelPreset.Tiggo5x, PowertrainType.ICE),
            ModelCase("T1721MY_15L_MT", "瑞虎 5x", CarModelPreset.Tiggo5x, PowertrainType.ICE),
            ModelCase("T1520MY_15T_自动", "瑞虎 7", CarModelPreset.Tiggo7, PowertrainType.ICE),
            ModelCase("T1C23MY_16T_潮跑", "欧萌达", CarModelPreset.Tiggo7Plus, PowertrainType.ICE),
            ModelCase("T11_2019_百万全球版", "瑞虎 3", CarModelPreset.Tiggo5Yundong, PowertrainType.ICE),
            ModelCase("T13_2021_钻石版", "瑞虎 3x", CarModelPreset.Tiggo5xZhuoyue, PowertrainType.ICE),
            ModelCase("S15_2020_都市版", "瑞虎 3x", CarModelPreset.Tiggo5xZhuoyue, PowertrainType.ICE),
            ModelCase("T21_2018_家享版", "瑞虎 5", CarModelPreset.Tiggo5Yundong, PowertrainType.ICE),
            ModelCase("T2624MY_20T_8AT", "瑞虎 9", CarModelPreset.Tiggo9, PowertrainType.ICE),
            ModelCase("T2824MY_豪华型", "风云 T9", CarModelPreset.FulwinT9, PowertrainType.PHEV),
            ModelCase("E0125MY_伯牙奢享版", "风云 A9L", CarModelPreset.FulwinA9L, PowertrainType.PHEV),
            ModelCase("S5123MY_301KM", "QQ 小蚂蚁", CarModelPreset.QqXiaoMaYi, PowertrainType.BEV),
        )
        for (c in cases) {
            assertEquals("extract failed for ${c.raw}", c.expectedName, extractVehicleModelName(c.raw))
            assertEquals("preset failed for ${c.raw}", c.expectedPreset, matchCarModelPreset(c.raw))
            val v = VehicleInfo(
                vin = "LVTD1234567890001",
                vinKey = "vk_case_${c.raw}",
                vinMasked = "LVTD*********0001",
                vehicleName = c.raw,
                platformRaw = "1",
                platform = PlatformKind.LEGACY_TSP_V2,
                supportControl = true,
            )
            assertEquals("powertrain hint failed for ${c.raw}", c.expectedHint, inferPowertrainHintFromVehicle(v))
        }
    }

    @Test
    fun optimizesLegacyV2PermissionsWireMappingAuthErrorsAndWidgetNotices() {
        // 1. 递归解析二代 permissionList（兼容外层包装键、过滤明确 enabled=false，但不误杀数值型 state="0"）
        val wrappedPermsPayload = mapOf(
            "permissionList" to listOf(
                mapOf("permissionCode" to "doorState", "permissionName" to "车门解闭锁", "state" to "0"),
                mapOf("funcCode" to "windowState", "funcName" to "远程控窗", "enabled" to true),
                mapOf("command" to "findCar", "menuName" to "寻车闪灯鸣笛"),
                mapOf("code" to "airState", "text" to "远程空调"),
                mapOf("code" to "sentinelSwitch", "text" to "哨兵模式", "enabled" to false),
                mapOf("code" to "doorState", "text" to "车门解闭锁", "id" to ""),
            ),
        )
        val parsed = parseLegacyV2Permissions(wrappedPermsPayload)
        assertEquals(4, parsed.size)
        assertTrue(parsed.any { it.code == "doorState" && it.text == "车门解闭锁" })
        assertTrue(parsed.any { it.code == "windowState" })
        assertTrue(parsed.any { it.code == "findCar" })
        assertTrue(parsed.any { it.code == "airState" })
        assertFalse(parsed.any { it.code == "sentinelSwitch" })

        val v2Caps = resolveVehicleControlCapabilities(
            state = null,
            permissions = parsed,
            powertrain = PowertrainType.ICE,
            isDemoMode = false,
            vehiclePlatform = PlatformKind.LEGACY_TSP_V2,
        )
        assertTrue(v2Caps.lock)
        assertTrue(v2Caps.windows)
        assertFalse(v2Caps.windowOpen)
        assertTrue(v2Caps.findCar)
        assertTrue(v2Caps.climate)
        assertFalse(v2Caps.sentinel)
        assertFalse(v2Caps.frontDefrost)
        assertFalse(v2Caps.chargeControl)

        // 2. SDK 1.6.0 已在协议层原生修复二代关窗 windowState="0"，宿主直接透传强类型 ControlAction；保留独立 Raw 调用
        assertEquals(ControlAction.WindowClose, resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.WindowClose))
        assertEquals(ControlAction.Lock, resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.Lock))
        assertEquals(ControlAction.WindowOpen, resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, ControlAction.WindowOpen))
        assertEquals(ControlAction.WindowClose, resolveWireControlAction(PlatformKind.NTSP_V3, ControlAction.WindowClose))
        val customRaw = ControlAction.Raw("customV2", mapOf("flag" to "1"))
        assertEquals(customRaw, resolveWireControlAction(PlatformKind.LEGACY_TSP_V2, customRaw))

        // 3. 精准区分二代 401 参数校验拒绝 vs 真正的令牌失效
        val paramErr = AuthExpiredException("dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/airState 令牌失效 (401): 请求参数格式不正确")
        val acFailure = classifyControlAuthFailure(paramErr, ControlAction.Climate(true), PlatformKind.LEGACY_TSP_V2)
        assertTrue(acFailure.isParamFormatRejected)
        assertTrue(acFailure.userMessage.contains("空调协议参数待适配"))

        val engFailure = classifyControlAuthFailure(paramErr, ControlAction.EngineStop, PlatformKind.LEGACY_TSP_V2)
        assertTrue(engFailure.isParamFormatRejected)
        assertTrue(engFailure.userMessage.contains("远程启停协议参数待适配"))

        val realExpired = classifyControlAuthFailure(
            AuthExpiredException("dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/doorState 令牌失效 (1001): token expired"),
            ControlAction.Lock,
            PlatformKind.LEGACY_TSP_V2,
        )
        assertFalse(realExpired.isParamFormatRejected)
        assertTrue(realExpired.userMessage.contains("重新登录"))

        // 4. 车窗未锁车被车端拒码 [1] 1 时给出明确前置引导，已锁车则保持常规提示
        val unlockedWinFail = formatControlFailureMessage("一键降窗", "[1] 1", ControlAction.WindowOpen, doorLocked = false)
        assertTrue(unlockedWinFail.contains("请先锁车"))
        val lockedWinFail = formatControlFailureMessage("一键降窗", "[1] 1", ControlAction.WindowOpen, doorLocked = true)
        assertTrue(lockedWinFail.contains("请检查车辆状态"))

        // 5. 桌面小组件精准传达二代失败原因而非笼统「失败」
        assertEquals("二代空调协议待适配", formatWidgetControlFailureNotice("开空调", acFailure.userMessage))
        assertEquals("二代启停协议待适配", formatWidgetControlFailureNotice("远程熄火", engFailure.userMessage))
        assertEquals("凭证已刷新，请再点一次", formatWidgetControlFailureNotice("锁车", "登录凭证已自动刷新，请重新点击执行"))
        assertEquals("请先锁车后重试", formatWidgetControlFailureNotice("开窗透气", unlockedWinFail))
        assertEquals("锁车失败", formatWidgetControlFailureNotice("锁车", ""))
    }

    @Test
    fun fixesRealUserLogModelsGen2TripSwitchAndSeat404Classification() {
        // 1. 实车日志 1：T26MY_F4J20C_7DCT400标准型 -> 精准识别为「瑞虎 9」且不得把 T26MY 中的 26 误判为 2026 款
        assertEquals("瑞虎 9", extractVehicleModelName("T26MY_F4J20C_7DCT400标准型"))
        assertEquals(CarModelPreset.Tiggo9, matchCarModelPreset("T26MY_F4J20C_7DCT400标准型"))
        assertNull(extractVehicleModelYear("T26MY_F4J20C_7DCT400标准型"))
        assertEquals(2026, extractVehicleModelYear("M1E26MYICE_豪华型"))
        assertEquals(2023, extractVehicleModelYear("T18FL323MY_16T"))

        // 2. 实车日志 2：E02_增程式混合动力_1.5T_130HHC_舒适型_中国 -> 识别为「风云 T11」，保留 E02_2025 为「风云 A9」
        assertEquals("风云 T11", extractVehicleModelName("E02_增程式混合动力_1.5T_130HHC_舒适型_中国"))
        assertEquals(CarModelPreset.FulwinT11, matchCarModelPreset("E02_增程式混合动力_1.5T_130HHC_舒适型_中国"))
        assertEquals("风云 A9", extractVehicleModelName("E02_2025"))

        // 3. 实车日志 3：二代平台座椅加热/通风网关返回 HTTP 404 时，明确分类为不支持，绝不误报「缺少回执流水号，请勿重发」
        val emptyTicket = CommandTicket(
            ticketId = "t-404",
            vin = "LVTD0000000000099",
            vinMasked = "LVTD*********0099",
            seq = "",
            action = "seatHeating",
            path = "/cheryAppControl/vehicleRemoteControl/vehicleCommand/seatHeating",
            submittedAtMs = 1_700_000_000_000L,
            accepted = false,
            uncertain = true,
            optimisticPatch = emptyMap(),
            submitMs = 110L,
        )
        val seatAction = ControlAction.SeatThermal(
            position = SdkSeatPosition.DRIVER,
            mode = SdkSeatThermalMode.HEATING,
            level = 2,
        )
        val http404Err = CommandUncertainException(
            ticket = emptyTicket,
            reason = "指令结果不确定",
            cause = TransportException("dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/seatHeating HTTP 状态异常：404", 404, null),
        )
        val outcome404 = classifyUncertainControlException(http404Err, seatAction, PlatformKind.LEGACY_TSP_V2)
        assertTrue(outcome404.isUnsupportedRoute404)
        assertTrue(outcome404.userMessage.contains("暂不支持远程控制座椅加热/通风"))
        assertFalse(outcome404.userMessage.contains("缺少回执流水号"))

        // 真实网络超时/断连仍严格保持不确定态（严禁当成 404 放过）
        val timeoutErr = CommandUncertainException(
            ticket = emptyTicket,
            reason = "读取超时",
            cause = TransportException("SocketTimeoutException: timeout", null, null),
        )
        val outcomeTimeout = classifyUncertainControlException(timeoutErr, seatAction, PlatformKind.LEGACY_TSP_V2)
        assertFalse(outcomeTimeout.isUnsupportedRoute404)
        assertTrue(outcomeTimeout.userMessage.contains("请勿重发"))

        // 4. 二代行程开关 401 参数格式拒绝给出明确文案，不再笼统提示「当前车型暂不支持该项远控」
        val tripSwitchErr = AuthExpiredException("dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/tripSwitch 令牌失效 (401): 请求参数格式不正确")
        val tripSwitchFailure = classifyControlAuthFailure(tripSwitchErr, ControlAction.TripSwitch(true), PlatformKind.LEGACY_TSP_V2)
        assertTrue(tripSwitchFailure.isParamFormatRejected)
        assertTrue(tripSwitchFailure.userMessage.contains("行程开关参数待适配"))
    }

    @Test
    fun enhancesGen2TelemetryFilteringEnrichmentSkippingAndPostControlVerification() {
        // 1. 三厢艾瑞泽 8（M1E）遥测 liftgateState/liftgateOperateState=0xFF -> 自动隐藏尾门入口；
        //    瑞虎 9 / 瑞虎 8 Plus 上报 0 / 2 -> 正常保留尾门入口
        val m1eState = sanitizeVehicleState(
            VehicleState(
                vinKey = "vk_m1e_9156",
                vinMasked = "LVVD*********9156",
                platform = PlatformKind.LEGACY_TSP_V2,
                dataTime = "2026-12-04 16:39:21",
                fetchedAtMs = 1_796_373_565_000L,
                doorLocked = true,
                engineRunning = false,
                acOn = null,
                acTargetTempC = null,
                seatHeating = mapOf("driver" to 0, "passenger" to 0),
                seatVentilating = mapOf("driver" to 0, "passenger" to 0),
                rawRedacted = mapOf(
                    "liftgateState" to "0xFF",
                    "liftgateOperateState" to "0xFF",
                    "frontLeftWindowState" to "2",
                    "frontRightWindowState" to "1",
                    "backLeftWindowState" to "3",
                    "backRightWindowState" to "2",
                    "sunroofState" to "9",
                    "lAreaTemp" to "24.0",
                    "rAreaTemp" to "24.0",
                    "airState" to "0",
                    "hood" to "1",
                    "trunkDoor" to "0",
                ),
            ),
        )
        assertTrue(isLegacyV2TailgateUnavailable(m1eState))
        assertEquals(24.0, m1eState.acTargetTempC!!, 0.01)
        assertEquals(true, m1eState.acOn)
        assertEquals("closed", m1eState.windowsState["fl"])
        assertEquals("vent", m1eState.windowsState["fr"])
        assertEquals("open", m1eState.windowsState["rl"])
        assertEquals("closed", m1eState.windowsState["rr"])
        assertEquals(true, m1eState.doorsOpen["hood"])
        assertEquals(false, m1eState.doorsOpen["trunk"])
        assertEquals("翘起", parseLegacyV2SunroofLabel(m1eState.rawRedacted))
        assertEquals("关闭", parseLegacyV2SunroofLabel(mapOf("sunroofState" to "1")))
        assertEquals("开启", parseLegacyV2SunroofLabel(mapOf("sunroofState" to "2")))
        assertEquals("翘起", parseLegacyV2SunroofLabel(mapOf("sunroofState" to "12")))
        assertNull(parseLegacyV2SunroofLabel(mapOf("sunroofState" to "0xFF")))

        val m1eControlCaps = resolveVehicleControlCapabilities(
            state = m1eState,
            permissions = emptyList(),
            powertrain = PowertrainType.ICE,
            isDemoMode = false,
            vehiclePlatform = PlatformKind.LEGACY_TSP_V2,
        )
        assertFalse(m1eControlCaps.tailgate)

        // 无座椅权限树且遥测全 0 的二代车：不再展示必返 HTTP 404 的座椅按钮
        val m1eCabinCaps = resolveCabinCapabilities(
            state = m1eState,
            permissions = emptyList(),
            isDemoMode = false,
            vehiclePlatform = PlatformKind.LEGACY_TSP_V2,
        )
        assertFalse(m1eCabinCaps.hasAnySeatThermal)
        assertEquals("二代未开放座椅远控", m1eCabinCaps.sourceLabel)

        // 瑞虎 8 Plus（T1D）上报 liftgateOperateState=2 / liftgateState=0 -> 保留尾门入口
        val t1dState = m1eState.copy(
            vinKey = "vk_t1d_6336",
            rawRedacted = m1eState.rawRedacted + mapOf(
                "liftgateState" to "0",
                "liftgateOperateState" to "2",
                "airState" to "1",
            ),
            acOn = null,
        ).let(::sanitizeVehicleState)
        assertFalse(isLegacyV2TailgateUnavailable(t1dState))
        assertEquals(false, t1dState.acOn)
        val t1dControlCaps = resolveVehicleControlCapabilities(
            state = t1dState,
            permissions = emptyList(),
            powertrain = PowertrainType.ICE,
            isDemoMode = false,
            vehiclePlatform = PlatformKind.LEGACY_TSP_V2,
        )
        assertTrue(t1dControlCaps.tailgate)

        // 2. 二代已能本地识别的工程代号无需再调 detail-simple 触发 400 refresh-token；未知代号与三代保持原逻辑
        val t26 = VehicleInfo("LVTD0000000008603", "vk_t26", "LVTD*********8603", "T26MY_F4J20C_7DCT400标准型", "1", PlatformKind.LEGACY_TSP_V2, supportControl = true)
        val t1d = VehicleInfo("LVTD0000000006336", "vk_t1d", "LVTD*********6336", "T1D舒适型", "1", PlatformKind.LEGACY_TSP_V2, supportControl = true)
        val unknownV2 = VehicleInfo("LVTD0000000000000", "vk_unk", "LVTD*********0000", "X99ZZZ", "1", PlatformKind.LEGACY_TSP_V2, supportControl = true)
        val gen3 = VehicleInfo("LNNB0000000000001", "vk_g3", "LNNB*********0001", "风云A9L", "3", PlatformKind.NTSP_V3, supportControl = true)
        assertFalse(needsDetailModelEnrichment(t26))
        assertFalse(needsDetailModelEnrichment(t1d))
        assertTrue(needsDetailModelEnrichment(unknownV2))
        assertTrue(needsDetailModelEnrichment(gen3))

        // 3. JWT 过期时间只读解析（支持 NTSP 前缀）与剩余时长格式化
        val expSec = 1_800_000_000L
        val payloadB64 = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"exp\":$expSec}".toByteArray(Charsets.UTF_8))
        val parsedExp = parseJwtExpiryEpochMs("NTSPheader.$payloadB64.sig")
        assertEquals(expSec * 1000L, parsedExp)
        assertEquals("expired", formatSdkTokenExpiryHint(expSec * 1000L, nowMs = expSec * 1000L + 1000L))
        assertEquals("12h", formatSdkTokenExpiryHint(expSec * 1000L, nowMs = expSec * 1000L - 12 * 3_600_000L))
        assertEquals("3d2h", formatSdkTokenExpiryHint(expSec * 1000L, nowMs = expSec * 1000L - (3 * 24 + 2) * 3_600_000L))

        // 4. 二代控车 STATE_SYNCED 实车状态复核（匹配确认 vs 未生效提醒）
        val lockOk = evaluatePostControlSyncMessage(PlatformKind.LEGACY_TSP_V2, ControlAction.Lock, "锁闭车门", m1eState.copy(doorLocked = true))
        assertFalse(lockOk.mismatch)
        assertEquals("锁闭车门已确认生效", lockOk.message)

        val lockMismatch = evaluatePostControlSyncMessage(PlatformKind.LEGACY_TSP_V2, ControlAction.Lock, "锁闭车门", m1eState.copy(doorLocked = false))
        assertTrue(lockMismatch.mismatch)
        assertTrue(lockMismatch.message.contains("仍显示未闭锁"))

        val winMismatch = evaluatePostControlSyncMessage(
            PlatformKind.LEGACY_TSP_V2,
            ControlAction.WindowClose,
            "一键关窗",
            m1eState.copy(windowsState = mapOf("fl" to "vent", "fr" to "closed", "rl" to "closed", "rr" to "closed")),
        )
        assertTrue(winMismatch.mismatch)
        assertTrue(winMismatch.message.contains("尚未更新为全闭"))

        val gen3Sync = evaluatePostControlSyncMessage(PlatformKind.NTSP_V3, ControlAction.Lock, "锁闭车门", m1eState.copy(doorLocked = false))
        assertFalse(gen3Sync.mismatch)
        assertEquals("车况快照已更新", gen3Sync.message)

        // 5. 二代空调 401 文案不再误导用户去点同样报 401 的远程启动
        val ac401 = classifyControlAuthFailure(
            AuthExpiredException("dtsp:/cheryAppControl/vehicleRemoteControl/vehicleCommand/airState 令牌失效 (401): 请求参数格式不正确"),
            ControlAction.Climate(true),
            PlatformKind.LEGACY_TSP_V2,
        )
        assertTrue(ac401.userMessage.contains("空调协议参数待适配"))
        assertFalse(ac401.userMessage.contains("远程启动"))
        assertTrue(ac401.userMessage.contains("奇瑞官方 App"))
    }
}
