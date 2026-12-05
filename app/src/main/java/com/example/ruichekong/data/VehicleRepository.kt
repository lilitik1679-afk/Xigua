package com.example.ruichekong.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.core.content.pm.PackageInfoCompat
import com.chery.sdk.AuthExpiredException
import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.CacheMode
import com.chery.sdk.CherySdk
import com.chery.sdk.CommandTicket
import com.chery.sdk.CommandUncertainException
import com.chery.sdk.ControlAction
import com.chery.sdk.ControlEventType
import com.chery.sdk.DeviceBindRequiredException
import com.chery.sdk.MessageFolder
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.ProtocolFormatException
import com.chery.sdk.RateLimitException
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.TransportException
import com.chery.sdk.UnsupportedPlatformException
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import com.chery.sdk.crypto.CheryCrypto
import com.example.ruichekong.ui.components.RuiCarBitmapCache
import com.example.ruichekong.ui.components.isIgnoringBatteryOptimizations
import com.example.ruichekong.widget.RuiCarWidgetUpdater
import com.example.ruichekong.widget.RuiWidgetScheduler
import com.example.ruichekong.widget.WidgetFormat
import com.example.ruichekong.widget.formatWidgetBounds
import com.example.ruichekong.widget.resolveDefaultHomeLauncherPackage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 全局统一车控数据仓库：
 * - 单例托管 CherySdk 与 DataStore 持久化
 * - 已登录时走真实奇瑞极速接口（FAST 首屏秒开 / LIVE 主动刷新 / 流式控车不重试）
 * - 未登录时提供三动力（插混/纯电/燃油）完整交互演示，登录后立即无感切至实车数据
 * - 每次车况或控车终态更新均同步写入 DataStore 并刷新全部桌面小组件
 */
