package com.example.ruichekong.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.TyreSnapshot
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private val Context.ruiDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "rui_vehicle_store",
)

/**
 * 桌面小组件与冷启动共享的精简车况快照（绝不存明文 VIN / Token / 精确坐标）。
 */
data class CachedWidgetSnapshot(
    val vehicleName: String = "奇瑞车辆",
    val vinMasked: String = "",
    val platform: PlatformKind = PlatformKind.NTSP_V3,
    val supportControl: Boolean = false,
    val powertrain: PowertrainType = PowertrainType.PHEV,
    val primaryRangeKm: Int? = null,
    val socPercent: Int? = null,
    val evRangeKm: Int? = null,
    val fuelPercent: Int? = null,
    val fuelRangeKm: Int? = null,
    val doorLocked: Boolean? = null,
    val acOn: Boolean? = null,
    val cabinTempC: Double? = null,
    val isCharging: Boolean = false,
    val chargingPowerKw: Double? = null,
    val remainingChargeMin: Int? = null,
    val fetchedAtMs: Long = 0L,
    val statusNotice: String = "",
    val isDemo: Boolean = false,
    val carModel: CarModelPreset = CarModelPreset.FulwinA9L,
    val carPaint: CarPaintStyle = CarPaintStyle.ObsidianBlack,
    val vehicleKey: String = "",
    val noticeExpiresAtMs: Long = 0L,
    val windowsState: Map<String, String> = emptyMap(),
    val acTargetTempC: Double? = null,
    val dcGunConnected: Boolean = false,
    val acGunConnected: Boolean = false,
    val odometerKm: Int? = null,
    val batteryTempC: Double? = null,
    val avgElecKwh100km: Double? = null,
    val avgFuelL100km: Double? = null,
    val doorsOpen: Map<String, Boolean> = emptyMap(),
    val trunkLocked: Boolean? = null,
    val sentinelMode: Boolean? = null,
    val tyreMinBar: Double? = null,
    val tyreMaxBar: Double? = null,
    val tyreAlertLabel: String = "",
    val frontDefrostOn: Boolean? = null,
    val steeringHeatOn: Boolean? = null,
    val seatHeatOn: Boolean = false,
    val seatVentOn: Boolean = false,
    val engineRunning: Boolean? = null,
    /** 当前车辆真实支持的快捷控车槽位（用于按实车硬件裁剪桌面小组件按钮）。 */
    val supportedSlots: List<QuickControlSlot> = QuickControlSlot.entries,
    /** 正在执行的控车槽位 id（仅运行时状态，不写入持久化 JSON）。 */
    val busySlotId: String = "",
)

/** 仅当控车仍在进行且提示未过期时返回正在转圈的槽位，过期或中断后自动归零。 */
internal fun resolveWidgetBusySlot(
    notice: String,
    busy: Boolean,
    busySlotId: String,
    expiresAtMs: Long,
    nowMs: Long,
): String = if (busy && notice.isNotEmpty() && nowMs < expiresAtMs) busySlotId else ""

internal data class DashboardLayoutMetrics(
    val insetDp: Int,
    val topDp: Int,
    val bottomWithDockDp: Int,
    val bottomNoDockDp: Int,
    val nameSp: Int,
    val nameRangeGapDp: Int,
    val rangeSp: Int,
    val rangeEnergyGapDp: Int,
    val energySp: Int,
    val energyParkGapDp: Int,
    val parkSp: Int,
    val dockGapDp: Int,
    val dockHeightDp: Int,
)

/**
 * 结合卡片真实高度与系统字体缩放系数计算 4×2 主控卡的垂直尺寸，
 * 保证在 Flyme Aicy / HyperOS / OriginOS / ColorOS 等 126–184dp 卡片及大字体下，
 * 左侧「车名 + 续航 + 展厅微仪表油电条 + 停车状态」与底栏圆润控车坞始终完整显示、零裁切。
 */
internal fun resolveDashboardMetrics(
    widthDp: Float,
    heightDp: Float,
    fontScale: Float,
): DashboardLayoutMetrics {
    val safeScale = fontScale.coerceIn(1.0f, 1.4f)
    val effectiveHeight = heightDp / safeScale
    val wide = widthDp >= 280f
    return when {
        effectiveHeight >= 176f -> DashboardLayoutMetrics(
            insetDp = if (wide) 16 else 13,
            topDp = 11,
            bottomWithDockDp = 10,
            bottomNoDockDp = 13,
            nameSp = 12,
            nameRangeGapDp = 1,
            rangeSp = if (wide) 26 else 23,
            rangeEnergyGapDp = 3,
            energySp = 11,
            energyParkGapDp = 3,
            parkSp = 11,
            dockGapDp = 7,
            dockHeightDp = 44,
        )
        effectiveHeight >= 146f -> DashboardLayoutMetrics(
            insetDp = if (wide) 15 else 13,
            topDp = 8,
            bottomWithDockDp = 8,
            bottomNoDockDp = 11,
            nameSp = 11,
            nameRangeGapDp = 0,
            rangeSp = if (wide) 22 else 20,
            rangeEnergyGapDp = 2,
            energySp = 10,
            energyParkGapDp = 2,
            parkSp = 10,
            dockGapDp = 6,
            dockHeightDp = 40,
        )
        else -> DashboardLayoutMetrics(
            insetDp = if (wide) 14 else 12,
            topDp = 5,
            bottomWithDockDp = 5,
            bottomNoDockDp = 8,
            nameSp = 10,
            nameRangeGapDp = 0,
            rangeSp = 17,
            rangeEnergyGapDp = 0,
            energySp = 9,
            energyParkGapDp = 1,
            parkSp = 9,
            dockGapDp = 4,
            dockHeightDp = 34,
        )
    }
}

internal fun resolveStripSlotLimit(widthDp: Float, largeText: Boolean): Int = when {
    largeText || widthDp < 276f -> 2
    else -> 3
}

/**
 * 按实车动力类型生成桌面小组件使用的直观中文油量/电量文本（零图标、零 Emoji）：
 * - 纯燃油（ICE）：`油量 46%`
 * - 纯电（BEV）：`电量 84%`
 * - 插混（PHEV）：常规 `电量 84% · 油量 62%`、紧凑 `电 84% · 油 62%`，单项缺失时自动降级为单项。
 */
internal fun formatWidgetEnergyLabel(
    snapshot: CachedWidgetSnapshot,
    compact: Boolean = false,
): String {
    val soc = snapshot.socPercent?.takeIf { it in 0..100 }
    val fuel = snapshot.fuelPercent?.takeIf { it in 0..100 }
    return when (snapshot.powertrain) {
        PowertrainType.ICE -> fuel?.let { "油量 $it%" }.orEmpty()
        PowertrainType.BEV -> soc?.let { "电量 $it%" }.orEmpty()
        PowertrainType.PHEV -> when {
            soc != null && fuel != null -> if (compact) "电 $soc% · 油 $fuel%" else "电量 $soc% · 油量 $fuel%"
            soc != null -> "电量 $soc%"
            fuel != null -> "油量 $fuel%"
            else -> ""
        }
    }
}

