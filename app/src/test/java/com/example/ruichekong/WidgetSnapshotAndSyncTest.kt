package com.example.ruichekong

import com.chery.sdk.PlatformKind
import com.chery.sdk.TyreSnapshot
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import com.example.ruichekong.data.DemoVehicleFactory
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.QuickControlSlot
import com.example.ruichekong.data.RuiUserSettings
import com.example.ruichekong.data.WidgetSurfaceStyle
import com.example.ruichekong.data.WidgetTextTone
import com.example.ruichekong.data.summarizeDoorsState
import com.example.ruichekong.data.summarizeTyresState
import com.example.ruichekong.data.formatWidgetEnergyLabel
import com.example.ruichekong.data.resolveDashboardMetrics
import com.example.ruichekong.data.resolveForegroundSilentRefreshIntervalMs
import com.example.ruichekong.data.resolveStripSlotLimit
import com.example.ruichekong.data.resolveWidgetActiveThermalTag
import com.example.ruichekong.data.resolveWidgetBusySlot
import com.example.ruichekong.data.widgetSnapshotOf
import com.example.ruichekong.widget.RuiWidgetVisualMath
import com.example.ruichekong.widget.WidgetCommand
import com.example.ruichekong.widget.WidgetSyncDecision
import com.example.ruichekong.widget.WidgetSyncSource
import com.example.ruichekong.widget.evaluateWidgetSyncDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSnapshotAndSyncTest {

    private val closedDoors = mapOf(
        "fl" to false, "fr" to false, "rl" to false, "rr" to false, "trunk" to false, "hood" to false,
    )

    @Test
    fun summarizesDoorsTrunkAndHood() {
        val closed = summarizeDoorsState(closedDoors)
        assertFalse(closed.hasAnyOpen)
        assertEquals("门盖已闭", closed.label)

        assertEquals("车门未关", summarizeDoorsState(closedDoors + ("fr" to true)).label)
        assertEquals("2 扇车门未关", summarizeDoorsState(closedDoors + ("fl" to true) + ("rl" to true)).label)
        assertEquals("前舱盖未关", summarizeDoorsState(closedDoors + ("hood" to true)).label)
        // 尾门优先于车门提示
        val mixed = summarizeDoorsState(closedDoors + ("trunk" to true) + ("fl" to true))
        assertTrue(mixed.hasAnyOpen)
        assertEquals("尾门未关", mixed.label)
        assertEquals("门盖已闭", summarizeDoorsState(emptyMap()).label)
    }

    @Test
    fun summarizesTyrePressureRangeAndAlerts() {
        val demo = summarizeTyresState(DemoVehicleFactory.stateFor(PowertrainType.PHEV).tyres)
        assertFalse(demo.hasAlert)
        assertEquals("2.4–2.5", demo.displayLabel)

        val even = summarizeTyresState(
            mapOf("fl" to TyreSnapshot(bar = 2.5), "fr" to TyreSnapshot(bar = 2.5), "rl" to TyreSnapshot(bar = 2.5), "rr" to TyreSnapshot(bar = 2.5)),
        )
        assertEquals("2.5 bar", even.displayLabel)

        // 仅有 kPa 的车型换算为 bar
        assertEquals("2.4 bar", summarizeTyresState(mapOf("fl" to TyreSnapshot(kpa = 240))).displayLabel)

        val low = summarizeTyresState(mapOf("fl" to TyreSnapshot(bar = 1.9), "fr" to TyreSnapshot(bar = 2.5)))
        assertTrue(low.hasAlert)
        assertEquals("左前 1.9", low.displayLabel)

        val high = summarizeTyresState(mapOf("fl" to TyreSnapshot(bar = 2.5), "fr" to TyreSnapshot(bar = 3.3)))
        assertEquals("右前 3.3", high.displayLabel)

        val flagged = summarizeTyresState(mapOf("rl" to TyreSnapshot(bar = 2.5, alarm = "1"), "rr" to TyreSnapshot(bar = 2.5, alarm = "normal")))
        assertEquals("左后异常", flagged.displayLabel)

        val empty = summarizeTyresState(emptyMap())
        assertFalse(empty.hasAlert)
        assertEquals("—", empty.displayLabel)
    }

    @Test
    fun widgetSnapshotCarriesNewFieldsWithoutPlainVin() {
        val settings = RuiUserSettings()
        val phevVehicle = DemoVehicleFactory.vehicleFor(PowertrainType.PHEV)
        val phev = widgetSnapshotOf(phevVehicle, DemoVehicleFactory.stateFor(PowertrainType.PHEV), settings, isDemo = true)
        assertEquals(6842, phev.odometerKm)
        assertEquals(24.0, phev.acTargetTempC)
        assertTrue(phev.dcGunConnected)
        assertEquals(2.4, phev.tyreMinBar)
        assertEquals(2.5, phev.tyreMaxBar)
        assertEquals("", phev.tyreAlertLabel)
        assertEquals(false, phev.doorsOpen["trunk"])
        assertFalse(phev.vinMasked.contains(phevVehicle.vin))

        val bev = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.BEV),
            DemoVehicleFactory.stateFor(PowertrainType.BEV), settings, isDemo = true,
        )
        assertEquals(14.2, bev.avgElecKwh100km)
        assertEquals(true, bev.sentinelMode)

        val ice = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.ICE),
            DemoVehicleFactory.stateFor(PowertrainType.ICE), settings, isDemo = true,
        )
        assertEquals(7.4, ice.avgFuelL100km)
        assertNull(ice.avgElecKwh100km)
        assertNull(ice.sentinelMode)

        // 没有车况时所有新字段保持空值，不影响旧缓存
        val empty = widgetSnapshotOf(phevVehicle, null, settings, isDemo = false)
        assertNull(empty.odometerKm)
        assertTrue(empty.doorsOpen.isEmpty())
        assertEquals("", empty.tyreAlertLabel)
    }

    private val now = 10_000_000_000L
    private val minute = 60_000L

    @Test
    fun quickControlSlotsKeepOldIdsAndCoverElevenControls() {
        assertEquals(11, QuickControlSlot.entries.size)
        // 旧版本已保存的槽位 id 必须仍能解析
        listOf("lock_toggle", "climate", "windows", "tailgate", "find_car").forEach {
            assertEquals(it, QuickControlSlot.fromId(it)?.id)
        }
        listOf("window_vent", "engine_start", "sentinel", "front_defrost", "steering_heat", "charge_toggle").forEach {
            assertEquals(it, QuickControlSlot.fromId(it)?.id)
        }
        assertNull(QuickControlSlot.fromId("detail_card"))
    }

    @Test
    fun slotCommandsToggleAccordingToTheVehicleState() {
        val base = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.PHEV),
            DemoVehicleFactory.stateFor(PowertrainType.PHEV), RuiUserSettings(), isDemo = true,
        )
        fun cmd(slot: QuickControlSlot, s: com.example.ruichekong.data.CachedWidgetSnapshot = base) = WidgetCommand.forSlot(slot, s)

        assertEquals(WidgetCommand.Unlock, cmd(QuickControlSlot.LockToggle, base.copy(doorLocked = true)))
        assertEquals(WidgetCommand.Lock, cmd(QuickControlSlot.LockToggle, base.copy(doorLocked = false)))
        assertEquals(WidgetCommand.ClimateOff, cmd(QuickControlSlot.Climate, base.copy(acOn = true)))
        assertEquals(WidgetCommand.ClimateOn, cmd(QuickControlSlot.Climate, base.copy(acOn = false)))
        assertEquals(WidgetCommand.CloseWindows, cmd(QuickControlSlot.Windows))
        assertEquals(WidgetCommand.VentWindows, cmd(QuickControlSlot.WindowVent))
        assertEquals(WidgetCommand.OpenTailgate, cmd(QuickControlSlot.Tailgate, base.copy(doorsOpen = mapOf("trunk" to false))))
        assertEquals(WidgetCommand.CloseTailgate, cmd(QuickControlSlot.Tailgate, base.copy(doorsOpen = mapOf("trunk" to true))))
        assertEquals(WidgetCommand.FindCar, cmd(QuickControlSlot.FindCar))
        assertEquals(WidgetCommand.EngineStart, cmd(QuickControlSlot.EngineStart, base.copy(engineRunning = false)))
        assertEquals(WidgetCommand.EngineStop, cmd(QuickControlSlot.EngineStart, base.copy(engineRunning = true)))
        assertEquals(WidgetCommand.SentinelOn, cmd(QuickControlSlot.Sentinel, base.copy(sentinelMode = false)))
        assertEquals(WidgetCommand.SentinelOff, cmd(QuickControlSlot.Sentinel, base.copy(sentinelMode = true)))
        assertEquals(WidgetCommand.FrontDefrostOn, cmd(QuickControlSlot.FrontDefrost, base.copy(frontDefrostOn = null)))
        assertEquals(WidgetCommand.FrontDefrostOff, cmd(QuickControlSlot.FrontDefrost, base.copy(frontDefrostOn = true)))
        assertEquals(WidgetCommand.SteeringHeatOn, cmd(QuickControlSlot.SteeringHeat, base.copy(steeringHeatOn = false)))
        assertEquals(WidgetCommand.SteeringHeatOff, cmd(QuickControlSlot.SteeringHeat, base.copy(steeringHeatOn = true)))
        assertEquals(WidgetCommand.ChargeStart, cmd(QuickControlSlot.ChargeToggle, base.copy(isCharging = false)))
        assertEquals(WidgetCommand.ChargeStop, cmd(QuickControlSlot.ChargeToggle, base.copy(isCharging = true)))

        // 演示车况的新快照字段
        assertEquals(false, base.frontDefrostOn)
        assertEquals(false, base.steeringHeatOn)
    }

    @Test
    fun everyWidgetCommandBelongsToItsSlotAndToggleRoundTrips() {
        val base = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.PHEV),
            DemoVehicleFactory.stateFor(PowertrainType.PHEV), RuiUserSettings(), isDemo = true,
        )
        assertEquals(19, WidgetCommand.entries.size)
        assertEquals(QuickControlSlot.entries.toSet(), WidgetCommand.entries.map { it.slot }.toSet())
        // 任意槽位的两个方向指令都归属同一槽位
        QuickControlSlot.entries.forEach { slot ->
            assertEquals(slot, WidgetCommand.forSlot(slot, base).slot)
        }
        assertEquals(QuickControlSlot.EngineStart, WidgetCommand.EngineStop.slot)
        assertEquals(QuickControlSlot.SteeringHeat, WidgetCommand.SteeringHeatOn.slot)
        assertEquals(QuickControlSlot.Sentinel, WidgetCommand.SentinelOff.slot)
    }

    @Test
    fun busySlotOnlyShowsWhileCommandIsRunningAndNotExpired() {
        val id = QuickControlSlot.LockToggle.id
        assertEquals(id, resolveWidgetBusySlot("正在锁车…", true, id, expiresAtMs = now + 1_000L, nowMs = now))
        assertEquals("", resolveWidgetBusySlot("正在锁车…", true, id, expiresAtMs = now, nowMs = now))
        assertEquals("", resolveWidgetBusySlot("正在锁车…", true, id, expiresAtMs = now - 5L, nowMs = now))
        assertEquals("", resolveWidgetBusySlot("锁车成功", false, id, expiresAtMs = now + 1_000L, nowMs = now))
        assertEquals("", resolveWidgetBusySlot("", true, id, expiresAtMs = now + 1_000L, nowMs = now))
    }

    private fun decide(
        source: WidgetSyncSource,
        autoSync: Boolean = true,
        widgets: Boolean = true,
        interval: Int = 30,
        fetchedAgo: Long? = null,
        lastAttemptAgo: Long = 24 * 60 * minute,
        rateLimitRemaining: Long = 0L,
        isCharging: Boolean = false,
    ) = evaluateWidgetSyncDecision(
        source = source,
        autoSyncEnabled = autoSync,
        hasActiveWidgets = widgets,
        intervalMinutes = interval,
        fetchedAtMs = fetchedAgo?.let { now - it } ?: 0L,
        lastAttemptMs = now - lastAttemptAgo,
        rateLimitUntilMs = now + rateLimitRemaining,
        nowMs = now,
        isCharging = isCharging,
    )

    @Test
    fun rateLimitCooldownBlocksEveryChannel() {
        for (source in WidgetSyncSource.entries) {
            assertEquals(WidgetSyncDecision.SkipRateLimited, decide(source, rateLimitRemaining = 10 * minute))
        }
        assertEquals(WidgetSyncDecision.Proceed, decide(WidgetSyncSource.Manual, rateLimitRemaining = 0L))
    }

    @Test
    fun manualRefreshIsDebouncedButIgnoresAutoSwitches() {
        assertEquals(WidgetSyncDecision.SkipManualCooldown, decide(WidgetSyncSource.Manual, lastAttemptAgo = 5_000L))
        assertEquals(
            WidgetSyncDecision.Proceed,
            decide(WidgetSyncSource.Manual, autoSync = false, widgets = false, lastAttemptAgo = 20_000L),
        )
    }

    @Test
    fun automaticChannelsNeedSwitchWidgetAndQuietWindow() {
        assertEquals(WidgetSyncDecision.SkipDisabled, decide(WidgetSyncSource.Periodic, autoSync = false))
        assertEquals(WidgetSyncDecision.SkipNoWidgets, decide(WidgetSyncSource.Alarm, widgets = false))
        assertEquals(WidgetSyncDecision.SkipFresh, decide(WidgetSyncSource.Alarm, lastAttemptAgo = 30_000L))
        assertEquals(WidgetSyncDecision.Proceed, decide(WidgetSyncSource.Alarm, lastAttemptAgo = 90_000L))
    }

    @Test
    fun freshnessThresholdsFollowTheSource() {
        // 周期与闹钟：间隔的 80%，且不少于 10 分钟
        assertEquals(WidgetSyncDecision.SkipFresh, decide(WidgetSyncSource.Periodic, interval = 30, fetchedAgo = 20 * minute))
        assertEquals(WidgetSyncDecision.Proceed, decide(WidgetSyncSource.Periodic, interval = 30, fetchedAgo = 25 * minute))
        assertEquals(WidgetSyncDecision.SkipFresh, decide(WidgetSyncSource.Alarm, interval = 15, fetchedAgo = 11 * minute))
        assertEquals(WidgetSyncDecision.Proceed, decide(WidgetSyncSource.Alarm, interval = 15, fetchedAgo = 13 * minute))
        // 桌面重载与开机：5 分钟内不重复请求
        assertEquals(WidgetSyncDecision.SkipFresh, decide(WidgetSyncSource.WidgetUpdate, fetchedAgo = 4 * minute))
        assertEquals(WidgetSyncDecision.Proceed, decide(WidgetSyncSource.Boot, fetchedAgo = 6 * minute))
        // 从未同步过一定放行
        assertEquals(WidgetSyncDecision.Proceed, decide(WidgetSyncSource.WidgetUpdate, fetchedAgo = null))
        // 充电中闹钟新鲜度缩至 4 分钟，充完电恢复常规阈值，且限流优先拦截
        assertEquals(WidgetSyncDecision.SkipFresh, decide(WidgetSyncSource.Alarm, interval = 30, fetchedAgo = 3 * minute, isCharging = true))
        assertEquals(WidgetSyncDecision.Proceed, decide(WidgetSyncSource.Alarm, interval = 30, fetchedAgo = 5 * minute, isCharging = true))
        assertEquals(WidgetSyncDecision.SkipFresh, decide(WidgetSyncSource.Alarm, interval = 30, fetchedAgo = 5 * minute, isCharging = false))
        assertEquals(
            WidgetSyncDecision.SkipRateLimited,
            decide(WidgetSyncSource.Alarm, interval = 30, fetchedAgo = 5 * minute, rateLimitRemaining = 5 * minute, isCharging = true),
        )
    }

    @Test
    fun foregroundSilentRefreshAdaptsToChargingActiveAndParkedStates() {
        val baseState = DemoVehicleFactory.stateFor(PowertrainType.PHEV)
        // 充电中（插混/纯电）：30 秒静默刷一次
        assertEquals(30_000L, resolveForegroundSilentRefreshIntervalMs(baseState.copy(isCharging = true), PowertrainType.PHEV))
        assertEquals(30_000L, resolveForegroundSilentRefreshIntervalMs(baseState.copy(isCharging = true), PowertrainType.BEV))
        // 纯油车绝不误判充电
        assertEquals(90_000L, resolveForegroundSilentRefreshIntervalMs(baseState.copy(isCharging = true, acOn = false, engineRunning = false, powerOn = false), PowertrainType.ICE))
        // 插枪待充或空调/发动机运行：45 秒
        assertEquals(45_000L, resolveForegroundSilentRefreshIntervalMs(baseState.copy(isCharging = false, dcGunConnected = true, acOn = false, engineRunning = false), PowertrainType.PHEV))
        assertEquals(45_000L, resolveForegroundSilentRefreshIntervalMs(baseState.copy(isCharging = false, dcGunConnected = false, acGunConnected = false, acOn = true), PowertrainType.PHEV))
        // 正常停放前台停留：90 秒
        assertEquals(
            90_000L,
            resolveForegroundSilentRefreshIntervalMs(
                baseState.copy(isCharging = false, dcGunConnected = false, acGunConnected = false, acOn = false, engineRunning = false, powerOn = false),
                PowertrainType.PHEV,
            ),
        )
    }

    @Test
    fun stripSupportsThreeQuickControlsOnStandardWidthAndShowsActiveThermalStatus() {
        // 4×1 宽度适配：常规宽度恢复为 3 个快捷控车，窄屏与超大字号退为 2 个
        assertEquals(3, resolveStripSlotLimit(345f, largeText = false))
        assertEquals(3, resolveStripSlotLimit(330f, largeText = false))
        assertEquals(3, resolveStripSlotLimit(296f, largeText = false))
        assertEquals(2, resolveStripSlotLimit(248f, largeText = false))
        assertEquals(2, resolveStripSlotLimit(345f, largeText = true))

        // 小组件状态行：携带座椅加热/通风、方向盘加热与充电状态
        val base = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.PHEV),
            DemoVehicleFactory.stateFor(PowertrainType.PHEV).copy(
                isCharging = false,
                acOn = false,
                steeringHeatOn = false,
                sentinelMode = false,
                seatHeating = mapOf("driver" to 2),
                seatVentilating = emptyMap(),
            ),
            RuiUserSettings(),
            isDemo = true,
        )
        assertTrue(base.seatHeatOn)
        assertFalse(base.seatVentOn)
        assertEquals("座椅加热" to false, resolveWidgetActiveThermalTag(base))
        assertEquals("座椅·方向盘加热" to false, resolveWidgetActiveThermalTag(base.copy(steeringHeatOn = true)))
        assertEquals("方向盘加热" to false, resolveWidgetActiveThermalTag(base.copy(seatHeatOn = false, steeringHeatOn = true)))
        assertEquals("座椅通风" to false, resolveWidgetActiveThermalTag(base.copy(seatHeatOn = false, seatVentOn = true)))
        assertEquals("充电 46kW" to true, resolveWidgetActiveThermalTag(base.copy(isCharging = true, chargingPowerKw = 45.8)))
        assertEquals("空调 24°" to false, resolveWidgetActiveThermalTag(base.copy(seatHeatOn = false, acOn = true, acTargetTempC = 24.0)))
        assertNull(resolveWidgetActiveThermalTag(base.copy(seatHeatOn = false, acOn = false, sentinelMode = false)))
    }

    @Test
    fun widgetSnapshotEnablesRemoteControlForLegacyTspV2AndHidesFrontDefrost() {
        val v2Vehicle = VehicleInfo(
            vin = "LVTD1234567895217",
            vinKey = "vk_arr8_v2",
            vinMasked = "LVTD*********5217",
            vehicleName = "艾瑞泽 8",
            platformRaw = "1",
            platform = PlatformKind.LEGACY_TSP_V2,
            supportControl = true,
        )
        val v2State = VehicleState(
            vinKey = "vk_arr8_v2",
            vinMasked = "LVTD*********5217",
            platform = PlatformKind.LEGACY_TSP_V2,
            dataTime = "2026-12-03 15:20:00",
            fetchedAtMs = now,
            fuelPercent = 45,
            fuelRangeKm = 397.0,
            totalRangeKm = 397.0,
            doorLocked = true,
            engineRunning = false,
            acOn = false,
            frontDefrostOn = false,
        )
        val snapshot = widgetSnapshotOf(v2Vehicle, v2State, RuiUserSettings(), isDemo = false)
        assertTrue(snapshot.supportControl)
        assertEquals(PlatformKind.LEGACY_TSP_V2, snapshot.platform)
        assertEquals(PowertrainType.ICE, snapshot.powertrain)
        assertFalse(QuickControlSlot.FrontDefrost in snapshot.supportedSlots)
        assertFalse(QuickControlSlot.ChargeToggle in snapshot.supportedSlots)
        assertTrue(QuickControlSlot.LockToggle in snapshot.supportedSlots)
        assertTrue(QuickControlSlot.Climate in snapshot.supportedSlots)
        assertTrue(QuickControlSlot.EngineStart in snapshot.supportedSlots)
        assertEquals(false, snapshot.engineRunning)

        val zhiyunVehicle = v2Vehicle.copy(platform = PlatformKind.ZHIYUN_V0300, supportControl = false)
        val zhiyunSnap = widgetSnapshotOf(zhiyunVehicle, v2State.copy(platform = PlatformKind.ZHIYUN_V0300), RuiUserSettings(), isDemo = false)
        assertFalse(zhiyunSnap.supportControl)
    }

    @Test
    fun dashboard4x2VerticalBudgetNeverClipsParkLineAcrossLauncherHeightsAndFontScales() {
        val widths = listOf(260f, 320f, 360f)
        val heights = listOf(126f, 140f, 148f, 152f, 160f, 168f, 184f)
        val scales = listOf(1.0f, 1.15f, 1.30f)
        // Android TextView（含 Flyme/HyperOS 等中文字体 font padding）按保守 1.45x 行高系数校核
        val lineHeightFactor = 1.45f

        for (w in widths) {
            for (h in heights) {
                for (scale in scales) {
                    // 极矮卡片配超大字体跳过不现实的 126dp@1.3x 组合，其余常见桌面尺寸必须全部零裁切
                    if (h < 140f && scale > 1.15f) continue
                    val m = resolveDashboardMetrics(w, h, scale)
                    val fixedChrome = m.topDp + m.bottomWithDockDp + m.dockGapDp + m.dockHeightDp
                    val leftColumn = (m.nameSp + m.rangeSp + m.energySp + m.parkSp) * scale * lineHeightFactor +
                        m.nameRangeGapDp + m.rangeEnergyGapDp + m.energyParkGapDp
                    assertTrue(
                        "4x2 overflow at ${w}x${h}dp fontScale=$scale: needed=${fixedChrome + leftColumn}dp > ${h}dp",
                        fixedChrome + leftColumn <= h,
                    )
                }
            }
        }
    }

    @Test
    fun widgetPreviewLayoutsUseOnlyRemoteViewSafeTagsAndFourColumnMinWidthFitsFourColumnDesktops() {
        val resDir = listOf(
            java.io.File("src/main/res"),
            java.io.File("app/src/main/res"),
        ).firstOrNull { it.isDirectory }
        assertTrue("res directory missing", resDir != null)

        // Android RemoteViews 官方 @RemoteView 白名单（严禁使用未标注 @RemoteView 的 <View> 导致 4×2/4×1 预览报错置灰）
        val allowedRemoteViewTags = setOf(
            "LinearLayout",
            "FrameLayout",
            "RelativeLayout",
            "GridLayout",
            "TextView",
            "ImageView",
            "Button",
            "ImageButton",
            "ProgressBar",
            "Chronometer",
            "AnalogClock",
            "ViewFlipper",
            "ViewStub",
            "CheckBox",
            "Switch",
            "RadioButton",
            "RadioGroup",
        )
        val dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        val previewLayouts = listOf(
            "widget_preview_dashboard.xml",
            "widget_preview_strip.xml",
            "widget_preview_compact.xml",
        )
        for (name in previewLayouts) {
            val file = java.io.File(resDir, "layout/$name")
            assertTrue("Missing preview layout $name", file.isFile)
            val doc = dbf.newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("*")
            for (i in 0 until nodes.length) {
                val tag = nodes.item(i).nodeName
                assertTrue(
                    "$name contains disallowed non-RemoteView tag <$tag>",
                    tag in allowedRemoteViewTags,
                )
            }
        }

        // 三种小组件 provider XML 均需同时声明 previewLayout 与静态 previewImage 兜底图
        val providerXmls = listOf(
            "rui_car_widget_info.xml",
            "rui_strip_car_widget_info.xml",
            "rui_compact_car_widget_info.xml",
        )
        for (name in providerXmls) {
            val text = java.io.File(resDir, "xml/$name").readText()
            assertTrue("$name missing android:previewLayout", text.contains("android:previewLayout="))
            assertTrue("$name missing android:previewImage", text.contains("android:previewImage="))
        }

        // 4 列小组件 minWidth 必须 ≤ 250dp（70×4-30），避免被 4 列桌面（如魅族 Flyme）按旧公式误算成 5 列置灰不可添加
        for (rel in listOf("values/widget_dimens.xml", "values-v31/widget_dimens.xml")) {
            val text = java.io.File(resDir, rel).readText()
            val match = Regex("""widget_four_columns_width">(\d+)dp""").find(text)
            assertTrue("$rel missing widget_four_columns_width", match != null)
            val widthDp = match!!.groupValues[1].toInt()
            assertTrue("$rel widget_four_columns_width=$widthDp dp > 250dp", widthDp <= 250)
        }
    }

    @Test
    fun widgetPersonalizationOpacityGlassAndTextToneMathWorks() {
        // 1. 默认设置保持原展厅实底 100% 不突变
        val defaults = RuiUserSettings()
        assertEquals(WidgetSurfaceStyle.Showroom, defaults.widgetSurfaceStyle)
        assertEquals(100, defaults.widgetOpacityPercent)
        assertEquals(WidgetTextTone.Auto, defaults.widgetTextTone)
        assertFalse(RuiWidgetVisualMath.usesCustomSurfaceBitmap(defaults.widgetSurfaceStyle, defaults.widgetOpacityPercent))

        // 2. 任意低于 100% 透明度或液态玻璃/纯透浮空均启用自定义程序化表面
        assertTrue(RuiWidgetVisualMath.usesCustomSurfaceBitmap(WidgetSurfaceStyle.Showroom, 85))
        assertTrue(RuiWidgetVisualMath.usesCustomSurfaceBitmap(WidgetSurfaceStyle.LiquidGlass, 100))
        assertTrue(RuiWidgetVisualMath.usesCustomSurfaceBitmap(WidgetSurfaceStyle.PureTransparent, 20))
        assertEquals(0, RuiWidgetVisualMath.clampOpacityPercent(-15))
        assertEquals(100, RuiWidgetVisualMath.clampOpacityPercent(130))

        // 3. 切换材质时的智能推荐透明度
        assertEquals(58, RuiWidgetVisualMath.recommendedOpacityForStyle(WidgetSurfaceStyle.LiquidGlass, 100))
        assertEquals(45, RuiWidgetVisualMath.recommendedOpacityForStyle(WidgetSurfaceStyle.LiquidGlass, 45))
        assertEquals(20, RuiWidgetVisualMath.recommendedOpacityForStyle(WidgetSurfaceStyle.PureTransparent, 100))
        assertEquals(100, RuiWidgetVisualMath.recommendedOpacityForStyle(WidgetSurfaceStyle.Showroom, 20))

        // 4. 文字颜色策略（跟随系统 / 强制纯白 / 强制深墨）
        assertFalse(RuiWidgetVisualMath.useDarkInkText(WidgetTextTone.Auto, night = true))
        assertTrue(RuiWidgetVisualMath.useDarkInkText(WidgetTextTone.Auto, night = false))
        assertFalse(RuiWidgetVisualMath.useDarkInkText(WidgetTextTone.Light, night = false))
        assertTrue(RuiWidgetVisualMath.useDarkInkText(WidgetTextTone.Dark, night = true))

        // 5. 半透/液态玻璃下自动拉高次级文本可读性且按键底板在 0% 仍保底清晰可点
        assertTrue(
            RuiWidgetVisualMath.secondaryTextAlpha(WidgetSurfaceStyle.LiquidGlass, 50) >
                RuiWidgetVisualMath.secondaryTextAlpha(WidgetSurfaceStyle.Showroom, 100),
        )
        assertTrue(RuiWidgetVisualMath.tileSurfaceAlpha(WidgetSurfaceStyle.PureTransparent, 0, darkInk = false) >= 0.18f)
        assertTrue(RuiWidgetVisualMath.tileSurfaceAlpha(WidgetSurfaceStyle.LiquidGlass, 0, darkInk = true) >= 0.34f)
    }

    @Test
    fun widgetEnergyLabelAdaptsToIceBevAndPhevPowertrains() {
        val ice = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.ICE),
            DemoVehicleFactory.stateFor(PowertrainType.ICE).copy(fuelPercent = 46),
            RuiUserSettings(),
            isDemo = true,
        )
        assertEquals("油量 46%", formatWidgetEnergyLabel(ice, compact = false))
        assertEquals("油量 46%", formatWidgetEnergyLabel(ice, compact = true))
        assertEquals("", formatWidgetEnergyLabel(ice.copy(fuelPercent = null), compact = true))

        val bev = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.BEV),
            DemoVehicleFactory.stateFor(PowertrainType.BEV).copy(socPercent = 84),
            RuiUserSettings(),
            isDemo = true,
        )
        assertEquals("电量 84%", formatWidgetEnergyLabel(bev, compact = false))
        assertEquals("电量 84%", formatWidgetEnergyLabel(bev, compact = true))
        assertEquals("", formatWidgetEnergyLabel(bev.copy(socPercent = null), compact = false))

        val phev = widgetSnapshotOf(
            DemoVehicleFactory.vehicleFor(PowertrainType.PHEV),
            DemoVehicleFactory.stateFor(PowertrainType.PHEV).copy(socPercent = 84, fuelPercent = 62),
            RuiUserSettings(),
            isDemo = true,
        )
        assertEquals("电量 84% · 油量 62%", formatWidgetEnergyLabel(phev, compact = false))
        assertEquals("电 84% · 油 62%", formatWidgetEnergyLabel(phev, compact = true))
        assertEquals("电量 84%", formatWidgetEnergyLabel(phev.copy(fuelPercent = null), compact = true))
        assertEquals("油量 62%", formatWidgetEnergyLabel(phev.copy(socPercent = null), compact = true))
        assertEquals("", formatWidgetEnergyLabel(phev.copy(socPercent = null, fuelPercent = null), compact = true))
        assertEquals("", formatWidgetEnergyLabel(phev.copy(socPercent = 105, fuelPercent = -1), compact = false))

        // 4×2 展厅微仪表油电行字号与车名协调且不突破垂直预算
        val metrics = resolveDashboardMetrics(340f, 168f, 1.0f)
        assertTrue(metrics.energySp in 9..metrics.nameSp)

        // 按真实宽高比量化输出高清表面尺寸，严控单图 Binder 像素预算并保持精确圆角比例
        val dashSpec = RuiWidgetVisualMath.resolveSurfacePixelSize(360f, 168f, 26f)
        assertTrue(dashSpec.widthPx >= 380 && dashSpec.heightPx >= 170)
        assertTrue(dashSpec.widthPx * dashSpec.heightPx <= 82_000)
        assertTrue(kotlin.math.abs((dashSpec.widthPx.toFloat() / dashSpec.heightPx) - (360f / 168f)) < 0.06f)
        assertTrue(dashSpec.cornerRadiusPx > 26f)

        val stripSpec = RuiWidgetVisualMath.resolveSurfacePixelSize(360f, 64f, 24f)
        assertTrue(stripSpec.widthPx <= 448 && stripSpec.heightPx >= 72)
        assertTrue(stripSpec.widthPx * stripSpec.heightPx <= 82_000)

        val compactSpec = RuiWidgetVisualMath.resolveSurfacePixelSize(160f, 160f, 26f)
        assertEquals(compactSpec.widthPx, compactSpec.heightPx)
        assertTrue(compactSpec.widthPx >= 260)
    }
}