@Stable
class VehicleRepository(
    private val context: Context,
    private val cherySdk: CherySdk,
    val preferencesStore: RuiPreferencesStore,
    private val appScope: CoroutineScope,
    val diagnosticLogger: RuiDiagnosticLogger = RuiDiagnosticLogger(),
) {
    private val _uiState = MutableStateFlow(RuiUiState())
    val uiState: StateFlow<RuiUiState> = _uiState.asStateFlow()

    private val _notifications = MutableStateFlow(NotificationCenterState())
    val notifications: StateFlow<NotificationCenterState> = _notifications.asStateFlow()

    private val _tripFootprint = MutableStateFlow(TripFootprintState())
    val tripFootprint: StateFlow<TripFootprintState> = _tripFootprint.asStateFlow()

    private val accountClient by lazy { CheryAccountClient(cherySdk.config.bffBase) }
    private val profileMutex = Mutex()
    private val notificationMutex = Mutex()
    private val tripMutex = Mutex()
    private var profileRevision = -1L
    private var nextProfileReadAt = 0L
    private var lastUnreadCheckAtMs = 0L

    // 接单、标记忙碌和处理回执在同一串行调度器上；等待网络时仍可处理后续点击。
    private val controlDispatcher = Dispatchers.IO.limitedParallelism(1)
    @Volatile
    private var activeControlJob: Job? = null
    private var loggingOut = false
    private var widgetUpdateJob: Job? = null
    private var foregroundAutoRefreshJob: Job? = null
    @Volatile
    private var isAppInForeground = false
    @Volatile
    private var rateLimitCooldownUntilMs = 0L
    @Volatile
    private var lastCloudRefreshAtMs = 0L
    private val enrichedDetailVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedZhiyunMenuVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedZhiyunUserInfoVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedLegacyV2PermsVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedLegacyV2TripExportVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val loggedGen2CabinAirSkipVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val lastAirProbeAtMsByVin = ConcurrentHashMap<String, Long>()
    private val airHintsByVin = ConcurrentHashMap<String, AirStatusCabinHints>()
    private val confirmedCabinOverlayByVin = ConcurrentHashMap<String, ConfirmedCabinOverlay>()
    private val lastRawStatePayloadByVin = ConcurrentHashMap<String, String>()
    @Volatile
    private var lastConnectivitySummary: String? = null

    private fun isCabinControlAction(action: ControlAction): Boolean = when (action) {
        is ControlAction.SeatThermal,
        is ControlAction.MultiSeatThermal,
        is ControlAction.SteeringWheelHeat,
        is ControlAction.FrontWindshield,
        is ControlAction.RearWindowDefrost,
        is ControlAction.Climate,
        is ControlAction.QuickCool,
        is ControlAction.QuickHeat,
        -> true
        else -> false
    }

    private fun reconcileWithConfirmedCabinOverlay(
        vinKey: String,
        state: VehicleState,
        source: String,
    ): VehicleState {
        val nowMs = System.currentTimeMillis()
        val overlay = confirmedCabinOverlayByVin[vinKey] ?: return state
        val (reconciled, remaining, preserved) = reconcileVehicleStateWithCabinOverlay(state, overlay, nowMs)
        if (remaining == null) {
            confirmedCabinOverlayByVin.remove(vinKey)
        } else {
            confirmedCabinOverlayByVin[vinKey] = remaining
        }
        if (preserved.isNotEmpty()) {
            diagnosticLogger.info(
                "CABIN_SYNC",
                "preserved confirmed cabin state against stale $source vin=${state.vinMasked} fields=[${preserved.joinToString(",")}]",
            )
        }
        return reconciled
    }

    private fun describeVehicleForLog(v: VehicleInfo): String =
        "vin=${v.vinMasked} name=${v.vehicleName} platform=${v.platform}(raw=${v.platformRaw}) typeId=${v.vehicleTypeId} supportControl=${v.supportControl} auth=${v.authMethods}"

    private fun describeControlActionForLog(action: ControlAction): String = when (action) {
        ControlAction.Lock -> "Lock"
        ControlAction.Unlock -> "Unlock"
        ControlAction.WindowOpen -> "WindowOpen"
        ControlAction.WindowClose -> "WindowClose"
        ControlAction.WindowVent -> "WindowVent"
        ControlAction.TailgateOpen -> "TailgateOpen"
        ControlAction.TailgateClose -> "TailgateClose"
        ControlAction.EngineStop -> "EngineStop"
        is ControlAction.EngineStart -> "EngineStart(min=${action.minutes})"
        is ControlAction.FindCar -> "FindCar(extra=${action.extraParams.size})"
        is ControlAction.Climate -> "Climate(on=${action.turnOn},temp=${action.temperatureC},min=${action.minutes},defrost=${action.frontDefrosting},purify=${action.airPurify},seats=${action.seatThermal.size})"
        is ControlAction.QuickCool -> "QuickCool(on=${action.turnOn},temp=${action.temperatureC},min=${action.minutes},ventSeats=${action.seatVentPositions.size})"
        is ControlAction.QuickHeat -> "QuickHeat(on=${action.turnOn},temp=${action.temperatureC},min=${action.minutes},frontDefrost=${action.frontWindshield},rearDefrost=${action.rearDefrost},steer=${action.steeringWheel},heatSeats=${action.seatHeatPositions.size})"
        is ControlAction.SeatThermal -> "SeatThermal(pos=${action.position.stateKey},mode=${action.mode.name},lv=${action.level},min=${action.minutes},fallback=${action.autoFallbackToAirOnNoPermission})"
        is ControlAction.MultiSeatThermal -> "MultiSeatThermal(seats=${action.seats.entries.joinToString(",") { "${it.key.first.stateKey}:${it.key.second.name}=${it.value}" }},min=${action.minutes},fallback=${action.autoFallbackToAirOnNoPermission})"
        is ControlAction.SteeringWheelHeat -> "SteeringWheelHeat(on=${action.turnOn})"
        is ControlAction.FrontWindshield -> "FrontWindshield(on=${action.turnOn},min=${action.minutes})"
        is ControlAction.RearWindowDefrost -> "RearWindowDefrost(on=${action.turnOn},min=${action.minutes})"
        is ControlAction.SentinelMode -> "SentinelMode(on=${action.turnOn})"
        is ControlAction.ChargeStartStop -> "ChargeStartStop(start=${action.start})"
        is ControlAction.TripSwitch -> "TripSwitch(enabled=${action.enabled})"
        is ControlAction.Raw -> "Raw(path=${action.kindOrPath},params=${RuiLogSanitizer.sanitizePayload(action.params, maxChars = 400)})"
        else -> action.javaClass.simpleName
    }

    private fun platformPriority(v: VehicleInfo): Int = when (v.platform) {
        PlatformKind.NTSP_V3 -> 40
        PlatformKind.LEGACY_TSP_V2 -> 30
        PlatformKind.ZHIYUN_V0300 -> 20
        PlatformKind.UNSUPPORTED -> 10
    } + if (v.isRemoteControlSupported) 5 else 0

    /**
     * 当同一台车同时出现在奇瑞主通道（NTSP/二代直连）与智云通道时，按 VIN 去重并优先保留支持远控的直连通道，
     * 同时继承更清晰的正式车名，避免切换登录方式后旧智云只读记录覆盖新直连通道。
     */
    private fun deduplicateVehiclesByVin(list: List<VehicleInfo>): List<VehicleInfo> {
        val byVin = linkedMapOf<String, VehicleInfo>()
        for (v in list) {
            val key = v.vinKey.ifBlank { v.vin }
            val existing = byVin[key]
            if (existing == null) {
                byVin[key] = v
            } else {
                val winner = if (platformPriority(v) > platformPriority(existing)) v else existing
                val loser = if (winner === v) existing else v
                byVin[key] = if (shouldUpgradeVehicleModelName(winner.vehicleName, loser.vehicleName)) {
                    winner.copy(vehicleName = loser.vehicleName)
                } else {
                    winner
                }
            }
        }
        return byVin.values.toList()
    }

    private suspend fun upgradeVehicleModelNameIfBetter(vinKey: String, candidateName: String?) {
        val cleanName = candidateName?.trim().orEmpty()
        if (cleanName.isEmpty()) return
        val curSnap = _uiState.value
        val baseVehicle = curSnap.selectedVehicle?.takeIf { it.vinKey == vinKey }
            ?: curSnap.vehicles.firstOrNull { it.vinKey == vinKey }
            ?: return
        if (!shouldUpgradeVehicleModelName(baseVehicle.vehicleName, cleanName)) return

        val upgraded = baseVehicle.copy(vehicleName = cleanName)
        var isStillSelected = false
        _uiState.update { cur ->
            if (cur.isDemoMode) return@update cur
            val nextVehicles = cur.vehicles.map { if (it.vinKey == upgraded.vinKey) upgraded else it }
            val nextSelected = if (cur.selectedVehicle?.vinKey == upgraded.vinKey) {
                isStillSelected = true
                upgraded
            } else {
                cur.selectedVehicle
            }
            cur.copy(vehicles = nextVehicles, selectedVehicle = nextSelected)
        }
        if (isStillSelected) {
            val snap = _uiState.value
            preferencesStore.saveSelectedVehicle(upgraded)
            preloadVehicleArtwork(upgraded, snap.settings)
            snap.vehicleState?.let { st ->
                val nextPt = detectPowertrain(st, snap.permissions, upgraded)
                val nextCaps = resolveVehicleControlCapabilities(
                    state = st,
                    permissions = snap.permissions,
                    powertrain = nextPt,
                    isDemoMode = false,
                    vehiclePlatform = upgraded.platform,
                )
                _uiState.update { cur ->
                    if (cur.selectedVehicle?.vinKey == upgraded.vinKey) {
                        cur.copy(powertrain = nextPt, controlCapabilities = nextCaps)
                    } else cur
                }
                preferencesStore.saveLastVehicleState(upgraded, st, snap.settings, isDemo = false, permissions = snap.permissions)
            }
            scheduleWidgetRefresh()
        }
    }

    private suspend fun applyZhiyunAuthorityPermissions(vehicle: VehicleInfo, payload: Any?) {
        val zyPerms = parseZhiyunAuthorityPermissions(payload)
        if (zyPerms.isEmpty()) return
        var applied = false
        _uiState.update { cur ->
            if (cur.isDemoMode || cur.selectedVehicle?.vinKey != vehicle.vinKey) return@update cur
            applied = true
            val st = cur.vehicleState
            val sdkCaps = cherySdk.resolveCapabilities(vehicle, zyPerms, st)
            val nextPt = st?.let { detectPowertrain(it, zyPerms, cur.selectedVehicle) } ?: cur.powertrain
            cur.copy(
                permissions = zyPerms,
                powertrain = nextPt,
                sdkCapabilities = sdkCaps,
                cabinCapabilities = resolveCabinCapabilities(
                    state = st,
                    permissions = zyPerms,
                    isDemoMode = false,
                    seatOverride = cur.settings.seatLayoutOverrides[vehicle.vinKey] ?: SeatLayoutOverride.Auto,
                    vehiclePlatform = vehicle.platform,
                    airHints = airHintsByVin[vehicle.vinKey],
                    deniedSeatChannels = cur.settings.deniedSeatChannels[vehicle.vinKey].orEmpty(),
                    sdkCapabilities = sdkCaps,
                ),
                controlCapabilities = resolveVehicleControlCapabilities(
                    state = st,
                    permissions = zyPerms,
                    powertrain = nextPt,
                    isDemoMode = false,
                    vehiclePlatform = vehicle.platform,
                    sdkCapabilities = sdkCaps,
                ),
            )
        }
        if (applied) {
            preferencesStore.saveLastPermissions(zyPerms)
            val snap = _uiState.value
            snap.vehicleState?.let { st ->
                preferencesStore.saveLastVehicleState(
                    snap.selectedVehicle,
                    st,
                    snap.settings,
                    isDemo = false,
                    permissions = zyPerms,
                )
                scheduleWidgetRefresh()
            }
        }
    }

    /**
     * 智云车辆仅只读采集一次控制菜单（serviceType=969），用于写入脱敏诊断日志与解析真实远控能力，绝不下发任何控车指令。
     */
    private fun probeZhiyunControlMenuAsync(vehicle: VehicleInfo) {
        if (!cherySdk.session.hasZhiyun || vehicle.platform != PlatformKind.ZHIYUN_V0300 || vehicle.vin.isBlank()) return
        if (!probedZhiyunMenuVinKeys.add(vehicle.vinKey)) return
        appScope.launch {
            runCatching {
                cherySdk.getZhiyunControlMenu(vehicle.vin).first
            }.onSuccess { payload ->
                diagnosticLogger.info(
                    "ZHIYUN_969",
                    "vin=${vehicle.vinMasked} menu=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 5600, maxDepth = 10)}",
                )
                diagnosticLogger.info(
                    "ZHIYUN_969_NODES",
                    "vin=${vehicle.vinMasked} nodes=${RuiLogSanitizer.summarizeZhiyunAuthorityTree(payload)}",
                )
                applyZhiyunAuthorityPermissions(vehicle, payload)
            }.onFailure { err ->
                probedZhiyunMenuVinKeys.remove(vehicle.vinKey)
                diagnosticLogger.warn(
                    "ZHIYUN_969",
                    "vin=${vehicle.vinMasked} failed=${RuiLogSanitizer.describeThrowable(err)}",
                )
            }
        }
    }

    /**
     * 智云车辆只读查询一次用户信息（serviceType=112），尝试补全「智云车辆 #1」缺失的真实车型名称并写入脱敏诊断日志。
     */
    private fun probeZhiyunUserInfoAsync(vehicle: VehicleInfo) {
        if (!cherySdk.session.hasZhiyun || vehicle.platform != PlatformKind.ZHIYUN_V0300 || vehicle.vin.isBlank()) return
        if (!probedZhiyunUserInfoVinKeys.add(vehicle.vinKey)) return
        appScope.launch {
            runCatching {
                cherySdk.getZhiyunUserInfo().first
            }.onSuccess { payload ->
                val extracted = extractBestModelNameFromDetailPayload(payload)
                diagnosticLogger.info(
                    "ZHIYUN_112",
                    "vin=${vehicle.vinMasked} extracted=$extracted payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 4800, maxDepth = 10)}",
                )
                if (extracted != null) {
                    upgradeVehicleModelNameIfBetter(vehicle.vinKey, extracted)
                }
            }.onFailure { err ->
                probedZhiyunUserInfoVinKeys.remove(vehicle.vinKey)
                diagnosticLogger.warn(
                    "ZHIYUN_112",
                    "vin=${vehicle.vinMasked} failed=${RuiLogSanitizer.describeThrowable(err)}",
                )
            }
        }
    }

    private suspend fun applyLegacyV2Permissions(vehicle: VehicleInfo, nodes: List<PermissionNode>) {
        if (nodes.isEmpty()) return
        var applied = false
        _uiState.update { cur ->
            if (cur.isDemoMode || cur.selectedVehicle?.vinKey != vehicle.vinKey) return@update cur
            applied = true
            val st = cur.vehicleState
            val sdkCaps = cherySdk.resolveCapabilities(vehicle, nodes, st)
            val nextPt = st?.let { detectPowertrain(it, nodes, cur.selectedVehicle) } ?: cur.powertrain
            cur.copy(
                permissions = nodes,
                powertrain = nextPt,
                sdkCapabilities = sdkCaps,
                cabinCapabilities = resolveCabinCapabilities(
                    state = st,
                    permissions = nodes,
                    isDemoMode = false,
                    seatOverride = cur.settings.seatLayoutOverrides[vehicle.vinKey] ?: SeatLayoutOverride.Auto,
                    vehiclePlatform = vehicle.platform,
                    airHints = airHintsByVin[vehicle.vinKey],
                    deniedSeatChannels = cur.settings.deniedSeatChannels[vehicle.vinKey].orEmpty(),
                    sdkCapabilities = sdkCaps,
                ),
                controlCapabilities = resolveVehicleControlCapabilities(
                    state = st,
                    permissions = nodes,
                    powertrain = nextPt,
                    isDemoMode = false,
                    vehiclePlatform = vehicle.platform,
                    sdkCapabilities = sdkCaps,
                ),
            )
        }
        if (applied) {
            preferencesStore.saveLastPermissions(nodes)
            val snap = _uiState.value
            snap.vehicleState?.let { st ->
                preferencesStore.saveLastVehicleState(
                    snap.selectedVehicle,
                    st,
                    snap.settings,
                    isDemo = false,
                    permissions = nodes,
                )
                scheduleWidgetRefresh()
            }
        }
    }

    /**
     * 只读探测第 2 代雄狮（platform=1）权限树：
     * 优先按 `appRoleTypeList=[1]` + `vehicleTypeId` 请求；若云端返回空数组，仅补做一次去 `vehicleTypeId`
     *（并合并账号 `authMethods` 角色）的只读回退探测，绝不下发任何控车指令。
     */
    private suspend fun fetchLegacyV2PermissionsWithFallback(
        vehicle: VehicleInfo,
    ): Pair<Any?, List<PermissionNode>> {
        val primaryExtra = buildMap<String, Any?> {
            put("appRoleTypeList", listOf(1))
            if (vehicle.vehicleTypeId.isNotBlank()) {
                put("vehicleTypeId", vehicle.vehicleTypeId)
            }
        }
        val primaryPayload = cherySdk.callLegacyV2Data(
            "/cheryAppData/baseData/vehicle/permissionList",
            vehicle.vin,
            primaryExtra,
        ).first
        val primaryNodes = parseLegacyV2Permissions(primaryPayload)
        if (primaryNodes.isNotEmpty()) {
            return primaryPayload to primaryNodes
        }
        val altRoles = vehicle.authMethods.filter { it > 0 }.distinct().ifEmpty { listOf(1) }
        val shouldTryFallback = vehicle.vehicleTypeId.isNotBlank() || altRoles != listOf(1)
        if (!shouldTryFallback) {
            return primaryPayload to primaryNodes
        }
        val fallbackRes = runCatching {
            cherySdk.callLegacyV2Data(
                "/cheryAppData/baseData/vehicle/permissionList",
                vehicle.vin,
                mapOf("appRoleTypeList" to altRoles),
            ).first
        }
        val fallbackPayload = fallbackRes.getOrNull()
        val fallbackNodes = fallbackPayload?.let(::parseLegacyV2Permissions).orEmpty()
        if (fallbackNodes.isNotEmpty()) {
            diagnosticLogger.info(
                "LEGACY_V2_PERMS",
                "fallback-hit vin=${vehicle.vinMasked} roles=$altRoles count=${fallbackNodes.size}",
            )
            return fallbackPayload to fallbackNodes
        }
        diagnosticLogger.info(
            "LEGACY_V2_PERMS",
            "fallback-empty vin=${vehicle.vinMasked} roles=$altRoles err=${fallbackRes.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"}",
        )
        return primaryPayload to primaryNodes
    }

    /**
     * 第 2 代雄狮（platform=1）只读采集一次 `/cheryAppData/baseData/vehicle/permissionList` 原始结构：
     * 兼容外层列表包装键以补足 SDK 权限树为空的问题，并写入脱敏诊断日志，绝不下发任何控车指令。
     */
    private fun probeLegacyV2PermissionsAsync(vehicle: VehicleInfo) {
        if (!cherySdk.session.hasNtspSdk || vehicle.platform != PlatformKind.LEGACY_TSP_V2 || vehicle.vin.isBlank()) return
        if (!probedLegacyV2PermsVinKeys.add(vehicle.vinKey)) return
        appScope.launch {
            runCatching {
                fetchLegacyV2PermissionsWithFallback(vehicle)
            }.onSuccess { (payload, nodes) ->
                diagnosticLogger.info(
                    "LEGACY_V2_PERMS",
                    "vin=${vehicle.vinMasked} typeId=${vehicle.vehicleTypeId} payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 8000, maxDepth = 10)}",
                )
                diagnosticLogger.info(
                    "LEGACY_V2_PERMS_NODES",
                    "vin=${vehicle.vinMasked} count=${nodes.size} nodes=[${nodes.take(120).joinToString(",") { "${it.code}:${it.text}" }}]",
                )
                applyLegacyV2Permissions(vehicle, nodes)
            }.onFailure { err ->
                probedLegacyV2PermsVinKeys.remove(vehicle.vinKey)
                diagnosticLogger.warn(
                    "LEGACY_V2_PERMS",
                    "vin=${vehicle.vinMasked} typeId=${vehicle.vehicleTypeId} failed=${RuiLogSanitizer.describeThrowable(err)}",
                )
            }
        }
    }

    private fun scheduleWidgetRefresh() {
        widgetUpdateJob?.cancel()
        widgetUpdateJob = appScope.launch {
            delay(80L)
            RuiCarWidgetUpdater.requestUpdate(context)
        }
    }

    private fun preloadVehicleArtwork(vehicle: VehicleInfo?, settings: RuiUserSettings) {
        val model = resolveCarModelPreset(
            vehicle = vehicle,
            customNames = settings.customVehicleNames,
            modelOverrides = settings.carModelOverrides,
        )
        appScope.launch {
            runCatching {
                RuiCarBitmapCache.preload(context, model, settings.carPaint, isWidget = false)
                RuiCarBitmapCache.preload(context, model, settings.carPaint, isWidget = true)
            }
        }
    }

    private fun isUaaRefreshTokenRejected(err: Throwable?): Boolean {
        if (err == null) return false
        if (err is AuthExpiredException) return true
        val biz = err as? BusinessRejectedException ?: return false
        val msg = "${biz.operation} ${biz.serverMessage} ${biz.message.orEmpty()}"
        return msg.contains("refresh-token", ignoreCase = true) ||
            msg.contains("Access token query failed", ignoreCase = true)
    }

    /**
     * 登录后按需读取一次奇瑞 BFF detail-simple（若全空则只读回退 SDK 1.4.0 getTspVehicleInfo），
     * 补全列表接口仅返回内部代号（如 T18 / T18FL3 / T28PHEV）时的完整官方车系名，
     * 确保首页车名、实车模型图与桌面小组件全链路精准匹配。
     */
    private fun enrichVehicleModelFromDetailAsync(vehicle: VehicleInfo) {
        if (!cherySdk.session.hasNtspSdk || vehicle.vin.isBlank()) return
        if (!needsDetailModelEnrichment(vehicle)) return
        if (!enrichedDetailVinKeys.add(vehicle.vinKey)) return
        appScope.launch {
            val detailRes = runCatching {
                cherySdk.getVehicleDetailSimple(vehicle.vin).first
            }
            val detailErr = detailRes.exceptionOrNull()
            if (detailErr != null) {
                diagnosticLogger.warn(
                    "DETAIL",
                    "detail-simple failed vin=${vehicle.vinMasked} ${RuiLogSanitizer.describeThrowable(detailErr)}",
                )
            }
            val detailPayload = detailRes.getOrNull()
            var bestName = detailPayload?.let(::extractBestModelNameFromDetailPayload)
            if (detailPayload != null) {
                diagnosticLogger.info(
                    "DETAIL",
                    "detail-simple vin=${vehicle.vinMasked} platform=${vehicle.platform} extracted=$bestName payload=${RuiLogSanitizer.sanitizePayload(detailPayload, maxChars = 2400)}",
                )
            }
            if ((bestName == null || vehicle.platform == PlatformKind.LEGACY_TSP_V2) && !isUaaRefreshTokenRejected(detailErr)) {
                val tspPayload = runCatching {
                    cherySdk.getTspVehicleInfo(vehicle.vin).first
                }.onFailure { err ->
                    diagnosticLogger.warn(
                        "DETAIL",
                        "tspVehicleInfo failed vin=${vehicle.vinMasked} ${RuiLogSanitizer.describeThrowable(err)}",
                    )
                }.getOrNull()
                if (tspPayload != null) {
                    val tspBest = extractBestModelNameFromDetailPayload(tspPayload)
                    if (bestName == null) bestName = tspBest
                    diagnosticLogger.info(
                        "DETAIL",
                        "tspVehicleInfo vin=${vehicle.vinMasked} platform=${vehicle.platform} extracted=$tspBest payload=${RuiLogSanitizer.sanitizePayload(tspPayload, maxChars = 2400)}",
                    )
                }
            }
            if (bestName != null) {
                upgradeVehicleModelNameIfBetter(vehicle.vinKey, bestName)
            }
        }
    }

    /**
     * 冷启动只读本地缓存，立即可用（小组件控车 Worker 也会等待它）。
     * 云端刷新交给 [onAppForeground]，避免桌面小组件在后台唤醒进程时重复请求。
     */
    fun initialize(autoRefreshCloud: Boolean = false) {
        appScope.launch {
            val bundle = preferencesStore.loadColdStartBundle()
            val settings = bundle.settings
            val session = cherySdk.session
            val loggedIn = session.hasNtspSdk ||
                session.appAccessToken.isNotBlank() ||
                session.refreshToken.isNotBlank() ||
                session.hasZhiyun

            if (loggedIn) {
                val cachedVehicle = bundle.selectedVehicle
                diagnosticLogger.info(
                    "INIT",
                    "loggedIn=true hasNtsp=${session.hasNtspSdk} hasZhiyun=${session.hasZhiyun} hasRefresh=${session.refreshToken.isNotBlank()} legacyGw=${session.zhiyunUseLegacyGateway} cached=${cachedVehicle?.let(::describeVehicleForLog)}",
                )
                if (cachedVehicle != null) {
                    cherySdk.registerVehicle(cachedVehicle)
                    preloadVehicleArtwork(cachedVehicle, settings)
                }
                val cachedState = bundle.lastState?.let(::sanitizeVehicleState)
                val cachedPermissions = bundle.lastPermissions
                val initialSdkCaps = cachedVehicle?.let { cherySdk.resolveCapabilities(it, cachedPermissions, cachedState) }
                val initialPowertrain = cachedState?.let { detectPowertrain(it, cachedPermissions, cachedVehicle) }
                    ?: inferPowertrainHintFromVehicle(cachedVehicle, PowertrainType.ICE)
                val initialControlCaps = resolveVehicleControlCapabilities(
                    state = cachedState,
                    permissions = cachedPermissions,
                    powertrain = initialPowertrain,
                    isDemoMode = false,
                    vehiclePlatform = cachedVehicle?.platform,
                    sdkCapabilities = initialSdkCaps,
                )
                _uiState.update {
                    it.copy(
                        isInitialized = true,
                        isLoggedIn = true,
                        isDemoMode = false,
                        accountPhoneMasked = CheryCrypto.maskPhone(session.phone),
                        accountRevision = it.accountRevision + 1,
                        accountProfile = null,
                        vehicles = listOfNotNull(cachedVehicle),
                        selectedVehicle = cachedVehicle,
                        vehicleState = cachedState,
                        powertrain = initialPowertrain,
                        permissions = cachedPermissions,
                        sdkCapabilities = initialSdkCaps,
                        cabinComfort = syncCabinComfortFromState(cachedState, it.cabinComfort),
                        cabinCapabilities = resolveCabinCapabilities(
                            state = cachedState,
                            permissions = cachedPermissions,
                            isDemoMode = false,
                            seatOverride = settings.seatLayoutOverrides[cachedVehicle?.vinKey] ?: SeatLayoutOverride.Auto,
                            vehiclePlatform = cachedVehicle?.platform,
                            deniedSeatChannels = settings.deniedSeatChannels[cachedVehicle?.vinKey].orEmpty(),
                            sdkCapabilities = initialSdkCaps,
                        ),
                        controlCapabilities = initialControlCaps,
                        settings = settings,
                    )
                }
                RuiWidgetScheduler.syncSchedule(context, settings)
                refreshNotificationUnreadCount()
                if (autoRefreshCloud) {
                    val needsMetadataRefresh = cachedVehicle == null ||
                        (cachedVehicle.platform == PlatformKind.LEGACY_TSP_V2 && !cachedVehicle.supportControl)
                    refreshFromCloud(mode = CacheMode.FAST, refreshVehiclesFirst = needsMetadataRefresh)
                }
            } else {
                applyDemoMode(settings)
            }
        }
    }

    /** 应用回到前台：静默刷新车况并启动前台自适应静默保鲜（充电中 30s / 活动态 45s / 停放态 90s），同时自检小组件同步链。 */
    fun onAppForeground() {
        isAppInForeground = true
        appScope.launch {
            val ui = _uiState.first { it.isInitialized }
            if (!ui.isLoggedIn || ui.isDemoMode) return@launch
            ui.selectedVehicle?.let { v ->
                enrichVehicleModelFromDetailAsync(v)
                probeLegacyV2PermissionsAsync(v)
                probeZhiyunControlMenuAsync(v)
                probeZhiyunUserInfoAsync(v)
            }
            val syncMeta = preferencesStore.loadSyncMeta()
            if (syncMeta.rateLimitUntilMs > rateLimitCooldownUntilMs) {
                rateLimitCooldownUntilMs = syncMeta.rateLimitUntilMs
            }
            val nowMs = System.currentTimeMillis()
            if (nowMs >= rateLimitCooldownUntilMs && SystemClock.elapsedRealtime() - lastCloudRefreshAtMs >= 15_000L) {
                refreshFromCloud(mode = CacheMode.FAST, refreshVehiclesFirst = ui.selectedVehicle == null, silent = true)
            }
            val latest = _uiState.value
            val charging = latest.powertrain != PowertrainType.ICE && latest.vehicleState?.isCharging == true
            RuiWidgetScheduler.syncSchedule(context, latest.settings, isCharging = charging)
            if (isAppInForeground) {
                startForegroundAutoRefresh()
            }
        }
    }

    /** 应用退到后台：立即停止前台静默保鲜轮询，并将充电状态同步到桌面小组件后台闹钟调度。 */
    fun onAppBackground() {
        isAppInForeground = false
        foregroundAutoRefreshJob?.cancel()
        foregroundAutoRefreshJob = null
        val snap = _uiState.value
        if (snap.isInitialized && snap.isLoggedIn && !snap.isDemoMode) {
            val charging = snap.powertrain != PowertrainType.ICE && snap.vehicleState?.isCharging == true
            RuiWidgetScheduler.syncSchedule(context, snap.settings, isCharging = charging)
        }
    }

    private fun startForegroundAutoRefresh() {
        foregroundAutoRefreshJob?.cancel()
        foregroundAutoRefreshJob = appScope.launch {
            while (isAppInForeground) {
                val snap = _uiState.value
                val intervalMs = resolveForegroundSilentRefreshIntervalMs(snap.vehicleState, snap.powertrain)
                delay(intervalMs)
                if (!isAppInForeground) break
                val cur = _uiState.value
                if (!cur.isLoggedIn || cur.isDemoMode || cur.selectedVehicle == null) continue
                if (cur.controlProgress.inProgress || cur.isRefreshing) continue
                val nowMs = System.currentTimeMillis()
                if (nowMs < rateLimitCooldownUntilMs) continue
                if (SystemClock.elapsedRealtime() - lastCloudRefreshAtMs < 20_000L) continue
                refreshFromCloud(mode = CacheMode.LIVE, refreshVehiclesFirst = false, silent = true)
            }
        }
    }

    /**
     * 合并后台同步 Worker 刚拉回的最新车况（主进程恰好存活时让首页同步），
     * 保留内存中的停车坐标；演示模式、换车或控车进行中一律不覆盖。
     */
    internal fun applyBackgroundState(vehicle: VehicleInfo, state: VehicleState) {
        val cleanState = sanitizeVehicleState(state)
        _uiState.update { cur ->
            if (cur.isDemoMode || cur.selectedVehicle?.vinKey != vehicle.vinKey || cur.controlProgress.inProgress) {
                return@update cur
            }
            val prev = cur.vehicleState
            val merged = if (cleanState.gcj02Lat == null && cleanState.wgs84Lat == null && prev != null) {
                cleanState.copy(
                    gcj02Lat = prev.gcj02Lat,
                    gcj02Lon = prev.gcj02Lon,
                    wgs84Lat = prev.wgs84Lat,
                    wgs84Lon = prev.wgs84Lon,
                )
            } else cleanState
            val nextPowertrain = detectPowertrain(merged, cur.permissions, vehicle)
            cur.copy(
                vehicleState = merged,
                powertrain = nextPowertrain,
                cabinComfort = syncCabinComfortFromState(merged, cur.cabinComfort),
                cabinCapabilities = resolveCabinCapabilities(
                    state = merged,
                    permissions = cur.permissions,
                    isDemoMode = false,
                    seatOverride = cur.settings.seatLayoutOverrides[vehicle.vinKey] ?: SeatLayoutOverride.Auto,
                    vehiclePlatform = vehicle.platform,
                    airHints = airHintsByVin[vehicle.vinKey],
                    deniedSeatChannels = cur.settings.deniedSeatChannels[vehicle.vinKey].orEmpty(),
                ),
                controlCapabilities = resolveVehicleControlCapabilities(
                    state = merged,
                    permissions = cur.permissions,
                    powertrain = nextPowertrain,
                    isDemoMode = false,
                    vehiclePlatform = vehicle.platform,
                ),
            )
        }
    }

    private suspend fun applyDemoMode(settings: RuiUserSettings) {
        val demoVehicle = DemoVehicleFactory.vehicleFor(settings.demoPowertrain)
        val demoState = DemoVehicleFactory.stateFor(settings.demoPowertrain)
        preloadVehicleArtwork(demoVehicle, settings)
        _uiState.update {
            it.copy(
                isInitialized = true,
                isLoggedIn = false,
                isDemoMode = true,
                accountPhoneMasked = "",
                accountProfile = null,
                vehicles = PowertrainType.entries.map(DemoVehicleFactory::vehicleFor),
                selectedVehicle = demoVehicle,
                vehicleState = demoState,
                powertrain = settings.demoPowertrain,
                permissions = emptyList(),
                settings = settings,
                cabinComfort = syncCabinComfortFromState(demoState),
                cabinCapabilities = resolveCabinCapabilities(
                    state = demoState,
                    permissions = emptyList(),
                    isDemoMode = true,
                    seatOverride = settings.seatLayoutOverrides[demoVehicle.vinKey] ?: SeatLayoutOverride.Auto,
                ),
                controlCapabilities = resolveVehicleControlCapabilities(
                    state = demoState,
                    permissions = emptyList(),
                    powertrain = settings.demoPowertrain,
                    isDemoMode = true,
                ),
                sdkCapabilities = null,
                energyHistory = DemoVehicleFactory.energyHistoryFor(settings.demoPowertrain),
                chargingCurveKw = DemoVehicleFactory.chargingCurveFor(settings.demoPowertrain),
                bannerMessage = null,
            )
        }
        _notifications.value = demoNotificationCenterState(
            vehicleName = resolveVehicleDisplayName(demoVehicle, settings.customVehicleNames),
        )
        preferencesStore.saveLastVehicleState(demoVehicle, demoState, settings, isDemo = true)
        RuiCarWidgetUpdater.requestUpdate(context)
    }

    // ------------------------------------------------------------------
    // 认证与账号管理（支持套一 NTSP + 套二 智云 v0300）
    // ------------------------------------------------------------------

    suspend fun sendNtspSms(
        phone: String,
        extraParams: Map<String, Any?> = emptyMap(),
        extraHeaders: Map<String, String> = emptyMap(),
    ): Result<Unit> = runCatching {
        diagnosticLogger.info(
            "AUTH",
            "sendNtspSms phone=${RuiLogSanitizer.maskPhone(phone)} extraParams=${extraParams.size} extraHeaders=${extraHeaders.size}",
        )
        cherySdk.sendSms(phone.trim(), extraParams = extraParams, extraHeaders = extraHeaders)
        diagnosticLogger.info("AUTH", "sendNtspSms ok")
    }.onFailure { err ->
        diagnosticLogger.error("AUTH", "sendNtspSms failed", err)
    }

    suspend fun loginNtspSms(phone: String, code: String): Result<Unit> = runCatching {
        diagnosticLogger.info("AUTH", "loginNtspSms start phone=${RuiLogSanitizer.maskPhone(phone)}")
        val result = cherySdk.loginSms(phone.trim(), code.trim(), fetchVehicles = true)
        diagnosticLogger.info(
            "AUTH",
            "loginNtspSms ok vehicles=${result.vehicles.size} list=[${result.vehicles.joinToString("; ", transform = ::describeVehicleForLog)}]",
        )
        onLoginSuccess(result.vehicles)
    }.onFailure { err ->
        diagnosticLogger.error("AUTH", "loginNtspSms failed", err)
    }

    suspend fun loginNtspPassword(phone: String, password: String): Result<Unit> = runCatching {
        diagnosticLogger.info("AUTH", "loginNtspPassword start phone=${RuiLogSanitizer.maskPhone(phone)}")
        val result = cherySdk.loginPassword(phone.trim(), password, fetchVehicles = true)
        diagnosticLogger.info(
            "AUTH",
            "loginNtspPassword ok vehicles=${result.vehicles.size} list=[${result.vehicles.joinToString("; ", transform = ::describeVehicleForLog)}]",
        )
        onLoginSuccess(result.vehicles)
    }.onFailure { err ->
        diagnosticLogger.error("AUTH", "loginNtspPassword failed", err)
    }

    suspend fun sendZhiyunSms(phone: String): Result<Unit> = runCatching {
        diagnosticLogger.info("AUTH", "sendZhiyunSms phone=${RuiLogSanitizer.maskPhone(phone)}")
        cherySdk.sendZhiyunSms(phone.trim())
        diagnosticLogger.info("AUTH", "sendZhiyunSms ok")
    }.onFailure { err ->
        diagnosticLogger.error("AUTH", "sendZhiyunSms failed", err)
    }

    suspend fun loginZhiyunSms(phone: String, code: String): Result<Unit> = runCatching {
        diagnosticLogger.info("AUTH", "loginZhiyunSms start phone=${RuiLogSanitizer.maskPhone(phone)}")
        val vehicles = cherySdk.loginZhiyunSms(phone.trim(), code.trim())
        diagnosticLogger.info(
            "AUTH",
            "loginZhiyunSms ok vehicles=${vehicles.size} list=[${vehicles.joinToString("; ", transform = ::describeVehicleForLog)}]",
        )
        onLoginSuccess(vehicles)
    }.onFailure { err ->
        diagnosticLogger.error("AUTH", "loginZhiyunSms failed", err)
    }

    suspend fun loginZhiyunPassword(username: String, password: String): Result<Unit> = runCatching {
        diagnosticLogger.info("AUTH", "loginZhiyunPassword start user=${RuiLogSanitizer.maskPhone(username)}")
        val vehicles = cherySdk.loginZhiyunPassword(username.trim(), password)
        diagnosticLogger.info(
            "AUTH",
            "loginZhiyunPassword ok vehicles=${vehicles.size} list=[${vehicles.joinToString("; ", transform = ::describeVehicleForLog)}]",
        )
        onLoginSuccess(vehicles)
    }.onFailure { err ->
        diagnosticLogger.error("AUTH", "loginZhiyunPassword failed", err)
    }

    suspend fun confirmZhiyunDeviceBind(
        loginName: String,
        code: String,
        loginMethod: String,
    ): Result<Unit> = runCatching {
        diagnosticLogger.info("AUTH", "confirmZhiyunDeviceBind method=$loginMethod")
        cherySdk.confirmZhiyunDeviceBind(loginName.trim(), code.trim(), loginMethod)
        diagnosticLogger.info("AUTH", "confirmZhiyunDeviceBind ok")
    }.onFailure { err ->
        diagnosticLogger.error("AUTH", "confirmZhiyunDeviceBind failed method=$loginMethod", err)
    }

    private suspend fun onLoginSuccess(vehicles: List<VehicleInfo>) {
        enrichedDetailVinKeys.clear()
        probedZhiyunMenuVinKeys.clear()
        probedZhiyunUserInfoVinKeys.clear()
        probedLegacyV2PermsVinKeys.clear()
        val session = cherySdk.session
        // 若同账号刚通过新平台拿到过真实车名（如「艾瑞泽8」）而智云列表仅回退「智云车辆 #1」，按相同 vinKey 保留真实车名
        val prevSnap = _uiState.value
        val prevByVin = if (!prevSnap.isDemoMode) {
            (prevSnap.vehicles + listOfNotNull(prevSnap.selectedVehicle)).associateBy { it.vinKey }
        } else {
            emptyMap()
        }
        val mergedVehicles = deduplicateVehiclesByVin(
            vehicles.map { fresh ->
                val prev = prevByVin[fresh.vinKey]
                if (prev != null && shouldUpgradeVehicleModelName(fresh.vehicleName, prev.vehicleName)) {
                    fresh.copy(vehicleName = prev.vehicleName)
                } else {
                    fresh
                }
            },
        )
        mergedVehicles.forEach(cherySdk::registerVehicle)
        val chosen = mergedVehicles.firstOrNull()
        val currentSettings = prevSnap.settings
        preferencesStore.saveSelectedVehicle(chosen)
        if (chosen != null) {
            cherySdk.registerVehicle(chosen)
            preloadVehicleArtwork(chosen, currentSettings)
        }
        val initialPowertrain = inferPowertrainHintFromVehicle(chosen, PowertrainType.ICE)
        val initialControlCaps = resolveVehicleControlCapabilities(
            state = null,
            permissions = emptyList(),
            powertrain = initialPowertrain,
            isDemoMode = false,
            vehiclePlatform = chosen?.platform,
        )
        _uiState.update {
            it.copy(
                isLoggedIn = true,
                isDemoMode = false,
                accountPhoneMasked = CheryCrypto.maskPhone(session.phone),
                accountRevision = it.accountRevision + 1,
                accountProfile = null,
                vehicles = mergedVehicles,
                selectedVehicle = chosen,
                vehicleState = null,
                powertrain = initialPowertrain,
                permissions = emptyList(),
                cabinComfort = CabinComfortState(),
                cabinCapabilities = CabinCapabilities(),
                controlCapabilities = initialControlCaps,
                sdkCapabilities = null,
                energyHistory = emptyList(),
                chargingCurveKw = emptyList(),
                bannerMessage = null,
                rateLimitRemainingSec = 0L,
            )
        }
        scheduleWidgetRefresh()
        RuiWidgetScheduler.syncSchedule(context, currentSettings, forceUpdate = true)
        _notifications.value = NotificationCenterState()
        _tripFootprint.value = TripFootprintState()
        lastUnreadCheckAtMs = 0L
        refreshNotificationUnreadCount(force = true)
        if (chosen != null) {
            enrichVehicleModelFromDetailAsync(chosen)
            probeLegacyV2PermissionsAsync(chosen)
            probeZhiyunControlMenuAsync(chosen)
            probeZhiyunUserInfoAsync(chosen)
            refreshFromCloud(mode = CacheMode.LIVE, refreshVehiclesFirst = false)
        }
    }

    fun logout() {
        appScope.launch(controlDispatcher) {
            if (loggingOut) return@launch
            loggingOut = true
            try {
                diagnosticLogger.info("AUTH", "logout")
                enrichedDetailVinKeys.clear()
                probedZhiyunMenuVinKeys.clear()
                probedZhiyunUserInfoVinKeys.clear()
                probedLegacyV2PermsVinKeys.clear()
                lastAirProbeAtMsByVin.clear()
                airHintsByVin.clear()
                confirmedCabinOverlayByVin.clear()
                lastUnreadCheckAtMs = 0L
                rateLimitCooldownUntilMs = 0L
                foregroundAutoRefreshJob?.cancel()
                foregroundAutoRefreshJob = null
                _notifications.value = NotificationCenterState()
                _tripFootprint.value = TripFootprintState()
                activeControlJob?.cancelAndJoin()
                _uiState.update {
                    it.copy(
                        isLoggedIn = false,
                        accountRevision = it.accountRevision + 1,
                        accountPhoneMasked = "",
                        accountProfile = null,
                        controlProgress = ControlProgressState(),
                    )
                }
                cherySdk.logout()
                preferencesStore.clearSessionCaches()
                RuiWidgetScheduler.cancelPeriodicSync(context)
                applyDemoMode(preferencesStore.loadSettings())
            } finally {
                loggingOut = false
            }
        }
    }

    /** 仅在查看个人页时读取；同一账号的重复访问共享结果，退出后的旧响应不能写回。 */
    suspend fun loadAccountProfile(): Unit = withContext(Dispatchers.IO) {
        profileMutex.withLock {
            val before = _uiState.value
            val session = cherySdk.session
            val token = session.appAccessToken
            if (!before.isLoggedIn || !session.hasNtspSdk || token.isBlank()) return@withLock
            val now = SystemClock.elapsedRealtime()
            if (profileRevision == before.accountRevision && now < nextProfileReadAt) return@withLock
            profileRevision = before.accountRevision
            nextProfileReadAt = now + 60_000L
            try {
                val profile = accountClient.fetch(token)
                nextProfileReadAt = now + 30 * 60_000L
                _uiState.update { current ->
                    if (current.isLoggedIn && current.accountRevision == before.accountRevision &&
                        cherySdk.session.appAccessToken == token
                    ) {
                        current.copy(accountProfile = profile)
                    } else current
                }
            } catch (e: AccountDetailsException) {
                when (e.status) {
                    429 -> nextProfileReadAt = now + cherySdk.config.rateLimitBackoffMs
                    // UAA access_token 在官方 App 切换登录后可能 401，而 cloudrivechery sdk_token 仍可正常查车/控车；
                    // 冷却 30 分钟（重新登录后因 accountRevision 变更会立刻重置），避免切回前台反复刷 401 告警
                    401, 403 -> nextProfileReadAt = now + 30 * 60_000L
                }
                diagnosticLogger.warn("ACCOUNT", "fetch profile failed status=${e.status}")
                Log.w("RuiAccount", "账号资料暂不可用（${e.status}）")
            } catch (e: IOException) {
                diagnosticLogger.warn("ACCOUNT", "fetch profile io failed ${RuiLogSanitizer.describeThrowable(e)}")
                Log.w("RuiAccount", "账号资料读取失败（${e.javaClass.simpleName}）")
            } catch (_: JSONException) {
                diagnosticLogger.warn("ACCOUNT", "fetch profile invalid json")
                Log.w("RuiAccount", "账号资料响应格式无效")
            }
        }
    }

    // ------------------------------------------------------------------
    // 车辆选择与车况极速拉取（FAST 首屏 / LIVE 主动刷新）
    // ------------------------------------------------------------------

    fun selectVehicle(vehicle: VehicleInfo) {
        appScope.launch {
            if (_uiState.value.isDemoMode) {
                val targetPt = when (vehicle.vinKey) {
                    "demo_bev_e03" -> PowertrainType.BEV
                    "demo_ice_t9" -> PowertrainType.ICE
                    else -> PowertrainType.PHEV
                }
                setDemoPowertrain(targetPt)
                return@launch
            }
            cherySdk.registerVehicle(vehicle)
            preferencesStore.saveSelectedVehicle(vehicle)
            preloadVehicleArtwork(vehicle, _uiState.value.settings)
            val hintedPowertrain = inferPowertrainHintFromVehicle(vehicle, PowertrainType.ICE)
            val hintedControlCaps = resolveVehicleControlCapabilities(
                state = null,
                permissions = emptyList(),
                powertrain = hintedPowertrain,
                isDemoMode = false,
                vehiclePlatform = vehicle.platform,
            )
            _uiState.update {
                it.copy(
                    selectedVehicle = vehicle,
                    vehicleState = null,
                    powertrain = hintedPowertrain,
                    permissions = emptyList(),
                    cabinComfort = CabinComfortState(),
                    cabinCapabilities = CabinCapabilities(),
                    controlCapabilities = hintedControlCaps,
                    sdkCapabilities = null,
                    bannerMessage = null,
                )
            }
            _tripFootprint.value = TripFootprintState(platform = vehicle.platform)
            scheduleWidgetRefresh()
            enrichVehicleModelFromDetailAsync(vehicle)
            probeLegacyV2PermissionsAsync(vehicle)
            probeZhiyunControlMenuAsync(vehicle)
            probeZhiyunUserInfoAsync(vehicle)
            refreshFromCloud(mode = CacheMode.FAST, refreshVehiclesFirst = false)
        }
    }

    fun refreshState(mode: CacheMode = CacheMode.LIVE, onComplete: ((error: String?) -> Unit)? = null) {
        appScope.launch {
            val error = if (_uiState.value.isDemoMode) {
                _uiState.update { it.copy(isRefreshing = true) }
                delay(280L)
                val settings = _uiState.value.settings
                val fresh = DemoVehicleFactory.stateFor(settings.demoPowertrain)
                val currentVehicle = _uiState.value.selectedVehicle
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        vehicleState = fresh,
                        cabinComfort = syncCabinComfortFromState(fresh),
                        cabinCapabilities = resolveCabinCapabilities(
                            state = fresh,
                            permissions = emptyList(),
                            isDemoMode = true,
                            seatOverride = settings.seatLayoutOverrides[currentVehicle?.vinKey] ?: SeatLayoutOverride.Auto,
                        ),
                        bannerMessage = null,
                    )
                }
                try {
                    preferencesStore.saveLastVehicleState(currentVehicle, fresh, settings, isDemo = true)
                    RuiCarWidgetUpdater.requestUpdate(context)
                    null
                } catch (e: IOException) {
                    Log.w("RuiSync", "桌面数据保存失败（${e.javaClass.simpleName}）")
                    "车况已刷新，桌面数据暂未保存"
                }
            } else {
                val sel = _uiState.value.selectedVehicle
                val needsMetadataRefresh = sel == null ||
                    (sel.platform == PlatformKind.LEGACY_TSP_V2 && !sel.supportControl)
                refreshFromCloud(mode, refreshVehiclesFirst = needsMetadataRefresh)
            }
            if (onComplete != null) withContext(Dispatchers.Main.immediate) { onComplete(error) }
        }
    }

    private suspend fun refreshFromCloud(
        mode: CacheMode,
        refreshVehiclesFirst: Boolean,
        silent: Boolean = false,
    ): String? {
        lastCloudRefreshAtMs = SystemClock.elapsedRealtime()
        if (!silent) {
            _uiState.update { it.copy(isRefreshing = true, bannerMessage = null) }
        }
        try {
            var vehicles = _uiState.value.vehicles
            var selected = _uiState.value.selectedVehicle
            if (refreshVehiclesFirst || vehicles.isEmpty()) {
                val existingByVin = (vehicles + listOfNotNull(selected)).associateBy { it.vinKey }
                val forceList = mode == CacheMode.LIVE ||
                    (selected?.platform == PlatformKind.LEGACY_TSP_V2 && !selected.supportControl)
                vehicles = deduplicateVehiclesByVin(
                    cherySdk.getVehicles(force = forceList).map { fresh ->
                        val prev = existingByVin[fresh.vinKey]
                        if (prev != null && shouldUpgradeVehicleModelName(fresh.vehicleName, prev.vehicleName)) {
                            fresh.copy(vehicleName = prev.vehicleName)
                        } else {
                            fresh
                        }
                    },
                )
                vehicles.forEach(cherySdk::registerVehicle)
                selected = vehicles.firstOrNull { it.vin == selected?.vin } ?: vehicles.firstOrNull()
                if (selected != null) {
                    preferencesStore.saveSelectedVehicle(selected)
                    preloadVehicleArtwork(selected, _uiState.value.settings)
                }
            }
            val target = selected
            if (target == null) {
                val message = "当前账号尚未绑定车辆"
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        vehicles = vehicles,
                        selectedVehicle = null,
                        bannerMessage = if (silent) it.bannerMessage else message,
                    )
                }
                return message
            }
            enrichVehicleModelFromDetailAsync(target)
            probeZhiyunControlMenuAsync(target)
            probeZhiyunUserInfoAsync(target)
            if (!silent) {
                diagnosticLogger.info(
                    "SYNC",
                    "getVehicleOverview start mode=${mode.name} ${describeVehicleForLog(target)} includeLoc=${_uiState.value.settings.includeLocation}",
                )
            }

            val preSnap = _uiState.value
            val settings = preSnap.settings
            val sameVehicleBefore = preSnap.selectedVehicle?.vinKey == target.vinKey
            val supportsPerms = target.platform == PlatformKind.NTSP_V3 ||
                target.platform == PlatformKind.LEGACY_TSP_V2 ||
                target.platform == PlatformKind.ZHIYUN_V0300
            // 静默保鲜且同车已有权限树时仅拉车况快照（减半上游请求），避免无意义的权限树重复请求
            val shouldFetchPermissions = supportsPerms && (!silent || !sameVehicleBefore || preSnap.permissions.isEmpty())
            val overview = cherySdk.getVehicleOverview(
                vin = target.vin,
                mode = mode,
                includeLocation = settings.includeLocation,
                includePermissions = shouldFetchPermissions,
                includeExtensions = emptyList(),
            )
            val stateErr = overview.errors["state"]
            val permsErr = overview.errors["permissions"]
            val curSnap = _uiState.value
            val sameVehicle = curSnap.selectedVehicle?.vinKey == target.vinKey
            // 权限读取失败（overview.permissions == null）绝不当成“已确认无权限”：保留同车已有权限树，不覆盖磁盘缓存
            val permsFetched = overview.permissions != null
            val keepExistingPerms = sameVehicle &&
                curSnap.permissions.isNotEmpty() &&
                (
                    !permsFetched ||
                        (overview.permissions.isNullOrEmpty() && target.platform == PlatformKind.LEGACY_TSP_V2) ||
                        (overview.permissions.isNullOrEmpty() && target.platform == PlatformKind.ZHIYUN_V0300)
                    )
            val effectivePermissions = if (keepExistingPerms) curSnap.permissions else overview.permissions.orEmpty()

            if (overview.state == null) {
                val effectiveErr = stateErr ?: IllegalStateException("车况读取失败")
                val fallbackState = if (sameVehicle) curSnap.vehicleState else null
                val fallbackSdkCaps = if (permsFetched || fallbackState != null) {
                    if (keepExistingPerms) {
                        cherySdk.resolveCapabilities(target, effectivePermissions, fallbackState)
                    } else {
                        overview.capabilities ?: cherySdk.resolveCapabilities(target, effectivePermissions, fallbackState)
                    }
                } else {
                    if (sameVehicle) curSnap.sdkCapabilities else null
                }
                val fallbackPt = fallbackState?.let { detectPowertrain(it, effectivePermissions, target) }
                    ?: inferPowertrainHintFromVehicle(target, curSnap.powertrain)
                val fallbackControlCaps = resolveVehicleControlCapabilities(
                    state = fallbackState,
                    permissions = effectivePermissions,
                    powertrain = fallbackPt,
                    isDemoMode = false,
                    vehiclePlatform = target.platform,
                    sdkCapabilities = fallbackSdkCaps,
                )
                val isLegacyAuthMissing = effectiveErr.message?.contains("attachLegacyV2Capture") == true
                val message = when {
                    effectiveErr is RateLimitException -> "刷新过于频繁，请稍后再试"
                    isLegacyAuthMissing -> "二代平台凭证缺失，请在「我的」重新使用奇瑞账号登录"
                    effectiveErr is AuthExpiredException -> "登录已过期，请在「我的」重新登录"
                    effectiveErr is TransportException -> "奇瑞云端响应超时，请切换网络或稍后下拉重试"
                    else -> "暂时无法刷新车况，请稍后再试"
                }
                if (effectiveErr is RateLimitException) {
                    val until = System.currentTimeMillis() + effectiveErr.retryAfterMs.coerceAtLeast(60_000L)
                    rateLimitCooldownUntilMs = until
                    preferencesStore.recordRateLimitUntil(until)
                }
                diagnosticLogger.warn(
                    "SYNC",
                    "getVehicleOverview partial/state-failed silent=$silent vin=${target.vinMasked} permsFetched=$permsFetched perms=${effectivePermissions.size} err=${RuiLogSanitizer.describeThrowable(effectiveErr)}",
                )
                _uiState.update {
                    it.copy(
                        isRefreshing = if (silent) it.isRefreshing else false,
                        vehicles = vehicles,
                        selectedVehicle = target,
                        permissions = effectivePermissions,
                        sdkCapabilities = fallbackSdkCaps,
                        powertrain = fallbackPt,
                        controlCapabilities = fallbackControlCaps,
                        cabinCapabilities = resolveCabinCapabilities(
                            state = fallbackState,
                            permissions = effectivePermissions,
                            isDemoMode = false,
                            seatOverride = settings.seatLayoutOverrides[target.vinKey] ?: SeatLayoutOverride.Auto,
                            vehiclePlatform = target.platform,
                            airHints = airHintsByVin[target.vinKey],
                            deniedSeatChannels = settings.deniedSeatChannels[target.vinKey].orEmpty(),
                            sdkCapabilities = fallbackSdkCaps,
                        ),
                        rateLimitRemainingSec = (effectiveErr as? RateLimitException)?.retryAfterMs?.div(1000L)
                            ?: it.rateLimitRemainingSec,
                        bannerMessage = if (silent) it.bannerMessage else message,
                    )
                }
                if (permsFetched && !keepExistingPerms) {
                    preferencesStore.saveLastPermissions(effectivePermissions)
                }
                return message
            }

            var state = sanitizeVehicleState(overview.state!!)
            // 若 rtData 未携带定位坐标但已开启定位预览，仅调用只读定位快照兜底（不触发 /asc/v1/vc/vehicleLocation 主动唤醒）
            if (settings.includeLocation &&
                target.platform == PlatformKind.NTSP_V3 &&
                state.gcj02Lat == null &&
                state.wgs84Lat == null
            ) {
                val locPair = runCatching {
                    extractCoordsFromLocationPayload(cherySdk.getLocationSnapshot(target.vin).first)
                }.getOrNull()
                if (locPair != null) {
                    state = state.copy(gcj02Lat = locPair.first, gcj02Lon = locPair.second)
                } else {
                    val prev = _uiState.value.vehicleState
                    if (_uiState.value.selectedVehicle?.vin == target.vin &&
                        prev != null &&
                        (prev.gcj02Lat != null || prev.wgs84Lat != null)
                    ) {
                        state = state.copy(
                            gcj02Lat = prev.gcj02Lat,
                            gcj02Lon = prev.gcj02Lon,
                            wgs84Lat = prev.wgs84Lat,
                            wgs84Lon = prev.wgs84Lon,
                        )
                    }
                }
            } else if (!settings.includeLocation) {
                state = state.copy(gcj02Lat = null, gcj02Lon = null, wgs84Lat = null, wgs84Lon = null)
            }
            val rawModelCandidate = extractBestModelNameFromDetailPayload(state.rawRedacted)
            var latestTarget = curSnap.selectedVehicle?.takeIf {
                it.vinKey == target.vinKey && shouldUpgradeVehicleModelName(target.vehicleName, it.vehicleName)
            } ?: target
            state = reconcileWithConfirmedCabinOverlay(latestTarget.vinKey, state, source = "refresh")
            if (rawModelCandidate != null && shouldUpgradeVehicleModelName(latestTarget.vehicleName, rawModelCandidate)) {
                latestTarget = latestTarget.copy(vehicleName = rawModelCandidate)
                preferencesStore.saveSelectedVehicle(latestTarget)
                preloadVehicleArtwork(latestTarget, settings)
            }
            // 直接消费 SDK v1.6.0 getVehicleOverview 内置能力矩阵（零额外 RTT）；若保留了旧权限树则即时离线重算对齐
            val sdkCaps = if (keepExistingPerms) {
                cherySdk.resolveCapabilities(latestTarget, effectivePermissions, state)
            } else {
                overview.capabilities ?: cherySdk.resolveCapabilities(latestTarget, effectivePermissions, state)
            }
            val pt = detectPowertrain(state, effectivePermissions, latestTarget)
            val controlCaps = resolveVehicleControlCapabilities(
                state = state,
                permissions = effectivePermissions,
                powertrain = pt,
                isDemoMode = false,
                vehiclePlatform = latestTarget.platform,
                sdkCapabilities = sdkCaps,
            )
            val latestVehicles = vehicles.map { v ->
                if (v.vinKey == latestTarget.vinKey && shouldUpgradeVehicleModelName(v.vehicleName, latestTarget.vehicleName)) {
                    latestTarget
                } else {
                    v
                }
            }
            val prevCharging = curSnap.powertrain != PowertrainType.ICE && curSnap.vehicleState?.isCharging == true
            val nowCharging = pt != PowertrainType.ICE && state.isCharging
            val cachedAirHints = airHintsByVin[latestTarget.vinKey]
            _uiState.update {
                it.copy(
                    isRefreshing = if (silent) it.isRefreshing else false,
                    vehicles = latestVehicles,
                    selectedVehicle = latestTarget,
                    vehicleState = state,
                    powertrain = pt,
                    permissions = effectivePermissions,
                    sdkCapabilities = sdkCaps,
                    rateLimitRemainingSec = 0L,
                    bannerMessage = null,
                    cabinComfort = syncCabinComfortFromState(state, it.cabinComfort, cachedAirHints),
                    cabinCapabilities = resolveCabinCapabilities(
                        state = state,
                        permissions = effectivePermissions,
                        isDemoMode = false,
                        seatOverride = settings.seatLayoutOverrides[latestTarget.vinKey] ?: SeatLayoutOverride.Auto,
                        vehiclePlatform = latestTarget.platform,
                        airHints = cachedAirHints,
                        deniedSeatChannels = settings.deniedSeatChannels[latestTarget.vinKey].orEmpty(),
                        sdkCapabilities = sdkCaps,
                    ),
                    controlCapabilities = controlCaps,
                )
            }
            rateLimitCooldownUntilMs = 0L
            preferencesStore.clearRateLimit()
            if (latestTarget.platform == PlatformKind.LEGACY_TSP_V2 && effectivePermissions.isEmpty()) {
                probeLegacyV2PermissionsAsync(latestTarget)
            }
            if (permsFetched || !keepExistingPerms) {
                preferencesStore.saveLastPermissions(effectivePermissions)
            }
            preferencesStore.saveLastVehicleState(
                latestTarget,
                state,
                settings,
                isDemo = false,
                permissions = effectivePermissions,
            )
            if (nowCharging != prevCharging) {
                RuiWidgetScheduler.syncSchedule(context, settings, isCharging = nowCharging)
            }
            val errorMapSummary = overview.errors.mapValues { (_, err) -> RuiLogSanitizer.describeThrowable(err) }
            if (silent) {
                diagnosticLogger.info(
                    "SYNC_SILENT",
                    "ok vin=${latestTarget.vinMasked} soc=${state.socPercent} fuel=${state.fuelPercent} evKm=${state.evRangeDynKm} chg=${state.isCharging} chgKw=${state.dcStationPowerKw ?: state.packPowerKw} remMin=${state.remainingChargeMin} lock=${state.doorLocked} dataTime=${state.dataTime}",
                )
            } else {
                diagnosticLogger.info(
                    "SYNC",
                    "getVehicleOverview ok vin=${latestTarget.vinMasked} platform=${latestTarget.platform} pt=$pt online=${state.online} speed=${state.speedKmh} dataTime=${state.dataTime} soc=${state.socPercent} fuel=${state.fuelPercent} evKm=${state.evRangeDynKm} fuelKm=${state.fuelRangeKm} totalKm=${state.totalRangeKm} odo=${state.odometerKm} avgFuel=${state.avgFuelL100km} cabinT=${state.cabinTempC} hvV=${state.packVoltageV} chg=${state.isCharging} chgKw=${state.dcStationPowerKw ?: state.packPowerKw} packKw=${state.packPowerKw} lock=${state.doorLocked} eng=${state.engineRunning} ac=${state.acOn} win=${state.windowsState} steer=${state.steeringHeatOn} sentinel=${state.sentinelMode} defrost=${state.frontDefrostOn} tyres=${state.tyres.size} perms=${effectivePermissions.size} permsFetched=$permsFetched permsErr=${permsErr?.javaClass?.simpleName ?: "ok"} sdkSrc=${sdkCaps.source} seatRoute=${sdkCaps.seats.routeMode} caps=${controlCaps.supportedSlots.map { it.id }} overviewErr=${RuiLogSanitizer.sanitizePayload(errorMapSummary, maxChars = 600)}",
                )
                diagnosticLogger.info(
                    "SDK_CAPS",
                    "vin=${latestTarget.vinMasked} summary=${RuiLogSanitizer.sanitizePayload(sdkCaps.toSummaryMap(), maxChars = 1600)}",
                )
                if (effectivePermissions.isNotEmpty()) {
                    val permSummary = effectivePermissions.joinToString(",") { "${it.code}:${it.text}" }
                    diagnosticLogger.info("PERMS", "vin=${latestTarget.vinMasked} [$permSummary]")
                } else if (latestTarget.platform == PlatformKind.NTSP_V3 || latestTarget.platform == PlatformKind.LEGACY_TSP_V2) {
                    diagnosticLogger.info("PERMS", "vin=${latestTarget.vinMasked} [] (empty)")
                }
                if (state.rawRedacted.isNotEmpty()) {
                    val sanitizedRaw = RuiLogSanitizer.sanitizePayload(state.rawRedacted, maxChars = 8000)
                    val prevRaw = lastRawStatePayloadByVin.put(latestTarget.vinKey, sanitizedRaw)
                    if (prevRaw == sanitizedRaw) {
                        diagnosticLogger.info("STATE_RAW", "vin=${latestTarget.vinMasked} unchanged")
                    } else {
                        diagnosticLogger.info("STATE_RAW", "vin=${latestTarget.vinMasked} raw=$sanitizedRaw")
                    }
                }
            }
            RuiCarWidgetUpdater.requestUpdate(context)
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is RateLimitException) {
                val until = System.currentTimeMillis() + e.retryAfterMs.coerceAtLeast(60_000L)
                rateLimitCooldownUntilMs = until
                preferencesStore.recordRateLimitUntil(until)
            }
            val currentTarget = _uiState.value.selectedVehicle
            val isLegacyAuthMissing = e.message?.contains("attachLegacyV2Capture") == true
            if (silent) {
                diagnosticLogger.warn(
                    "SYNC_SILENT",
                    "failed mode=${mode.name} err=${RuiLogSanitizer.describeThrowable(e)}",
                )
            } else {
                diagnosticLogger.error(
                    "SYNC",
                    "refreshFromCloud failed mode=${mode.name} target=${currentTarget?.let(::describeVehicleForLog)}",
                    e,
                )
            }
            val message = when {
                e is RateLimitException -> "刷新过于频繁，请稍后再试"
                isLegacyAuthMissing -> "二代平台凭证缺失，请在「我的」重新使用奇瑞账号登录"
                e is AuthExpiredException -> "登录已过期，请在「我的」重新登录"
                e is TransportException -> "奇瑞云端响应超时，请切换网络或稍后下拉重试"
                else -> "暂时无法刷新车况，请稍后再试"
            }
            Log.w("RuiSync", "车况刷新失败（${e.javaClass.simpleName}）")
            _uiState.update {
                it.copy(
                    isRefreshing = if (silent) it.isRefreshing else false,
                    rateLimitRemainingSec = (e as? RateLimitException)?.retryAfterMs?.div(1000L) ?: it.rateLimitRemainingSec,
                    bannerMessage = if (silent) it.bannerMessage else message,
                )
            }
            return message
        }
    }

    // ------------------------------------------------------------------
    // 远程控车（严守单发不重试 + 乐观态 + 仅查回执）
    // ------------------------------------------------------------------

    fun executeControl(action: ControlAction, actionLabel: String) {
        val previousJob = activeControlJob
        val snapshot = _uiState.value
        appScope.launch(controlDispatcher) { runControl(action, actionLabel, snapshot, previousJob) }
    }

    internal suspend fun runControl(
        action: ControlAction,
        actionLabel: String,
        snapshot: RuiUiState,
        previousJob: Job? = activeControlJob,
        onControlConfirmed: (suspend () -> Unit)? = null,
    ): ControlProgressState? {
        if (snapshot.controlProgress.inProgress) {
            diagnosticLogger.info(
                "CTRL_GUARD",
                "ignored-busy action=${describeControlActionForLog(action)} label=$actionLabel active=${snapshot.controlProgress.actionLabel} platform=${snapshot.selectedVehicle?.platform}",
            )
            return null
        }
        val vehicle = snapshot.selectedVehicle ?: return null
        if (!snapshot.canRemoteControl) {
            diagnosticLogger.warn(
                "CTRL_GUARD",
                "blocked-readonly action=${describeControlActionForLog(action)} label=$actionLabel perms=${snapshot.permissions.size} vehicle=${describeVehicleForLog(vehicle)}",
            )
            val notice = when (vehicle.platform) {
                PlatformKind.ZHIYUN_V0300 -> "智云通道仅支持查车况，二代老车请在「我的」改用奇瑞账号登录"
                PlatformKind.LEGACY_TSP_V2 -> "当前二代平台车辆暂未开通远程控车权限"
                else -> "当前车辆仅支持查看车况"
            }
            _uiState.update {
                it.copy(bannerMessage = notice)
            }
            return null
        }

        return withContext(controlDispatcher) {
            val current = _uiState.value
            if (loggingOut || activeControlJob !== previousJob || current.controlProgress.inProgress ||
                current.selectedVehicle?.vinKey != vehicle.vinKey ||
                current.isDemoMode != snapshot.isDemoMode || current.accountRevision != snapshot.accountRevision ||
                !current.canRemoteControl
            ) return@withContext null
            previousJob?.cancel()
            activeControlJob = coroutineContext.job
            val preControlState = current.vehicleState
            var appliedOptimistic = false
            var loggedIntermediate = false
            val actionDesc = describeControlActionForLog(action)
            try {
                if (snapshot.isDemoMode) {
                    runDemoControl(action, actionLabel)
                    return@withContext _uiState.value.controlProgress
                }
                val sendingMsg = if (vehicle.platform == PlatformKind.LEGACY_TSP_V2 && preControlState?.online == false) {
                    "车辆休眠中，正在唤醒并下发指令（约 6–10 秒）…"
                } else {
                    "正在发送指令…"
                }
                _uiState.update {
                    it.copy(
                        bannerMessage = null,
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            message = sendingMsg,
                            inProgress = true,
                        ),
                    )
                }
                val wireAction = resolveWireControlAction(vehicle.platform, action)
                val wireTag = if (wireAction === action) {
                    actionDesc
                } else {
                    "$actionDesc->${describeControlActionForLog(wireAction)}"
                }
                diagnosticLogger.info(
                    "CTRL",
                    "start action=$wireTag label=$actionLabel vin=${vehicle.vinMasked} platform=${vehicle.platform}(raw=${vehicle.platformRaw}) typeId=${vehicle.vehicleTypeId} perms=${current.permissions.size} online=${preControlState?.online} lock=${preControlState?.doorLocked} eng=${preControlState?.engineRunning} ac=${preControlState?.acOn}",
                )
                cherySdk.controlFlow(vehicle.vin, wireAction).collect { ev ->
                    when (ev.type) {
                        ControlEventType.ACCEPTED -> {
                            diagnosticLogger.info(
                                "CTRL",
                                "ACCEPTED action=$actionDesc elapsedMs=${ev.elapsedMs} canQuery=${ev.ticket.canQueryReceipt} platform=${vehicle.platform}",
                            )
                            acceptControl(
                                action,
                                ControlProgressState(
                                    actionLabel = actionLabel,
                                    phase = ev.type,
                                    message = "云端已受理，等待车端响应",
                                    elapsedMs = ev.elapsedMs,
                                    ticket = ev.ticket,
                                    inProgress = true,
                                ),
                            )
                            appliedOptimistic = true
                            // 云端受理后立刻异步同步乐观态到桌面小组件，绝不阻塞后续回执轮询
                            val afterAccept = _uiState.value
                            afterAccept.vehicleState?.let { optimistic ->
                                preferencesStore.saveLastVehicleState(
                                    vehicle,
                                    optimistic,
                                    afterAccept.settings,
                                    isDemo = false,
                                    permissions = afterAccept.permissions,
                                )
                                scheduleWidgetRefresh()
                            }
                        }

                        ControlEventType.POLLING, ControlEventType.INTERMEDIATE -> {
                            if (ev.type == ControlEventType.INTERMEDIATE && !loggedIntermediate) {
                                loggedIntermediate = true
                                diagnosticLogger.info(
                                    "CTRL",
                                    "INTERMEDIATE action=$actionDesc elapsedMs=${ev.elapsedMs} code=${ev.receipt?.resultCode.orEmpty()} msg=${ev.message}",
                                )
                            }
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = when {
                                            ev.type == ControlEventType.INTERMEDIATE -> "车辆已响应，正在执行中"
                                            vehicle.platform == PlatformKind.LEGACY_TSP_V2 &&
                                                preControlState?.online == false &&
                                                ev.elapsedMs < 12_000L -> "正在唤醒车辆并等待回执…"
                                            else -> "正在等待车辆响应"
                                        },
                                        elapsedMs = ev.elapsedMs,
                                        ticket = ev.ticket,
                                        inProgress = true,
                                    ),
                                )
                            }
                        }

                        ControlEventType.SUCCESS -> {
                            diagnosticLogger.info(
                                "CTRL",
                                "SUCCESS action=$actionDesc elapsedMs=${ev.elapsedMs}",
                            )
                            if (isCabinControlAction(action)) {
                                val nowMs = System.currentTimeMillis()
                                val overlay = mergeCabinOverlayForControl(
                                    existing = confirmedCabinOverlayByVin[vehicle.vinKey],
                                    action = action,
                                    preState = preControlState,
                                    nowMs = nowMs,
                                )
                                if (overlay != null) {
                                    confirmedCabinOverlayByVin[vehicle.vinKey] = overlay
                                    airHintsByVin[vehicle.vinKey]?.let { curHints ->
                                        patchAirHintsWithCabinOverlay(curHints, overlay, nowMs)?.let { patchedHints ->
                                            airHintsByVin[vehicle.vinKey] = patchedHints.copy(fetchedAtMs = nowMs)
                                        }
                                    }
                                }
                                // 座舱控车确认成功后异步延迟回读 /asd/v1/vehicle/air，确保座椅通风/加热/除霜与车端真实态一致
                                if (vehicle.platform == PlatformKind.NTSP_V3) {
                                    appScope.launch(Dispatchers.IO) {
                                        delay(2_500L)
                                        probeCabinAirStatus(force = true)
                                    }
                                }
                            }
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = "${actionLabel}已执行成功",
                                        elapsedMs = ev.elapsedMs,
                                        ticket = ev.ticket,
                                        inProgress = false,
                                    ),
                                )
                            }
                            // 车端确认成功即刻通知小组件结束转圈与展示成功，不必再白等 6.6 秒二次车况回读
                            onControlConfirmed?.invoke()
                        }

                        ControlEventType.STATE_SYNCED -> {
                            diagnosticLogger.info(
                                "CTRL",
                                "STATE_SYNCED action=$actionDesc elapsedMs=${ev.elapsedMs} hasState=${ev.state != null}",
                            )
                            val rawSynced = ev.state?.let(::sanitizeVehicleState)
                            if (rawSynced != null) {
                                val prev = _uiState.value.vehicleState
                                val locMerged = if (rawSynced.gcj02Lat == null && rawSynced.wgs84Lat == null && prev != null) {
                                    rawSynced.copy(
                                        gcj02Lat = prev.gcj02Lat,
                                        gcj02Lon = prev.gcj02Lon,
                                        wgs84Lat = prev.wgs84Lat,
                                        wgs84Lon = prev.wgs84Lon,
                                    )
                                } else {
                                    rawSynced
                                }
                                val synced = reconcileWithConfirmedCabinOverlay(
                                    vinKey = vehicle.vinKey,
                                    state = locMerged,
                                    source = "STATE_SYNCED",
                                )
                                val cachedAirHints = airHintsByVin[vehicle.vinKey]
                                val curPermissions = _uiState.value.permissions
                                val sdkCaps = cherySdk.resolveCapabilities(vehicle, curPermissions, synced)
                                val pt = detectPowertrain(synced, curPermissions, vehicle)
                                val controlCaps = resolveVehicleControlCapabilities(
                                    state = synced,
                                    permissions = curPermissions,
                                    powertrain = pt,
                                    isDemoMode = false,
                                    vehiclePlatform = vehicle.platform,
                                    sdkCapabilities = sdkCaps,
                                )
                                val syncVerification = evaluatePostControlSyncMessage(
                                    platform = vehicle.platform,
                                    action = action,
                                    actionLabel = actionLabel,
                                    synced = synced,
                                )
                                if (syncVerification.mismatch) {
                                    diagnosticLogger.warn(
                                        "GEN2_ADAPT",
                                        "post-verify-mismatch action=$actionDesc msg=${syncVerification.message} lock=${synced.doorLocked} win=${synced.windowsState}",
                                    )
                                }
                                _uiState.update {
                                    it.copy(
                                        vehicleState = synced,
                                        powertrain = pt,
                                        sdkCapabilities = sdkCaps,
                                        cabinComfort = syncCabinComfortFromState(synced, it.cabinComfort, cachedAirHints),
                                        cabinCapabilities = resolveCabinCapabilities(
                                            state = synced,
                                            permissions = it.permissions,
                                            isDemoMode = false,
                                            seatOverride = it.settings.seatLayoutOverrides[it.selectedVehicle?.vinKey]
                                                ?: SeatLayoutOverride.Auto,
                                            vehiclePlatform = vehicle.platform,
                                            airHints = cachedAirHints,
                                            deniedSeatChannels = it.settings.deniedSeatChannels[vehicle.vinKey].orEmpty(),
                                            sdkCapabilities = sdkCaps,
                                        ),
                                        controlCapabilities = controlCaps,
                                        controlProgress = it.controlProgress.copy(
                                            phase = ev.type,
                                            message = syncVerification.message,
                                            elapsedMs = ev.elapsedMs,
                                            inProgress = false,
                                        ),
                                    )
                                }
                                preferencesStore.saveLastVehicleState(
                                    vehicle,
                                    synced,
                                    _uiState.value.settings,
                                    isDemo = false,
                                    permissions = curPermissions,
                                )
                                RuiCarWidgetUpdater.requestUpdate(context)
                            }
                        }

                        ControlEventType.FAILED -> {
                            val receiptDenied = ev.receipt?.isPermissionDenied == true
                            val receiptCode = ev.receipt?.reasons?.firstOrNull { it.code.isNotBlank() }?.code
                                ?: ev.receipt?.resultCode.orEmpty()
                            val failTag = if (vehicle.platform == PlatformKind.LEGACY_TSP_V2) "GEN2_ADAPT" else "CTRL"
                            diagnosticLogger.warn(
                                failTag,
                                "FAILED action=$actionDesc platform=${vehicle.platform} elapsedMs=${ev.elapsedMs} denied=$receiptDenied code=$receiptCode msg=${ev.message}",
                            )
                            if (isCabinControlAction(action)) {
                                confirmedCabinOverlayByVin.remove(vehicle.vinKey)
                                // 控车失败回滚时同步失效旧 airHints 缓存，避免回显乐观值
                                airHintsByVin[vehicle.vinKey]?.let { curHints ->
                                    airHintsByVin[vehicle.vinKey] = curHints.copy(
                                        seatHeatLevels = emptyMap(),
                                        seatVentLevels = emptyMap(),
                                        fetchedAtMs = 0L,
                                    )
                                }
                            }
                            val deniedMsg = recordDeniedSeatIfApplicable(
                                vehicle = vehicle,
                                action = action,
                                rawMessage = ev.message,
                                code = receiptCode,
                                isPermissionDenied = receiptDenied,
                            )
                            _uiState.update {
                                val reverted = if (appliedOptimistic && preControlState != null && it.selectedVehicle?.vinKey == vehicle.vinKey) {
                                    preControlState
                                } else {
                                    it.vehicleState
                                }
                                it.copy(
                                    vehicleState = reverted,
                                    cabinComfort = syncCabinComfortFromState(reverted, it.cabinComfort),
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = deniedMsg ?: formatControlFailureMessage(
                                            actionLabel = actionLabel,
                                            rawMessage = ev.message,
                                            action = action,
                                            doorLocked = preControlState?.doorLocked,
                                        ),
                                        elapsedMs = ev.elapsedMs,
                                        inProgress = false,
                                    ),
                                )
                            }
                            if (appliedOptimistic && preControlState != null) {
                                val snap = _uiState.value
                                preferencesStore.saveLastVehicleState(
                                    vehicle,
                                    preControlState,
                                    snap.settings,
                                    isDemo = false,
                                    permissions = snap.permissions,
                                )
                                RuiCarWidgetUpdater.requestUpdate(context)
                            }
                        }

                        ControlEventType.TIMEOUT -> {
                            val canQuery = ev.ticket.canQueryReceipt
                            diagnosticLogger.warn(
                                "CTRL",
                                "TIMEOUT action=${action.javaClass.simpleName} elapsedMs=${ev.elapsedMs} canQueryReceipt=$canQuery",
                            )
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = formatUncertainControlMessage(canQuery),
                                        elapsedMs = ev.elapsedMs,
                                        ticket = ev.ticket,
                                        uncertain = true,
                                        inProgress = false,
                                    ),
                                )
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update { state ->
                    val progress = state.controlProgress
                    if (!progress.inProgress || state.selectedVehicle?.vinKey != vehicle.vinKey) state
                    else state.copy(controlProgress = progress.copy(
                        inProgress = false,
                        uncertain = !snapshot.isDemoMode,
                        phase = ControlEventType.TIMEOUT,
                        message = if (progress.ticket?.canQueryReceipt == true) "操作中断，可查回执" else "操作中断，请刷新车况",
                    ))
                }
                throw e
            } catch (e: CommandUncertainException) {
                // 最高安全红线：绝不自动重发物理车控；仅当明确为二代网关 HTTP 404（接口未开放）时按失败提示，
                // 其余任何超时/断连/缺流水号一律按不确定告警，仅在 canQueryReceipt 为 true 时提供「仅查回执」
                val canQuery = e.ticket.canQueryReceipt
                val classified = classifyUncertainControlException(e, action, vehicle.platform)
                val errTag = if (vehicle.platform == PlatformKind.LEGACY_TSP_V2) "GEN2_ADAPT" else "CTRL"
                diagnosticLogger.warn(
                    errTag,
                    "uncertain action=$actionDesc platform=${vehicle.platform} canQueryReceipt=$canQuery unsupported404=${classified.isUnsupportedRoute404} uiMsg=${classified.userMessage} ${RuiLogSanitizer.describeThrowable(e)}",
                )
                if (classified.isUnsupportedRoute404) {
                    recordDeniedSeatIfApplicable(
                        vehicle = vehicle,
                        action = action,
                        rawMessage = classified.userMessage,
                        code = "404",
                        isPermissionDenied = true,
                    )
                }
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = if (classified.isUnsupportedRoute404) ControlEventType.FAILED else ControlEventType.TIMEOUT,
                            message = classified.userMessage,
                            ticket = if (classified.isUnsupportedRoute404) null else e.ticket,
                            uncertain = !classified.isUnsupportedRoute404,
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: RateLimitException) {
                diagnosticLogger.warn(
                    "CTRL",
                    "rate-limited action=$actionDesc platform=${vehicle.platform} retryAfterMs=${e.retryAfterMs}",
                )
                _uiState.update {
                    it.copy(
                        rateLimitRemainingSec = e.retryAfterMs / 1000L,
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = "操作过于频繁，请稍后再试",
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: BusinessRejectedException) {
                val errTag = if (vehicle.platform == PlatformKind.LEGACY_TSP_V2) "GEN2_ADAPT" else "CTRL"
                diagnosticLogger.error(errTag, "rejected action=$actionDesc platform=${vehicle.platform} denied=${e.isPermissionDenied}", e)
                val paramClassified = if (e.code == "401" && e.serverMessage.contains("请求参数格式不正确")) {
                    classifyControlAuthFailure(e, action, vehicle.platform)
                } else {
                    null
                }
                val deniedMsg = if (paramClassified == null) {
                    recordDeniedSeatIfApplicable(
                        vehicle = vehicle,
                        action = action,
                        rawMessage = e.serverMessage.ifBlank { e.message.orEmpty() },
                        code = e.code,
                        isPermissionDenied = e.isPermissionDenied,
                    )
                } else null
                val fallbackMsg = when {
                    paramClassified != null -> paramClassified.userMessage
                    e.isPermissionDenied -> {
                        val reason = e.serverMessage.trim().ifBlank { "无操作权限" }
                        val codeTag = e.code.trim().takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty()
                        "无权执行${actionLabel}：$reason$codeTag"
                    }
                    else -> e.serverMessage.ifBlank { e.message ?: "指令被车端拒绝" }
                }
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = deniedMsg ?: fallbackMsg,
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: UnsupportedPlatformException) {
                val errTag = if (vehicle.platform == PlatformKind.LEGACY_TSP_V2) "GEN2_ADAPT" else "CTRL"
                diagnosticLogger.warn(
                    errTag,
                    "unsupported action=$actionDesc platform=${vehicle.platform} ${RuiLogSanitizer.describeThrowable(e)}",
                )
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = e.message?.trim()?.takeIf { it.isNotEmpty() } ?: "当前车型平台暂不支持该项远控",
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: AuthExpiredException) {
                val classified = classifyControlAuthFailure(e, action, vehicle.platform)
                val errTag = if (vehicle.platform == PlatformKind.LEGACY_TSP_V2) "GEN2_ADAPT" else "CTRL"
                diagnosticLogger.error(
                    errTag,
                    "auth/param failed action=$actionDesc platform=${vehicle.platform} paramRejected=${classified.isParamFormatRejected}",
                    e,
                )
                val userMsg = if (!classified.isParamFormatRejected && cherySdk.session.refreshToken.isNotBlank()) {
                    // 仅刷新会话凭证（纯鉴权读操作），严禁自动重发物理车控指令，刷新成功后引导用户再点一次
                    val renewed = runCatching { cherySdk.renewNtspSession(forceAppRefresh = true) }.isSuccess
                    diagnosticLogger.info("CTRL", "session-renew-after-auth-fail renewed=$renewed")
                    if (renewed) {
                        "登录凭证已自动刷新，请重新点击执行"
                    } else {
                        classified.userMessage
                    }
                } else {
                    classified.userMessage
                }
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = userMsg,
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: TransportException) {
                diagnosticLogger.error("CTRL", "transport failed action=${action.javaClass.simpleName}", e)
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = "网络连接不稳定，请稍后核对车况",
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: Exception) {
                diagnosticLogger.error("CTRL", "failed action=${action.javaClass.simpleName}", e)
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = formatControlFailureMessage(actionLabel, e.message),
                            inProgress = false,
                        ),
                    )
                }
            }
            _uiState.value.controlProgress
        }
    }

    /**
     * 仅查询回执（用于 CommandUncertainException / TIMEOUT 后确认真实结果，绝不重发控车）。
     */
    fun pollUncertainReceipt(ticket: CommandTicket) {
        if (!ticket.canQueryReceipt) {
            _uiState.update {
                it.copy(
                    controlProgress = it.controlProgress.copy(
                        message = formatUncertainControlMessage(canQueryReceipt = false),
                        uncertain = true,
                        inProgress = false,
                    ),
                )
            }
            return
        }
        val previousJob = activeControlJob
        appScope.launch(controlDispatcher) {
            val progress = _uiState.value.controlProgress
            if (loggingOut || activeControlJob !== previousJob || progress.inProgress ||
                !progress.uncertain || progress.ticket != ticket
            ) return@launch
            previousJob?.cancel()
            activeControlJob = coroutineContext.job
            _uiState.update {
                it.copy(
                    controlProgress = it.controlProgress.copy(
                        message = "正在查询指令回执…",
                        uncertain = false,
                        inProgress = true,
                    ),
                )
            }
            try {
                diagnosticLogger.info("CTRL", "pollReceipt start")
                cherySdk.pollReceiptFlow(ticket).collect { ev ->
                    when (ev.type) {
                        ControlEventType.SUCCESS -> {
                            diagnosticLogger.info("CTRL", "pollReceipt SUCCESS elapsedMs=${ev.elapsedMs}")
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = "回执确认：车辆已执行成功",
                                        elapsedMs = ev.elapsedMs,
                                        uncertain = false,
                                        inProgress = false,
                                    ),
                                )
                            }
                        }

                        ControlEventType.STATE_SYNCED -> {
                            diagnosticLogger.info("CTRL", "pollReceipt STATE_SYNCED hasState=${ev.state != null}")
                            val rawSynced = ev.state?.let(::sanitizeVehicleState)
                            val vehicle = _uiState.value.selectedVehicle
                            if (rawSynced != null) {
                                val prev = _uiState.value.vehicleState
                                val locMerged = if (rawSynced.gcj02Lat == null && rawSynced.wgs84Lat == null && prev != null) {
                                    rawSynced.copy(
                                        gcj02Lat = prev.gcj02Lat,
                                        gcj02Lon = prev.gcj02Lon,
                                        wgs84Lat = prev.wgs84Lat,
                                        wgs84Lon = prev.wgs84Lon,
                                    )
                                } else {
                                    rawSynced
                                }
                                val synced = if (vehicle != null) {
                                    reconcileWithConfirmedCabinOverlay(vehicle.vinKey, locMerged, source = "pollReceipt")
                                } else {
                                    locMerged
                                }
                                val cachedAirHints = vehicle?.vinKey?.let { vk -> airHintsByVin[vk] }
                                val curPermissions = _uiState.value.permissions
                                val sdkCaps = vehicle?.let { v -> cherySdk.resolveCapabilities(v, curPermissions, synced) }
                                val pt = detectPowertrain(synced, curPermissions, vehicle)
                                val controlCaps = resolveVehicleControlCapabilities(
                                    state = synced,
                                    permissions = curPermissions,
                                    powertrain = pt,
                                    isDemoMode = false,
                                    vehiclePlatform = vehicle?.platform,
                                    sdkCapabilities = sdkCaps,
                                )
                                _uiState.update {
                                    it.copy(
                                        vehicleState = synced,
                                        powertrain = pt,
                                        sdkCapabilities = sdkCaps,
                                        cabinComfort = syncCabinComfortFromState(synced, it.cabinComfort, cachedAirHints),
                                        cabinCapabilities = resolveCabinCapabilities(
                                            state = synced,
                                            permissions = it.permissions,
                                            isDemoMode = false,
                                            seatOverride = it.settings.seatLayoutOverrides[it.selectedVehicle?.vinKey]
                                                ?: SeatLayoutOverride.Auto,
                                            vehiclePlatform = vehicle?.platform,
                                            airHints = cachedAirHints,
                                            deniedSeatChannels = it.settings.deniedSeatChannels[vehicle?.vinKey].orEmpty(),
                                            sdkCapabilities = sdkCaps,
                                        ),
                                        controlCapabilities = controlCaps,
                                        controlProgress = it.controlProgress.copy(
                                            phase = ev.type,
                                            message = "车况已更新",
                                            uncertain = false,
                                            inProgress = false,
                                        ),
                                    )
                                }
                                preferencesStore.saveLastVehicleState(
                                    vehicle,
                                    synced,
                                    _uiState.value.settings,
                                    isDemo = false,
                                    permissions = curPermissions,
                                )
                                RuiCarWidgetUpdater.requestUpdate(context)
                            }
                        }

                        ControlEventType.FAILED -> {
                            diagnosticLogger.warn("CTRL", "pollReceipt FAILED msg=${ev.message}")
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = formatControlFailureMessage(it.controlProgress.actionLabel, ev.message),
                                        uncertain = false,
                                        inProgress = false,
                                    ),
                                )
                            }
                        }

                        ControlEventType.TIMEOUT -> {
                            diagnosticLogger.warn("CTRL", "pollReceipt TIMEOUT")
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = "仍未收到回执，可稍后再次仅查回执或刷新车况",
                                        uncertain = true,
                                        inProgress = false,
                                    ),
                                )
                            }
                        }

                        else -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                diagnosticLogger.error("CTRL", "pollReceipt failed", e)
                _uiState.update {
                    it.copy(
                        controlProgress = it.controlProgress.copy(
                            message = e.message ?: "回执查询失败",
                            uncertain = true,
                            inProgress = false,
                        ),
                    )
                }
            }
        }
    }

    fun dismissControlBanner(expected: ControlProgressState = _uiState.value.controlProgress) {
        _uiState.update {
            if (it.controlProgress !== expected || expected.inProgress || expected.uncertain) it
            else it.copy(controlProgress = ControlProgressState())
        }
    }

    fun clearBannerError(expected: String? = _uiState.value.bannerMessage) {
        _uiState.update { if (it.bannerMessage == expected) it.copy(bannerMessage = null) else it }
    }

    private suspend fun runDemoControl(action: ControlAction, actionLabel: String) {
        acceptControl(
            action,
            ControlProgressState(
                actionLabel = actionLabel,
                phase = ControlEventType.ACCEPTED,
                message = "演示车辆已收到指令",
                elapsedMs = 180L,
                inProgress = true,
            ),
        )
        _uiState.value.vehicleState?.let { optimistic ->
            preferencesStore.saveLastVehicleState(
                _uiState.value.selectedVehicle,
                optimistic,
                _uiState.value.settings,
                isDemo = true,
            )
            RuiCarWidgetUpdater.requestUpdate(context)
        }
        delay(220L)
        _uiState.update {
            it.copy(
                controlProgress = it.controlProgress.copy(
                    phase = ControlEventType.INTERMEDIATE,
                    message = "演示车辆正在执行…",
                    elapsedMs = 400L,
                ),
            )
        }
        delay(220L)
        val updatedState = _uiState.value.vehicleState
        if (updatedState != null) {
            preferencesStore.saveLastVehicleState(
                _uiState.value.selectedVehicle,
                updatedState,
                _uiState.value.settings,
                isDemo = true,
            )
            RuiCarWidgetUpdater.requestUpdate(context)
        }
        _uiState.update {
            it.copy(
                controlProgress = it.controlProgress.copy(
                    phase = ControlEventType.STATE_SYNCED,
                    message = "演示模式：${actionLabel}已同步",
                    elapsedMs = 620L,
                    inProgress = false,
                ),
            )
        }
    }

    private fun acceptControl(action: ControlAction, progress: ControlProgressState) {
        _uiState.update { cur ->
            val st = cur.vehicleState ?: return@update cur.copy(controlProgress = progress)
            var airPurifyNext = cur.cabinComfort.airPurifyOn
            val patched = when (action) {
                ControlAction.Lock -> st.copy(doorLocked = true)
                ControlAction.Unlock -> st.copy(doorLocked = false)
                is ControlAction.EngineStart -> st.copy(engineRunning = true)
                ControlAction.EngineStop -> st.copy(engineRunning = false)
                ControlAction.WindowClose -> st.copy(
                    windowsState = mapOf("fl" to "closed", "fr" to "closed", "rl" to "closed", "rr" to "closed"),
                )
                ControlAction.WindowOpen -> st.copy(
                    windowsState = mapOf("fl" to "open", "fr" to "open", "rl" to "open", "rr" to "open"),
                )
                ControlAction.WindowVent -> st.copy(
                    windowsState = mapOf("fl" to "vent", "fr" to "vent", "rl" to "vent", "rr" to "vent"),
                )
                ControlAction.TailgateOpen -> st.copy(
                    doorsOpen = st.doorsOpen + ("trunk" to true),
                    trunkLocked = false,
                )
                ControlAction.TailgateClose -> st.copy(
                    doorsOpen = st.doorsOpen + ("trunk" to false),
                    trunkLocked = true,
                )
                is ControlAction.Climate -> {
                    airPurifyNext = if (action.turnOn) action.airPurify else false
                    var heatMap = st.seatHeating
                    var ventMap = st.seatVentilating
                    if (action.seatThermal.isNotEmpty()) {
                        val hMut = heatMap.toMutableMap()
                        val vMut = ventMap.toMutableMap()
                        action.seatThermal.forEach { (pair, lv) ->
                            val key = pair.first.stateKey
                            val clamped = lv.coerceIn(0, 3)
                            if (pair.second == SdkSeatThermalMode.HEATING) {
                                hMut[key] = clamped
                                if (clamped > 0 && vMut.containsKey(key)) vMut[key] = 0
                            } else {
                                vMut[key] = clamped
                                if (clamped > 0 && hMut.containsKey(key)) hMut[key] = 0
                            }
                        }
                        heatMap = hMut.toMap()
                        ventMap = vMut.toMap()
                    }
                    st.copy(
                        acOn = action.turnOn,
                        acTargetTempC = action.temperatureC,
                        frontDefrostOn = if (action.turnOn) action.frontDefrosting else false,
                        rearDefrostOn = if (action.turnOn) action.backDefrosting else false,
                        seatHeating = heatMap,
                        seatVentilating = ventMap,
                    )
                }
                is ControlAction.FrontWindshield -> st.copy(frontDefrostOn = action.turnOn)
                is ControlAction.RearWindowDefrost -> st.copy(rearDefrostOn = action.turnOn)
                is ControlAction.SteeringWheelHeat -> st.copy(steeringHeatOn = action.turnOn)
                is ControlAction.SentinelMode -> st.copy(sentinelMode = action.turnOn)
                is ControlAction.ChargeStartStop -> st.copy(isCharging = action.start)
                is ControlAction.SeatThermal -> {
                    val key = action.position.stateKey
                    val lv = action.level.coerceIn(0, 3)
                    val hMut = st.seatHeating.toMutableMap()
                    val vMut = st.seatVentilating.toMutableMap()
                    if (action.mode == SdkSeatThermalMode.HEATING) {
                        hMut[key] = lv
                        if (lv > 0 && vMut.containsKey(key)) vMut[key] = 0
                    } else {
                        vMut[key] = lv
                        if (lv > 0 && hMut.containsKey(key)) hMut[key] = 0
                    }
                    st.copy(seatHeating = hMut.toMap(), seatVentilating = vMut.toMap())
                }
                is ControlAction.MultiSeatThermal -> {
                    val hMut = st.seatHeating.toMutableMap()
                    val vMut = st.seatVentilating.toMutableMap()
                    action.seats.forEach { (pair, lv) ->
                        val key = pair.first.stateKey
                        val clamped = lv.coerceIn(0, 3)
                        if (pair.second == SdkSeatThermalMode.HEATING) {
                            hMut[key] = clamped
                            if (clamped > 0 && vMut.containsKey(key)) vMut[key] = 0
                        } else {
                            vMut[key] = clamped
                            if (clamped > 0 && hMut.containsKey(key)) hMut[key] = 0
                        }
                    }
                    st.copy(seatHeating = hMut.toMap(), seatVentilating = vMut.toMap())
                }
                is ControlAction.QuickCool -> {
                    val hMut = st.seatHeating.toMutableMap()
                    val vMut = st.seatVentilating.toMutableMap()
                    action.seatVentPositions.forEach { sdkPos ->
                        val key = sdkPos.stateKey
                        vMut[key] = if (action.turnOn) 3 else 0
                        if (action.turnOn && hMut.containsKey(key)) hMut[key] = 0
                    }
                    st.copy(
                        acOn = action.turnOn,
                        acTargetTempC = action.temperatureC,
                        seatHeating = hMut.toMap(),
                        seatVentilating = vMut.toMap(),
                    )
                }
                is ControlAction.QuickHeat -> {
                    val hMut = st.seatHeating.toMutableMap()
                    val vMut = st.seatVentilating.toMutableMap()
                    action.seatHeatPositions.forEach { sdkPos ->
                        val key = sdkPos.stateKey
                        hMut[key] = if (action.turnOn) 3 else 0
                        if (action.turnOn && vMut.containsKey(key)) vMut[key] = 0
                    }
                    st.copy(
                        acOn = action.turnOn,
                        acTargetTempC = action.temperatureC,
                        frontDefrostOn = if (action.turnOn) action.frontWindshield else false,
                        rearDefrostOn = if (action.turnOn) action.rearDefrost else false,
                        steeringHeatOn = if (st.steeringHeatOn != null || action.steeringWheel) {
                            if (action.turnOn) action.steeringWheel else false
                        } else {
                            null
                        },
                        seatHeating = hMut.toMap(),
                        seatVentilating = vMut.toMap(),
                    )
                }
                else -> st
            }
            val nowMs = System.currentTimeMillis()
            val stamped = patched.copy(fetchedAtMs = nowMs)
            val vinKey = cur.selectedVehicle?.vinKey
            if (!cur.isDemoMode && vinKey != null && isCabinControlAction(action)) {
                val overlay = mergeCabinOverlayForControl(
                    existing = confirmedCabinOverlayByVin[vinKey],
                    action = action,
                    preState = st,
                    nowMs = nowMs,
                )
                if (overlay != null) {
                    confirmedCabinOverlayByVin[vinKey] = overlay
                    airHintsByVin[vinKey]?.let { curHints ->
                        patchAirHintsWithCabinOverlay(curHints, overlay, nowMs)?.let { patchedHints ->
                            airHintsByVin[vinKey] = patchedHints.copy(fetchedAtMs = nowMs)
                        }
                    }
                }
            }
            val latestAirHints = vinKey?.let { airHintsByVin[it] }
            cur.copy(
                controlProgress = progress,
                vehicleState = stamped,
                cabinComfort = syncCabinComfortFromState(
                    state = stamped,
                    current = cur.cabinComfort.copy(airPurifyOn = airPurifyNext),
                    airHints = latestAirHints,
                ),
            )
        }
    }

    // ------------------------------------------------------------------
    // 用户设置
    // ------------------------------------------------------------------

    fun setDemoPowertrain(powertrain: PowertrainType) {
        appScope.launch {
            val updated = preferencesStore.updateSettings { it.copy(demoPowertrain = powertrain) }
            if (_uiState.value.isDemoMode) {
                _tripFootprint.value = TripFootprintState()
                applyDemoMode(updated)
            } else {
                _uiState.update { it.copy(settings = updated) }
            }
        }
    }

    fun updateSettings(transform: (RuiUserSettings) -> RuiUserSettings) {
        val prevSettings = _uiState.value.settings
        val optimistic = transform(prevSettings)
        _uiState.update { cur ->
            val recomputeCaps = optimistic.seatLayoutOverrides != prevSettings.seatLayoutOverrides ||
                optimistic.deniedSeatChannels != prevSettings.deniedSeatChannels
            cur.copy(
                settings = optimistic,
                cabinCapabilities = if (recomputeCaps) {
                    resolveCabinCapabilities(
                        state = cur.vehicleState,
                        permissions = cur.permissions,
                        isDemoMode = cur.isDemoMode,
                        seatOverride = optimistic.seatLayoutOverrides[cur.selectedVehicle?.vinKey]
                            ?: SeatLayoutOverride.Auto,
                        vehiclePlatform = cur.selectedVehicle?.platform,
                        airHints = cur.selectedVehicle?.vinKey?.let { airHintsByVin[it] },
                        deniedSeatChannels = optimistic.deniedSeatChannels[cur.selectedVehicle?.vinKey].orEmpty(),
                        sdkCapabilities = cur.sdkCapabilities,
                    )
                } else {
                    cur.cabinCapabilities
                },
            )
        }

        val settingChanges = buildList {
            if (optimistic.carPaint != prevSettings.carPaint) add("carPaint=${optimistic.carPaint.name}")
            if (optimistic.carModelOverrides != prevSettings.carModelOverrides) {
                val vk = _uiState.value.selectedVehicle?.vinKey
                add("carModelOverride=${vk?.let { optimistic.carModelOverrides[it]?.id } ?: "auto"}")
            }
            if (optimistic.customVehicleNames != prevSettings.customVehicleNames) add("customNameChanged=true")
            if (optimistic.themeMode != prevSettings.themeMode) add("theme=${optimistic.themeMode.name}")
            if (optimistic.colorPaletteMode != prevSettings.colorPaletteMode) add("palette=${optimistic.colorPaletteMode.name}")
            if (optimistic.pureBlackDark != prevSettings.pureBlackDark) add("oled=${optimistic.pureBlackDark}")
            if (optimistic.carHeroDisplayMode != prevSettings.carHeroDisplayMode) add("heroMode=${optimistic.carHeroDisplayMode.name}")
            if (optimistic.rangeStandard != prevSettings.rangeStandard) add("rangeStd=${optimistic.rangeStandard.name}")
            if (optimistic.includeLocation != prevSettings.includeLocation) add("includeLoc=${optimistic.includeLocation}")
            if (optimistic.widgetSlots != prevSettings.widgetSlots) add("widgetSlots=${optimistic.widgetSlots.map { it.id }}")
            if (optimistic.widgetSurfaceStyle != prevSettings.widgetSurfaceStyle ||
                optimistic.widgetOpacityPercent != prevSettings.widgetOpacityPercent ||
                optimistic.widgetTextTone != prevSettings.widgetTextTone
            ) {
                add("widgetStyle=${optimistic.widgetSurfaceStyle.name}/${optimistic.widgetOpacityPercent}%/${optimistic.widgetTextTone.name}")
            }
            if (optimistic.widgetAutoSyncActive != prevSettings.widgetAutoSyncActive ||
                optimistic.widgetRefreshMinutes != prevSettings.widgetRefreshMinutes
            ) {
                add("widgetSync=${optimistic.widgetAutoSyncActive}(${optimistic.widgetRefreshMinutes}m)")
            }
            if (optimistic.confirmHighRiskActions != prevSettings.confirmHighRiskActions) add("confirmHighRisk=${optimistic.confirmHighRiskActions}")
        }
        if (settingChanges.isNotEmpty()) {
            diagnosticLogger.info("SETTINGS", settingChanges.joinToString(" "))
        }

        // 开启「车辆定位」后立即向云端拉取一次实车位置，让首页右上角停车地图立刻呈现
        if (optimistic.includeLocation && !prevSettings.includeLocation && _uiState.value.isLoggedIn) {
            refreshState(CacheMode.LIVE)
        }

        // 切换车型外观或漆色时立即异步预热新高清图与小组件图，确保切回首页 0ms 秒出不闪
        if (optimistic.carPaint != prevSettings.carPaint ||
            optimistic.carModelOverrides != prevSettings.carModelOverrides ||
            optimistic.customVehicleNames != prevSettings.customVehicleNames
        ) {
            val nextPaint = optimistic.carPaint
            val nextModel = resolveCarModelPreset(
                vehicle = _uiState.value.selectedVehicle,
                customNames = optimistic.customVehicleNames,
                modelOverrides = optimistic.carModelOverrides,
            )
            appScope.launch {
                runCatching {
                    RuiCarBitmapCache.preload(context, nextModel, nextPaint, isWidget = false)
                    RuiCarBitmapCache.preload(context, nextModel, nextPaint, isWidget = true)
                }
            }
        }

        appScope.launch {
            val updated = preferencesStore.updateSettings(transform)
            if (updated != optimistic) {
                _uiState.update { it.copy(settings = updated) }
            }
            if (updated.widgetAutoSyncActive != prevSettings.widgetAutoSyncActive ||
                updated.widgetRefreshMinutes != prevSettings.widgetRefreshMinutes
            ) {
                RuiWidgetScheduler.syncSchedule(context, updated, forceUpdate = true)
            }
            val affectsWidget = updated.rangeStandard != prevSettings.rangeStandard ||
                updated.widgetSlots != prevSettings.widgetSlots ||
                updated.widgetSurfaceStyle != prevSettings.widgetSurfaceStyle ||
                updated.widgetOpacityPercent != prevSettings.widgetOpacityPercent ||
                updated.widgetTextTone != prevSettings.widgetTextTone ||
                updated.colorPaletteMode != prevSettings.colorPaletteMode ||
                updated.pureBlackDark != prevSettings.pureBlackDark ||
                updated.themeMode != prevSettings.themeMode ||
                updated.demoPowertrain != prevSettings.demoPowertrain ||
                updated.carPaint != prevSettings.carPaint ||
                updated.carModelOverrides != prevSettings.carModelOverrides ||
                updated.customVehicleNames != prevSettings.customVehicleNames
            if (affectsWidget) {
                _uiState.value.vehicleState?.let { st ->
                    preferencesStore.saveLastVehicleState(
                        _uiState.value.selectedVehicle,
                        st,
                        updated,
                        isDemo = _uiState.value.isDemoMode,
                    )
                }
                scheduleWidgetRefresh()
            }
        }
    }

    // ------------------------------------------------------------------
    // 座舱热舒适真实控制（Chery SDK 1.1.0：座椅加热/通风 + A00084 自动回退、方向盘加热、后挡除霜、极速降/升温）
    // ------------------------------------------------------------------

    fun setSeatThermal(
        position: SeatPosition,
        mode: SeatThermalMode,
        level: Int,
    ) {
        val snapshot = _uiState.value
        val isLegacyV2 = !snapshot.isDemoMode &&
            snapshot.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
        if (isLegacyV2 && position != SeatPosition.Driver) {
            diagnosticLogger.warn(
                "GEN2_ADAPT",
                "seat-blocked non-driver pos=${position.id} mode=$mode lv=$level source=${snapshot.cabinCapabilities.sourceLabel}",
            )
            return
        }
        val cap = snapshot.cabinCapabilities.seat(position)
        val curSeat = snapshot.cabinComfort.seat(position)
        val clampedLevel = if (mode == SeatThermalMode.Off) 0 else level.coerceIn(0, 3)

        // 严格尊重本车硬件配置，禁止向未配备的座椅通道发指令
        if (clampedLevel > 0) {
            if (mode == SeatThermalMode.Heat && !cap.heat) {
                diagnosticLogger.warn(
                    "CTRL_GUARD",
                    "seat-heat-blocked pos=${position.id} lv=$clampedLevel platform=${snapshot.selectedVehicle?.platform} source=${snapshot.cabinCapabilities.sourceLabel}",
                )
                return
            }
            if (mode == SeatThermalMode.Vent && !cap.vent) {
                diagnosticLogger.warn(
                    "CTRL_GUARD",
                    "seat-vent-blocked pos=${position.id} lv=$clampedLevel platform=${snapshot.selectedVehicle?.platform} source=${snapshot.cabinCapabilities.sourceLabel}",
                )
                return
            }
        }

        if (clampedLevel == 0) {
            val offSdkMode = curSeat.mode.toSdkModeOrNull()
                ?: mode.toSdkModeOrNull()
                ?: return
            val modeLabel = if (offSdkMode == SdkSeatThermalMode.HEATING) "加热" else "通风"
            executeControl(
                action = ControlAction.SeatThermal(
                    position = position.sdkPosition,
                    mode = offSdkMode,
                    level = 0,
                    minutes = 15,
                    autoFallbackToAirOnNoPermission = !isLegacyV2,
                ),
                actionLabel = "关闭${position.label}${modeLabel}",
            )
            return
        }

        val targetSdkMode = mode.toSdkModeOrNull() ?: return
        val label = "${position.label}${mode.label} ${clampedLevel}档"
        val curSdkMode = curSeat.mode.toSdkModeOrNull()
        val action: ControlAction = if (!isLegacyV2 && curSeat.isActive && curSdkMode != null && curSdkMode != targetSdkMode) {
            // 加热 ↔ 通风直接切换时在单次指令中先置 0 旧模式再开启新模式，避免互斥冲突（二代平台仅支持单通道指令）
            ControlAction.MultiSeatThermal(
                seats = linkedMapOf(
                    (position.sdkPosition to curSdkMode) to 0,
                    (position.sdkPosition to targetSdkMode) to clampedLevel,
                ),
                minutes = 15,
                autoFallbackToAirOnNoPermission = true,
            )
        } else {
            ControlAction.SeatThermal(
                position = position.sdkPosition,
                mode = targetSdkMode,
                level = clampedLevel,
                minutes = 15,
                autoFallbackToAirOnNoPermission = !isLegacyV2,
            )
        }
        executeControl(action = action, actionLabel = label)
    }

    fun toggleSteeringHeat(turnOn: Boolean) {
        val snap = _uiState.value
        if (!snap.cabinCapabilities.steeringHeat) {
            diagnosticLogger.warn(
                "CTRL_GUARD",
                "steering-heat-blocked turnOn=$turnOn platform=${snap.selectedVehicle?.platform} source=${snap.cabinCapabilities.sourceLabel}",
            )
            return
        }
        executeControl(
            action = ControlAction.SteeringWheelHeat(turnOn = turnOn),
            actionLabel = if (turnOn) "开启方向盘加热" else "关闭方向盘加热",
        )
    }

    fun toggleFrontWindshield(turnOn: Boolean, minutes: Int = 15) {
        val snap = _uiState.value
        if (!snap.cabinCapabilities.frontDefrost) {
            diagnosticLogger.warn(
                "CTRL_GUARD",
                "front-defrost-blocked turnOn=$turnOn platform=${snap.selectedVehicle?.platform} source=${snap.cabinCapabilities.sourceLabel}",
            )
            return
        }
        executeControl(
            action = ControlAction.FrontWindshield(turnOn = turnOn, minutes = minutes),
            actionLabel = if (turnOn) "开启前挡除霜" else "关闭前挡除霜",
        )
    }

    fun toggleRearDefrost(turnOn: Boolean) {
        val snap = _uiState.value
        if (!snap.cabinCapabilities.rearDefrost) {
            diagnosticLogger.warn(
                "CTRL_GUARD",
                "rear-defrost-blocked turnOn=$turnOn platform=${snap.selectedVehicle?.platform} source=${snap.cabinCapabilities.sourceLabel}",
            )
            return
        }
        executeControl(
            action = ControlAction.RearWindowDefrost(turnOn = turnOn, minutes = 15),
            actionLabel = if (turnOn) "开启后挡除霜" else "关闭后挡除霜",
        )
    }

    /**
     * 单次指令关闭当前所有开启中的座椅加热/通风（仅发送 1 条 MultiSeatThermal 或 SeatThermal，绝不循环连发）。
     */
    fun turnOffAllCabinSeats() {
        val snapshot = _uiState.value
        val isLegacyV2 = !snapshot.isDemoMode &&
            snapshot.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
        val activeSeats = snapshot.cabinComfort.seats.entries
            .mapNotNull { (pos, st) ->
                val sdkMode = st.mode.toSdkModeOrNull()
                if (st.isActive && sdkMode != null && (!isLegacyV2 || pos == SeatPosition.Driver)) {
                    (pos to sdkMode)
                } else null
            }
        if (activeSeats.isEmpty()) return
        if (activeSeats.size == 1 || isLegacyV2) {
            val (pos, sdkMode) = activeSeats.first()
            val modeLabel = if (sdkMode == SdkSeatThermalMode.HEATING) "加热" else "通风"
            executeControl(
                action = ControlAction.SeatThermal(
                    position = pos.sdkPosition,
                    mode = sdkMode,
                    level = 0,
                    minutes = 15,
                    autoFallbackToAirOnNoPermission = !isLegacyV2,
                ),
                actionLabel = "关闭${pos.label}${modeLabel}",
            )
            return
        }
        val payload = linkedMapOf<Pair<com.chery.sdk.SeatPosition, SdkSeatThermalMode>, Int>()
        activeSeats.forEach { (pos, sdkMode) ->
            payload[pos.sdkPosition to sdkMode] = 0
        }
        executeControl(
            action = ControlAction.MultiSeatThermal(
                seats = payload,
                minutes = 15,
                autoFallbackToAirOnNoPermission = true,
            ),
            actionLabel = "关闭全部座椅温控",
        )
    }

    /**
     * 当云端明确返回无权限 / 不支持（如 A00084 / A08980 / 你无权）时：
     * - 保留拒权原因，绝不换接口重发；
     * - 座椅单通道 / 方向盘加热在自动识别模式下自动隐藏该未配备通道，避免死按钮残留；
     * - 哨兵模式给出清晰可操作提示（未配备或需先在奇瑞官方 App 激活哨兵协议）。
     */
    private fun recordDeniedSeatIfApplicable(
        vehicle: VehicleInfo,
        action: ControlAction,
        rawMessage: String,
        code: String,
        isPermissionDenied: Boolean = false,
    ): String? {
        val snap = _uiState.value
        if (snap.isDemoMode) return null
        val normalizedCode = code.trim().uppercase(java.util.Locale.ROOT)
        val combined = "$normalizedCode $rawMessage".lowercase(java.util.Locale.ROOT)
        val isNoPermission = isPermissionDenied ||
            normalizedCode == "A00084" ||
            normalizedCode == "A08980" ||
            combined.contains("a00084") ||
            combined.contains("a08980") ||
            combined.contains("无权") ||
            combined.contains("权限不足") ||
            combined.contains("不支持") ||
            combined.contains("未配备") ||
            combined.contains("未开通") ||
            combined.contains("no permission") ||
            combined.contains("not support")
        if (!isNoPermission) return null

        val reasonDetail = rawMessage.trim().takeIf { it.isNotEmpty() && it.length <= 42 }
        val codeSuffix = normalizedCode.takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty()

        if (action is ControlAction.SentinelMode) {
            diagnosticLogger.warn("CTRL", "sentinel no-permission vin=${vehicle.vinMasked} platform=${vehicle.platform} code=$normalizedCode")
            val detail = reasonDetail?.let { "：$it" }.orEmpty()
            return "当前车辆暂无远程哨兵权限$detail$codeSuffix"
        }

        val seatOverride = snap.settings.seatLayoutOverrides[vehicle.vinKey] ?: SeatLayoutOverride.Auto
        if (seatOverride != SeatLayoutOverride.Auto) {
            return reasonDetail?.let { "无权执行：$it$codeSuffix" }
        }

        if (action is ControlAction.SteeringWheelHeat) {
            updateSettings { cur ->
                val existing = cur.deniedSeatChannels[vehicle.vinKey].orEmpty()
                if (STEERING_HEAT_DENIED_KEY in existing) cur
                else cur.copy(deniedSeatChannels = cur.deniedSeatChannels + (vehicle.vinKey to (existing + STEERING_HEAT_DENIED_KEY)))
            }
            diagnosticLogger.info("CABIN", "auto-hide denied steering heat vin=${vehicle.vinMasked} code=$normalizedCode")
            return "方向盘加热无控车权限$codeSuffix，已自动隐藏"
        }

        if (action !is ControlAction.SeatThermal) return null

        val pos = SeatPosition.fromStateKey(action.position.stateKey) ?: return null
        val mode = if (action.mode == SdkSeatThermalMode.VENTILATION) SeatThermalMode.Vent else SeatThermalMode.Heat
        val channelKey = seatChannelKey(pos, mode)
        updateSettings { cur ->
            val existing = cur.deniedSeatChannels[vehicle.vinKey].orEmpty()
            if (channelKey in existing) cur
            else cur.copy(deniedSeatChannels = cur.deniedSeatChannels + (vehicle.vinKey to (existing + channelKey)))
        }
        diagnosticLogger.info("CABIN", "auto-hide denied seat channel=$channelKey vin=${vehicle.vinMasked} code=$normalizedCode")
        return "${pos.label}${mode.label}无控车权限$codeSuffix，已自动隐藏"
    }

    /**
     * 为当前车辆保存座椅布局手动校准（自动识别 / 仅前排 / 前后四座 / 六座三排）；
     * 选回「自动识别」时同步清空历史自动隐藏记录以便重新识别。
     */
    fun setSeatLayoutOverride(override: SeatLayoutOverride) {
        val vinKey = _uiState.value.selectedVehicle?.vinKey ?: return
        updateSettings { cur ->
            val next = cur.seatLayoutOverrides.toMutableMap()
            val nextDenied = cur.deniedSeatChannels.toMutableMap()
            if (override == SeatLayoutOverride.Auto) {
                next.remove(vinKey)
                nextDenied.remove(vinKey)
            } else {
                next[vinKey] = override
            }
            cur.copy(
                seatLayoutOverrides = next.toMap(),
                deniedSeatChannels = nextDenied.toMap(),
            )
        }
        diagnosticLogger.info("CABIN", "setSeatLayoutOverride override=${override.name}")
    }

    /**
     * 打开座舱页时并行读取 `/asd/v1/vehicle/air` 与 `/asd/v1/vehicle/origin` 交叉核对座椅/除霜/空气净化能力（仅 NTSP v3，静默非阻塞）。
     */
    fun probeCabinAirStatus(force: Boolean = false) {
        val snap = _uiState.value
        val vehicle = snap.selectedVehicle ?: return
        if (snap.isDemoMode) return
        if (vehicle.platform != PlatformKind.NTSP_V3) {
            if (vehicle.platform == PlatformKind.LEGACY_TSP_V2 && loggedGen2CabinAirSkipVinKeys.add(vehicle.vinKey)) {
                diagnosticLogger.info(
                    "GEN2_ADAPT",
                    "cabin-air-probe skipped on LEGACY_TSP_V2 vin=${vehicle.vinMasked} source=${snap.cabinCapabilities.sourceLabel} heat=${snap.cabinCapabilities.seats.filterValues { it.heat }.keys.map { it.id }} vent=${snap.cabinCapabilities.seats.filterValues { it.vent }.keys.map { it.id }} steer=${snap.cabinCapabilities.steeringHeat}",
                )
            }
            return
        }
        val nowElapsed = SystemClock.elapsedRealtime()
        val prevProbeAt = lastAirProbeAtMsByVin[vehicle.vinKey] ?: 0L
        if (!force && prevProbeAt > 0L && nowElapsed - prevProbeAt < 12_000L) return
        lastAirProbeAtMsByVin[vehicle.vinKey] = nowElapsed
        appScope.launch(Dispatchers.IO) {
            val (airResult, originResult) = coroutineScope {
                val airJob = async { runCatching { cherySdk.getAirStatus(vehicle.vin).first } }
                val originJob = async { runCatching { cherySdk.getVehicleOriginState(vehicle.vin).first } }
                airJob.await() to originJob.await()
            }
            val originPayload = originResult.getOrNull()
            if (originPayload != null) {
                diagnosticLogger.info(
                    "CABIN_ORIGIN",
                    "vin=${vehicle.vinMasked} payload=${RuiLogSanitizer.sanitizePayload(originPayload, maxChars = 600)}",
                )
            }
            val payload = airResult.getOrNull()
            if (payload == null) {
                lastAirProbeAtMsByVin.remove(vehicle.vinKey)
                val err = airResult.exceptionOrNull()
                if (err != null) {
                    diagnosticLogger.warn("CABIN_AIR", "getAirStatus failed ${RuiLogSanitizer.describeThrowable(err)}")
                }
                return@launch
            }
            val nowMs = System.currentTimeMillis()
            val rawHints = parseAirStatusCabinSnapshot(payload, fetchedAtMs = nowMs)
            val overlay = confirmedCabinOverlayByVin[vehicle.vinKey]
            val hints = patchAirHintsWithCabinOverlay(rawHints, overlay, nowMs) ?: rawHints
            airHintsByVin[vehicle.vinKey] = hints
            diagnosticLogger.info(
                "CABIN_AIR",
                "vin=${vehicle.vinMasked} heat=${hints.seatHeatLevels.entries.joinToString(",") { "${it.key.id}=${it.value}" }} vent=${hints.seatVentLevels.entries.joinToString(",") { "${it.key.id}=${it.value}" }} steer=${hints.steeringHeatOn} purify=${hints.airPurifyOn} payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 1200)}",
            )
            var mergedStateForWidget: VehicleState? = null
            _uiState.update { cur ->
                if (cur.selectedVehicle?.vinKey != vehicle.vinKey) return@update cur
                val seatOverride = cur.settings.seatLayoutOverrides[vehicle.vinKey] ?: SeatLayoutOverride.Auto
                val curState = cur.vehicleState
                val updatedState = if (curState != null && (hints.seatHeatLevels.isNotEmpty() || hints.seatVentLevels.isNotEmpty())) {
                    val hMut = curState.seatHeating.toMutableMap()
                    val vMut = curState.seatVentilating.toMutableMap()
                    hints.seatHeatLevels.forEach { (pos, lv) -> hMut[pos.sdkPosition.stateKey] = lv }
                    hints.seatVentLevels.forEach { (pos, lv) -> vMut[pos.sdkPosition.stateKey] = lv }
                    curState.copy(
                        seatHeating = hMut.toMap(),
                        seatVentilating = vMut.toMap(),
                        steeringHeatOn = hints.steeringHeatOn ?: curState.steeringHeatOn,
                        frontDefrostOn = hints.frontDefrostOn ?: curState.frontDefrostOn,
                        rearDefrostOn = hints.rearDefrostOn ?: curState.rearDefrostOn,
                    )
                } else {
                    curState
                }
                if (updatedState != null && updatedState != curState) {
                    mergedStateForWidget = updatedState
                }
                cur.copy(
                    vehicleState = updatedState,
                    cabinComfort = syncCabinComfortFromState(updatedState, cur.cabinComfort, hints),
                    cabinCapabilities = resolveCabinCapabilities(
                        state = updatedState,
                        permissions = cur.permissions,
                        isDemoMode = cur.isDemoMode,
                        seatOverride = seatOverride,
                        vehiclePlatform = vehicle.platform,
                        airHints = hints,
                        deniedSeatChannels = cur.settings.deniedSeatChannels[vehicle.vinKey].orEmpty(),
                        sdkCapabilities = cur.sdkCapabilities,
                    ),
                )
            }
            mergedStateForWidget?.let { st ->
                val latest = _uiState.value
                preferencesStore.saveLastVehicleState(
                    latest.selectedVehicle,
                    st,
                    latest.settings,
                    isDemo = false,
                    permissions = latest.permissions,
                )
                scheduleWidgetRefresh()
            }
        }
    }

    // ------------------------------------------------------------------
    // 消息通知中心（统一走 SDK 1.6.0 BFF：getMessagePage / getMessageUnreadCount / markInboxMessageRead / getCarOperateRecords）
    // ------------------------------------------------------------------

    private fun hasCheryAppMessageSession(): Boolean {
        val s = cherySdk.session
        return s.hasNtspSdk || s.appAccessToken.isNotBlank() || s.refreshToken.isNotBlank()
    }

    private fun formatNotificationErrorCopy(err: Throwable?): String = when {
        err == null -> "消息拉取失败，请稍后重试"
        err is AuthExpiredException -> "登录态已过期，请在「我的」重新登录后重试"
        err is RateLimitException -> "请求过于频繁，请稍后再试"
        err is TransportException || err is java.net.SocketTimeoutException || err is java.net.UnknownHostException ->
            "网络连接不稳定，请下拉重试"
        err is ProtocolFormatException -> "云端消息格式异常，请稍后重试"
        err is BusinessRejectedException -> {
            val detail = err.serverMessage.trim().takeIf { it.isNotEmpty() && it.length <= 28 }
            if (detail != null) "云端返回：$detail" else "云端消息接口暂不可用（${err.code}）"
        }
        else -> "消息拉取失败，请稍后重试"
    }

    private suspend fun fetchUnreadCountForFolder(
        folder: MessageFolder,
        selectedVin: String?,
    ): Result<Int> {
        if (folder == MessageFolder.INBOX) {
            // 奇瑞云端 getInboxMessageUnreadCount 必选 Integer 参数 type（缺参固定返回 bizCode=400），优先显式携带 type=2
            val typed = runCatching {
                val data = cherySdk.callBff(
                    path = "web/message/getInboxMessageUnreadCount",
                    method = "GET",
                    query = mapOf("type" to "2"),
                ).first
                parseNotificationUnreadCount(data)
            }
            if (typed.isSuccess) return typed
            val typedErr = typed.exceptionOrNull()
            if (typedErr is CancellationException) throw typedErr
            if (typedErr is AuthExpiredException || typedErr is RateLimitException || typedErr is TransportException) {
                return Result.failure(typedErr)
            }
            return runCatching { cherySdk.getMessageUnreadCount(MessageFolder.INBOX) }
        }
        val primary = runCatching { cherySdk.getMessageUnreadCount(folder) }
        if (primary.isSuccess) return primary
        val err = primary.exceptionOrNull()
        if (err is CancellationException) throw err
        if (err is AuthExpiredException || err is RateLimitException || err is TransportException) {
            return Result.failure(err)
        }
        return if (!selectedVin.isNullOrBlank()) {
            runCatching {
                val data = cherySdk.callBff(
                    path = "web/chery/car-service/tsp-message/getUnread",
                    method = "GET",
                    query = mapOf("vin" to selectedVin),
                ).first
                parseNotificationUnreadCount(data)
            }
        } else {
            primary
        }
    }

    private suspend fun fetchVehicleAlertsPage(
        pageNum: Int,
        pageSize: Int,
        selectedVin: String?,
    ): Result<NotificationPageSlice> {
        val primary = runCatching {
            mapSdkMessagePage(
                page = cherySdk.getMessagePage(MessageFolder.VEHICLE, pageNum = pageNum, pageSize = pageSize),
                category = NotificationCategory.VehicleAlert,
            )
        }
        if (primary.isSuccess) {
            val slice = primary.getOrThrow()
            if (slice.items.isNotEmpty() || pageNum > 1 || selectedVin.isNullOrBlank()) {
                return primary
            }
            // 页 1 成功返回空且已绑定车辆时，补充查询该车哨兵/告警筛选列表；若补充查询失败仍保留主查询的成功空结果
            val sentinelFiltered = runCatching {
                val payload = cherySdk.callBff(
                    path = "web/chery/car-service/tsp-message/list",
                    method = "GET",
                    query = mapOf(
                        "messageTypeCode" to OFFICIAL_TSP_SENTINEL_TYPE_CODES,
                        "isSetRead" to "false",
                        "channel" to "2",
                        "vin" to selectedVin,
                        "pageNo" to pageNum.toString(),
                        "pageNum" to pageNum.toString(),
                        "pageSize" to pageSize.toString(),
                    ),
                ).first
                val items = parseTspMessages(payload)
                NotificationPageSlice(
                    items = items,
                    pageNum = pageNum,
                    hasNext = hasNextFromPagedPayload(payload, items.size, pageNum, pageSize),
                )
            }.getOrNull()
            return if (sentinelFiltered != null && sentinelFiltered.items.isNotEmpty()) {
                Result.success(sentinelFiltered)
            } else {
                primary
            }
        }
        val err = primary.exceptionOrNull()
        if (err is CancellationException) throw err
        if (err is AuthExpiredException || err is RateLimitException || err is TransportException) {
            return Result.failure(err)
        }
        // 需要消息类型或车型筛选参数时，保留原业务参数走 SDK callBff
        return runCatching {
            val query = buildMap {
                put("messageTypeCode", OFFICIAL_TSP_ALL_TYPE_CODES)
                put("isSetRead", "false")
                put("pageNo", pageNum.toString())
                put("pageNum", pageNum.toString())
                put("pageSize", pageSize.toString())
                if (!selectedVin.isNullOrBlank()) put("vin", selectedVin)
            }
            val payload = cherySdk.callBff(
                path = "web/chery/car-service/tsp-message/list",
                method = "GET",
                query = query,
            ).first
            val items = parseTspMessages(payload)
            NotificationPageSlice(
                items = items,
                pageNum = pageNum,
                hasNext = hasNextFromPagedPayload(payload, items.size, pageNum, pageSize),
            )
        }
    }

    private suspend fun fetchInboxPage(
        pageNum: Int,
        pageSize: Int,
    ): Result<NotificationPageSlice> {
        val primary = runCatching {
            mapSdkMessagePage(
                page = cherySdk.getMessagePage(MessageFolder.INBOX, pageNum = pageNum, pageSize = pageSize),
                category = NotificationCategory.Inbox,
            )
        }
        if (primary.isSuccess) return primary
        val err = primary.exceptionOrNull()
        if (err is CancellationException) throw err
        if (err is AuthExpiredException || err is RateLimitException || err is TransportException) {
            return Result.failure(err)
        }
        // 若云端要求按 messageTypeCode 分组筛选，通过 SDK callBff / getInboxMessages 保留原业务参数拉取
        return runCatching {
            val summaryRes = runCatching { cherySdk.callBff("web/message/getMessage", "GET").first }
            val discoveredCodes = summaryRes.getOrNull()
                ?.let(::parseInboxMessageTypeCodes)
                .orEmpty()
                .take(3)
            val targetCodes = discoveredCodes.ifEmpty { listOf("SYSTEM_MESSAGE") }
            val pagePayloads = coroutineScope {
                targetCodes.map { code ->
                    async {
                        runCatching {
                            cherySdk.getInboxMessages(
                                pageNum = pageNum,
                                pageSize = pageSize,
                                extraParams = mapOf(
                                    "messageTypeCode" to code,
                                    "isSetRead" to "false",
                                    "pageNo" to pageNum.toString(),
                                ),
                            ).first
                        }
                    }
                }.map { it.await() }
            }
            val succeededPayloads = pagePayloads.mapNotNull { it.getOrNull() }
            if (succeededPayloads.isEmpty()) {
                val firstErr = pagePayloads.firstNotNullOfOrNull { it.exceptionOrNull() }
                    ?: summaryRes.exceptionOrNull()
                    ?: err
                    ?: IOException("inbox failed")
                throw firstErr
            }
            val items = succeededPayloads.flatMap(::parseInboxMessages).distinctBy { it.id }
            val hasNext = succeededPayloads.any { payload ->
                hasNextFromPagedPayload(payload, parseInboxMessages(payload).size, pageNum, pageSize)
            }
            NotificationPageSlice(items = items, pageNum = pageNum, hasNext = hasNext)
        }
    }

    private suspend fun fetchOperateRecordsPage(
        selectedVin: String?,
        rawPhone: String,
        pageNum: Int,
        pageSize: Int,
    ): Result<NotificationPageSlice>? {
        if (selectedVin.isNullOrBlank()) return null
        return runCatching {
            val extra = buildMap {
                put("pageNo", pageNum.toString())
                if (rawPhone.isNotBlank()) put("phone", rawPhone)
            }
            val payload = cherySdk.getCarOperateRecords(
                vin = selectedVin,
                pageNum = pageNum,
                pageSize = pageSize,
                extraParams = extra,
            ).first
            val items = parseCarOperateRecords(payload)
            NotificationPageSlice(
                items = items,
                pageNum = pageNum,
                hasNext = hasNextFromPagedPayload(payload, items.size, pageNum, pageSize),
            )
        }
    }

    fun refreshNotificationUnreadCount(force: Boolean = false) {
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn) return
        if (!hasCheryAppMessageSession()) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastUnreadCheckAtMs < 45_000L) return
        lastUnreadCheckAtMs = now
        val accountRev = snap.accountRevision
        val selectedVin = snap.selectedVehicle?.vin?.trim()?.uppercase(java.util.Locale.ROOT)
        appScope.launch(Dispatchers.IO) {
            try {
                val (tspUnread, inboxUnread) = coroutineScope {
                    val tspJob = async { fetchUnreadCountForFolder(MessageFolder.VEHICLE, selectedVin).getOrNull() }
                    val inboxJob = async { fetchUnreadCountForFolder(MessageFolder.INBOX, selectedVin).getOrNull() }
                    tspJob.await() to inboxJob.await()
                }
                if (_uiState.value.accountRevision != accountRev || !_uiState.value.isLoggedIn) return@launch
                _notifications.update { cur ->
                    val nextTsp = tspUnread ?: cur.tspUnreadCount
                    val nextInbox = inboxUnread ?: cur.inboxUnreadCount
                    cur.copy(
                        tspUnreadCount = nextTsp,
                        inboxUnreadCount = nextInbox,
                        unreadCount = (nextTsp + nextInbox).coerceAtLeast(0),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                diagnosticLogger.warn("NOTIFY", "unread count failed ${RuiLogSanitizer.describeThrowable(e)}")
            }
        }
    }

    fun refreshNotifications(force: Boolean = true) {
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn) {
            if (_notifications.value.vehicleAlerts.isEmpty() && _notifications.value.inboxMessages.isEmpty()) {
                val name = resolveVehicleDisplayName(snap.selectedVehicle, snap.settings.customVehicleNames)
                _notifications.value = demoNotificationCenterState(name)
            }
            return
        }
        if (!hasCheryAppMessageSession()) {
            _notifications.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "当前智云账号不支持奇瑞云端消息中心，请改用奇瑞账号登录",
                )
            }
            return
        }
        val accountRev = snap.accountRevision
        val selectedVin = snap.selectedVehicle?.vin?.trim()?.uppercase(java.util.Locale.ROOT)
        val rawPhone = cherySdk.session.phone.trim()
        appScope.launch(Dispatchers.IO) {
            notificationMutex.withLock {
                val nowMs = System.currentTimeMillis()
                if (!force && nowMs - _notifications.value.lastLoadedAtMs < 15_000L && _notifications.value.lastLoadedAtMs > 0L) {
                    return@withLock
                }
                _notifications.update { it.copy(isLoading = true, errorMessage = null) }
                try {
                    val bundle = coroutineScope {
                        val tspJob = async { fetchVehicleAlertsPage(pageNum = 1, pageSize = 20, selectedVin = selectedVin) }
                        val inboxJob = async { fetchInboxPage(pageNum = 1, pageSize = 20) }
                        val opJob = async { fetchOperateRecordsPage(selectedVin = selectedVin, rawPhone = rawPhone, pageNum = 1, pageSize = 20) }
                        val tspUnreadJob = async { fetchUnreadCountForFolder(MessageFolder.VEHICLE, selectedVin) }
                        val inboxUnreadJob = async { fetchUnreadCountForFolder(MessageFolder.INBOX, selectedVin) }
                        NotifyFetchBundle(
                            tsp = tspJob.await(),
                            inbox = inboxJob.await(),
                            op = opJob.await(),
                            tspUnread = tspUnreadJob.await(),
                            inboxUnread = inboxUnreadJob.await(),
                        )
                    }
                    if (_uiState.value.accountRevision != accountRev || !_uiState.value.isLoggedIn) return@withLock

                    val tspUnread = bundle.tspUnread.getOrNull()
                        ?: bundle.tsp.getOrNull()?.items?.count { !it.isRead }
                    val inboxUnread = bundle.inboxUnread.getOrNull()
                        ?: bundle.inbox.getOrNull()?.items?.count { !it.isRead }

                    val allFailed = bundle.tsp.isFailure && bundle.inbox.isFailure && (bundle.op == null || bundle.op.isFailure)
                    val firstErr = bundle.tsp.exceptionOrNull() ?: bundle.inbox.exceptionOrNull() ?: bundle.op?.exceptionOrNull()
                    val globalError = if (allFailed && firstErr != null) formatNotificationErrorCopy(firstErr) else null

                    diagnosticLogger.info(
                        "NOTIFY",
                        "refresh alerts=${bundle.tsp.getOrNull()?.items?.size ?: -1} inbox=${bundle.inbox.getOrNull()?.items?.size ?: -1} ops=${bundle.op?.getOrNull()?.items?.size ?: -1} unread=(${tspUnread ?: -1},${inboxUnread ?: -1}) " +
                            "tspErr=${bundle.tsp.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"} " +
                            "inboxErr=${bundle.inbox.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"} " +
                            "opErr=${bundle.op?.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"}",
                    )
                    lastUnreadCheckAtMs = SystemClock.elapsedRealtime()
                    _notifications.update { cur ->
                        var merged = mergeNotificationCategoryResult(
                            current = cur,
                            category = NotificationCategory.VehicleAlert,
                            result = bundle.tsp,
                            append = false,
                            errorFormatter = ::formatNotificationErrorCopy,
                        )
                        merged = mergeNotificationCategoryResult(
                            current = merged,
                            category = NotificationCategory.Inbox,
                            result = bundle.inbox,
                            append = false,
                            errorFormatter = ::formatNotificationErrorCopy,
                        )
                        if (bundle.op != null) {
                            merged = mergeNotificationCategoryResult(
                                current = merged,
                                category = NotificationCategory.OperateLog,
                                result = bundle.op,
                                append = false,
                                errorFormatter = ::formatNotificationErrorCopy,
                            )
                        }
                        val nextTspU = tspUnread ?: merged.tspUnreadCount
                        val nextInboxU = inboxUnread ?: merged.inboxUnreadCount
                        merged.copy(
                            isLoading = false,
                            lastLoadedAtMs = System.currentTimeMillis(),
                            errorMessage = globalError,
                            tspUnreadCount = nextTspU,
                            inboxUnreadCount = nextInboxU,
                            unreadCount = (nextTspU + nextInboxU).coerceAtLeast(0),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    diagnosticLogger.error("NOTIFY", "refreshNotifications failed", e)
                    _notifications.update { it.copy(isLoading = false, errorMessage = formatNotificationErrorCopy(e)) }
                }
            }
        }
    }

    /** 加载指定通知分类的下一页（失败时保留已有列表并仅展示该类错误）。 */
    fun loadMoreNotifications(category: NotificationCategory) {
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn || !hasCheryAppMessageSession()) return
        val curNotif = _notifications.value
        if (curNotif.isLoading || curNotif.loadingMoreCategory != null || !curNotif.hasNextFor(category)) return
        val nextPage = curNotif.pageFor(category) + 1
        val accountRev = snap.accountRevision
        val selectedVin = snap.selectedVehicle?.vin?.trim()?.uppercase(java.util.Locale.ROOT)
        val rawPhone = cherySdk.session.phone.trim()
        appScope.launch(Dispatchers.IO) {
            notificationMutex.withLock {
                if (_notifications.value.loadingMoreCategory != null || !_notifications.value.hasNextFor(category)) {
                    return@withLock
                }
                _notifications.update { it.copy(loadingMoreCategory = category) }
                try {
                    val pageResult = when (category) {
                        NotificationCategory.VehicleAlert -> fetchVehicleAlertsPage(nextPage, 20, selectedVin)
                        NotificationCategory.Inbox -> fetchInboxPage(nextPage, 20)
                        NotificationCategory.OperateLog ->
                            fetchOperateRecordsPage(selectedVin, rawPhone, nextPage, 20)
                                ?: Result.success(NotificationPageSlice(emptyList(), nextPage, hasNext = false))
                    }
                    if (_uiState.value.accountRevision != accountRev || !_uiState.value.isLoggedIn) return@withLock
                    _notifications.update { cur ->
                        mergeNotificationCategoryResult(
                            current = cur,
                            category = category,
                            result = pageResult,
                            append = true,
                            errorFormatter = ::formatNotificationErrorCopy,
                        ).copy(loadingMoreCategory = null)
                    }
                } catch (e: CancellationException) {
                    _notifications.update { it.copy(loadingMoreCategory = null) }
                    throw e
                } catch (e: Exception) {
                    diagnosticLogger.warn("NOTIFY", "loadMore $category failed ${RuiLogSanitizer.describeThrowable(e)}")
                    _notifications.update { cur ->
                        cur.copy(
                            loadingMoreCategory = null,
                            categoryErrors = cur.categoryErrors + (category to formatNotificationErrorCopy(e)),
                        )
                    }
                }
            }
        }
    }

    fun markNotificationRead(item: RuiNotificationItem) {
        if (item.isRead) return
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn || !item.canMarkRead) {
            // 演示模式或无云端标记已读接口的本地项仅做本地预览态更新
            if (snap.isDemoMode) {
                _notifications.update { cur ->
                    applyMarkReadOutcome(cur, item, Result.success(Unit), ::formatNotificationErrorCopy)
                }
            }
            return
        }
        if (item.category != NotificationCategory.Inbox) return
        val accountRev = snap.accountRevision
        appScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                cherySdk.markInboxMessageRead(
                    messageId = item.id,
                    extraParams = mapOf("type" to "1"),
                ).first
            }
            if (outcome.isFailure) {
                diagnosticLogger.warn(
                    "NOTIFY",
                    "markInboxMessageRead failed ${outcome.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable)}",
                )
            }
            if (_uiState.value.accountRevision != accountRev || !_uiState.value.isLoggedIn) return@launch
            _notifications.update { cur ->
                applyMarkReadOutcome(cur, item, outcome, ::formatNotificationErrorCopy)
            }
        }
    }

    fun markAllInboxRead() {
        val curState = _notifications.value
        val unreadInbox = curState.inboxMessages.filter { !it.isRead }
        if (unreadInbox.isEmpty() && curState.inboxUnreadCount <= 0) return
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn) {
            if (snap.isDemoMode) {
                _notifications.update { cur ->
                    cur.copy(
                        inboxMessages = cur.inboxMessages.map { it.copy(isRead = true) },
                        inboxUnreadCount = 0,
                        unreadCount = cur.tspUnreadCount.coerceAtLeast(0),
                    )
                }
            }
            return
        }
        val accountRev = snap.accountRevision
        appScope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                cherySdk.callBff(
                    path = "web/message/readInboxMessage",
                    method = "POST",
                    query = mapOf("type" to "1"),
                    body = mapOf("type" to "1"),
                ).first
            }
            if (_uiState.value.accountRevision != accountRev || !_uiState.value.isLoggedIn) return@launch
            outcome.onSuccess {
                _notifications.update { cur ->
                    cur.copy(
                        inboxMessages = cur.inboxMessages.map { it.copy(isRead = true) },
                        inboxUnreadCount = 0,
                        unreadCount = cur.tspUnreadCount.coerceAtLeast(0),
                        categoryErrors = cur.categoryErrors - NotificationCategory.Inbox,
                    )
                }
            }.onFailure { err ->
                diagnosticLogger.warn("NOTIFY", "markAllInboxRead failed ${RuiLogSanitizer.describeThrowable(err)}")
                _notifications.update { cur ->
                    cur.copy(
                        categoryErrors = cur.categoryErrors + (
                            NotificationCategory.Inbox to "全部已读失败：${formatNotificationErrorCopy(err)}"
                            ),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 行程助手（行程足迹、按日回看、驾驶分析与记录开关）
    // ------------------------------------------------------------------

    private fun formatTripErrorCopy(err: Throwable?): String = when {
        err == null -> "行程数据拉取失败，请稍后重试"
        err is AuthExpiredException -> "登录态已过期，请在「我的」重新登录后重试"
        err is RateLimitException -> "请求过于频繁，请稍后再试"
        err is UnsupportedPlatformException ->
            err.message?.trim()?.takeIf { it.isNotEmpty() } ?: "当前车型平台暂不支持该行程接口"
        err is TransportException || err is java.net.SocketTimeoutException || err is java.net.UnknownHostException ->
            "网络连接不稳定，请下拉重试"
        err is ProtocolFormatException -> "云端行程数据格式异常，请稍后重试"
        err is BusinessRejectedException -> {
            val codeTag = err.code.trim().takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty()
            val detail = err.serverMessage.trim().takeIf { it.isNotEmpty() && it.length <= 28 }
            when {
                err.isPermissionDenied -> "当前车辆未开通此行程权限$codeTag"
                detail != null -> "云端返回：$detail$codeTag"
                else -> "云端行程接口暂不可用$codeTag"
            }
        }
        else -> "行程数据拉取失败，请稍后重试"
    }

    fun clearTripActionFeedback() {
        _tripFootprint.update { it.copy(actionFeedback = null) }
    }

    fun refreshTripFootprint(force: Boolean = true) {
        val snap = _uiState.value
        val currentDay = _tripFootprint.value.selectedDay.ifBlank { currentChinaDateKey() }
        if (snap.isDemoMode || !snap.isLoggedIn) {
            if (force || !_tripFootprint.value.isDemo || _tripFootprint.value.lastLoadedAtMs == 0L) {
                val name = resolveVehicleDisplayName(snap.selectedVehicle, snap.settings.customVehicleNames)
                _tripFootprint.value = demoTripFootprintState(
                    vehicleName = name,
                    powertrain = snap.powertrain,
                    selectedDay = currentDay,
                )
            }
            return
        }
        val vehicle = snap.selectedVehicle
        if (vehicle == null) {
            _tripFootprint.update {
                it.copy(
                    isDemo = false,
                    isSupported = false,
                    recordSwitchSupported = false,
                    isLoading = false,
                    globalError = "当前账号尚未绑定车辆",
                )
            }
            return
        }
        val platform = vehicle.platform
        if (platform == PlatformKind.ZHIYUN_V0300 || platform == PlatformKind.UNSUPPORTED) {
            _tripFootprint.update {
                it.copy(
                    platform = platform,
                    isDemo = false,
                    isSupported = false,
                    recordSwitchSupported = false,
                    isLoading = false,
                    globalError = null,
                    sanitizedSchemaReport = "=== 西瓜行程接口字段结构报告（已自动脱敏） ===\n车辆: ${vehicle.vinMasked} | 平台: ${platform.name}\n说明: 智云老车通道无云端历史行程接口，仅展示实时车况表显里程与能耗。",
                )
            }
            return
        }

        val accountRev = snap.accountRevision
        val vin = vehicle.vin
        val vinKey = vehicle.vinKey
        val vinMasked = vehicle.vinMasked
        val sdkCaps = snap.sdkCapabilities
        appScope.launch(Dispatchers.IO) {
            tripMutex.withLock {
                val nowMs = System.currentTimeMillis()
                val prev = _tripFootprint.value
                if (!force &&
                    !prev.isDemo &&
                    prev.platform == platform &&
                    prev.lastLoadedAtMs > 0L &&
                    nowMs - prev.lastLoadedAtMs < 15_000L
                ) {
                    return@withLock
                }
                val day = prev.selectedDay.ifBlank { currentChinaDateKey() }
                _tripFootprint.update {
                    it.copy(
                        platform = platform,
                        isSupported = true,
                        isDemo = false,
                        isLoading = true,
                        globalError = null,
                        selectedDay = day,
                    )
                }
                try {
                    if (platform == PlatformKind.LEGACY_TSP_V2) {
                        var effectiveDay = day
                        var dailyRes = runCatching { cherySdk.getDailyDriveRecords(vin, effectiveDay).first }
                        if (dailyRes.exceptionOrNull() is CancellationException) throw dailyRes.exceptionOrNull()!!
                        if (_uiState.value.accountRevision != accountRev ||
                            _uiState.value.selectedVehicle?.vinKey != vinKey
                        ) return@withLock

                        var dailyTrips = dailyRes.getOrNull()?.let {
                            parseTripRecords(it, defaultCanDelete = false, fallbackDateKey = effectiveDay)
                                .map(::applyCachedTripPlaceNames)
                        }
                        // 二代平台无日期索引接口：若首屏查今日无行程，自动依据最近车况 dataTime 日期做一次只读探测
                        val todayKeyNow = currentChinaDateKey()
                        val telemetryDateKey = _uiState.value.vehicleState?.dataTime
                            ?.trim()
                            ?.takeIf { it.length >= 10 && it[4] == '-' && it[7] == '-' }
                            ?.substring(0, 10)
                            ?.takeIf { it <= todayKeyNow }
                        if (dailyTrips.isNullOrEmpty() &&
                            effectiveDay == todayKeyNow &&
                            !telemetryDateKey.isNullOrBlank() &&
                            telemetryDateKey != effectiveDay
                        ) {
                            val fallbackRes = runCatching { cherySdk.getDailyDriveRecords(vin, telemetryDateKey).first }
                            if (fallbackRes.exceptionOrNull() is CancellationException) throw fallbackRes.exceptionOrNull()!!
                            val fallbackTrips = fallbackRes.getOrNull()?.let {
                                parseTripRecords(it, defaultCanDelete = false, fallbackDateKey = telemetryDateKey)
                                    .map(::applyCachedTripPlaceNames)
                            }
                            if (!fallbackTrips.isNullOrEmpty()) {
                                effectiveDay = telemetryDateKey
                                dailyRes = fallbackRes
                                dailyTrips = fallbackTrips
                            }
                        }

                        val nextErrors = buildMap<String, String> {
                            dailyRes.exceptionOrNull()?.let { put("daily", formatTripErrorCopy(it)) }
                        }
                        val report = buildSanitizedTripSchemaReport(
                            vinMasked = vinMasked,
                            platform = platform,
                            selectedDay = effectiveDay,
                            sections = linkedMapOf("daily" to dailyRes),
                            trackPointCount = dailyTrips?.maxOfOrNull { it.trackPoints.size } ?: 0,
                        )
                        diagnosticLogger.info(
                            "TRIP",
                            "refresh gen2 day=$effectiveDay daily=${dailyTrips?.size ?: -1} err=${dailyRes.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"}",
                        )
                        _tripFootprint.update { cur ->
                            val nextDaily = dailyTrips ?: cur.dailyRecords
                            val nextActive = buildSet {
                                addAll(cur.activeTripDates)
                                if (nextDaily.isNotEmpty()) add(effectiveDay)
                            }
                            cur.copy(
                                platform = platform,
                                isSupported = true,
                                isDemo = false,
                                isLoading = false,
                                // 二代平台无法读取开关态，且 /vehicleCommand/tripSwitch 网关校验 401，隐藏无效伪关闭开关
                                recordSwitchSupported = false,
                                selectedDay = effectiveDay,
                                activeTripDates = nextActive,
                                dailyRecords = nextDaily,
                                lastTrip = nextDaily.firstOrNull() ?: cur.lastTrip,
                                lastTripTrack = nextDaily.firstOrNull()?.trackPoints ?: cur.lastTripTrack,
                                lastLoadedAtMs = System.currentTimeMillis(),
                                globalError = if (dailyRes.isFailure && cur.dailyRecords.isEmpty()) {
                                    formatTripErrorCopy(dailyRes.exceptionOrNull())
                                } else {
                                    null
                                },
                                sectionErrors = nextErrors,
                                sanitizedSchemaReport = report,
                            )
                        }
                        enrichMissingTripAddressesAsync(accountRev = accountRev, vinKey = vinKey)
                        return@withLock
                    }

                    // 三代 NTSP 平台：并行拉取开关态、最近行程与详情、历史列表、按日回看与驾驶分析
                    val bundle = coroutineScope {
                        val stateJob = async { runCatching { cherySdk.getDriveRecordState(vin).first } }
                        val lastJob = async { runCatching { cherySdk.getLastDriveRecord(vin).first } }
                        val detailJob = async { runCatching { cherySdk.getLastDriveDetail(vin).first } }
                        val recordsJob = async { runCatching { cherySdk.getDriveRecords(vin, pageNum = 1, pageSize = 10).first } }
                        val dailyJob = async { runCatching { cherySdk.getDailyDriveRecords(vin, day).first } }
                        val analysisJob = async { runCatching { cherySdk.getDriveAnalysis(vin, pageNum = 1, pageSize = 10).first } }
                        TripFetchBundle(
                            state = stateJob.await(),
                            last = lastJob.await(),
                            detail = detailJob.await(),
                            records = recordsJob.await(),
                            daily = dailyJob.await(),
                            analysis = analysisJob.await(),
                        )
                    }
                    listOf(
                        bundle.state.exceptionOrNull(),
                        bundle.last.exceptionOrNull(),
                        bundle.detail.exceptionOrNull(),
                        bundle.records.exceptionOrNull(),
                        bundle.daily.exceptionOrNull(),
                        bundle.analysis.exceptionOrNull(),
                    ).firstOrNull { it is CancellationException }?.let { throw it }

                    if (_uiState.value.accountRevision != accountRev ||
                        _uiState.value.selectedVehicle?.vinKey != vinKey
                    ) return@withLock

                    val switchState = bundle.state.getOrNull()?.let(::parseDriveRecordSwitchState)
                    val lastItem = bundle.last.getOrNull()?.let { parseSingleTripRecord(it, defaultCanDelete = true) }
                    val cloudTotalDistanceKm = bundle.last.getOrNull()?.let(::parseLastDriveDistanceSum)
                    val detailItem = bundle.detail.getOrNull()?.let { parseSingleTripRecord(it, defaultCanDelete = true) }
                    val detailTrack = bundle.detail.getOrNull()?.let(::parseTripTrackPoints).orEmpty()
                    val indexedDates = bundle.records.getOrNull()?.let(::parseDriveRecordDates).orEmpty()
                    val rawParsedRecords = bundle.records.getOrNull()?.let { parseTripRecords(it, defaultCanDelete = true) }
                    val rawParsedDaily = bundle.daily.getOrNull()?.let {
                        parseTripRecords(it, defaultCanDelete = true, fallbackDateKey = day)
                    }
                    val parsedAnalysis = bundle.analysis.getOrNull()?.let(::parseTripAnalysisItems)

                    // 三代实车 `/drive/record` 返回有行程的日期索引列表 `{dataList:[{date:...}]}`：
                    // 并行拉取最近 4 个有行程日期的当日详情（跳过已拉取的 day 避免重复请求），直接装满「行程记录」全量详情！
                    val loadedDateKeys = LinkedHashSet<String>()
                    if (rawParsedDaily != null) loadedDateKeys += day
                    val hydratedByDate: Map<String, List<TripRecordItem>> = if (rawParsedRecords.isNullOrEmpty() && indexedDates.isNotEmpty()) {
                        val batchDates = indexedDates.take(4)
                        val missingDates = batchDates.filter { it != day }
                        val fetched = coroutineScope {
                            missingDates.map { targetDate ->
                                async {
                                    targetDate to runCatching {
                                        parseTripRecords(
                                            cherySdk.getDailyDriveRecords(vin, targetDate).first,
                                            defaultCanDelete = true,
                                            fallbackDateKey = targetDate,
                                        )
                                    }.getOrNull()
                                }
                            }.map { it.await() }
                        }
                        buildMap {
                            if (rawParsedDaily != null && day in batchDates) {
                                put(day, rawParsedDaily)
                            }
                            fetched.forEach { (d, list) ->
                                if (list != null) {
                                    loadedDateKeys += d
                                    put(d, list)
                                }
                            }
                        }
                    } else if (rawParsedRecords.isNullOrEmpty() && rawParsedDaily.isNullOrEmpty()) {
                        // 无日期索引且今日为空时，向前自动补查近 2 天
                        val d1 = shiftChinaDateKey(day, -1L, maxDateKey = currentChinaDateKey())
                        val d2 = shiftChinaDateKey(day, -2L, maxDateKey = currentChinaDateKey())
                        val fetched = coroutineScope {
                            listOf(d1, d2).map { targetDate ->
                                async {
                                    targetDate to runCatching {
                                        parseTripRecords(
                                            cherySdk.getDailyDriveRecords(vin, targetDate).first,
                                            defaultCanDelete = true,
                                            fallbackDateKey = targetDate,
                                        )
                                    }.getOrNull()
                                }
                            }.map { it.await() }
                        }
                        buildMap {
                            fetched.forEach { (d, list) ->
                                if (list != null) {
                                    loadedDateKeys += d
                                    put(d, list)
                                }
                            }
                        }
                    } else {
                        emptyMap()
                    }

                    val hydratedTripsList = sortTripRecordsNewestFirst(
                        indexedDates
                            .ifEmpty { hydratedByDate.keys.sortedDescending() }
                            .flatMap { d -> hydratedByDate[d].orEmpty() }
                            .ifEmpty { rawParsedDaily.orEmpty() },
                    )

                    val baseLast = mergeTripRecord(lastItem, detailItem, detailTrack)
                    // 从最新倒序排列的日行程里，按 ID / 轨迹终点距离 / 里程时长精准匹配 `/last` 对应的完整行程，
                    // 避免把当天更早的一段低速挪车误匹配到首屏最近行程主角卡
                    val richCandidates = hydratedTripsList.ifEmpty { rawParsedRecords.orEmpty() }
                    val matchedRichTrip = when {
                        richCandidates.isEmpty() -> null
                        baseLast == null -> richCandidates.first()
                        baseLast.rawRecordId.isNotEmpty() -> richCandidates.firstOrNull { it.rawRecordId == baseLast.rawRecordId }
                        else -> {
                            val latestDayKey = richCandidates.first().dateKey
                            val latestDayTrips = richCandidates.filter { it.dateKey == latestDayKey }
                            latestDayTrips.firstOrNull { cand ->
                                val endClose = baseLast.endPoint != null && cand.endPoint != null &&
                                    haversineKm(baseLast.endPoint, cand.endPoint) <= 0.5
                                val distClose = baseLast.distanceKm != null && cand.distanceKm != null &&
                                    kotlin.math.abs(baseLast.distanceKm - cand.distanceKm) <= 1.5
                                val durClose = baseLast.durationMin == null || cand.durationMin == null ||
                                    kotlin.math.abs(baseLast.durationMin - cand.durationMin) <= 3
                                (endClose && (distClose || baseLast.distanceKm == null)) || (distClose && durClose)
                            }
                        }
                    }
                    val mergedLast = when {
                        matchedRichTrip != null && baseLast != null -> mergeTripRecord(
                            primary = matchedRichTrip,
                            detail = baseLast,
                            track = if (detailTrack.size >= matchedRichTrip.trackPoints.size) detailTrack else matchedRichTrip.trackPoints,
                        )
                        baseLast != null -> baseLast
                        else -> richCandidates.firstOrNull()
                    }
                    val mergedTrack = mergedLast?.trackPoints.orEmpty().ifEmpty { detailTrack }

                    val combinedRecords: List<TripRecordItem>? = when {
                        !rawParsedRecords.isNullOrEmpty() -> {
                            val patched = rawParsedRecords.map { rec ->
                                if (mergedLast != null && (rec.id == mergedLast.id || (rec.rawRecordId.isNotEmpty() && rec.rawRecordId == mergedLast.rawRecordId))) {
                                    mergeTripRecord(rec, mergedLast, mergedTrack) ?: rec
                                } else {
                                    rec
                                }
                            }
                            val extras = if (mergedLast != null && patched.none { it.id == mergedLast.id || (mergedLast.rawRecordId.isNotEmpty() && it.rawRecordId == mergedLast.rawRecordId) }) {
                                listOf(mergedLast)
                            } else {
                                emptyList()
                            }
                            sortTripRecordsNewestFirst((extras + patched).distinctBy { it.rawRecordId.ifEmpty { it.id } })
                        }
                        hydratedTripsList.isNotEmpty() -> {
                            val patched = hydratedTripsList.map { rec ->
                                if (mergedLast != null && (rec.id == mergedLast.id || (rec.rawRecordId.isNotEmpty() && rec.rawRecordId == mergedLast.rawRecordId))) {
                                    mergedLast
                                } else {
                                    rec
                                }
                            }
                            sortTripRecordsNewestFirst(patched.distinctBy { it.rawRecordId.ifEmpty { it.id } })
                        }
                        mergedLast != null -> listOf(mergedLast)
                        bundle.records.isSuccess -> emptyList()
                        else -> null
                    }

                    val activeDates = buildSet {
                        addAll(indexedDates)
                        combinedRecords.orEmpty().forEach { if (it.dateKey.length == 10) add(it.dateKey) }
                        rawParsedDaily.orEmpty().forEach { if (it.dateKey.length == 10) add(it.dateKey) }
                        mergedLast?.dateKey?.takeIf { it.length == 10 }?.let { add(it) }
                    }

                    // 若当前选中日（如今天）无行程且已有历史活跃日期，首次进入自动落在最近有行程的一天，避免回看页空白
                    val autoFallbackDay = if (rawParsedDaily.isNullOrEmpty() && prev.lastLoadedAtMs == 0L && activeDates.isNotEmpty()) {
                        activeDates.max()
                    } else {
                        day
                    }
                    val effectiveDaily: List<TripRecordItem>? = when {
                        autoFallbackDay != day -> {
                            hydratedByDate[autoFallbackDay]
                                ?: combinedRecords.orEmpty().filter { it.dateKey == autoFallbackDay }.takeIf { it.isNotEmpty() }
                                ?: rawParsedDaily
                        }
                        !rawParsedDaily.isNullOrEmpty() -> rawParsedDaily
                        else -> {
                            hydratedByDate[day]
                                ?: combinedRecords.orEmpty().filter { it.dateKey == day }.takeIf { it.isNotEmpty() }
                                ?: rawParsedDaily
                        }
                    }

                    val hasMoreIndexedDates = indexedDates.any { it !in loadedDateKeys }
                    val recordsHasNext = hasMoreIndexedDates || if (rawParsedRecords != null) {
                        hasNextTripPage(bundle.records.getOrNull(), maxOf(rawParsedRecords.size, indexedDates.size), pageNum = 1, pageSize = 10)
                    } else {
                        false
                    }

                    val nextSectionErrors = buildMap<String, String> {
                        bundle.state.exceptionOrNull()?.let { put("state", formatTripErrorCopy(it)) }
                        bundle.last.exceptionOrNull()?.let { put("last", formatTripErrorCopy(it)) }
                        bundle.detail.exceptionOrNull()?.let { put("detail", formatTripErrorCopy(it)) }
                        bundle.records.exceptionOrNull()?.let { put("records", formatTripErrorCopy(it)) }
                        bundle.daily.exceptionOrNull()?.let { put("daily", formatTripErrorCopy(it)) }
                        bundle.analysis.exceptionOrNull()?.let { put("analysis", formatTripErrorCopy(it)) }
                    }
                    val allFailed = bundle.state.isFailure &&
                        bundle.last.isFailure &&
                        bundle.records.isFailure &&
                        bundle.daily.isFailure &&
                        bundle.analysis.isFailure
                    val firstErr = bundle.records.exceptionOrNull()
                        ?: bundle.last.exceptionOrNull()
                        ?: bundle.state.exceptionOrNull()

                    val report = buildSanitizedTripSchemaReport(
                        vinMasked = vinMasked,
                        platform = platform,
                        selectedDay = autoFallbackDay,
                        sections = linkedMapOf(
                            "state" to bundle.state,
                            "last" to bundle.last,
                            "detail" to bundle.detail,
                            "records" to bundle.records,
                            "daily" to bundle.daily,
                            "analysis" to bundle.analysis,
                        ),
                        trackPointCount = mergedTrack.size,
                    )
                    diagnosticLogger.info(
                        "TRIP",
                        "refresh gen3 switch=$switchState indexedDates=${indexedDates.size} records=${combinedRecords?.size ?: -1} daily=${effectiveDaily?.size ?: -1} analysis=${parsedAnalysis?.size ?: -1} trackPts=${mergedTrack.size} errs=${nextSectionErrors.keys.joinToString(",")}",
                    )
                    val switchSupported = sdkCaps?.driveRecordSwitch ?: true
                    _tripFootprint.update { cur ->
                        val nextRecords = (combinedRecords ?: cur.records).map(::applyCachedTripPlaceNames)
                        val nextDaily = (effectiveDaily ?: cur.dailyRecords).map(::applyCachedTripPlaceNames)
                        val nextLast = (mergedLast ?: if (bundle.last.isSuccess && bundle.records.isSuccess) null else cur.lastTrip)
                            ?.let(::applyCachedTripPlaceNames)
                        cur.copy(
                            platform = platform,
                            isSupported = true,
                            isDemo = false,
                            isLoading = false,
                            recordSwitchOn = switchState ?: cur.recordSwitchOn,
                            recordSwitchSupported = switchSupported,
                            selectedDay = autoFallbackDay,
                            activeTripDates = cur.activeTripDates + activeDates,
                            indexedTripDates = if (indexedDates.isNotEmpty()) indexedDates else cur.indexedTripDates,
                            loadedIndexedDates = loadedDateKeys.toSet(),
                            cloudTotalDistanceKm = cloudTotalDistanceKm ?: cur.cloudTotalDistanceKm,
                            lastTrip = nextLast,
                            lastTripTrack = if (mergedTrack.isNotEmpty() || (bundle.detail.isSuccess && bundle.last.isSuccess)) {
                                mergedTrack
                            } else {
                                cur.lastTripTrack
                            },
                            records = nextRecords,
                            recordsPage = if (bundle.records.isSuccess) 1 else cur.recordsPage,
                            recordsHasNext = recordsHasNext,
                            dailyRecords = nextDaily,
                            analysisItems = parsedAnalysis ?: cur.analysisItems,
                            analysisPage = if (parsedAnalysis != null) 1 else cur.analysisPage,
                            analysisHasNext = if (parsedAnalysis != null) {
                                hasNextTripPage(bundle.analysis.getOrNull(), parsedAnalysis.size, pageNum = 1, pageSize = 10)
                            } else {
                                cur.analysisHasNext
                            },
                            lastLoadedAtMs = System.currentTimeMillis(),
                            globalError = if (allFailed && firstErr != null) formatTripErrorCopy(firstErr) else null,
                            sectionErrors = nextSectionErrors,
                            sanitizedSchemaReport = report,
                        )
                    }
                    enrichMissingTripAddressesAsync(accountRev = accountRev, vinKey = vinKey)
                } catch (e: CancellationException) {
                    _tripFootprint.update { it.copy(isLoading = false) }
                    throw e
                } catch (e: Exception) {
                    diagnosticLogger.error("TRIP", "refreshTripFootprint failed", e)
                    _tripFootprint.update {
                        it.copy(
                            isLoading = false,
                            globalError = formatTripErrorCopy(e),
                        )
                    }
                }
            }
        }
    }

    fun selectTripDay(day: String) {
        val cleanDay = day.trim()
        if (cleanDay.isBlank()) return
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn) {
            _tripFootprint.update { cur ->
                cur.copy(
                    selectedDay = cleanDay,
                    dailyRecords = cur.records.filter { it.dateKey == cleanDay },
                    sectionErrors = cur.sectionErrors - "daily",
                )
            }
            return
        }
        val vehicle = snap.selectedVehicle ?: return
        if (vehicle.platform != PlatformKind.NTSP_V3 && vehicle.platform != PlatformKind.LEGACY_TSP_V2) return
        val accountRev = snap.accountRevision
        val vin = vehicle.vin
        val vinKey = vehicle.vinKey
        _tripFootprint.update { cur ->
            cur.copy(
                selectedDay = cleanDay,
                isLoadingDaily = true,
                dailyRecords = cur.records.filter { it.dateKey == cleanDay },
                sectionErrors = cur.sectionErrors - "daily",
            )
        }
        appScope.launch(Dispatchers.IO) {
            val res = runCatching { cherySdk.getDailyDriveRecords(vin, cleanDay).first }
            if (res.exceptionOrNull() is CancellationException) throw res.exceptionOrNull()!!
            if (_uiState.value.accountRevision != accountRev ||
                _uiState.value.selectedVehicle?.vinKey != vinKey
            ) return@launch
            res.onSuccess { payload ->
                val list = parseTripRecords(
                    payload = payload,
                    defaultCanDelete = vehicle.platform == PlatformKind.NTSP_V3,
                    fallbackDateKey = cleanDay,
                ).map(::applyCachedTripPlaceNames)
                diagnosticLogger.info("TRIP", "selectDay day=$cleanDay count=${list.size}")
                _tripFootprint.update { cur ->
                    if (cur.selectedDay != cleanDay) return@update cur
                    val fallbackFromRecords = cur.records.filter { it.dateKey == cleanDay }
                    val merged = if (list.isNotEmpty()) list else fallbackFromRecords
                    val nextActive = if (merged.isNotEmpty()) cur.activeTripDates + cleanDay else cur.activeTripDates
                    cur.copy(
                        isLoadingDaily = false,
                        dailyRecords = merged,
                        activeTripDates = nextActive,
                        sectionErrors = cur.sectionErrors - "daily",
                    )
                }
                enrichMissingTripAddressesAsync(accountRev = accountRev, vinKey = vinKey)
            }.onFailure { err ->
                diagnosticLogger.warn("TRIP", "selectDay failed day=$cleanDay err=${RuiLogSanitizer.describeThrowable(err)}")
                _tripFootprint.update { cur ->
                    if (cur.selectedDay != cleanDay) return@update cur
                    cur.copy(
                        isLoadingDaily = false,
                        sectionErrors = cur.sectionErrors + ("daily" to formatTripErrorCopy(err)),
                    )
                }
            }
        }
    }

    fun loadMoreTripRecords() {
        val snap = _uiState.value
        val curTrip = _tripFootprint.value
        if (snap.isDemoMode || !snap.isLoggedIn) return
        val vehicle = snap.selectedVehicle ?: return
        if (vehicle.platform != PlatformKind.NTSP_V3) return
        if (curTrip.isLoading || curTrip.isLoadingMoreRecords || !curTrip.recordsHasNext) return
        val nextPage = curTrip.recordsPage + 1
        val accountRev = snap.accountRevision
        val vin = vehicle.vin
        val vinKey = vehicle.vinKey
        appScope.launch(Dispatchers.IO) {
            tripMutex.withLock {
                if (_tripFootprint.value.isLoadingMoreRecords || !_tripFootprint.value.recordsHasNext) return@withLock
                _tripFootprint.update { it.copy(isLoadingMoreRecords = true) }
                try {
                    val curSnapshot = _tripFootprint.value
                    val unloadedDates = curSnapshot.indexedTripDates.filter { it !in curSnapshot.loadedIndexedDates }
                    if (unloadedDates.isNotEmpty()) {
                        val batch = unloadedDates.take(4)
                        val fetched = coroutineScope {
                            batch.map { targetDate ->
                                async {
                                    targetDate to runCatching {
                                        parseTripRecords(
                                            cherySdk.getDailyDriveRecords(vin, targetDate).first,
                                            defaultCanDelete = true,
                                            fallbackDateKey = targetDate,
                                        ).map(::applyCachedTripPlaceNames)
                                    }.getOrNull()
                                }
                            }.map { it.await() }
                        }
                        if (_uiState.value.accountRevision != accountRev ||
                            _uiState.value.selectedVehicle?.vinKey != vinKey
                        ) return@withLock

                        val newlyLoadedDates = fetched.mapNotNull { (d, list) -> if (list != null) d else null }.toSet()
                        val moreTrips = fetched.flatMap { it.second.orEmpty() }
                        _tripFootprint.update { cur ->
                            val nextLoaded = cur.loadedIndexedDates + newlyLoadedDates
                            val stillHasUnloaded = cur.indexedTripDates.any { it !in nextLoaded }
                            cur.copy(
                                isLoadingMoreRecords = false,
                                records = sortTripRecordsNewestFirst((cur.records + moreTrips).distinctBy { it.rawRecordId.ifEmpty { it.id } }),
                                loadedIndexedDates = nextLoaded,
                                activeTripDates = cur.activeTripDates + newlyLoadedDates,
                                recordsHasNext = stillHasUnloaded,
                                sectionErrors = cur.sectionErrors - "records",
                            )
                        }
                        enrichMissingTripAddressesAsync(accountRev = accountRev, vinKey = vinKey)
                        return@withLock
                    }

                    val payload = cherySdk.getDriveRecords(vin, pageNum = nextPage, pageSize = 10).first
                    if (_uiState.value.accountRevision != accountRev ||
                        _uiState.value.selectedVehicle?.vinKey != vinKey
                    ) return@withLock
                    val moreDates = parseDriveRecordDates(payload)
                    val moreDirect = parseTripRecords(payload, defaultCanDelete = true).map(::applyCachedTripPlaceNames)
                    if (moreDirect.isEmpty() && moreDates.isNotEmpty()) {
                        val batch = moreDates.filter { it !in _tripFootprint.value.loadedIndexedDates }.take(4)
                        val fetched = coroutineScope {
                            batch.map { targetDate ->
                                async {
                                    targetDate to runCatching {
                                        parseTripRecords(
                                            cherySdk.getDailyDriveRecords(vin, targetDate).first,
                                            defaultCanDelete = true,
                                            fallbackDateKey = targetDate,
                                        ).map(::applyCachedTripPlaceNames)
                                    }.getOrNull()
                                }
                            }.map { it.await() }
                        }
                        val loadedNow = fetched.mapNotNull { (d, list) -> if (list != null) d else null }.toSet()
                        val moreTrips = fetched.flatMap { it.second.orEmpty() }
                        _tripFootprint.update { cur ->
                            val mergedDates = (cur.indexedTripDates + moreDates).distinct().sortedDescending()
                            val nextLoaded = cur.loadedIndexedDates + loadedNow
                            val hasNext = mergedDates.any { it !in nextLoaded } ||
                                hasNextTripPage(payload, moreDates.size, pageNum = nextPage, pageSize = 10)
                            cur.copy(
                                isLoadingMoreRecords = false,
                                records = sortTripRecordsNewestFirst((cur.records + moreTrips).distinctBy { it.rawRecordId.ifEmpty { it.id } }),
                                indexedTripDates = mergedDates,
                                loadedIndexedDates = nextLoaded,
                                activeTripDates = cur.activeTripDates + moreDates,
                                recordsPage = nextPage,
                                recordsHasNext = hasNext,
                                sectionErrors = cur.sectionErrors - "records",
                            )
                        }
                    } else {
                        val hasNext = hasNextTripPage(payload, moreDirect.size, pageNum = nextPage, pageSize = 10)
                        val extraDates = moreDirect.map { it.dateKey }.filter { it.length == 10 }.toSet()
                        _tripFootprint.update { cur ->
                            cur.copy(
                                isLoadingMoreRecords = false,
                                records = sortTripRecordsNewestFirst((cur.records + moreDirect).distinctBy { it.rawRecordId.ifEmpty { it.id } }),
                                activeTripDates = cur.activeTripDates + extraDates,
                                recordsPage = nextPage,
                                recordsHasNext = hasNext,
                                sectionErrors = cur.sectionErrors - "records",
                            )
                        }
                    }
                    enrichMissingTripAddressesAsync(accountRev = accountRev, vinKey = vinKey)
                } catch (e: CancellationException) {
                    _tripFootprint.update { it.copy(isLoadingMoreRecords = false) }
                    throw e
                } catch (e: Exception) {
                    diagnosticLogger.warn("TRIP", "loadMoreRecords failed ${RuiLogSanitizer.describeThrowable(e)}")
                    _tripFootprint.update { cur ->
                        cur.copy(
                            isLoadingMoreRecords = false,
                            sectionErrors = cur.sectionErrors + ("records" to formatTripErrorCopy(e)),
                        )
                    }
                }
            }
        }
    }

    private fun applyCachedTripPlaceNames(item: TripRecordItem): TripRecordItem {
        val sLabel = item.startLabel.ifBlank { RuiTripGeocoder.peek(item.startPoint).orEmpty() }
        val eLabel = item.endLabel.ifBlank { RuiTripGeocoder.peek(item.endPoint).orEmpty() }
        return if (sLabel == item.startLabel && eLabel == item.endLabel) {
            item
        } else {
            item.copy(startLabel = sLabel, endLabel = eLabel)
        }
    }

    /** 仅在内存按需将缺失地名的行程起终点坐标解析为简洁中文地名，绝不落盘或打印日志。 */
    private fun enrichMissingTripAddressesAsync(accountRev: Long, vinKey: String) {
        val snapshot = _tripFootprint.value
        val candidates = (listOfNotNull(snapshot.lastTrip) + snapshot.records + snapshot.dailyRecords)
            .distinctBy { it.id }
            .filter { (it.startLabel.isBlank() && it.startPoint != null) || (it.endLabel.isBlank() && it.endPoint != null) }
            .take(10)
        if (candidates.isEmpty()) return
        appScope.launch(Dispatchers.IO) {
            val resolvedMap = LinkedHashMap<String, Pair<String, String>>()
            for (item in candidates) {
                if (_uiState.value.accountRevision != accountRev ||
                    _uiState.value.selectedVehicle?.vinKey != vinKey
                ) return@launch
                val s = item.startLabel.ifBlank {
                    RuiTripGeocoder.resolveShortPlace(context, item.startPoint).orEmpty()
                }
                val e = item.endLabel.ifBlank {
                    RuiTripGeocoder.resolveShortPlace(context, item.endPoint).orEmpty()
                }
                if (s != item.startLabel || e != item.endLabel) {
                    resolvedMap[item.id] = s to e
                }
            }
            if (resolvedMap.isEmpty()) return@launch
            if (_uiState.value.accountRevision != accountRev ||
                _uiState.value.selectedVehicle?.vinKey != vinKey
            ) return@launch
            fun patch(t: TripRecordItem): TripRecordItem {
                val pair = resolvedMap[t.id] ?: return t
                return t.copy(
                    startLabel = pair.first.ifBlank { t.startLabel },
                    endLabel = pair.second.ifBlank { t.endLabel },
                )
            }
            _tripFootprint.update { cur ->
                cur.copy(
                    lastTrip = cur.lastTrip?.let(::patch),
                    records = cur.records.map(::patch),
                    dailyRecords = cur.dailyRecords.map(::patch),
                )
            }
        }
    }

    fun loadMoreTripAnalysis() {
        val snap = _uiState.value
        val curTrip = _tripFootprint.value
        if (snap.isDemoMode || !snap.isLoggedIn) return
        val vehicle = snap.selectedVehicle ?: return
        if (vehicle.platform != PlatformKind.NTSP_V3) return
        if (curTrip.isLoading || curTrip.isLoadingMoreAnalysis || !curTrip.analysisHasNext) return
        val nextPage = curTrip.analysisPage + 1
        val accountRev = snap.accountRevision
        val vin = vehicle.vin
        val vinKey = vehicle.vinKey
        appScope.launch(Dispatchers.IO) {
            tripMutex.withLock {
                if (_tripFootprint.value.isLoadingMoreAnalysis || !_tripFootprint.value.analysisHasNext) return@withLock
                _tripFootprint.update { it.copy(isLoadingMoreAnalysis = true) }
                try {
                    val payload = cherySdk.getDriveAnalysis(vin, pageNum = nextPage, pageSize = 10).first
                    if (_uiState.value.accountRevision != accountRev ||
                        _uiState.value.selectedVehicle?.vinKey != vinKey
                    ) return@withLock
                    val more = parseTripAnalysisItems(payload)
                    val hasNext = hasNextTripPage(payload, more.size, pageNum = nextPage, pageSize = 10)
                    _tripFootprint.update { cur ->
                        cur.copy(
                            isLoadingMoreAnalysis = false,
                            analysisItems = (cur.analysisItems + more).distinctBy { it.id },
                            analysisPage = nextPage,
                            analysisHasNext = hasNext,
                            sectionErrors = cur.sectionErrors - "analysis",
                        )
                    }
                } catch (e: CancellationException) {
                    _tripFootprint.update { it.copy(isLoadingMoreAnalysis = false) }
                    throw e
                } catch (e: Exception) {
                    diagnosticLogger.warn("TRIP", "loadMoreAnalysis failed ${RuiLogSanitizer.describeThrowable(e)}")
                    _tripFootprint.update { cur ->
                        cur.copy(
                            isLoadingMoreAnalysis = false,
                            sectionErrors = cur.sectionErrors + ("analysis" to formatTripErrorCopy(e)),
                        )
                    }
                }
            }
        }
    }

    fun setTripRecordingEnabled(enabled: Boolean) {
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn) {
            _tripFootprint.update {
                it.copy(
                    recordSwitchOn = enabled,
                    actionFeedback = if (enabled) "演示模式：已开启云端行程记录" else "演示模式：已暂停云端行程记录",
                )
            }
            return
        }
        val vehicle = snap.selectedVehicle ?: return
        if (_tripFootprint.value.isTogglingSwitch) return
        if (vehicle.platform == PlatformKind.LEGACY_TSP_V2) {
            diagnosticLogger.warn(
                "GEN2_ADAPT",
                "trip-switch-blocked enabled=$enabled vin=${vehicle.vinMasked} reason=gateway_401_param_unadapted",
            )
            _tripFootprint.update {
                it.copy(actionFeedback = "二代平台行程开关参数待适配，请在奇瑞官方 App 中设置")
            }
            return
        }
        if (vehicle.platform != PlatformKind.NTSP_V3) return
        val accountRev = snap.accountRevision
        val vin = vehicle.vin
        val vinKey = vehicle.vinKey
        _tripFootprint.update { it.copy(isTogglingSwitch = true, actionFeedback = null) }
        appScope.launch(Dispatchers.IO) {
            // 单次下发，不自动重试
            val outcome = runCatching { cherySdk.setDriveRecordSwitch(vin, enabled).first }
            if (outcome.exceptionOrNull() is CancellationException) throw outcome.exceptionOrNull()!!
            if (_uiState.value.accountRevision != accountRev ||
                _uiState.value.selectedVehicle?.vinKey != vinKey
            ) return@launch
            outcome.onSuccess {
                diagnosticLogger.info("TRIP", "setDriveRecordSwitch ok enabled=$enabled")
                _tripFootprint.update { cur ->
                    cur.copy(
                        isTogglingSwitch = false,
                        recordSwitchOn = enabled,
                        sectionErrors = cur.sectionErrors - "state",
                        actionFeedback = if (enabled) "已开启云端行程记录，下次熄火后自动同步" else "已关闭云端行程记录",
                    )
                }
            }.onFailure { err ->
                diagnosticLogger.warn("TRIP", "setDriveRecordSwitch failed ${RuiLogSanitizer.describeThrowable(err)}")
                _tripFootprint.update { cur ->
                    cur.copy(
                        isTogglingSwitch = false,
                        actionFeedback = "切换失败：${formatTripErrorCopy(err)}",
                    )
                }
            }
        }
    }

    fun deleteTripRecord(item: TripRecordItem) {
        if (!item.canDelete || item.rawRecordId.isBlank()) return
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn) {
            _tripFootprint.update { cur ->
                val nextRecords = cur.records.filterNot { it.id == item.id }
                val nextDaily = cur.dailyRecords.filterNot { it.id == item.id }
                val nextLast = if (cur.lastTrip?.id == item.id) nextRecords.firstOrNull() else cur.lastTrip
                cur.copy(
                    records = nextRecords,
                    dailyRecords = nextDaily,
                    lastTrip = nextLast,
                    lastTripTrack = nextLast?.trackPoints.orEmpty(),
                    actionFeedback = "演示模式：已删除该条行程记录",
                )
            }
            return
        }
        val vehicle = snap.selectedVehicle ?: return
        if (vehicle.platform != PlatformKind.NTSP_V3) return
        if (_tripFootprint.value.deletingTripId != null) return
        val accountRev = snap.accountRevision
        val vin = vehicle.vin
        val vinKey = vehicle.vinKey
        _tripFootprint.update { it.copy(deletingTripId = item.id, actionFeedback = null) }
        appScope.launch(Dispatchers.IO) {
            // 单次删除，仅云端确认成功后从本地列表移除
            val outcome = runCatching { cherySdk.deleteDriveRecords(vin, listOf(item.rawRecordId)).first }
            if (outcome.exceptionOrNull() is CancellationException) throw outcome.exceptionOrNull()!!
            if (_uiState.value.accountRevision != accountRev ||
                _uiState.value.selectedVehicle?.vinKey != vinKey
            ) return@launch
            outcome.onSuccess {
                diagnosticLogger.info("TRIP", "deleteDriveRecords ok")
                _tripFootprint.update { cur ->
                    val nextRecords = cur.records.filterNot { it.id == item.id || it.rawRecordId == item.rawRecordId }
                    val nextDaily = cur.dailyRecords.filterNot { it.id == item.id || it.rawRecordId == item.rawRecordId }
                    val nextLast = if (cur.lastTrip?.id == item.id || cur.lastTrip?.rawRecordId == item.rawRecordId) {
                        nextRecords.firstOrNull()
                    } else {
                        cur.lastTrip
                    }
                    cur.copy(
                        deletingTripId = null,
                        records = nextRecords,
                        dailyRecords = nextDaily,
                        lastTrip = nextLast,
                        lastTripTrack = nextLast?.trackPoints.orEmpty(),
                        actionFeedback = "已删除该条云端行程记录",
                    )
                }
            }.onFailure { err ->
                diagnosticLogger.warn("TRIP", "deleteDriveRecords failed ${RuiLogSanitizer.describeThrowable(err)}")
                _tripFootprint.update { cur ->
                    cur.copy(
                        deletingTripId = null,
                        actionFeedback = "删除失败：${formatTripErrorCopy(err)}",
                    )
                }
            }
        }
    }

    fun triggerQuickCool(turnOn: Boolean = true, minutes: Int = 15) {
        val stateSnap = _uiState.value
        val caps = stateSnap.cabinCapabilities
        val isLegacyV2 = !stateSnap.isDemoMode &&
            stateSnap.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
        // 二代平台（platform=1）无一键极速降温与自定义温度映射，不误发自定义 18°C 空调
        if (isLegacyV2 || !caps.quickCool) {
            diagnosticLogger.warn(
                if (isLegacyV2) "GEN2_ADAPT" else "CTRL_GUARD",
                "quick-cool-blocked turnOn=$turnOn isLegacyV2=$isLegacyV2 capQuickCool=${caps.quickCool} platform=${stateSnap.selectedVehicle?.platform}",
            )
            return
        }
        executeControl(
            action = ControlAction.QuickCool(
                turnOn = turnOn,
                minutes = minutes,
                temperatureC = 18.0,
                seatVentPositions = caps.equippedVentSdkSeats,
            ),
            actionLabel = if (turnOn) "一键极速降温" else "关闭极速降温",
        )
    }

    fun triggerQuickHeat(turnOn: Boolean = true, minutes: Int = 15) {
        val stateSnap = _uiState.value
        val caps = stateSnap.cabinCapabilities
        if (!caps.quickHeat) {
            diagnosticLogger.warn(
                "CTRL_GUARD",
                "quick-heat-blocked turnOn=$turnOn capQuickHeat=false platform=${stateSnap.selectedVehicle?.platform}",
            )
            return
        }
        val isLegacyV2 = !stateSnap.isDemoMode &&
            stateSnap.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
        executeControl(
            action = if (isLegacyV2) {
                // 二代平台 oneClickHeating 仅支持纯开关，不携带三代自定义温度/时长/座椅/除霜扩展项
                ControlAction.QuickHeat(turnOn = turnOn)
            } else {
                ControlAction.QuickHeat(
                    turnOn = turnOn,
                    minutes = minutes,
                    temperatureC = 28.0,
                    frontWindshield = caps.frontDefrost,
                    rearDefrost = caps.rearDefrost,
                    steeringWheel = caps.steeringHeat,
                    seatHeatPositions = caps.equippedHeatSdkSeats,
                )
            },
            actionLabel = if (turnOn) "一键极速制热" else "关闭极速制热",
        )
    }

    /**
     * 从 /asd/v1/vehicle/location 或 /asc/v1/vc/vehicleLocation 响应中提取有效内存坐标
     * （兼容顶层/嵌套节点及 1e6 微度整数格式，绝不落盘或打印日志）。
     */
    private fun extractCoordsFromLocationPayload(payload: Any?): Pair<Double, Double>? {
        val map = payload as? Map<*, *> ?: return null
        val candidates = buildList {
            add(map)
            for (nestedKey in listOf("data", "location", "position", "vehicleLocation", "gps")) {
                val sub = map[nestedKey] as? Map<*, *>
                if (sub != null) {
                    add(sub)
                    for (deepKey in listOf("location", "position", "gps")) {
                        (sub[deepKey] as? Map<*, *>)?.let { add(it) }
                    }
                }
            }
        }
        fun normalizeDegree(raw: Double): Double =
            if (kotlin.math.abs(raw) > 1000.0) raw / 1_000_000.0 else raw

        fun readDouble(node: Map<*, *>, vararg keys: String): Double? {
            for (k in keys) {
                val raw = node[k] ?: continue
                val d = when (raw) {
                    is Number -> raw.toDouble()
                    is String -> raw.trim().toDoubleOrNull()
                    else -> null
                }?.let(::normalizeDegree)
                if (d != null && d.isFinite() && kotlin.math.abs(d) > 0.01) return d
            }
            return null
        }
        for (node in candidates) {
            val lat = readDouble(node, "lat", "latitude", "gcj02Lat", "vehicleLat", "gpsLat")
            val lon = readDouble(node, "lon", "lng", "longitude", "gcj02Lon", "vehicleLon", "gpsLon")
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                return lat to lon
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // 诊断日志导出与清理（严格脱敏，不含任何凭据/完整 VIN/定位/明文手机号）
    // ------------------------------------------------------------------

    /**
     * 导出前对尚未采集过只读能力元数据的老平台车辆补做一次只读探测（各最多等待 4 秒），
     * 以便日志直接带回真实车型的只读控制菜单/权限结构与车名信息；绝不下发任何控车指令。
     */
    private suspend fun ensurePlatformProbedBeforeExport() {
        // 先并发做一次 5 域名只读连通性诊断（最多等待 4 秒），即使未登录也能定位 DNS/TLS/代理/超时异常
        val netDiag = withTimeoutOrNull(4_000L) {
            runCatching { cherySdk.diagnoseConnectivity() }.getOrNull()
        }
        if (!netDiag.isNullOrEmpty()) {
            val summary = netDiag.joinToString(" | ") { item ->
                if (item.ok) {
                    "${item.host}=ok(${item.httpStatus ?: "-"},${item.elapsedMs}ms,${item.protocol.ifBlank { "-" }})"
                } else {
                    val reason = RuiLogSanitizer.sanitizeText(item.errorMessage).take(48)
                    "${item.host}=ERR(${item.errorType.ifBlank { "IO" }}:${item.elapsedMs}ms${if (reason.isNotBlank()) ",$reason" else ""})"
                }
            }
            lastConnectivitySummary = summary
            diagnosticLogger.info("NET_DIAG", summary)
        }
        val selected = _uiState.value.selectedVehicle ?: return
        if (selected.vin.isBlank()) return
        if (selected.platform == PlatformKind.LEGACY_TSP_V2 && cherySdk.session.hasNtspSdk) {
            coroutineScope {
                val permJob = async {
                    if (!probedLegacyV2PermsVinKeys.add(selected.vinKey)) return@async
                    val permOutcome = withTimeoutOrNull(5_000L) {
                        runCatching { fetchLegacyV2PermissionsWithFallback(selected) }
                    }
                    when {
                        permOutcome == null -> {
                            probedLegacyV2PermsVinKeys.remove(selected.vinKey)
                            diagnosticLogger.warn("LEGACY_V2_PERMS", "vin=${selected.vinMasked} typeId=${selected.vehicleTypeId} export-probe timeout")
                        }
                        permOutcome.isSuccess -> {
                            val (payload, nodes) = permOutcome.getOrThrow()
                            diagnosticLogger.info(
                                "LEGACY_V2_PERMS",
                                "vin=${selected.vinMasked} typeId=${selected.vehicleTypeId} payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 8000, maxDepth = 10)}",
                            )
                            diagnosticLogger.info(
                                "LEGACY_V2_PERMS_NODES",
                                "vin=${selected.vinMasked} count=${nodes.size} nodes=[${nodes.take(120).joinToString(",") { "${it.code}:${it.text}" }}]",
                            )
                            applyLegacyV2Permissions(selected, nodes)
                        }
                        else -> {
                            probedLegacyV2PermsVinKeys.remove(selected.vinKey)
                            diagnosticLogger.warn(
                                "LEGACY_V2_PERMS",
                                "vin=${selected.vinMasked} typeId=${selected.vehicleTypeId} failed=${permOutcome.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable)}",
                            )
                        }
                    }
                }
                val detailJob = async {
                    if (!needsDetailModelEnrichment(selected)) return@async
                    if (!enrichedDetailVinKeys.add(selected.vinKey)) return@async
                    withTimeoutOrNull(4_000L) {
                        val detailRes = runCatching { cherySdk.getVehicleDetailSimple(selected.vin).first }
                        val detailErr = detailRes.exceptionOrNull()
                        detailRes.onSuccess { payload ->
                            val extracted = extractBestModelNameFromDetailPayload(payload)
                            diagnosticLogger.info(
                                "DETAIL",
                                "export-probe detail-simple vin=${selected.vinMasked} extracted=$extracted payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 2400)}",
                            )
                        }.onFailure { err ->
                            diagnosticLogger.warn("DETAIL", "export-probe detail-simple failed vin=${selected.vinMasked} ${RuiLogSanitizer.describeThrowable(err)}")
                        }
                        if (!isUaaRefreshTokenRejected(detailErr)) {
                            val tspRes = runCatching { cherySdk.getTspVehicleInfo(selected.vin).first }
                            tspRes.onSuccess { payload ->
                                val extracted = extractBestModelNameFromDetailPayload(payload)
                                diagnosticLogger.info(
                                    "DETAIL",
                                    "export-probe tspVehicleInfo vin=${selected.vinMasked} extracted=$extracted payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 2400)}",
                                )
                            }.onFailure { err ->
                                diagnosticLogger.warn("DETAIL", "export-probe tspVehicleInfo failed vin=${selected.vinMasked} ${RuiLogSanitizer.describeThrowable(err)}")
                            }
                        }
                    }
                }
                val tripJob = async {
                    if (!probedLegacyV2TripExportVinKeys.add(selected.vinKey)) return@async
                    val today = currentChinaDateKey()
                    val tripRes = withTimeoutOrNull(4_000L) {
                        runCatching { cherySdk.getDailyDriveRecords(selected.vin, today).first }
                    }
                    when {
                        tripRes == null -> {
                            probedLegacyV2TripExportVinKeys.remove(selected.vinKey)
                            diagnosticLogger.warn("GEN2_ADAPT", "export-probe tripOneDay timeout day=$today")
                        }
                        tripRes.isSuccess -> {
                            val payload = tripRes.getOrNull()
                            val parsed = payload?.let { parseTripRecords(it, defaultCanDelete = false, fallbackDateKey = today) }.orEmpty()
                            diagnosticLogger.info(
                                "GEN2_ADAPT",
                                "export-probe tripOneDay ok day=$today count=${parsed.size} payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 2400)}",
                            )
                        }
                        else -> {
                            probedLegacyV2TripExportVinKeys.remove(selected.vinKey)
                            diagnosticLogger.warn(
                                "GEN2_ADAPT",
                                "export-probe tripOneDay failed day=$today err=${tripRes.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable)}",
                            )
                        }
                    }
                }
                permJob.await()
                detailJob.await()
                tripJob.await()
            }
            // 无论之前是否清过日志，导出前均补充一份二代能力矩阵与原始遥测字段基线
            val latestUi = _uiState.value
            val latestSt = latestUi.vehicleState
            val deniedChannels = latestUi.settings.deniedSeatChannels[selected.vinKey].orEmpty()
            val rawKeys = latestSt?.rawRedacted?.keys?.sorted().orEmpty()
            val cabin = latestUi.cabinCapabilities
            val ctl = latestUi.controlCapabilities
            diagnosticLogger.info(
                "GEN2_ADAPT",
                "snapshot ${describeVehicleForLog(selected)} canCtl=${latestUi.canRemoteControl} pt=${latestUi.powertrain} perms=${latestUi.permissions.size} " +
                    "ctlSlots=${ctl.supportedSlots.map { it.id }} " +
                    "cabin(src=${cabin.sourceLabel},customTemp=${cabin.supportsCustomClimateTemp},qCool=${cabin.quickCool},qHeat=${cabin.quickHeat},fDefrost=${cabin.frontDefrost},rDefrost=${cabin.rearDefrost},purify=${cabin.airPurify},steer=${cabin.steeringHeat},denied=$deniedChannels) " +
                    "sdkCaps=${RuiLogSanitizer.sanitizePayload(latestUi.sdkCapabilities?.toSummaryMap(), maxChars = 1600)} " +
                    "rawKeys(${rawKeys.size})=[${rawKeys.take(120).joinToString(",")}]",
            )
            if (latestSt != null && latestSt.rawRedacted.isNotEmpty() && lastRawStatePayloadByVin[selected.vinKey] == null) {
                val sanitizedRaw = RuiLogSanitizer.sanitizePayload(latestSt.rawRedacted, maxChars = 8000)
                lastRawStatePayloadByVin[selected.vinKey] = sanitizedRaw
                diagnosticLogger.info("STATE_RAW", "vin=${selected.vinMasked} raw=$sanitizedRaw")
            }
            return
        }
        if (!cherySdk.session.hasZhiyun || selected.platform != PlatformKind.ZHIYUN_V0300) return
        if (probedZhiyunMenuVinKeys.add(selected.vinKey)) {
            val outcome = withTimeoutOrNull(4_000L) {
                runCatching { cherySdk.getZhiyunControlMenu(selected.vin).first }
            }
            when {
                outcome == null -> {
                    probedZhiyunMenuVinKeys.remove(selected.vinKey)
                    diagnosticLogger.warn("ZHIYUN_969", "vin=${selected.vinMasked} export-probe timeout")
                }
                outcome.isSuccess -> {
                    val payload = outcome.getOrNull()
                    diagnosticLogger.info(
                        "ZHIYUN_969",
                        "vin=${selected.vinMasked} menu=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 5600, maxDepth = 10)}",
                    )
                    diagnosticLogger.info(
                        "ZHIYUN_969_NODES",
                        "vin=${selected.vinMasked} nodes=${RuiLogSanitizer.summarizeZhiyunAuthorityTree(payload)}",
                    )
                    applyZhiyunAuthorityPermissions(selected, payload)
                }
                else -> {
                    probedZhiyunMenuVinKeys.remove(selected.vinKey)
                    diagnosticLogger.warn(
                        "ZHIYUN_969",
                        "vin=${selected.vinMasked} failed=${outcome.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable)}",
                    )
                }
            }
        }
        if (probedZhiyunUserInfoVinKeys.add(selected.vinKey)) {
            val userOutcome = withTimeoutOrNull(4_000L) {
                runCatching { cherySdk.getZhiyunUserInfo().first }
            }
            when {
                userOutcome == null -> {
                    probedZhiyunUserInfoVinKeys.remove(selected.vinKey)
                    diagnosticLogger.warn("ZHIYUN_112", "vin=${selected.vinMasked} export-probe timeout")
                }
                userOutcome.isSuccess -> {
                    val payload = userOutcome.getOrNull()
                    val extracted = extractBestModelNameFromDetailPayload(payload)
                    diagnosticLogger.info(
                        "ZHIYUN_112",
                        "vin=${selected.vinMasked} extracted=$extracted payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 4800, maxDepth = 10)}",
                    )
                    if (extracted != null) {
                        upgradeVehicleModelNameIfBetter(selected.vinKey, extracted)
                    }
                }
                else -> {
                    probedZhiyunUserInfoVinKeys.remove(selected.vinKey)
                    diagnosticLogger.warn(
                        "ZHIYUN_112",
                        "vin=${selected.vinMasked} failed=${userOutcome.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable)}",
                    )
                }
            }
        }
    }

    private fun buildDiagnosticHeaderLines(): List<String> {
        val ui = _uiState.value
        val session = cherySdk.session
        val appVersion = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            "${info.versionName ?: "unknown"} (${PackageInfoCompat.getLongVersionCode(info)})"
        }.getOrDefault("unknown")

        return buildList {
            add("应用版本: $appVersion")
            add("系统环境: Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) | ${Build.MANUFACTURER} ${Build.MODEL}")
            runCatching {
                val cfg = context.resources.configuration
                val metrics = context.resources.displayMetrics
                val night = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                add(
                    "屏幕参数: ${cfg.screenWidthDp}x${cfg.screenHeightDp}dp sw=${cfg.smallestScreenWidthDp}dp density=${metrics.density} fontScale=${cfg.fontScale} night=$night",
                )
            }
            runCatching {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val pm = context.packageManager
                val launcher = resolveDefaultHomeLauncherPackage(context)
                val pinSupported = appWidgetManager.isRequestPinAppWidgetSupported
                val ignoreBattery = isIgnoringBatteryOptimizations(context)
                add(
                    "桌面与保活: launcher=$launcher pinSupported=$pinSupported ignoreBattery=$ignoreBattery autoSync=${ui.settings.widgetAutoSyncActive}(${ui.settings.widgetRefreshMinutes}m)",
                )
                val installedProviders = runCatching {
                    appWidgetManager.getInstalledProvidersForPackage(context.packageName, null)
                }.getOrDefault(emptyList())
                val formatSummaries = mutableListOf<String>()
                val enabledSummaries = mutableListOf<String>()
                val instanceLines = mutableListOf<String>()
                var totalWidgets = 0
                for (format in WidgetFormat.entries) {
                    val component = ComponentName(context, format.receiver)
                    val ids = runCatching { appWidgetManager.getAppWidgetIds(component) }.getOrDefault(IntArray(0))
                    val compState = runCatching { pm.getComponentEnabledSetting(component) }
                        .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                    val enabled = compState != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
                        compState != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    totalWidgets += ids.size
                    formatSummaries += "${format.shortCode}=${ids.size}"
                    enabledSummaries += "${format.shortCode}=$enabled"
                    ids.forEach { id ->
                        if (instanceLines.size < 8) {
                            val opts = runCatching { appWidgetManager.getAppWidgetOptions(id) }.getOrNull()
                            instanceLines += "  [W${instanceLines.size}] type=${format.shortCode} ${formatWidgetBounds(opts)}"
                        }
                    }
                }
                add(
                    "小组件状态: total=$totalWidgets (${formatSummaries.joinToString(", ")}) registeredProviders=${installedProviders.size} enabled=(${enabledSummaries.joinToString(",")})",
                )
                instanceLines.forEach { add(it) }
            }
            val resolvedModel = resolveCarModelPreset(
                vehicle = ui.selectedVehicle,
                customNames = ui.settings.customVehicleNames,
                modelOverrides = ui.settings.carModelOverrides,
            )
            val hasModelOverride = ui.selectedVehicle?.vinKey?.let { it in ui.settings.carModelOverrides } == true
            add(
                "外观与设置: model=${resolvedModel.id}(override=$hasModelOverride) paint=${ui.settings.carPaint.name} theme=${ui.settings.themeMode.name}/${ui.settings.colorPaletteMode.name}/oled=${ui.settings.pureBlackDark} hero=${ui.settings.carHeroDisplayMode.name} widgetStyle=${ui.settings.widgetSurfaceStyle.name}/${ui.settings.widgetOpacityPercent}%/${ui.settings.widgetTextTone.name} rangeStd=${ui.settings.rangeStandard.name} customNames=${ui.settings.customVehicleNames.size}",
            )
            val sdkExpHint = formatSdkTokenExpiryHint(
                session.sdkTokenExpireMs?.takeIf { it > 0L } ?: parseJwtExpiryEpochMs(session.sdkToken),
            )
            add(
                "会话状态: loggedIn=${ui.isLoggedIn} demo=${ui.isDemoMode} hasNtsp=${session.hasNtspSdk} hasZhiyun=${session.hasZhiyun} hasRefresh=${session.refreshToken.isNotBlank()} sdkExp=${sdkExpHint ?: "-"} legacyGw=${session.zhiyunUseLegacyGateway} hasPhone=${session.phone.isNotBlank()}",
            )
            add("车辆数量: ${ui.vehicles.size}")
            ui.vehicles.forEachIndexed { idx, v ->
                val mark = if (v.vinKey == ui.selectedVehicle?.vinKey) "*" else " "
                add("  [$mark$idx] ${describeVehicleForLog(v)}")
            }
            val caps = ui.controlCapabilities
            add(
                "当前判定: powertrain=${ui.powertrain} canRemoteControl=${ui.canRemoteControl} permissions=${ui.permissions.size} caps(lock=${caps.lock},climate=${caps.climate},eng=${caps.engineStart},chg=${caps.chargeControl},sentinel=${caps.sentinel},defrost=${caps.frontDefrost},steer=${caps.steeringHeat},tailgate=${caps.tailgate},win=${caps.windows},tyres=${caps.tyres})",
            )
            val cabinCaps = ui.cabinCapabilities
            val heatIds = cabinCaps.seats.filterValues { it.heat }.keys.joinToString(",") { it.id }
            val ventIds = cabinCaps.seats.filterValues { it.vent }.keys.joinToString(",") { it.id }
            add(
                "座舱判定: source=${cabinCaps.sourceLabel} heat=[$heatIds] vent=[$ventIds] steer=${cabinCaps.steeringHeat}",
            )
            ui.sdkCapabilities?.let { sc ->
                add(
                    "SDK能力矩阵: source=${sc.source} pt=${sc.powertrain} seatRoute=${sc.seats.routeMode} perms=${sc.permissionNodeCount}(ctl=${sc.controlPermissionCount}) fridge=${sc.fridge} sunroof=${sc.sunroof} pet=${sc.petMode}",
                )
            }
            lastConnectivitySummary?.let { net ->
                add("云端连通性: $net")
            }
            val st = ui.vehicleState
            if (st != null) {
                val sunroofHint = parseLegacyV2SunroofLabel(st.rawRedacted)
                add(
                    "最近车况: soc=${st.socPercent} fuel=${st.fuelPercent} evKm=${st.evRangeDynKm} fuelKm=${st.fuelRangeKm} totalKm=${st.totalRangeKm} hvV=${st.packVoltageV} chg=${st.isCharging} chgKw=${st.dcStationPowerKw ?: st.packPowerKw} lock=${st.doorLocked} eng=${st.engineRunning} ac=${st.acOn} acTemp=${st.acTargetTempC} sunroof=${sunroofHint ?: "-"} online=${st.online} dataTime=${st.dataTime} tyres=${st.tyres.size}",
                )
            }
            if (!ui.bannerMessage.isNullOrBlank()) {
                add("当前提示: ${ui.bannerMessage}")
            }
            if (ui.rateLimitRemainingSec > 0L) {
                add("限流冷却: ${ui.rateLimitRemainingSec}s")
            }
        }
    }

    suspend fun buildDiagnosticReport(): String = withContext(Dispatchers.IO) {
        ensurePlatformProbedBeforeExport()
        diagnosticLogger.buildExportReport(buildDiagnosticHeaderLines())
    }

    suspend fun exportDiagnosticLogFile(): File = withContext(Dispatchers.IO) {
        ensurePlatformProbedBeforeExport()
        diagnosticLogger.writeExportFile(context, buildDiagnosticHeaderLines())
    }

    fun clearDiagnosticLogs() {
        diagnosticLogger.clear()
        enrichedDetailVinKeys.clear()
        probedZhiyunMenuVinKeys.clear()
        probedZhiyunUserInfoVinKeys.clear()
        probedLegacyV2PermsVinKeys.clear()
        probedLegacyV2TripExportVinKeys.clear()
        loggedGen2CabinAirSkipVinKeys.clear()
        lastRawStatePayloadByVin.clear()
        lastConnectivitySummary = null
        diagnosticLogger.info("DIAG", "logs cleared by user")
    }

    // ------------------------------------------------------------------
    // 千里眼与哨兵显式只读检查（严禁唤醒车机、严禁申请推流房间、严禁发实车控车指令）
    // ------------------------------------------------------------------

    /**
     * 显式只读状态与权限检查：
     * 仅调用 SDK 1.6.0 已知只读查询（权限树、哨兵状态、哨兵盒详情、RNC 状态与账号只读上下文），
     * 绝不调用 /ast/clairvoyance/room/apply，绝不调用 /asc/v1/vc/eagle/eye 唤醒或推流。
     */
    suspend fun runEagleEyeReadOnlyProbe(): EagleEyeProbeReport = withContext(Dispatchers.IO) {
        val snap = _uiState.value
        val vehicle = snap.selectedVehicle
        if (!snap.isLoggedIn || snap.isDemoMode || vehicle == null || vehicle.vin.isBlank()) {
            val tip = "请先在「我的」登录真实奇瑞账号并选定车辆后再执行只读检查。"
            return@withContext EagleEyeProbeReport(
                vehicleMasked = vehicle?.vinMasked ?: "未登录",
                platformLabel = vehicle?.platform?.name ?: "-",
                verdict = EagleEyeVerdict.Unconfirmed,
                verdictDetail = tip,
                sentinelStatusSummary = "未执行",
                rncAndSbxSummary = "未执行",
                roomApplySummary = "视频链路未测试",
                sbxDetailSummary = "未执行",
                eyePermsSummary = "未执行",
                videoLinkSummary = "视频链路未测试（未登录实车）",
                reportText = "=== 西瓜千里眼只读探测报告 v3（已自动脱敏） ===\n总状态: 千里眼未确认\n说明: $tip",
            )
        }
        val vin = vehicle.vin.trim().uppercase(java.util.Locale.ROOT)
        val isNtsp = vehicle.platform == PlatformKind.NTSP_V3

        val (permsRes, sentinelRes, rncRes, sbxRes) = coroutineScope {
            val permsJob = async { runCatching { cherySdk.getPermissions(vin) } }
            val sentinelJob = async {
                if (isNtsp) runCatching { cherySdk.getSentinelStatus(vin).first }
                else Result.failure(UnsupportedPlatformException("仅三代 NTSP 平台提供 /asd/v1/sub/sentinel 只读查询"))
            }
            val rncJob = async {
                if (isNtsp) runCatching { cherySdk.getRncStatus(vin).first }
                else Result.failure(UnsupportedPlatformException("仅三代 NTSP 平台提供 /ast/v1/rnc/status 只读查询"))
            }
            val sbxJob = async {
                if (isNtsp) runCatching { cherySdk.getSentinelBoxDetail(vin).first }
                else Result.failure(UnsupportedPlatformException("仅三代 NTSP 平台提供 /ast/v1/sbx/box/detail 只读查询"))
            }
            listOf(permsJob.await(), sentinelJob.await(), rncJob.await(), sbxJob.await())
        }
        @Suppress("UNCHECKED_CAST")
        val typedPermsRes = permsRes as Result<List<PermissionNode>>

        val report = buildEagleEyeProbeReport(
            vehicleMasked = vehicle.vinMasked,
            platformLabel = "${vehicle.platform}(raw=${vehicle.platformRaw})",
            roomAttempts = emptyList(),
            sbxAttempts = listOf(EagleEyeAttemptResult("readonly(sbxDetail)", sbxRes)),
            permissionsResult = typedPermsRes,
            sentinelStatusResult = sentinelRes,
            rncStatusResult = rncRes,
        )
        diagnosticLogger.info(
            "EAGLE_EYE_READONLY",
            "vin=${vehicle.vinMasked} verdict=${report.verdict.name} sbx=${report.sbxDetailSummary.take(360)} perms=${report.eyePermsSummary.take(220)}",
        )
        report
    }
}