/** 提炼当前激活的充电、加热/通风、空调、启停或哨兵状态标签，用于小组件状态行直观展示。 */
internal fun resolveWidgetActiveThermalTag(snapshot: CachedWidgetSnapshot): Pair<String, Boolean>? {
    if (snapshot.powertrain != PowertrainType.ICE && snapshot.isCharging) {
        val label = when {
            snapshot.chargingPowerKw != null && snapshot.chargingPowerKw.isFinite() && snapshot.chargingPowerKw >= 1.0 ->
                String.format(Locale.ROOT, "充电 %.0fkW", snapshot.chargingPowerKw)
            snapshot.socPercent != null -> "充电 ${snapshot.socPercent}%"
            else -> "充电中"
        }
        return label to true
    }
    return when {
        snapshot.seatHeatOn && snapshot.steeringHeatOn == true -> "座椅·方向盘加热" to false
        snapshot.seatHeatOn -> "座椅加热" to false
        snapshot.steeringHeatOn == true -> "方向盘加热" to false
        snapshot.seatVentOn -> "座椅通风" to false
        snapshot.frontDefrostOn == true -> "前除霜中" to false
        snapshot.acOn == true -> (snapshot.acTargetTempC?.let { String.format(Locale.ROOT, "空调 %.0f°", it) } ?: "空调已开") to false
        snapshot.engineRunning == true -> "引擎运行" to false
        snapshot.sentinelMode == true -> "哨兵开启" to false
        else -> null
    }
}

internal fun widgetSnapshotOf(
    vehicle: VehicleInfo?,
    state: VehicleState?,
    settings: RuiUserSettings,
    isDemo: Boolean,
    permissions: List<PermissionNode> = emptyList(),
    capabilities: VehicleControlCapabilities? = null,
): CachedWidgetSnapshot {
    val cleanState = state?.let(::sanitizeVehicleState)
    val powertrain = cleanState?.let { detectPowertrain(it, permissions, vehicle) }
        ?: inferPowertrainHintFromVehicle(vehicle, settings.demoPowertrain)
    val caps = capabilities ?: resolveVehicleControlCapabilities(
        state = cleanState,
        permissions = permissions,
        powertrain = powertrain,
        isDemoMode = isDemo,
        vehiclePlatform = vehicle?.platform,
    )
    val isIce = powertrain == PowertrainType.ICE
    val isBev = powertrain == PowertrainType.BEV
    val tyres = cleanState?.let { summarizeTyresState(it.tyres) }
    return CachedWidgetSnapshot(
        vehicleName = resolveVehicleDisplayName(vehicle, settings.customVehicleNames, fallback = "奇瑞车辆"),
        vehicleKey = vehicle?.vinKey.orEmpty(),
        vinMasked = vehicle?.vinMasked.orEmpty(),
        platform = vehicle?.platform ?: PlatformKind.NTSP_V3,
        supportControl = vehicle != null && (isDemo || vehicle.isRemoteControlSupported),
        powertrain = powertrain,
        primaryRangeKm = cleanState?.primaryRangeKm(powertrain, settings.rangeStandard),
        socPercent = if (isIce) null else cleanState?.socPercent,
        evRangeKm = if (isIce) null else cleanState?.preferredEvRangeKm(settings.rangeStandard)?.toInt(),
        fuelPercent = if (isBev) null else cleanState?.fuelPercent,
        fuelRangeKm = if (isBev) null else cleanState?.fuelRangeKm?.toInt(),
        doorLocked = cleanState?.doorLocked,
        windowsState = cleanState?.windowsState.orEmpty(),
        acOn = cleanState?.acOn,
        cabinTempC = cleanState?.cabinTempC,
        isCharging = !isIce && cleanState?.isCharging == true,
        chargingPowerKw = if (isIce) null else (cleanState?.dcStationPowerKw ?: cleanState?.packPowerKw),
        remainingChargeMin = if (isIce) null else cleanState?.remainingChargeMin,
        fetchedAtMs = cleanState?.fetchedAtMs ?: 0L,
        isDemo = isDemo,
        carModel = resolveCarModelPreset(vehicle, settings.customVehicleNames, settings.carModelOverrides),
        carPaint = settings.carPaint,
        acTargetTempC = cleanState?.acTargetTempC,
        dcGunConnected = !isIce && cleanState?.dcGunConnected == true,
        acGunConnected = !isIce && cleanState?.acGunConnected == true,
        odometerKm = cleanState?.odometerKm?.takeIf { it.isFinite() }?.roundToInt(),
        batteryTempC = if (isIce) null else cleanState?.batteryTempC,
        avgElecKwh100km = if (isIce) null else cleanState?.avgElecKwh100km,
        avgFuelL100km = if (isBev) null else cleanState?.avgFuelL100km,
        doorsOpen = cleanState?.doorsOpen.orEmpty(),
        trunkLocked = cleanState?.trunkLocked,
        sentinelMode = if (caps.sentinel) cleanState?.sentinelMode else null,
        tyreMinBar = tyres?.minBar,
        tyreMaxBar = tyres?.maxBar,
        tyreAlertLabel = tyres?.alertLabel.orEmpty(),
        frontDefrostOn = if (caps.frontDefrost) cleanState?.frontDefrostOn else null,
        steeringHeatOn = if (caps.steeringHeat) cleanState?.steeringHeatOn else null,
        seatHeatOn = cleanState?.seatHeating?.values?.any { it > 0 } == true,
        seatVentOn = cleanState?.seatVentilating?.values?.any { it > 0 } == true,
        engineRunning = if (caps.engineStart) cleanState?.engineRunning else null,
        supportedSlots = caps.supportedSlots,
    )
}

internal data class WidgetContentState(val snapshot: CachedWidgetSnapshot, val settings: RuiUserSettings)

internal data class WidgetSyncMeta(val lastAttemptMs: Long = 0L, val rateLimitUntilMs: Long = 0L)

internal data class ColdStartCacheBundle(
    val settings: RuiUserSettings,
    val selectedVehicle: VehicleInfo?,
    val lastState: VehicleState?,
    val lastPermissions: List<PermissionNode>,
)

internal data class WidgetLiveOverlay(
    val vehicleKey: String,
    val isDemo: Boolean,
    val notice: String,
    val expiresAtMs: Long,
    val busy: Boolean,
    val busySlotId: String,
)

class RuiPreferencesStore(context: Context) {

    private val dataStore = context.applicationContext.ruiDataStore
    private val liveOverlay = MutableStateFlow<WidgetLiveOverlay?>(null)
    private val liveOverlayLock = Any()

    private object Keys {
        val SelectedVehicleJson = stringPreferencesKey("selected_vehicle_json")
        val LastStateJson = stringPreferencesKey("last_state_json")
        val LastPermissionsJson = stringPreferencesKey("last_permissions_json")
        val WidgetSnapshotJson = stringPreferencesKey("widget_snapshot_json")
        val WidgetNotice = stringPreferencesKey("widget_notice")
        val WidgetNoticeAtMs = longPreferencesKey("widget_notice_at_ms")
        val WidgetNoticeExpiresAt = longPreferencesKey("widget_notice_expires_at")
        val WidgetBusy = booleanPreferencesKey("widget_control_busy")
        val WidgetBusySlot = stringPreferencesKey("widget_control_busy_slot")
        val WidgetLastSyncAttemptMs = longPreferencesKey("widget_last_sync_attempt_ms")
        val WidgetRateLimitUntilMs = longPreferencesKey("widget_rate_limit_until_ms")