enum class EagleEyeVerdict(val label: String) {
    NotSupported("千里眼未开通或无权限"),
    Unconfirmed("千里眼未确认"),
    MissingParams("接口缺少参数（千里眼未确认）"),
    Ready("已返回千里眼房间字段"),
    NetworkOrOther("探测未通过，请查看下方脱敏日志"),
}

@androidx.compose.runtime.Immutable
data class EagleEyeProbeReport(
    val vehicleMasked: String,
    val platformLabel: String,
    val verdict: EagleEyeVerdict,
    val verdictDetail: String,
    val roomId: String? = null,
    val detectedProtocols: List<String> = emptyList(),
    val sentinelStatusSummary: String = "未执行",
    val rncAndSbxSummary: String = "未执行",
    val roomApplySummary: String,
    val sbxDetailSummary: String,
    val eyePermsSummary: String,
    val videoLinkSummary: String = "视频链路未测试",
    val reportText: String,
)

private data class EagleEyeContextBundle(
    val tspUserInfo: Result<Any?>,
    val bindData: Result<Any?>,
    val bindList: Result<Any?>,
    val sentinelStatus: Result<Any?>,
    val rncStatus: Result<Any?>,
    val permissions: Result<List<PermissionNode>>,
)

internal data class EagleEyeAttemptResult(
    val label: String,
    val result: Result<Any?>,
)