        val ConfirmHighRisk = booleanPreferencesKey("confirm_high_risk")
        val RangeStandard = stringPreferencesKey("range_standard")
        val IncludeLocation = booleanPreferencesKey("include_location_v2")
        val WidgetAutoSyncActive = booleanPreferencesKey("widget_auto_sync_active")
        val WidgetRefreshMinutes = intPreferencesKey("widget_refresh_minutes")
        val WidgetSlots = stringPreferencesKey("widget_slots")
        val DemoPowertrain = stringPreferencesKey("demo_powertrain")
        val ThemeModeKey = stringPreferencesKey("theme_mode")
        val ColorPaletteModeKey = stringPreferencesKey("color_palette_mode")
        val PureBlackDarkKey = booleanPreferencesKey("pure_black_dark")
        val HeroBackdropModeKey = stringPreferencesKey("hero_backdrop_mode")
        val CarPaintKey = stringPreferencesKey("car_paint_style")
        val CarHeroDisplayModeKey = stringPreferencesKey("car_hero_display_mode")
        val HomeMapStyleKey = stringPreferencesKey("home_map_style")
        val CustomVehicleNamesJson = stringPreferencesKey("custom_vehicle_names_json")
        val SeatLayoutOverridesJson = stringPreferencesKey("seat_layout_overrides_json")
        val DeniedSeatChannelsJson = stringPreferencesKey("denied_seat_channels_json")
        val CarModelOverridesJson = stringPreferencesKey("car_model_overrides_json")
        val StartupPermissionPrompted = booleanPreferencesKey("startup_permission_prompted")
        val AcceptedDisclaimerVersion = intPreferencesKey("accepted_disclaimer_version")
        val DismissedAnnouncementIds = stringPreferencesKey("dismissed_announcement_ids")
        val WidgetSurfaceStyleKey = stringPreferencesKey("widget_surface_style")
        val WidgetOpacityPercentKey = intPreferencesKey("widget_opacity_percent")
        val WidgetTextToneKey = stringPreferencesKey("widget_text_tone")
    }

    val settingsFlow: Flow<RuiUserSettings> = dataStore.data.map { prefs ->
        decodeSettings(prefs)
    }

    suspend fun loadSettings(): RuiUserSettings = decodeSettings(dataStore.data.first())