/**
 * 从会话、JWT 与只读用户信息/绑车上下文中提取候选用户 ID（按优先级去重，最多保留 3 组），
 * 仅在内存中用于补参探测，严禁在任何脱敏报告或日志中输出原值。
 */
internal fun extractEagleEyeIdentityCandidates(
    sdkUserId: String?,
    sdkJwtUserId: String?,
    sdkJwtDtspUserId: String?,
    appJwtUserId: String?,
    appJwtDtspUserId: String?,
    tspUserInfo: Any?,
    bindData: Any?,
    bindList: Any?,
): List<Pair<String, String>> {
    val found = mutableListOf<Pair<String, String>>()
    val seen = LinkedHashSet<String>()
    fun addCandidate(source: String, raw: String?) {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.equals("null", ignoreCase = true)) return
        if (seen.add(v)) found += source to v
    }

    val priorityKeys = listOf(
        "tuserId", "tUserId", "TuserID", "tspUserId",
        "dtspUserId", "stspUserId", "huUserId", "userId", "accountId", "uid", "globalId",
    )

    fun scanPayload(prefix: String, node: Any?) {
        if (node == null) return
        val collected = LinkedHashMap<String, String>()
        fun walk(cur: Any?, depth: Int) {
            if (cur == null || depth > 6) return
            when (cur) {
                is Map<*, *> -> {
                    for ((k, v) in cur) {
                        val key = k?.toString()?.trim().orEmpty()
                        if (key.isEmpty()) continue
                        if (v is String || v is Number) {
                            val match = priorityKeys.firstOrNull { it.equals(key, ignoreCase = true) }
                            if (match != null && !collected.containsKey(match)) {
                                val vs = v.toString().trim()
                                if (vs.isNotEmpty() && !vs.equals("null", ignoreCase = true)) {
                                    collected[match] = vs
                                }
                            }
                        } else if (v is Map<*, *> || v is Iterable<*>) {
                            walk(v, depth + 1)
                        }
                    }
                }
                is Iterable<*> -> {
                    for (item in cur) walk(item, depth + 1)
                }
            }
        }
        walk(node, 0)
        for (key in priorityKeys) {
            collected[key]?.let { addCandidate("$prefix.$key", it) }
        }
    }

    scanPayload("tspUserInfo", tspUserInfo)
    scanPayload("bindData", bindData)
    scanPayload("bindList", bindList)
    addCandidate("sdkJwt.dtspUserId", sdkJwtDtspUserId)
    addCandidate("session.sdkUserId", sdkUserId)
    addCandidate("sdkJwt.userId", sdkJwtUserId)
    addCandidate("appJwt.dtspUserId", appJwtDtspUserId)
    addCandidate("appJwt.userId", appJwtUserId)
    return found.take(3)
}

internal fun buildEagleEyeProbeReport(
    vehicleMasked: String,
    platformLabel: String,
    roomResult: Result<Any?>,
    boxResult: Result<Any?>,
    permissionsResult: Result<List<PermissionNode>>,
): EagleEyeProbeReport = buildEagleEyeProbeReport(
    vehicleMasked = vehicleMasked,
    platformLabel = platformLabel,
    roomAttempts = listOf(EagleEyeAttemptResult("default", roomResult)),
    sbxAttempts = listOf(EagleEyeAttemptResult("default", boxResult)),
    permissionsResult = permissionsResult,
)

internal fun buildEagleEyeProbeReport(
    vehicleMasked: String,
    platformLabel: String,
    roomAttempts: List<EagleEyeAttemptResult>,
    sbxAttempts: List<EagleEyeAttemptResult>,
    permissionsResult: Result<List<PermissionNode>>,
    identityTags: List<String> = emptyList(),
    tspUserInfoResult: Result<Any?>? = null,
    bindDataResult: Result<Any?>? = null,
    bindListResult: Result<Any?>? = null,
    sentinelStatusResult: Result<Any?>? = null,
    rncStatusResult: Result<Any?>? = null,
): EagleEyeProbeReport {
    fun extractRoomId(node: Any?, depth: Int = 0): String? {
        if (node == null || depth > 5) return null
        return when (node) {
            is Map<*, *> -> {
                for (key in listOf("roomId", "roomNo", "roomCode", "channelId")) {
                    val v = node[key]?.toString()?.trim().orEmpty()
                    if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
                }
                for ((_, v) in node) {
                    if (v is Map<*, *> || v is Iterable<*>) {
                        extractRoomId(v, depth + 1)?.let { return it }
                    }
                }
                null
            }
            is Iterable<*> -> {
                for (item in node) {
                    extractRoomId(item, depth + 1)?.let { return it }
                }
                null
            }
            else -> null
        }
    }

    fun formatPayloadForProbe(payload: Any?, maxChars: Int = 1200): Triple<String, List<String>, List<String>> {
        if (payload == null) return Triple("null", emptyList(), emptyList())
        val fields = RuiLogSanitizer.extractPayloadFieldNames(payload)
        val rawStr = payload.toString()
        val schemes = RuiLogSanitizer.extractUrlSchemes(rawStr)
        val sanitized = RuiLogSanitizer.sanitizeStreamPayload(payload, maxChars = maxChars, maxDepth = 8)
        return Triple(sanitized, fields, schemes)
    }

    fun summarizeResult(res: Result<Any?>, includePayload: Boolean = true, maxChars: Int = 1200): Triple<String, List<String>, List<String>> {
        return if (res.isSuccess) {
            val (sanitized, fields, schemes) = formatPayloadForProbe(res.getOrNull(), maxChars = maxChars)
            val text = if (includePayload) {
                "OK | fields=$fields | protocols=$schemes | payload=$sanitized"
            } else {
                "OK | fields=$fields"
            }
            Triple(text, fields, schemes)
        } else {
            val errDesc = RuiLogSanitizer.sanitizeStreamText(
                res.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "unknown",
            )
            Triple("ERR | $errDesc", emptyList(), emptyList())
        }
    }

    var detectedRoomId: String? = null
    val allProtocols = LinkedHashSet<String>()

    var succeededRoomAttempt: EagleEyeAttemptResult? = null
    var roomFields: List<String> = emptyList()
    val roomLines = roomAttempts.map { att ->
        val (text, fields, schemes) = summarizeResult(att.result, includePayload = true)
        allProtocols += schemes
        if (att.result.isSuccess && succeededRoomAttempt == null) {
            succeededRoomAttempt = att
            detectedRoomId = extractRoomId(att.result.getOrNull())
            roomFields = fields
        }
        "[${att.label}] $text"
    }
    val roomSummary = if (roomLines.isEmpty()) "未执行" else roomLines.joinToString("\n   ")

    var succeededSbxAttempt: EagleEyeAttemptResult? = null
    val sbxLines = sbxAttempts.map { att ->
        val (text, _, schemes) = summarizeResult(att.result, includePayload = true)
        allProtocols += schemes
        if (att.result.isSuccess && succeededSbxAttempt == null) {
            succeededSbxAttempt = att
        }
        "[${att.label}] $text"
    }
    val boxSummary = if (sbxLines.isEmpty()) "未执行" else sbxLines.joinToString("\n   ")

    val sentinelStatusSummary = sentinelStatusResult?.let {
        summarizeResult(it, includePayload = true, maxChars = 600).first
    } ?: "未执行"
    val rncStatusSummary = rncStatusResult?.let {
        summarizeResult(it, includePayload = true, maxChars = 400).first
    } ?: "未执行"
    val rncAndSbxSummary = buildString {
        append("rncStatus (/ast/v1/rnc/status): ")
        appendLine(rncStatusSummary)
        append("   sbxDetail (/ast/v1/sbx/box/detail): ")
        append(boxSummary)
    }

    val contextLines = buildList {
        tspUserInfoResult?.let { add("tspUserInfo: ${summarizeResult(it, includePayload = false).first}") }
        bindDataResult?.let { add("bindData: ${summarizeResult(it, includePayload = false).first}") }
        bindListResult?.let { add("bindList: ${summarizeResult(it, includePayload = false).first}") }
    }

    // 仅匹配明确千里眼 / 远程视频影像权限，严禁把普通“哨兵”词混计为千里眼权限
    val eyePerms = permissionsResult.getOrDefault(emptyList()).filter { node ->
        node.code.contains("eagle", ignoreCase = true) ||
            node.code.contains("clairvoy", ignoreCase = true) ||
            node.text.contains("千里眼") ||
            node.text.contains("远程影像") ||
            node.text.contains("远程视频") ||
            node.text.contains("实时影像")
    }
    val sentinelPerms = permissionsResult.getOrDefault(emptyList()).filter { node ->
        node !in eyePerms && (
            node.code.contains("sentinel", ignoreCase = true) ||
                node.text.contains("哨兵")
            )
    }
    val eyePermsSummary = if (permissionsResult.isSuccess) {
        val total = permissionsResult.getOrDefault(emptyList()).size
        val matched = eyePerms.joinToString(", ") {
            "${it.id}:${it.code}:${RuiLogSanitizer.sanitizeText(it.text)}(enabled=${it.enabled})"
        }
        val sentinelNote = if (sentinelPerms.isNotEmpty()) {
            " | sentinelOnly=${sentinelPerms.size}(不计入千里眼权限)"
        } else {
            ""
        }
        "OK | totalPerms=$total | matched=${eyePerms.size} [$matched]$sentinelNote"
    } else {
        "ERR | ${RuiLogSanitizer.sanitizeStreamText(permissionsResult.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "unknown")}"
    }

    val hasStreamOrRoomField = roomFields.any { f ->
        val low = f.lowercase(java.util.Locale.ROOT)
        low.contains("room") || low.contains("webrtc") || low.contains("playurl") ||
            low.contains("stream") || low.contains("rtmp") || low.contains("flv") ||
            low.contains("hls") || low.endsWith("url")
    }

    val lastRoomErr = roomAttempts.lastOrNull()?.result?.exceptionOrNull()
    val lastSbxErr = sbxAttempts.lastOrNull()?.result?.exceptionOrNull()
    val rncErr = rncStatusResult?.exceptionOrNull()

    fun isMissingParamErr(err: Throwable?): Boolean {
        if (err !is BusinessRejectedException) return false
        val code = err.code.trim().uppercase(java.util.Locale.ROOT)
        val combined = "$code ${err.serverMessage}".lowercase(java.util.Locale.ROOT)
        return code == "400" ||
            code == "A00471" ||
            code == "A00567" ||
            combined.contains("tuserid") ||
            combined.contains("渠道") ||
            combined.contains("参数") ||
            combined.contains("不能为空") ||
            combined.contains("为空") ||
            combined.contains("缺失") ||
            combined.contains("missing") ||
            combined.contains("required") ||
            combined.contains("cameratype") ||
            combined.contains("channel")
    }

    fun isNoPermErr(err: Throwable?): Boolean {
        if (err !is BusinessRejectedException) return false
        val code = err.code.trim().uppercase(java.util.Locale.ROOT)
        val combined = "$code ${err.serverMessage}".lowercase(java.util.Locale.ROOT)
        return code == "A00084" ||
            code == "A08980" ||
            combined.contains("无权") ||
            combined.contains("未开通") ||
            combined.contains("不支持") ||
            combined.contains("no permission")
    }

    val succeededRoom = succeededRoomAttempt
    val succeededSbx = succeededSbxAttempt
    val videoLinkSummary = when {
        roomAttempts.isEmpty() -> "视频链路未测试（严格只读检查：未申请房间、不猜填 ID、不唤醒、不推流）"
        succeededRoom != null && (detectedRoomId != null || allProtocols.isNotEmpty() || hasStreamOrRoomField) ->
            "已返回房间/流协议字段（${succeededRoom.label}，待实机拉流验证）"
        succeededRoom != null -> "房间接口已返回数据（${succeededRoom.label}，未检出流地址字段）"
        else -> "视频链路未通过（$roomSummary）"
    }

    val preservedErrorCodes = buildList {
        (rncErr as? BusinessRejectedException)?.let { add("rncStatus=${it.code}(${RuiLogSanitizer.sanitizeText(it.serverMessage)})") }
        (lastSbxErr as? BusinessRejectedException)?.let { add("sbxDetail=${it.code}(${RuiLogSanitizer.sanitizeText(it.serverMessage)})") }
    }

    val (verdict, detail) = when {
        // 仅当实际执行过房间申请且返回成功时，才能判定 Ready；未申请房间时绝不判定 Ready
        roomAttempts.isNotEmpty() && succeededRoom != null && (detectedRoomId != null || allProtocols.isNotEmpty() || hasStreamOrRoomField) -> {
            EagleEyeVerdict.Ready to "云端已通过 ${succeededRoom.label} 返回千里眼字段（仅作协议验证，不代表存在可播放视频流）。"
        }
        roomAttempts.isNotEmpty() && succeededRoom != null -> {
            EagleEyeVerdict.Ready to "云端已通过 ${succeededRoom.label} 返回数据，请复制下方脱敏报告核对字段。"
        }
        isNoPermErr(lastRoomErr) || (roomAttempts.isEmpty() && isNoPermErr(lastSbxErr) && (rncErr == null || isNoPermErr(rncErr))) -> {
            val rej = (if (isNoPermErr(lastRoomErr)) lastRoomErr else lastSbxErr) as BusinessRejectedException
            EagleEyeVerdict.NotSupported to "云端返回无权限或车型不支持（${rej.code}: ${RuiLogSanitizer.sanitizeText(rej.serverMessage).ifBlank { "无权限" }}），该车未开通千里眼。"
        }
        // 严格只读模式（未申请房间）：仅哨兵状态成功、仅命中哨兵词、仅盒详情成功或 RNC/盒详情缺参，总状态一律为「千里眼未确认」
        roomAttempts.isEmpty() -> {
            val codeNote = if (preservedErrorCodes.isNotEmpty()) {
                "；接口返回 ${preservedErrorCodes.joinToString("、")}"
            } else {
                ""
            }
            val sbxOkNote = if (succeededSbx != null) "哨兵盒只读查询成功但不等于支持千里眼；" else ""
            EagleEyeVerdict.Unconfirmed to "${sbxOkNote}视频链路未测试（严格只读，未申请房间、不猜填 ID、不唤醒、不推流）$codeNote。"
        }
        isMissingParamErr(lastRoomErr) || (succeededSbx == null && isMissingParamErr(lastSbxErr)) -> {
            val rej = (if (isMissingParamErr(lastRoomErr)) lastRoomErr else lastSbxErr) as BusinessRejectedException
            EagleEyeVerdict.MissingParams to "接口返回缺少参数（${rej.code}: ${RuiLogSanitizer.sanitizeText(rej.serverMessage)}），千里眼未确认。"
        }
        lastRoomErr is BusinessRejectedException -> {
            val sbxNote = if (succeededSbx != null) {
                "哨兵盒只读接口已通过 ${succeededSbx.label} 返回数据；"
            } else {
                ""
            }
            EagleEyeVerdict.NetworkOrOther to "${sbxNote}接口返回（${lastRoomErr.code}: ${RuiLogSanitizer.sanitizeText(lastRoomErr.serverMessage).ifBlank { "未通过" }}），可复制下方脱敏报告排查。"
        }
        else -> {
            val errRef = lastRoomErr ?: lastSbxErr ?: rncErr
            EagleEyeVerdict.NetworkOrOther to "只读检查未通过（${errRef?.javaClass?.simpleName ?: "未知错误"}），可复制下方脱敏报告排查。"
        }
    }

    val reportText = buildString {
        appendLine("=== 西瓜千里眼只读探测报告 v3（已自动脱敏） ===")
        appendLine("车辆: $vehicleMasked | 平台: $platformLabel")
        appendLine("总状态: ${verdict.label}")
        if (identityTags.isNotEmpty()) {
            appendLine("候选身份(仅来源与长度): ${identityTags.joinToString(", ")}")
        }
        appendLine("协议头: ${if (allProtocols.isEmpty()) "(none)" else allProtocols.joinToString(", ")}")
        appendLine("roomId: ${if (detectedRoomId != null) "[PRESENT len=${detectedRoomId.length}]" else "(none)"}")
        if (contextLines.isNotEmpty()) {
            appendLine("0) 账号与绑车只读上下文:")
            contextLines.forEach { appendLine("   - $it") }
        }
        appendLine("1) 哨兵状态 (/asd/v1/sub/sentinel):")
        appendLine("   $sentinelStatusSummary")
        appendLine("2) RNC/哨兵盒查询:")
        appendLine("   - rncStatus (/ast/v1/rnc/status): $rncStatusSummary")
        appendLine("   - sbxDetail (/ast/v1/sbx/box/detail): $boxSummary")
        appendLine("3) 千里眼明确权限 (权限树筛选):")
        appendLine("   $eyePermsSummary")
        appendLine("4) 视频链路是否验证:")
        appendLine("   $videoLinkSummary")
        if (roomAttempts.isNotEmpty()) {
            appendLine("   roomApply (/ast/clairvoyance/room/apply): $roomSummary")
        }
    }.trimEnd()

    return EagleEyeProbeReport(
        vehicleMasked = vehicleMasked,
        platformLabel = platformLabel,
        verdict = verdict,
        verdictDetail = detail,
        roomId = detectedRoomId,
        detectedProtocols = allProtocols.toList(),
        sentinelStatusSummary = sentinelStatusSummary,
        rncAndSbxSummary = rncAndSbxSummary,
        roomApplySummary = roomSummary,
        sbxDetailSummary = boxSummary,
        eyePermsSummary = eyePermsSummary,
        videoLinkSummary = videoLinkSummary,
        reportText = reportText,
    )
}