    suspend fun updateSettings(transform: (RuiUserSettings) -> RuiUserSettings): RuiUserSettings {
        var updated = RuiUserSettings()
        dataStore.edit { prefs ->
            val current = decodeSettings(prefs)
            updated = transform(current)
            prefs[Keys.ConfirmHighRisk] = updated.confirmHighRiskActions
            prefs[Keys.RangeStandard] = updated.rangeStandard.name
            prefs[Keys.IncludeLocation] = updated.includeLocation
            prefs[Keys.WidgetAutoSyncActive] = updated.widgetAutoSyncActive
            prefs[Keys.WidgetRefreshMinutes] = updated.widgetRefreshMinutes
            prefs[Keys.WidgetSlots] = updated.widgetSlots.joinToString(",") { it.id }
            prefs[Keys.WidgetSurfaceStyleKey] = updated.widgetSurfaceStyle.name
            prefs[Keys.WidgetOpacityPercentKey] = updated.widgetOpacityPercent.coerceIn(0, 100)
            prefs[Keys.WidgetTextToneKey] = updated.widgetTextTone.name
            prefs[Keys.DemoPowertrain] = updated.demoPowertrain.name
            prefs[Keys.ThemeModeKey] = updated.themeMode.name
            prefs[Keys.ColorPaletteModeKey] = updated.colorPaletteMode.name
            prefs[Keys.PureBlackDarkKey] = updated.pureBlackDark
            prefs[Keys.HeroBackdropModeKey] = updated.heroBackdropMode.name
            prefs[Keys.CarPaintKey] = updated.carPaint.name
            prefs[Keys.CarHeroDisplayModeKey] = updated.carHeroDisplayMode.name
            prefs[Keys.HomeMapStyleKey] = updated.homeMapStyle.name
            prefs[Keys.StartupPermissionPrompted] = updated.startupPermissionPrompted
            prefs[Keys.AcceptedDisclaimerVersion] = updated.acceptedDisclaimerVersion
            val cleanedDismissed = updated.dismissedAnnouncementIds
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            if (cleanedDismissed.isEmpty()) {
                prefs.remove(Keys.DismissedAnnouncementIds)
            } else {
                prefs[Keys.DismissedAnnouncementIds] = cleanedDismissed.joinToString(",")
            }
            if (updated.customVehicleNames.isEmpty()) {
                prefs.remove(Keys.CustomVehicleNamesJson)
            } else {
                val obj = JSONObject()
                updated.customVehicleNames.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v.trim())
                }
                prefs[Keys.CustomVehicleNamesJson] = obj.toString()
            }
            if (updated.seatLayoutOverrides.isEmpty()) {
                prefs.remove(Keys.SeatLayoutOverridesJson)
            } else {
                val obj = JSONObject()
                updated.seatLayoutOverrides.forEach { (k, v) ->
                    if (k.isNotBlank() && v != SeatLayoutOverride.Auto) obj.put(k, v.name)
                }
                if (obj.length() == 0) {
                    prefs.remove(Keys.SeatLayoutOverridesJson)
                } else {
                    prefs[Keys.SeatLayoutOverridesJson] = obj.toString()
                }
            }
            if (updated.deniedSeatChannels.isEmpty()) {
                prefs.remove(Keys.DeniedSeatChannelsJson)
            } else {
                val obj = JSONObject()
                updated.deniedSeatChannels.forEach { (k, set) ->
                    val cleaned = set.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    if (k.isNotBlank() && cleaned.isNotEmpty()) {
                        val arr = JSONArray()
                        cleaned.forEach(arr::put)
                        obj.put(k, arr)
                    }
                }
                if (obj.length() == 0) {
                    prefs.remove(Keys.DeniedSeatChannelsJson)
                } else {
                    prefs[Keys.DeniedSeatChannelsJson] = obj.toString()
                }
            }
            if (updated.carModelOverrides.isEmpty()) {
                prefs.remove(Keys.CarModelOverridesJson)
            } else {
                val obj = JSONObject()
                updated.carModelOverrides.forEach { (k, v) ->
                    if (k.isNotBlank()) obj.put(k, v.id)
                }
                if (obj.length() == 0) {
                    prefs.remove(Keys.CarModelOverridesJson)
                } else {
                    prefs[Keys.CarModelOverridesJson] = obj.toString()
                }
            }
        }
        return updated
    }

    suspend fun saveSelectedVehicle(vehicle: VehicleInfo?) {
        dataStore.edit { prefs ->
            val previousKey = selectedVehicle(prefs)?.vinKey
            if (previousKey != vehicle?.vinKey || vehicle == null) {
                prefs.remove(Keys.WidgetSnapshotJson)
                prefs.remove(Keys.WidgetNotice); prefs.remove(Keys.WidgetBusy); prefs.remove(Keys.WidgetBusySlot)
                prefs.remove(Keys.LastStateJson)
                prefs.remove(Keys.LastPermissionsJson)
            }
            if (vehicle == null) {
                prefs.remove(Keys.SelectedVehicleJson)
            } else {
                prefs[Keys.SelectedVehicleJson] = encodeVehicleInfo(vehicle)
            }
        }
    }

    suspend fun loadSelectedVehicle(): VehicleInfo? = selectedVehicle(dataStore.data.first())

    private fun selectedVehicle(prefs: Preferences) = prefs[Keys.SelectedVehicleJson]?.let { raw ->
        runCatching { decodeVehicleInfo(raw) }
            .onFailure { Log.w("RuiStore", "车辆缓存无法读取（${it.javaClass.simpleName}）") }.getOrNull()
    }

    private fun cachedSnapshot(prefs: Preferences) = prefs[Keys.WidgetSnapshotJson]?.let { raw ->
        runCatching { decodeWidgetSnapshot(raw) }
            .onFailure { Log.w("RuiStore", "小组件缓存无法读取（${it.javaClass.simpleName}）") }.getOrNull()
    }

    suspend fun saveLastVehicleState(
        vehicle: VehicleInfo?,
        state: VehicleState,
        settings: RuiUserSettings,
        isDemo: Boolean,
        permissions: List<PermissionNode>? = null,
    ) {
        dataStore.edit { prefs ->
            val effectivePerms = permissions ?: if (isDemo) emptyList() else decodePermissionsJson(prefs[Keys.LastPermissionsJson])
            val snapshot = widgetSnapshotOf(vehicle, state, settings, isDemo, permissions = effectivePerms)
            if (!isDemo) {
                val selected = selectedVehicle(prefs)
                if (selected?.vinKey != vehicle?.vinKey || state.vinKey != vehicle?.vinKey) return@edit
                prefs[Keys.LastStateJson] = encodeVehicleState(state)
            }
            val previous = cachedSnapshot(prefs)
            if (previous?.vehicleKey != snapshot.vehicleKey || previous.isDemo != snapshot.isDemo) {
                prefs.remove(Keys.WidgetNotice); prefs.remove(Keys.WidgetBusy); prefs.remove(Keys.WidgetBusySlot)
            }
            prefs[Keys.WidgetSnapshotJson] = encodeWidgetSnapshot(snapshot)
        }
    }

    suspend fun loadLastVehicleState(): VehicleState? {
        val raw = dataStore.data.first()[Keys.LastStateJson] ?: return null
        return runCatching { decodeVehicleState(raw) }.getOrNull()
    }

    suspend fun saveLastPermissions(permissions: List<PermissionNode>) {
        dataStore.edit { prefs ->
            if (permissions.isEmpty()) {
                prefs.remove(Keys.LastPermissionsJson)
            } else {
                val arr = JSONArray()
                permissions.forEach { node ->
                    val o = JSONObject()
                    o.put("code", node.code)
                    o.put("id", node.id)
                    o.put("pid", node.pid)
                    o.put("text", node.text)
                    o.put("enabled", node.enabled)
                    arr.put(o)
                }
                prefs[Keys.LastPermissionsJson] = arr.toString()
            }
        }
    }

    suspend fun loadLastPermissions(): List<PermissionNode> =
        decodePermissionsJson(dataStore.data.first()[Keys.LastPermissionsJson])

    /** 单次读取完成冷启动全部本地缓存解码（设置、车辆、车况、权限树），避免 4 次串行读取拖慢小组件冷启动。 */
    internal suspend fun loadColdStartBundle(): ColdStartCacheBundle {
        val prefs = dataStore.data.first()
        return ColdStartCacheBundle(
            settings = decodeSettings(prefs),
            selectedVehicle = selectedVehicle(prefs),
            lastState = prefs[Keys.LastStateJson]?.let { raw -> runCatching { decodeVehicleState(raw) }.getOrNull() },
            lastPermissions = decodePermissionsJson(prefs[Keys.LastPermissionsJson]),
        )
    }

    /**
     * 0ms 内存态点击占位：点击小组件瞬间直接写入内存覆盖层供 Glance 立刻渲染转圈，
     * 不等待磁盘 fsync；同时防并发重复点击，严守物理车控单发不重试红线。
     */
    internal fun tryBeginInMemoryWidgetTap(
        vehicleKey: String,
        isDemo: Boolean,
        notice: String,
        busySlotId: String,
        durationMs: Long = 60_000L,
    ): Boolean {
        val now = System.currentTimeMillis()
        synchronized(liveOverlayLock) {
            val cur = liveOverlay.value
            if (cur != null && cur.vehicleKey == vehicleKey && cur.isDemo == isDemo &&
                cur.busy && cur.notice.isNotEmpty() && now < cur.expiresAtMs
            ) {
                return false
            }
            liveOverlay.value = WidgetLiveOverlay(
                vehicleKey = vehicleKey,
                isDemo = isDemo,
                notice = notice,
                expiresAtMs = now + durationMs,
                busy = true,
                busySlotId = busySlotId,
            )
            return true
        }
    }

    internal fun setInMemoryWidgetOverlay(
        vehicleKey: String,
        isDemo: Boolean,
        notice: String,
        durationMs: Long,
        busy: Boolean,
        busySlotId: String = "",
    ) {
        val now = System.currentTimeMillis()
        synchronized(liveOverlayLock) {
            liveOverlay.value = WidgetLiveOverlay(
                vehicleKey = vehicleKey,
                isDemo = isDemo,
                notice = notice,
                expiresAtMs = now + durationMs,
                busy = busy,
                busySlotId = if (busy) busySlotId else "",
            )
        }
    }

    internal fun clearInMemoryWidgetOverlayIfMatching(
        vehicleKey: String,
        isDemo: Boolean,
        expectedNotice: String,
        allowWhileBusy: Boolean = false,
    ) {
        synchronized(liveOverlayLock) {
            val cur = liveOverlay.value ?: return
            if (cur.vehicleKey == vehicleKey &&
                cur.isDemo == isDemo &&
                (allowWhileBusy || !cur.busy) &&
                cur.notice == expectedNotice
            ) {
                liveOverlay.value = null
            }
        }
    }

    private fun decodePermissionsJson(raw: String?): List<PermissionNode> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        PermissionNode(
                            code = o.optString("code"),
                            id = o.optString("id"),
                            pid = o.optString("pid"),
                            text = o.optString("text"),
                            enabled = o.optBoolean("enabled", true),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    internal suspend fun setWidgetNotice(
        vehicleKey: String, isDemo: Boolean, notice: String, durationMs: Long = 10_000L,
        busy: Boolean = false, onlyIfIdle: Boolean = false, busySlotId: String = "",
    ): Boolean {
        var written = false
        val expiresAt = System.currentTimeMillis() + durationMs
        dataStore.edit { prefs ->
            val current = readWidgetSnapshot(prefs, decodeSettings(prefs))
            if (current.vehicleKey != vehicleKey || current.isDemo != isDemo) return@edit
            if (onlyIfIdle && prefs[Keys.WidgetBusy] == true && current.statusNotice.isNotEmpty()) return@edit
            prefs[Keys.WidgetNotice] = notice
            prefs[Keys.WidgetNoticeExpiresAt] = expiresAt
            prefs[Keys.WidgetBusy] = busy
            if (busy && busySlotId.isNotBlank()) prefs[Keys.WidgetBusySlot] = busySlotId
            else prefs.remove(Keys.WidgetBusySlot)
            written = true
        }
        if (written) {
            setInMemoryWidgetOverlay(vehicleKey, isDemo, notice, durationMs, busy, busySlotId)
        }
        return written
    }

    internal suspend fun clearWidgetNoticeIfMatching(
        vehicleKey: String,
        isDemo: Boolean,
        expectedNotice: String,
    ): Boolean {
        clearInMemoryWidgetOverlayIfMatching(vehicleKey, isDemo, expectedNotice)
        var cleared = false
        dataStore.edit { prefs ->
            val current = readWidgetSnapshot(prefs, decodeSettings(prefs))
            if (current.vehicleKey != vehicleKey || current.isDemo != isDemo) return@edit
            if (prefs[Keys.WidgetBusy] == true) return@edit
            if (prefs[Keys.WidgetNotice] != expectedNotice) return@edit
            prefs.remove(Keys.WidgetNotice)
            prefs.remove(Keys.WidgetNoticeExpiresAt)
            prefs.remove(Keys.WidgetBusy)
            prefs.remove(Keys.WidgetBusySlot)
            cleared = true
        }
        return cleared
    }

    internal enum class WidgetTapBeginResult { Accepted, AlreadyBusy, Mismatch }

    /**
     * 桌面点击控车原子入口：单次 DataStore 事务完成车辆校验、忙碌占位与单发去重登记，
     * 消除原先 3 次串行磁盘读写造成的点击延迟。
     */
    internal suspend fun beginWidgetControlTap(
        vehicleKey: String,
        isDemo: Boolean,
        notice: String,
        busySlotId: String,
        requestId: String,
        durationMs: Long = 60_000L,
    ): WidgetTapBeginResult {
        var outcome = WidgetTapBeginResult.Mismatch
        val lastRequest = stringPreferencesKey("widget_control_request_$vehicleKey")
        dataStore.edit { prefs ->
            val current = readWidgetSnapshot(prefs, decodeSettings(prefs))
            if (current.vehicleKey != vehicleKey || current.isDemo != isDemo) {
                outcome = WidgetTapBeginResult.Mismatch
                return@edit
            }
            if (prefs[Keys.WidgetBusy] == true && current.statusNotice.isNotEmpty()) {
                outcome = WidgetTapBeginResult.AlreadyBusy
                return@edit
            }
            if (prefs[lastRequest] == requestId) {
                outcome = WidgetTapBeginResult.AlreadyBusy
                return@edit
            }
            prefs[Keys.WidgetNotice] = notice
            prefs[Keys.WidgetNoticeExpiresAt] = System.currentTimeMillis() + durationMs
            prefs[Keys.WidgetBusy] = true
            if (busySlotId.isNotBlank()) prefs[Keys.WidgetBusySlot] = busySlotId
            else prefs.remove(Keys.WidgetBusySlot)
            prefs[lastRequest] = requestId
            outcome = WidgetTapBeginResult.Accepted
        }
        return outcome
    }

    internal suspend fun claimWidgetCommand(vehicleKey: String, isDemo: Boolean, requestId: String): Boolean {
        val lastRequest = stringPreferencesKey("widget_control_request_$vehicleKey")
        var claimed = false
        dataStore.edit { prefs ->
            val current = readWidgetSnapshot(prefs, decodeSettings(prefs))
            if (current.vehicleKey == vehicleKey && current.isDemo == isDemo && prefs[lastRequest] != requestId) {
                prefs[lastRequest] = requestId
                claimed = true
            }
        }
        return claimed
    }

    internal val widgetContent = combine(dataStore.data, liveOverlay) { prefs, overlay ->
        val settings = decodeSettings(prefs)
        val base = readWidgetSnapshot(prefs, settings)
        val nowMs = System.currentTimeMillis()
        val effective = if (overlay != null &&
            overlay.vehicleKey == base.vehicleKey &&
            overlay.isDemo == base.isDemo &&
            nowMs < overlay.expiresAtMs
        ) {
            base.copy(
                statusNotice = overlay.notice,
                noticeExpiresAtMs = overlay.expiresAtMs,
                busySlotId = resolveWidgetBusySlot(
                    notice = overlay.notice,
                    busy = overlay.busy,
                    busySlotId = overlay.busySlotId,
                    expiresAtMs = overlay.expiresAtMs,
                    nowMs = nowMs,
                ),
            )
        } else {
            base
        }
        WidgetContentState(effective, settings)
    }.distinctUntilChanged()

    suspend fun loadWidgetSnapshot(): CachedWidgetSnapshot = widgetContent.first().snapshot

    private fun readWidgetSnapshot(prefs: Preferences, settings: RuiUserSettings): CachedWidgetSnapshot {
        val base = cachedSnapshot(prefs) ?: widgetSnapshotOf(selectedVehicle(prefs), null, settings, isDemo = false)
        val notice = prefs[Keys.WidgetNotice].orEmpty()
        val expiresAt = prefs[Keys.WidgetNoticeExpiresAt] ?: ((prefs[Keys.WidgetNoticeAtMs] ?: 0L) + 90_000L)
        val hasCustomName = settings.customVehicleNames.values.any { it == base.vehicleName }
        val nowMs = System.currentTimeMillis()
        val effectiveVehicleKey = base.vehicleKey.ifEmpty {
            if (base.isDemo) DemoVehicleFactory.vehicleFor(base.powertrain).vinKey
            else selectedVehicle(prefs)?.takeIf { it.vinMasked == base.vinMasked }?.vinKey.orEmpty()
        }
        val activeVehicle = if (base.isDemo) {
            DemoVehicleFactory.vehicleFor(base.powertrain)
        } else {
            selectedVehicle(prefs)?.takeIf { it.vinKey == effectiveVehicleKey || it.vinMasked == base.vinMasked }
        }
        val effectiveCarModel = settings.carModelOverrides[effectiveVehicleKey]
            ?: activeVehicle?.let { resolveCarModelPreset(it, settings.customVehicleNames, emptyMap()) }
            ?: base.carModel
        return base.copy(
            busySlotId = resolveWidgetBusySlot(
                notice = notice,
                busy = prefs[Keys.WidgetBusy] == true,
                busySlotId = prefs[Keys.WidgetBusySlot].orEmpty(),
                expiresAtMs = expiresAt,
                nowMs = nowMs,
            ),
            vehicleKey = effectiveVehicleKey,
            carModel = effectiveCarModel,
            carPaint = settings.carPaint,
            vehicleName = if (hasCustomName) {
                base.vehicleName
            } else {
                extractVehicleModelName(base.vehicleName, fallback = "奇瑞车辆")
            },
            statusNotice = if (System.currentTimeMillis() < expiresAt) notice else "",
            noticeExpiresAtMs = expiresAt,
        )
    }

    suspend fun clearSessionCaches() {
        synchronized(liveOverlayLock) { liveOverlay.value = null }
        dataStore.edit { prefs ->
            prefs.remove(Keys.SelectedVehicleJson)
            prefs.remove(Keys.LastStateJson)
            prefs.remove(Keys.LastPermissionsJson)
            prefs.remove(Keys.WidgetNotice); prefs.remove(Keys.WidgetBusy); prefs.remove(Keys.WidgetBusySlot)
            prefs.remove(Keys.WidgetSnapshotJson)
            prefs.remove(Keys.WidgetLastSyncAttemptMs)
            prefs.remove(Keys.WidgetRateLimitUntilMs)
        }
    }

    internal suspend fun loadSyncMeta(): WidgetSyncMeta {
        val prefs = dataStore.data.first()
        return WidgetSyncMeta(
            lastAttemptMs = prefs[Keys.WidgetLastSyncAttemptMs] ?: 0L,
            rateLimitUntilMs = prefs[Keys.WidgetRateLimitUntilMs] ?: 0L,
        )
    }

    internal suspend fun recordSyncAttempt(nowMs: Long = System.currentTimeMillis()) {
        dataStore.edit { it[Keys.WidgetLastSyncAttemptMs] = nowMs }
    }

    internal suspend fun recordRateLimitUntil(untilMs: Long) {
        dataStore.edit { it[Keys.WidgetRateLimitUntilMs] = untilMs }
    }

    internal suspend fun clearRateLimit() {
        dataStore.edit { it.remove(Keys.WidgetRateLimitUntilMs) }
    }

    private fun decodeSettings(prefs: Preferences): RuiUserSettings {
        val rangeStd = prefs[Keys.RangeStandard]
            ?.let { name -> RangeStandard.entries.firstOrNull { it.name == name } }
            ?: RangeStandard.Dynamic
        val demoPt = prefs[Keys.DemoPowertrain]
            ?.let { name -> PowertrainType.entries.firstOrNull { it.name == name } }
            ?: PowertrainType.PHEV
        val slots = prefs[Keys.WidgetSlots]
            ?.split(",")
            ?.mapNotNull { QuickControlSlot.fromId(it.trim()) }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(
                QuickControlSlot.LockToggle,
                QuickControlSlot.Climate,
                QuickControlSlot.Windows,
                QuickControlSlot.Tailgate,
            )
        val themeMode = prefs[Keys.ThemeModeKey]
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
            ?: ThemeMode.Dark
        val paletteMode = prefs[Keys.ColorPaletteModeKey]
            ?.let { name -> ColorPaletteMode.entries.firstOrNull { it.name == name } }
            ?: ColorPaletteMode.BrandTitanium
        val heroBackdrop = prefs[Keys.HeroBackdropModeKey]
            ?.let { name -> HeroBackdropMode.entries.firstOrNull { it.name == name } }
            ?: HeroBackdropMode.ModelName
        val carPaint = prefs[Keys.CarPaintKey]
            ?.let { name -> CarPaintStyle.entries.firstOrNull { it.name == name } }
            ?: CarPaintStyle.ObsidianBlack
        val carHeroDisplayMode = prefs[Keys.CarHeroDisplayModeKey]
            ?.let { name -> CarHeroDisplayMode.entries.firstOrNull { it.name == name } }
            ?: CarHeroDisplayMode.DriveInMotion
        val homeMapStyle = prefs[Keys.HomeMapStyleKey]
            ?.let { name -> HomeMapStyle.entries.firstOrNull { it.name == name } }
            ?: HomeMapStyle.ShowroomSlate
        val customVehicleNames = prefs[Keys.CustomVehicleNamesJson]?.let { raw ->
            runCatching {
                val obj = JSONObject(raw)
                buildMap {
                    obj.keys().forEach { key ->
                        val value = obj.optString(key).trim()
                        if (key.isNotBlank() && value.isNotEmpty()) put(key, value)
                    }
                }
            }.getOrDefault(emptyMap())
        } ?: emptyMap()
        val seatLayoutOverrides = prefs[Keys.SeatLayoutOverridesJson]?.let { raw ->
            runCatching {
                val obj = JSONObject(raw)
                buildMap {
                    obj.keys().forEach { key ->
                        val ov = SeatLayoutOverride.entries.firstOrNull { it.name == obj.optString(key) }
                        if (key.isNotBlank() && ov != null && ov != SeatLayoutOverride.Auto) put(key, ov)
                    }
                }
            }.getOrDefault(emptyMap())
        } ?: emptyMap()
        val deniedSeatChannels = prefs[Keys.DeniedSeatChannelsJson]?.let { raw ->
            runCatching {
                val obj = JSONObject(raw)
                buildMap {
                    obj.keys().forEach { key ->
                        val arr = obj.optJSONArray(key) ?: return@forEach
                        val items = buildSet {
                            for (i in 0 until arr.length()) {
                                val item = arr.optString(i).trim()
                                if (item.isNotEmpty()) add(item)
                            }
                        }
                        if (key.isNotBlank() && items.isNotEmpty()) put(key, items)
                    }
                }
            }.getOrDefault(emptyMap())
        } ?: emptyMap()
        val carModelOverrides = prefs[Keys.CarModelOverridesJson]?.let { raw ->
            runCatching {
                val obj = JSONObject(raw)
                buildMap {
                    obj.keys().forEach { key ->
                        val preset = CarModelPreset.fromStored(obj.optString(key))
                        if (key.isNotBlank() && preset != null) put(key, preset)
                    }
                }
            }.getOrDefault(emptyMap())
        } ?: emptyMap()
        val dismissedAnnouncementIds = prefs[Keys.DismissedAnnouncementIds]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        val widgetSurfaceStyle = prefs[Keys.WidgetSurfaceStyleKey]
            ?.let { name -> WidgetSurfaceStyle.entries.firstOrNull { it.name == name } }
            ?: WidgetSurfaceStyle.Showroom
        val widgetOpacityPercent = (prefs[Keys.WidgetOpacityPercentKey] ?: 100).coerceIn(0, 100)
        val widgetTextTone = prefs[Keys.WidgetTextToneKey]
            ?.let { name -> WidgetTextTone.entries.firstOrNull { it.name == name } }
            ?: WidgetTextTone.Auto
        return RuiUserSettings(
            confirmHighRiskActions = prefs[Keys.ConfirmHighRisk] ?: false,
            rangeStandard = rangeStd,
            includeLocation = prefs[Keys.IncludeLocation] ?: true,
            widgetAutoSyncActive = prefs[Keys.WidgetAutoSyncActive] ?: true,
            widgetRefreshMinutes = (prefs[Keys.WidgetRefreshMinutes] ?: 30).coerceIn(15, 120),
            widgetSlots = slots,
            widgetSurfaceStyle = widgetSurfaceStyle,
            widgetOpacityPercent = widgetOpacityPercent,
            widgetTextTone = widgetTextTone,
            demoPowertrain = demoPt,
            themeMode = themeMode,
            colorPaletteMode = paletteMode,
            pureBlackDark = prefs[Keys.PureBlackDarkKey] ?: false,
            heroBackdropMode = heroBackdrop,
            carPaint = carPaint,
            carHeroDisplayMode = carHeroDisplayMode,
            homeMapStyle = homeMapStyle,
            customVehicleNames = customVehicleNames,
            seatLayoutOverrides = seatLayoutOverrides,
            deniedSeatChannels = deniedSeatChannels,
            carModelOverrides = carModelOverrides,
            startupPermissionPrompted = prefs[Keys.StartupPermissionPrompted] ?: false,
            acceptedDisclaimerVersion = prefs[Keys.AcceptedDisclaimerVersion] ?: 0,
            dismissedAnnouncementIds = dismissedAnnouncementIds,
        )
    }

    private fun encodeVehicleInfo(v: VehicleInfo): String {
        val obj = JSONObject()
        obj.put("vin", v.vin)
        obj.put("vinKey", v.vinKey)
        obj.put("vinMasked", v.vinMasked)
        obj.put("vehicleName", v.vehicleName)
        obj.put("platformRaw", v.platformRaw)
        obj.put("platform", v.platform.name)
        obj.put("vehicleTypeId", v.vehicleTypeId)
        obj.put("authMethods", JSONArray(v.authMethods))
        obj.put("supportControl", v.supportControl)
        obj.put("plateMasked", v.plateMasked)
        return obj.toString()
    }

    private fun decodeVehicleInfo(raw: String): VehicleInfo {
        val obj = JSONObject(raw)
        val authArr = obj.optJSONArray("authMethods")
        val methods = buildList {
            if (authArr != null) {
                for (i in 0 until authArr.length()) {
                    add(authArr.optInt(i))
                }
            }
        }
        val platform = PlatformKind.entries.firstOrNull { it.name == obj.optString("platform") }
            ?: PlatformKind.NTSP_V3
        return VehicleInfo(
            vin = obj.getString("vin"),
            vinKey = obj.optString("vinKey"),
            vinMasked = obj.optString("vinMasked"),
            vehicleName = obj.optString("vehicleName", "奇瑞车辆"),
            platformRaw = obj.optString("platformRaw"),
            platform = platform,
            vehicleTypeId = obj.optString("vehicleTypeId"),
            authMethods = methods,
            supportControl = obj.optBoolean("supportControl", false),
            plateMasked = obj.optString("plateMasked"),
        )
    }

    private fun encodeVehicleState(s: VehicleState): String {
        val o = JSONObject()
        o.put("vinKey", s.vinKey)
        o.put("vinMasked", s.vinMasked)
        o.put("platform", s.platform.name)
        o.put("dataTime", s.dataTime)
        o.put("fetchedAtMs", s.fetchedAtMs)
        s.online?.let { o.put("online", it) }
        s.socPercent?.let { o.put("socPercent", it) }
        s.fuelPercent?.let { o.put("fuelPercent", it) }
        s.odometerKm?.let { o.put("odometerKm", it) }
        s.batteryTempC?.let { o.put("batteryTempC", it) }
        o.put("isCharging", s.isCharging)
        o.put("acGunConnected", s.acGunConnected)
        o.put("dcGunConnected", s.dcGunConnected)
        o.put("chargingPortOpen", s.chargingPortOpen)
        s.remainingChargeMin?.let { o.put("remainingChargeMin", it) }
        s.packVoltageV?.let { o.put("packVoltageV", it) }
        s.packCurrentA?.let { o.put("packCurrentA", it) }
        s.packPowerKw?.let { o.put("packPowerKw", it) }
        s.dcStationPowerKw?.let { o.put("dcStationPowerKw", it) }
        s.thermalAuxPowerKw?.let { o.put("thermalAuxPowerKw", it) }
        s.evRangeDynKm?.let { o.put("evRangeDynKm", it) }
        s.evRangeWltcKm?.let { o.put("evRangeWltcKm", it) }
        s.evRangeCltcKm?.let { o.put("evRangeCltcKm", it) }
        s.fuelRangeKm?.let { o.put("fuelRangeKm", it) }
        s.totalRangeKm?.let { o.put("totalRangeKm", it) }
        s.avgElecKwh100km?.let { o.put("avgElecKwh100km", it) }
        s.avgFuelL100km?.let { o.put("avgFuelL100km", it) }
        s.afterChargeKm?.let { o.put("afterChargeKm", it) }
        s.afterOilKm?.let { o.put("afterOilKm", it) }
        s.doorLocked?.let { o.put("doorLocked", it) }
        s.trunkLocked?.let { o.put("trunkLocked", it) }
        s.engineRunning?.let { o.put("engineRunning", it) }
        s.sentinelMode?.let { o.put("sentinelMode", it) }
        s.sunshadeOpeningPct?.let { o.put("sunshadeOpeningPct", it) }
        s.acOn?.let { o.put("acOn", it) }
        s.cabinTempC?.let { o.put("cabinTempC", it) }
        s.acTargetTempC?.let { o.put("acTargetTempC", it) }
        s.frontDefrostOn?.let { o.put("frontDefrostOn", it) }
        s.rearDefrostOn?.let { o.put("rearDefrostOn", it) }
        s.steeringHeatOn?.let { o.put("steeringHeatOn", it) }
        o.put("fridgeEquipped", s.fridgeEquipped)
        s.fridgeTempC?.let { o.put("fridgeTempC", it) }

        val doorsObj = JSONObject()
        s.doorsOpen.forEach { (k, v) -> doorsObj.put(k, v) }
        o.put("doorsOpen", doorsObj)

        o.put("windowsState", JSONObject(s.windowsState))

        val seatHeatObj = JSONObject()
        s.seatHeating.forEach { (k, v) -> seatHeatObj.put(k, v) }
        o.put("seatHeating", seatHeatObj)

        val seatVentObj = JSONObject()
        s.seatVentilating.forEach { (k, v) -> seatVentObj.put(k, v) }
        o.put("seatVentilating", seatVentObj)

        val tyresObj = JSONObject()
        s.tyres.forEach { (k, t) ->
            val to = JSONObject()
            t.bar?.let { to.put("bar", it) }
            t.kpa?.let { to.put("kpa", it) }
            t.tempC?.let { to.put("tempC", it) }
            t.alarm?.let { to.put("alarm", it) }
            tyresObj.put(k, to)
        }
        o.put("tyres", tyresObj)
        return o.toString()
    }

    private fun decodeVehicleState(raw: String): VehicleState {
        val o = JSONObject(raw)
        fun optNullableInt(k: String): Int? = if (o.has(k) && !o.isNull(k)) o.optInt(k) else null
        fun optNullableDouble(k: String): Double? = if (o.has(k) && !o.isNull(k)) o.optDouble(k) else null
        fun optNullableBool(k: String): Boolean? = if (o.has(k) && !o.isNull(k)) o.optBoolean(k) else null

        val doors = buildMap {
            val dObj = o.optJSONObject("doorsOpen")
            dObj?.keys()?.forEach { key -> put(key, dObj.optBoolean(key)) }
        }
        val seatHeating = buildMap {
            val shObj = o.optJSONObject("seatHeating")
            shObj?.keys()?.forEach { key -> put(key, shObj.optInt(key)) }
        }
        val seatVentilating = buildMap {
            val svObj = o.optJSONObject("seatVentilating")
            svObj?.keys()?.forEach { key -> put(key, svObj.optInt(key)) }
        }
        val tyres = buildMap {
            val tObj = o.optJSONObject("tyres")
            tObj?.keys()?.forEach { key ->
                val item = tObj.optJSONObject(key)
                if (item != null) {
                    put(
                        key,
                        TyreSnapshot(
                            bar = if (item.has("bar")) item.optDouble("bar") else null,
                            kpa = if (item.has("kpa")) item.optInt("kpa") else null,
                            tempC = if (item.has("tempC")) item.optDouble("tempC") else null,
                            alarm = if (item.has("alarm")) item.optString("alarm") else null,
                        ),
                    )
                }
            }
        }
        val platform = PlatformKind.entries.firstOrNull { it.name == o.optString("platform") }
            ?: PlatformKind.NTSP_V3

        return VehicleState(
            vinKey = o.optString("vinKey"),
            vinMasked = o.optString("vinMasked"),
            platform = platform,
            dataTime = o.optString("dataTime"),
            fetchedAtMs = o.optLong("fetchedAtMs"),
            online = optNullableBool("online"),
            socPercent = optNullableInt("socPercent"),
            fuelPercent = optNullableInt("fuelPercent"),
            odometerKm = optNullableDouble("odometerKm"),
            batteryTempC = optNullableDouble("batteryTempC"),
            isCharging = o.optBoolean("isCharging"),
            acGunConnected = o.optBoolean("acGunConnected"),
            dcGunConnected = o.optBoolean("dcGunConnected"),
            chargingPortOpen = o.optBoolean("chargingPortOpen"),
            remainingChargeMin = optNullableInt("remainingChargeMin"),
            packVoltageV = optNullableDouble("packVoltageV"),
            packCurrentA = optNullableDouble("packCurrentA"),
            packPowerKw = optNullableDouble("packPowerKw"),
            dcStationPowerKw = optNullableDouble("dcStationPowerKw"),
            thermalAuxPowerKw = optNullableDouble("thermalAuxPowerKw"),
            evRangeDynKm = optNullableDouble("evRangeDynKm"),
            evRangeWltcKm = optNullableDouble("evRangeWltcKm"),
            evRangeCltcKm = optNullableDouble("evRangeCltcKm"),
            fuelRangeKm = optNullableDouble("fuelRangeKm"),
            totalRangeKm = optNullableDouble("totalRangeKm"),
            avgElecKwh100km = optNullableDouble("avgElecKwh100km"),
            avgFuelL100km = optNullableDouble("avgFuelL100km"),
            afterChargeKm = optNullableDouble("afterChargeKm"),
            afterOilKm = optNullableDouble("afterOilKm"),
            doorLocked = optNullableBool("doorLocked"),
            trunkLocked = optNullableBool("trunkLocked"),
            engineRunning = optNullableBool("engineRunning"),
            sentinelMode = optNullableBool("sentinelMode"),
            doorsOpen = doors,
            windowsState = readWindows(o),
            sunshadeOpeningPct = optNullableInt("sunshadeOpeningPct"),
            acOn = optNullableBool("acOn"),
            cabinTempC = optNullableDouble("cabinTempC"),
            acTargetTempC = optNullableDouble("acTargetTempC"),
            frontDefrostOn = optNullableBool("frontDefrostOn"),
            rearDefrostOn = optNullableBool("rearDefrostOn"),
            steeringHeatOn = optNullableBool("steeringHeatOn"),
            seatHeating = seatHeating,
            seatVentilating = seatVentilating,
            fridgeEquipped = o.optBoolean("fridgeEquipped"),
            fridgeTempC = optNullableDouble("fridgeTempC"),
            tyres = tyres,
        )
    }

    private fun encodeWidgetSnapshot(s: CachedWidgetSnapshot): String {
        val o = JSONObject()
        o.put("vehicleName", s.vehicleName)
        o.put("vehicleKey", s.vehicleKey)
        o.put("vinMasked", s.vinMasked)
        o.put("platform", s.platform.name)
        o.put("supportControl", s.supportControl)
        o.put("powertrain", s.powertrain.name)
        s.primaryRangeKm?.let { o.put("primaryRangeKm", it) }
        s.socPercent?.let { o.put("socPercent", it) }
        s.evRangeKm?.let { o.put("evRangeKm", it) }
        s.fuelPercent?.let { o.put("fuelPercent", it) }
        s.fuelRangeKm?.let { o.put("fuelRangeKm", it) }
        s.doorLocked?.let { o.put("doorLocked", it) }
        o.put("windowsState", JSONObject(s.windowsState))
        s.acOn?.let { o.put("acOn", it) }
        s.cabinTempC?.let { o.put("cabinTempC", it) }
        o.put("isCharging", s.isCharging)
        s.chargingPowerKw?.let { o.put("chargingPowerKw", it) }
        s.remainingChargeMin?.let { o.put("remainingChargeMin", it) }
        o.put("fetchedAtMs", s.fetchedAtMs)
        o.put("isDemo", s.isDemo)
        o.put("carModel", s.carModel.id)
        o.put("carPaint", s.carPaint.name)
        s.acTargetTempC?.let { o.put("acTargetTempC", it) }
        o.put("dcGunConnected", s.dcGunConnected)
        o.put("acGunConnected", s.acGunConnected)
        s.odometerKm?.let { o.put("odometerKm", it) }
        s.batteryTempC?.let { o.put("batteryTempC", it) }
        s.avgElecKwh100km?.let { o.put("avgElecKwh100km", it) }
        s.avgFuelL100km?.let { o.put("avgFuelL100km", it) }
        val doorsObj = JSONObject()
        s.doorsOpen.forEach { (k, v) -> doorsObj.put(k, v) }
        o.put("doorsOpen", doorsObj)
        s.trunkLocked?.let { o.put("trunkLocked", it) }
        s.sentinelMode?.let { o.put("sentinelMode", it) }
        s.tyreMinBar?.let { o.put("tyreMinBar", it) }
        s.tyreMaxBar?.let { o.put("tyreMaxBar", it) }
        if (s.tyreAlertLabel.isNotEmpty()) o.put("tyreAlertLabel", s.tyreAlertLabel)
        s.frontDefrostOn?.let { o.put("frontDefrostOn", it) }
        s.steeringHeatOn?.let { o.put("steeringHeatOn", it) }
        if (s.seatHeatOn) o.put("seatHeatOn", true)
        if (s.seatVentOn) o.put("seatVentOn", true)
        s.engineRunning?.let { o.put("engineRunning", it) }
        o.put("supportedSlots", s.supportedSlots.joinToString(",") { it.id })
        return o.toString()
    }

    private fun decodeWidgetSnapshot(raw: String): CachedWidgetSnapshot {
        val o = JSONObject(raw)
        fun optInt(k: String): Int? = if (o.has(k) && !o.isNull(k)) o.optInt(k) else null
        fun optDouble(k: String): Double? = if (o.has(k) && !o.isNull(k)) o.optDouble(k) else null
        fun optBool(k: String): Boolean? = if (o.has(k) && !o.isNull(k)) o.optBoolean(k) else null
        val powertrain = PowertrainType.entries.firstOrNull { it.name == o.optString("powertrain") }
            ?: PowertrainType.PHEV
        val parsedSlots = if (o.has("supportedSlots") && !o.isNull("supportedSlots")) {
            o.optString("supportedSlots")
                .split(",")
                .mapNotNull { QuickControlSlot.fromId(it.trim()) }
        } else {
            QuickControlSlot.entries.filter {
                (powertrain != PowertrainType.ICE || it != QuickControlSlot.ChargeToggle) &&
                    (powertrain != PowertrainType.BEV || it != QuickControlSlot.EngineStart)
            }
        }
        return CachedWidgetSnapshot(
            vehicleName = o.optString("vehicleName", "奇瑞车辆"),
            vehicleKey = o.optString("vehicleKey"),
            vinMasked = o.optString("vinMasked"),
            platform = PlatformKind.entries.firstOrNull { it.name == o.optString("platform") }
                ?: PlatformKind.NTSP_V3,
            supportControl = o.optBoolean("supportControl", false),
            powertrain = powertrain,
            primaryRangeKm = optInt("primaryRangeKm"),
            socPercent = optInt("socPercent"),
            evRangeKm = optInt("evRangeKm"),
            fuelPercent = optInt("fuelPercent"),
            fuelRangeKm = optInt("fuelRangeKm"),
            doorLocked = optBool("doorLocked"),
            windowsState = readWindows(o),
            acOn = optBool("acOn"),
            cabinTempC = optDouble("cabinTempC"),
            isCharging = powertrain != PowertrainType.ICE && o.optBoolean("isCharging", false),
            chargingPowerKw = optDouble("chargingPowerKw"),
            remainingChargeMin = optInt("remainingChargeMin"),
            fetchedAtMs = o.optLong("fetchedAtMs", 0L),
            isDemo = o.optBoolean("isDemo", true),
            carModel = CarModelPreset.fromStored(o.optString("carModel"))
                ?: matchCarModelPreset(o.optString("vehicleName")),
            carPaint = CarPaintStyle.entries.firstOrNull { it.name == o.optString("carPaint") }
                ?: CarPaintStyle.ObsidianBlack,
            acTargetTempC = optDouble("acTargetTempC"),
            dcGunConnected = powertrain != PowertrainType.ICE && o.optBoolean("dcGunConnected", false),
            acGunConnected = powertrain != PowertrainType.ICE && o.optBoolean("acGunConnected", false),
            odometerKm = optInt("odometerKm"),
            batteryTempC = optDouble("batteryTempC"),
            avgElecKwh100km = optDouble("avgElecKwh100km"),
            avgFuelL100km = optDouble("avgFuelL100km"),
            doorsOpen = buildMap {
                val doors = o.optJSONObject("doorsOpen")
                doors?.keys()?.forEach { key -> put(key, doors.optBoolean(key)) }
            },
            trunkLocked = optBool("trunkLocked"),
            sentinelMode = optBool("sentinelMode"),
            tyreMinBar = optDouble("tyreMinBar"),
            tyreMaxBar = optDouble("tyreMaxBar"),
            tyreAlertLabel = o.optString("tyreAlertLabel"),
            frontDefrostOn = optBool("frontDefrostOn"),
            steeringHeatOn = optBool("steeringHeatOn"),
            seatHeatOn = o.optBoolean("seatHeatOn", false),
            seatVentOn = o.optBoolean("seatVentOn", false),
            engineRunning = optBool("engineRunning"),
            supportedSlots = parsedSlots,
        )
    }

    private fun readWindows(json: JSONObject): Map<String, String> = buildMap {
        val windows = json.optJSONObject("windowsState") ?: return@buildMap
        windows.keys().forEach { key -> put(key, windows.optString(key)) }
    }
}