private const val OFFICIAL_TSP_ALL_TYPE_CODES =
    "1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,181,182,201,202,996,997,999"
private const val OFFICIAL_TSP_SENTINEL_TYPE_CODES = "14,15,996,997"

private data class NotifyFetchBundle(
    val tsp: Result<NotificationPageSlice>,
    val inbox: Result<NotificationPageSlice>,
    val op: Result<NotificationPageSlice>?,
    val tspUnread: Result<Int>,
    val inboxUnread: Result<Int>,
)

private data class TripFetchBundle(
    val state: Result<Any?>,
    val last: Result<Any?>,
    val detail: Result<Any?>,
    val records: Result<Any?>,
    val daily: Result<Any?>,
    val analysis: Result<Any?>,
)

internal fun resolveForegroundSilentRefreshIntervalMs(
    state: VehicleState?,
    powertrain: PowertrainType,
): Long {
    val isCharging = powertrain != PowertrainType.ICE && state?.isCharging == true
    if (isCharging) return 30_000L
    val isActiveSession = state != null && (
        (powertrain != PowertrainType.ICE && (state.dcGunConnected || state.acGunConnected)) ||
            state.acOn == true ||
            state.engineRunning == true ||
            state.powerOn == true
        )
    if (isActiveSession) return 45_000L
    return 90_000L
}

/**
 * SDK 1.6.0 已原生修复三代哨兵（整数 controlType）、二代哨兵（switchState）、
 * 二代方向盘加热（switchState）与二代关窗（windowState="0"），四类动作直接传强类型 ControlAction；
 * 其他具有独立用途的 ControlAction.Raw 调用原样保留。
 */
internal fun resolveWireControlAction(
    platform: PlatformKind,
    action: ControlAction,
): ControlAction = action

internal fun formatUncertainControlMessage(canQueryReceipt: Boolean): String =
    if (canQueryReceipt) {
        "暂未确认结果，请勿重发，可点击「仅查回执」"
    } else {
        "缺少回执流水号，请勿重发，请刷新车况"
    }

internal data class ControlUncertainOutcome(
    val isUnsupportedRoute404: Boolean,
    val userMessage: String,
)

/**
 * 区分真实的网络超时/断连不确定态与二代网关明确返回的 HTTP 404（路由未开放）：
 * - HTTP 404 表示网关直接拒绝了不存在的接口路径，指令从未被车端受理，不应误报「缺少回执流水号，请勿重发」；
 * - 其余超时、连接中断或 200 缺流水号仍严格保持 `isUnsupportedRoute404 = false`（按最高安全红线提醒勿重发）。
 */
internal fun classifyUncertainControlException(
    error: CommandUncertainException,
    action: ControlAction,
    platform: PlatformKind,
): ControlUncertainOutcome {
    val combined = "${error.message.orEmpty()} ${error.cause?.message.orEmpty()}"
    val isHttp404 = platform == PlatformKind.LEGACY_TSP_V2 &&
        (combined.contains("HTTP 状态异常：404") || combined.contains("HTTP 状态异常: 404") || combined.contains("HTTP 404"))
    if (isHttp404) {
        val text = when (action) {
            is ControlAction.SeatThermal, is ControlAction.MultiSeatThermal ->
                "二代平台云端暂不支持远程控制座椅加热/通风"
            is ControlAction.SteeringWheelHeat ->
                "二代平台云端暂不支持远程控制方向盘加热"
            else ->
                "当前二代车型云端暂未开放该项远控接口"
        }
        return ControlUncertainOutcome(isUnsupportedRoute404 = true, userMessage = text)
    }
    return ControlUncertainOutcome(
        isUnsupportedRoute404 = false,
        userMessage = formatUncertainControlMessage(error.ticket.canQueryReceipt),
    )
}

internal data class ControlAuthFailure(
    val isParamFormatRejected: Boolean,
    val userMessage: String,
)

/**
 * 区分第 2 代雄狮网关将参数校验失败复用为 `401: 请求参数格式不正确` 与真正的令牌失效：
 * - 参数校验失败给出按动作细分的准确中文提示，绝不误导用户反复重新登录；
 * - 真正令牌失效交由上层仅刷新会话凭证（绝不自动重发物理控车）。
 */
internal fun classifyControlAuthFailure(
    error: Throwable,
    action: ControlAction,
    platform: PlatformKind,
): ControlAuthFailure {
    val msg = error.message.orEmpty()
    val isParamReject = msg.contains("请求参数格式不正确")
    if (!isParamReject) {
        return ControlAuthFailure(
            isParamFormatRejected = false,
            userMessage = "登录已过期，请在「我的」重新登录",
        )
    }
    val text = if (platform == PlatformKind.LEGACY_TSP_V2) {
        when (action) {
            is ControlAction.Climate -> "二代平台空调协议参数待适配，请暂用奇瑞官方 App"
            is ControlAction.TripSwitch -> "二代平台行程开关参数待适配，请在奇瑞官方 App 中设置"
            is ControlAction.EngineStart, ControlAction.EngineStop -> "二代平台远程启停协议参数待适配，请暂用奇瑞官方 App"
            ControlAction.TailgateOpen, ControlAction.TailgateClose -> "二代平台尾门协议参数待适配，请暂用奇瑞官方 App"
            is ControlAction.ChargeStartStop -> "二代平台充电控制协议参数待适配，暂无法执行"
            is ControlAction.SeatThermal, is ControlAction.MultiSeatThermal, is ControlAction.SteeringWheelHeat ->
                "二代平台座舱加热协议参数待适配，暂无法执行"
            is ControlAction.SentinelMode -> "二代平台哨兵模式参数待适配，暂无法执行"
            else -> "当前车型暂不支持该项远控"
        }
    } else {
        "当前车型暂不支持该项远控"
    }
    return ControlAuthFailure(isParamFormatRejected = true, userMessage = text)
}

internal data class PostControlSyncVerification(
    val mismatch: Boolean,
    val message: String,
)

/**
 * 二代平台控车回执仅返回裸 `"0"`，在休眠/弱网时可能出现“云端已受理但车辆实际未动作”。
 * 在 `STATE_SYNCED` 收到真实车况后，对锁车/解锁/关窗/透气做一次实车状态复核并如实告知用户。
 */
internal fun evaluatePostControlSyncMessage(
    platform: PlatformKind,
    action: ControlAction,
    actionLabel: String,
    synced: VehicleState,
): PostControlSyncVerification {
    if (platform != PlatformKind.LEGACY_TSP_V2) {
        return PostControlSyncVerification(mismatch = false, message = "车况快照已更新")
    }
    val label = actionLabel.ifBlank { "指令" }
    return when (action) {
        ControlAction.Lock -> when (synced.doorLocked) {
            true -> PostControlSyncVerification(mismatch = false, message = "${label}已确认生效")
            false -> PostControlSyncVerification(mismatch = true, message = "云端已受理，但车锁仍显示未闭锁，请刷新或核对车辆")
            null -> PostControlSyncVerification(mismatch = false, message = "车况快照已更新")
        }
        ControlAction.Unlock -> when (synced.doorLocked) {
            false -> PostControlSyncVerification(mismatch = false, message = "${label}已确认生效")
            true -> PostControlSyncVerification(mismatch = true, message = "云端已受理，但车锁仍显示已闭锁，请刷新或核对车辆")
            null -> PostControlSyncVerification(mismatch = false, message = "车况快照已更新")
        }
        ControlAction.WindowClose -> {
            val summary = summarizeWindowsState(synced.windowsState)
            when {
                summary.isAllClosed -> PostControlSyncVerification(mismatch = false, message = "${label}已确认生效")
                summary.openCount > 0 || summary.isVentOnly ->
                    PostControlSyncVerification(mismatch = true, message = "云端已受理，但车窗尚未更新为全闭，请稍后刷新核对")
                else -> PostControlSyncVerification(mismatch = false, message = "车况快照已更新")
            }
        }
        ControlAction.WindowVent -> {
            val summary = summarizeWindowsState(synced.windowsState)
            when {
                summary.isVentOnly || summary.openCount > 0 ->
                    PostControlSyncVerification(mismatch = false, message = "${label}已确认生效")
                summary.isAllClosed ->
                    PostControlSyncVerification(mismatch = true, message = "云端已受理，但车窗仍显示全闭，请稍后刷新核对")
                else -> PostControlSyncVerification(mismatch = false, message = "车况快照已更新")
            }
        }
        else -> PostControlSyncVerification(mismatch = false, message = "车况快照已更新")
    }
}

/**
 * 将云端回执的原始失败描述整理为清晰中文，避免向界面直接展示 `[1] 1` 这类无语义原始错误码。
 */
internal fun formatControlFailureMessage(
    actionLabel: String,
    rawMessage: String?,
    action: ControlAction? = null,
    doorLocked: Boolean? = null,
): String {
    val trimmed = rawMessage?.trim().orEmpty()
    val prefix = actionLabel.takeIf { it.isNotBlank() } ?: "指令"
    if (trimmed.contains("/vehicleCommand/airState") && trimmed.contains("请求参数格式不正确")) {
        return "二代平台空调协议参数待适配，请暂用奇瑞官方 App"
    }
    if (trimmed.contains("/vehicleCommand/engineState") && trimmed.contains("请求参数格式不正确")) {
        return "二代平台远程启停协议参数待适配，请暂用奇瑞官方 App"
    }
    if (trimmed.contains("/vehicleCommand/tripSwitch") && trimmed.contains("请求参数格式不正确")) {
        return "二代平台行程开关参数待适配，请在奇瑞官方 App 中设置"
    }
    if (trimmed.contains("/vehicleCommand/liftgateOperateState") && trimmed.contains("请求参数格式不正确")) {
        return "二代平台尾门协议参数待适配，请暂用奇瑞官方 App"
    }
    if ((trimmed.contains("/vehicleCommand/seatHeating") || trimmed.contains("/vehicleCommand/backrestCushionAir")) &&
        (trimmed.contains("404") || trimmed.contains("请求参数格式不正确"))
    ) {
        return "二代平台云端暂不支持远程控制座椅加热/通风"
    }
    if (trimmed.contains("请求参数格式不正确")) return "当前车型暂不支持该项远控"
    if (trimmed.contains("dtsp:/") || trimmed.contains("/cheryApp") || trimmed.contains("/asc/")) {
        return "${prefix}执行失败，请稍后重试"
    }
    if (trimmed.any { it in '\u4E00'..'\u9FFF' }) return trimmed
    val meaningfulAscii = trimmed
        .replace(Regex("\\[[^\\]]*\\]"), "")
        .replace(Regex("[\\d\\s_.:;,-]+"), "")
    if (meaningfulAscii.length >= 4) return trimmed
    val isWindowAction = action === ControlAction.WindowOpen ||
        action === ControlAction.WindowVent ||
        action === ControlAction.WindowClose
    if (isWindowAction && doorLocked == false) {
        return "${prefix}被拒，请先锁车并确认门盖已关后重试"
    }
    return "${prefix}执行失败，请检查车辆状态后重试"
}
