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
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.RateLimitException
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.TransportException
import com.chery.sdk.UnsupportedPlatformException
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import com.chery.sdk.crypto.CheryCrypto
import com.chery.sdk.json.StrictJson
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
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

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

    private val accountClient by lazy { CheryAccountClient(cherySdk.config.bffBase) }
    private val consumerMessageClient by lazy {
        CheryMessageClient(
            baseUrl = OFFICIAL_CONSUMER_BFF_BASE,
            bodyKeyBytes = cherySdk.config.bodyKeyBytes(),
            appVersion = cherySdk.config.appVersion,
            appVersionCode = cherySdk.config.appVersionCode,
        )
    }
    private val sappMessageClient by lazy {
        CheryMessageClient(
            baseUrl = cherySdk.config.bffBase,
            bodyKeyBytes = cherySdk.config.bodyKeyBytes(),
            appVersion = cherySdk.config.appVersion,
            appVersionCode = cherySdk.config.appVersionCode,
        )
    }
    private val eagleEyeProbeHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(2, 1, TimeUnit.MINUTES))
            .retryOnConnectionFailure(false)
            .build()
    }
    private val profileMutex = Mutex()
    private val notificationMutex = Mutex()
    private var profileRevision = -1L
    private var nextProfileReadAt = 0L
    private var lastUnreadCheckAtMs = 0L
    private val preferredMessageModeByPath = ConcurrentHashMap<String, String>()

    // 接单、标记忙碌和处理回执在同一串行调度器上；等待网络时仍可处理后续点击。
    private val controlDispatcher = Dispatchers.IO.limitedParallelism(1)
    @Volatile
    private var activeControlJob: Job? = null
    private var loggingOut = false
    private var widgetUpdateJob: Job? = null
    @Volatile
    private var lastCloudRefreshAtMs = 0L
    private val enrichedDetailVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedZhiyunMenuVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedZhiyunUserInfoVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedLegacyV2PermsVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val probedAirStatusVinKeys = ConcurrentHashMap.newKeySet<String>()
    private val airHintsByVin = ConcurrentHashMap<String, AirStatusCabinHints>()
    private val lastRawStatePayloadByVin = ConcurrentHashMap<String, String>()
    @Volatile
    private var lastConnectivitySummary: String? = null

    private fun describeVehicleForLog(v: VehicleInfo): String =
        "vin=${v.vinMasked} name=${v.vehicleName} platform=${v.platform}(raw=${v.platformRaw}) typeId=${v.vehicleTypeId} supportControl=${v.supportControl} auth=${v.authMethods}"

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
     * 第 2 代雄狮（platform=1）只读采集一次 `/cheryAppData/baseData/vehicle/permissionList` 原始结构：
     * 兼容外层列表包装键以补足 SDK 权限树为空的问题，并写入脱敏诊断日志，绝不下发任何控车指令。
     */
    private fun probeLegacyV2PermissionsAsync(vehicle: VehicleInfo) {
        if (!cherySdk.session.hasNtspSdk || vehicle.platform != PlatformKind.LEGACY_TSP_V2 || vehicle.vin.isBlank()) return
        if (!probedLegacyV2PermsVinKeys.add(vehicle.vinKey)) return
        appScope.launch {
            val extra = buildMap<String, Any?> {
                put("appRoleTypeList", listOf(1))
                if (vehicle.vehicleTypeId.isNotBlank()) {
                    put("vehicleTypeId", vehicle.vehicleTypeId)
                }
            }
            runCatching {
                cherySdk.callLegacyV2Data(
                    "/cheryAppData/baseData/vehicle/permissionList",
                    vehicle.vin,
                    extra,
                ).first
            }.onSuccess { payload ->
                val nodes = parseLegacyV2Permissions(payload)
                diagnosticLogger.info(
                    "LEGACY_V2_PERMS",
                    "vin=${vehicle.vinMasked} payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 5600, maxDepth = 10)}",
                )
                diagnosticLogger.info(
                    "LEGACY_V2_PERMS_NODES",
                    "vin=${vehicle.vinMasked} count=${nodes.size} nodes=[${nodes.take(40).joinToString(",") { "${it.code}:${it.text}" }}]",
                )
                applyLegacyV2Permissions(vehicle, nodes)
            }.onFailure { err ->
                probedLegacyV2PermsVinKeys.remove(vehicle.vinKey)
                diagnosticLogger.warn(
                    "LEGACY_V2_PERMS",
                    "vin=${vehicle.vinMasked} failed=${RuiLogSanitizer.describeThrowable(err)}",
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

    /**
     * 登录后按需读取一次奇瑞 BFF detail-simple（若全空则只读回退 SDK 1.4.0 getTspVehicleInfo），
     * 补全列表接口仅返回内部代号（如 T18 / T18FL3 / T28PHEV）时的完整官方车系名，
     * 确保首页车名、实车模型图与桌面小组件全链路精准匹配。
     */
    private fun enrichVehicleModelFromDetailAsync(vehicle: VehicleInfo) {
        if (!cherySdk.session.hasNtspSdk || vehicle.vin.isBlank()) return
        if (!enrichedDetailVinKeys.add(vehicle.vinKey)) return
        appScope.launch {
            val detailPayload = runCatching {
                cherySdk.getVehicleDetailSimple(vehicle.vin).first
            }.onFailure { err ->
                diagnosticLogger.warn(
                    "DETAIL",
                    "detail-simple failed vin=${vehicle.vinMasked} ${RuiLogSanitizer.describeThrowable(err)}",
                )
            }.getOrNull()
            var bestName = detailPayload?.let(::extractBestModelNameFromDetailPayload)
            if (detailPayload != null) {
                diagnosticLogger.info(
                    "DETAIL",
                    "detail-simple vin=${vehicle.vinMasked} extracted=$bestName payload=${RuiLogSanitizer.sanitizePayload(detailPayload, maxChars = 700)}",
                )
            }
            if (bestName == null) {
                val tspPayload = runCatching {
                    cherySdk.getTspVehicleInfo(vehicle.vin).first
                }.onFailure { err ->
                    diagnosticLogger.warn(
                        "DETAIL",
                        "tspVehicleInfo failed vin=${vehicle.vinMasked} ${RuiLogSanitizer.describeThrowable(err)}",
                    )
                }.getOrNull()
                if (tspPayload != null) {
                    bestName = extractBestModelNameFromDetailPayload(tspPayload)
                    diagnosticLogger.info(
                        "DETAIL",
                        "tspVehicleInfo vin=${vehicle.vinMasked} extracted=$bestName payload=${RuiLogSanitizer.sanitizePayload(tspPayload, maxChars = 700)}",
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
            val settings = preferencesStore.loadSettings()
            val session = cherySdk.session
            val loggedIn = session.hasNtspSdk || session.hasZhiyun

            if (loggedIn) {
                val cachedVehicle = preferencesStore.loadSelectedVehicle()
                diagnosticLogger.info(
                    "INIT",
                    "loggedIn=true hasNtsp=${session.hasNtspSdk} hasZhiyun=${session.hasZhiyun} hasRefresh=${session.refreshToken.isNotBlank()} legacyGw=${session.zhiyunUseLegacyGateway} cached=${cachedVehicle?.let(::describeVehicleForLog)}",
                )
                if (cachedVehicle != null) {
                    cherySdk.registerVehicle(cachedVehicle)
                    preloadVehicleArtwork(cachedVehicle, settings)
                }
                val cachedState = preferencesStore.loadLastVehicleState()?.let(::sanitizeVehicleState)
                val cachedPermissions = preferencesStore.loadLastPermissions()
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

    /** 应用回到前台：用极速缓存刷新车况，15 秒内不重复；同时自检小组件后台同步链。 */
    fun onAppForeground() {
        appScope.launch {
            val ui = _uiState.first { it.isInitialized }
            if (!ui.isLoggedIn || ui.isDemoMode) return@launch
            ui.selectedVehicle?.let { v ->
                enrichVehicleModelFromDetailAsync(v)
                probeLegacyV2PermissionsAsync(v)
                probeZhiyunControlMenuAsync(v)
                probeZhiyunUserInfoAsync(v)
            }
            if (SystemClock.elapsedRealtime() - lastCloudRefreshAtMs < 15_000L) return@launch
            refreshFromCloud(mode = CacheMode.FAST, refreshVehiclesFirst = ui.selectedVehicle == null)
            RuiWidgetScheduler.syncSchedule(context, _uiState.value.settings)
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
                probedAirStatusVinKeys.clear()
                airHintsByVin.clear()
                preferredMessageModeByPath.clear()
                lastUnreadCheckAtMs = 0L
                _notifications.value = NotificationCenterState()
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
                if (e.status == 429) nextProfileReadAt = now + cherySdk.config.rateLimitBackoffMs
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

    private suspend fun refreshFromCloud(mode: CacheMode, refreshVehiclesFirst: Boolean): String? {
        lastCloudRefreshAtMs = SystemClock.elapsedRealtime()
        _uiState.update { it.copy(isRefreshing = true, bannerMessage = null) }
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
                        bannerMessage = message,
                    )
                }
                return message
            }
            enrichVehicleModelFromDetailAsync(target)
            probeZhiyunControlMenuAsync(target)
            probeZhiyunUserInfoAsync(target)
            diagnosticLogger.info(
                "SYNC",
                "getDashboard start mode=${mode.name} ${describeVehicleForLog(target)} includeLoc=${_uiState.value.settings.includeLocation}",
            )

            val settings = _uiState.value.settings
            val dash = cherySdk.getDashboard(
                vin = target.vin,
                mode = mode,
                includeLocation = settings.includeLocation,
                includePermissions = target.platform == PlatformKind.NTSP_V3 || target.platform == PlatformKind.LEGACY_TSP_V2,
                includeExtensions = emptyList(),
            )
            var state = sanitizeVehicleState(dash.state)
            // 若 rtData 未携带定位坐标但已开启定位预览，依次尝试奇瑞两个只读定位接口兜底（纯内存，绝不落盘）
            if (settings.includeLocation &&
                target.platform == PlatformKind.NTSP_V3 &&
                state.gcj02Lat == null &&
                state.wgs84Lat == null
            ) {
                val locPair = runCatching {
                    extractCoordsFromLocationPayload(cherySdk.getLocationSnapshot(target.vin).first)
                }.getOrNull() ?: runCatching {
                    extractCoordsFromLocationPayload(
                        cherySdk.queryReadonly("/asc/v1/vc/vehicleLocation", target.vin).first,
                    )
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
            val curSnap = _uiState.value
            val rawModelCandidate = extractBestModelNameFromDetailPayload(state.rawRedacted)
            var latestTarget = curSnap.selectedVehicle?.takeIf {
                it.vinKey == target.vinKey && shouldUpgradeVehicleModelName(target.vehicleName, it.vehicleName)
            } ?: target
            if (rawModelCandidate != null && shouldUpgradeVehicleModelName(latestTarget.vehicleName, rawModelCandidate)) {
                latestTarget = latestTarget.copy(vehicleName = rawModelCandidate)
                preferencesStore.saveSelectedVehicle(latestTarget)
                preloadVehicleArtwork(latestTarget, settings)
            }
            // 1) 新平台若本次权限树临时报错返回空，保留同车辆已有权限树；
            // 2) 智云车辆保留已解析的 969 权限树；
            // 3) 二代雄狮若 SDK 内置权限解析返回空，保留本仓库递归解析的 permissionList 权限树。
            val keepExistingPerms = curSnap.selectedVehicle?.vinKey == latestTarget.vinKey &&
                curSnap.permissions.isNotEmpty() &&
                (
                    (dash.permissions.isEmpty() && (dash.errors.containsKey("permissions") || latestTarget.platform == PlatformKind.LEGACY_TSP_V2)) ||
                        latestTarget.platform == PlatformKind.ZHIYUN_V0300
                    )
            val effectivePermissions = if (keepExistingPerms) curSnap.permissions else dash.permissions
            // 直接消费 SDK v1.5.0 getDashboard 内置能力矩阵（零额外 RTT）；若保留了旧权限树则即时离线重算对齐
            val sdkCaps = if (keepExistingPerms) {
                cherySdk.resolveCapabilities(latestTarget, effectivePermissions, state)
            } else {
                dash.capabilities ?: cherySdk.resolveCapabilities(latestTarget, effectivePermissions, state)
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
            val cachedAirHints = airHintsByVin[latestTarget.vinKey]
            _uiState.update {
                it.copy(
                    isRefreshing = false,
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
            if (latestTarget.platform == PlatformKind.LEGACY_TSP_V2 && effectivePermissions.isEmpty()) {
                probeLegacyV2PermissionsAsync(latestTarget)
            }
            preferencesStore.saveLastPermissions(effectivePermissions)
            preferencesStore.saveLastVehicleState(
                latestTarget,
                state,
                settings,
                isDemo = false,
                permissions = effectivePermissions,
            )
            diagnosticLogger.info(
                "SYNC",
                "getDashboard ok vin=${latestTarget.vinMasked} platform=${latestTarget.platform} pt=$pt online=${state.online} speed=${state.speedKmh} dataTime=${state.dataTime} soc=${state.socPercent} fuel=${state.fuelPercent} evKm=${state.evRangeDynKm} fuelKm=${state.fuelRangeKm} totalKm=${state.totalRangeKm} odo=${state.odometerKm} avgFuel=${state.avgFuelL100km} cabinT=${state.cabinTempC} hvV=${state.packVoltageV} chg=${state.isCharging} chgKw=${state.dcStationPowerKw ?: state.packPowerKw} packKw=${state.packPowerKw} lock=${state.doorLocked} eng=${state.engineRunning} ac=${state.acOn} win=${state.windowsState} steer=${state.steeringHeatOn} sentinel=${state.sentinelMode} defrost=${state.frontDefrostOn} tyres=${state.tyres.size} perms=${effectivePermissions.size} sdkSrc=${sdkCaps.source} seatRoute=${sdkCaps.seats.routeMode} caps=${controlCaps.supportedSlots.map { it.id }} dashErr=${RuiLogSanitizer.sanitizePayload(dash.errors, maxChars = 400)}",
            )
            diagnosticLogger.info(
                "SDK_CAPS",
                "vin=${latestTarget.vinMasked} summary=${RuiLogSanitizer.sanitizePayload(sdkCaps.toSummaryMap(), maxChars = 900)}",
            )
            if (effectivePermissions.isNotEmpty()) {
                val permSummary = effectivePermissions.joinToString(",") { "${it.code}:${it.text}" }
                diagnosticLogger.info("PERMS", "vin=${latestTarget.vinMasked} [$permSummary]")
            } else if (latestTarget.platform == PlatformKind.NTSP_V3 || latestTarget.platform == PlatformKind.LEGACY_TSP_V2) {
                diagnosticLogger.info("PERMS", "vin=${latestTarget.vinMasked} [] (empty)")
            }
            if (state.rawRedacted.isNotEmpty()) {
                val sanitizedRaw = RuiLogSanitizer.sanitizePayload(state.rawRedacted, maxChars = 5400)
                val prevRaw = lastRawStatePayloadByVin.put(latestTarget.vinKey, sanitizedRaw)
                if (prevRaw == sanitizedRaw) {
                    diagnosticLogger.info("STATE_RAW", "vin=${latestTarget.vinMasked} unchanged")
                } else {
                    diagnosticLogger.info("STATE_RAW", "vin=${latestTarget.vinMasked} raw=$sanitizedRaw")
                }
            }
            RuiCarWidgetUpdater.requestUpdate(context)
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val currentTarget = _uiState.value.selectedVehicle
            val isLegacyAuthMissing = e.message?.contains("attachLegacyV2Capture") == true
            diagnosticLogger.error(
                "SYNC",
                "refreshFromCloud failed mode=${mode.name} target=${currentTarget?.let(::describeVehicleForLog)}",
                e,
            )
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
                    isRefreshing = false,
                    rateLimitRemainingSec = (e as? RateLimitException)?.retryAfterMs?.div(1000L) ?: it.rateLimitRemainingSec,
                    bannerMessage = message,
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
    ): ControlProgressState? {
        if (snapshot.controlProgress.inProgress) return null
        val vehicle = snapshot.selectedVehicle ?: return null
        if (!snapshot.canRemoteControl) {
            diagnosticLogger.warn(
                "CTRL",
                "blocked read-only action=${action.javaClass.simpleName} label=$actionLabel vehicle=${describeVehicleForLog(vehicle)}",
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
            try {
                if (snapshot.isDemoMode) {
                    runDemoControl(action, actionLabel)
                    return@withContext _uiState.value.controlProgress
                }
                val sendingMsg = if (vehicle.platform == PlatformKind.LEGACY_TSP_V2 && preControlState?.online == false) {
                    "正在唤醒车辆并发送指令…"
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
                val wireTag = when {
                    wireAction === action -> action.javaClass.simpleName
                    wireAction is ControlAction.Raw ->
                        "${action.javaClass.simpleName}->Raw(${wireAction.kindOrPath}=${wireAction.params})"
                    else -> "${action.javaClass.simpleName}->${wireAction.javaClass.simpleName}"
                }
                diagnosticLogger.info(
                    "CTRL",
                    "start action=$wireTag label=$actionLabel vin=${vehicle.vinMasked} platform=${vehicle.platform} online=${preControlState?.online} lock=${preControlState?.doorLocked} eng=${preControlState?.engineRunning}",
                )
                cherySdk.controlFlow(vehicle.vin, wireAction).collect { ev ->
                    when (ev.type) {
                        ControlEventType.ACCEPTED -> {
                            diagnosticLogger.info(
                                "CTRL",
                                "ACCEPTED action=${action.javaClass.simpleName} elapsedMs=${ev.elapsedMs}",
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
                            // 云端受理后立刻同步乐观态到桌面小组件，无需干等 5-15 秒 STATE_SYNCED 才翻转按钮
                            val afterAccept = _uiState.value
                            afterAccept.vehicleState?.let { optimistic ->
                                preferencesStore.saveLastVehicleState(
                                    vehicle,
                                    optimistic,
                                    afterAccept.settings,
                                    isDemo = false,
                                    permissions = afterAccept.permissions,
                                )
                                RuiCarWidgetUpdater.requestUpdate(context)
                            }
                        }

                        ControlEventType.POLLING, ControlEventType.INTERMEDIATE -> {
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = if (ev.type == ControlEventType.INTERMEDIATE) {
                                            "车辆已响应，正在执行中"
                                        } else {
                                            "正在等待车辆响应"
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
                                "SUCCESS action=${action.javaClass.simpleName} elapsedMs=${ev.elapsedMs}",
                            )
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
                        }

                        ControlEventType.STATE_SYNCED -> {
                            diagnosticLogger.info(
                                "CTRL",
                                "STATE_SYNCED action=${action.javaClass.simpleName} elapsedMs=${ev.elapsedMs} hasState=${ev.state != null}",
                            )
                            val rawSynced = ev.state?.let(::sanitizeVehicleState)
                            if (rawSynced != null) {
                                val prev = _uiState.value.vehicleState
                                val synced = if (rawSynced.gcj02Lat == null && rawSynced.wgs84Lat == null && prev != null) {
                                    rawSynced.copy(
                                        gcj02Lat = prev.gcj02Lat,
                                        gcj02Lon = prev.gcj02Lon,
                                        wgs84Lat = prev.wgs84Lat,
                                        wgs84Lon = prev.wgs84Lon,
                                    )
                                } else {
                                    rawSynced
                                }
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
                                _uiState.update {
                                    it.copy(
                                        vehicleState = synced,
                                        powertrain = pt,
                                        sdkCapabilities = sdkCaps,
                                        cabinComfort = syncCabinComfortFromState(synced, it.cabinComfort),
                                        cabinCapabilities = resolveCabinCapabilities(
                                            state = synced,
                                            permissions = it.permissions,
                                            isDemoMode = false,
                                            seatOverride = it.settings.seatLayoutOverrides[it.selectedVehicle?.vinKey]
                                                ?: SeatLayoutOverride.Auto,
                                            vehiclePlatform = vehicle.platform,
                                            airHints = airHintsByVin[vehicle.vinKey],
                                            deniedSeatChannels = it.settings.deniedSeatChannels[vehicle.vinKey].orEmpty(),
                                            sdkCapabilities = sdkCaps,
                                        ),
                                        controlCapabilities = controlCaps,
                                        controlProgress = it.controlProgress.copy(
                                            phase = ev.type,
                                            message = "车况已更新",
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
                            diagnosticLogger.warn(
                                "CTRL",
                                "FAILED action=${action.javaClass.simpleName} elapsedMs=${ev.elapsedMs} msg=${ev.message}",
                            )
                            val deniedMsg = recordDeniedSeatIfApplicable(
                                vehicle = vehicle,
                                action = action,
                                rawMessage = ev.message,
                                code = "",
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
                            diagnosticLogger.warn(
                                "CTRL",
                                "TIMEOUT action=${action.javaClass.simpleName} elapsedMs=${ev.elapsedMs}",
                            )
                            _uiState.update {
                                it.copy(
                                    controlProgress = it.controlProgress.copy(
                                        phase = ev.type,
                                        message = "暂未等到最终回执，请勿重复发送，可点击仅查回执",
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
                        message = if (progress.ticket != null) "操作中断，可查回执" else "操作中断，请刷新车况",
                    ))
                }
                throw e
            } catch (e: CommandUncertainException) {
                // 最高安全红线：绝不自动重发物理车控，仅保留 ticket 供用户主动查回执
                diagnosticLogger.warn(
                    "CTRL",
                    "uncertain action=${action.javaClass.simpleName} ${RuiLogSanitizer.describeThrowable(e)}",
                )
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.TIMEOUT,
                            message = "暂未确认是否送达，可查回执",
                            ticket = e.ticket,
                            uncertain = true,
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: RateLimitException) {
                diagnosticLogger.warn(
                    "CTRL",
                    "rate-limited action=${action.javaClass.simpleName} retryAfterMs=${e.retryAfterMs}",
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
                diagnosticLogger.error("CTRL", "rejected action=${action.javaClass.simpleName}", e)
                val deniedMsg = recordDeniedSeatIfApplicable(
                    vehicle = vehicle,
                    action = action,
                    rawMessage = e.serverMessage.ifBlank { e.message.orEmpty() },
                    code = e.code,
                )
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = deniedMsg ?: e.serverMessage.ifBlank { e.message ?: "指令被车端拒绝" },
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: UnsupportedPlatformException) {
                diagnosticLogger.warn(
                    "CTRL",
                    "unsupported action=${action.javaClass.simpleName} ${RuiLogSanitizer.describeThrowable(e)}",
                )
                _uiState.update {
                    it.copy(
                        controlProgress = ControlProgressState(
                            actionLabel = actionLabel,
                            phase = ControlEventType.FAILED,
                            message = "当前车型平台暂不支持该项远控",
                            inProgress = false,
                        ),
                    )
                }
            } catch (e: AuthExpiredException) {
                diagnosticLogger.error("CTRL", "auth/param failed action=${action.javaClass.simpleName}", e)
                val classified = classifyControlAuthFailure(e, action, vehicle.platform)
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
                                val synced = if (rawSynced.gcj02Lat == null && rawSynced.wgs84Lat == null && prev != null) {
                                    rawSynced.copy(
                                        gcj02Lat = prev.gcj02Lat,
                                        gcj02Lon = prev.gcj02Lon,
                                        wgs84Lat = prev.wgs84Lat,
                                        wgs84Lon = prev.wgs84Lon,
                                    )
                                } else {
                                    rawSynced
                                }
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
                                        cabinComfort = syncCabinComfortFromState(synced, it.cabinComfort),
                                        cabinCapabilities = resolveCabinCapabilities(
                                            state = synced,
                                            permissions = it.permissions,
                                            isDemoMode = false,
                                            seatOverride = it.settings.seatLayoutOverrides[it.selectedVehicle?.vinKey]
                                                ?: SeatLayoutOverride.Auto,
                                            vehiclePlatform = vehicle?.platform,
                                            airHints = vehicle?.vinKey?.let { vk -> airHintsByVin[vk] },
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
            val stamped = patched.copy(fetchedAtMs = System.currentTimeMillis())
            cur.copy(
                controlProgress = progress,
                vehicleState = stamped,
                cabinComfort = syncCabinComfortFromState(
                    state = stamped,
                    current = cur.cabinComfort.copy(airPurifyOn = airPurifyNext),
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
        val cap = snapshot.cabinCapabilities.seat(position)
        val curSeat = snapshot.cabinComfort.seat(position)
        val clampedLevel = if (mode == SeatThermalMode.Off) 0 else level.coerceIn(0, 3)

        // 严格尊重本车硬件配置，禁止向未配备的座椅通道发指令
        if (clampedLevel > 0) {
            if (mode == SeatThermalMode.Heat && !cap.heat) return
            if (mode == SeatThermalMode.Vent && !cap.vent) return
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
                    autoFallbackToAirOnNoPermission = true,
                ),
                actionLabel = "关闭${position.label}${modeLabel}",
            )
            return
        }

        val targetSdkMode = mode.toSdkModeOrNull() ?: return
        val label = "${position.label}${mode.label} ${clampedLevel}档"
        val curSdkMode = curSeat.mode.toSdkModeOrNull()
        val isLegacyV2 = !_uiState.value.isDemoMode &&
            _uiState.value.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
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
                autoFallbackToAirOnNoPermission = true,
            )
        }
        executeControl(action = action, actionLabel = label)
    }

    fun toggleSteeringHeat(turnOn: Boolean) {
        if (!_uiState.value.cabinCapabilities.steeringHeat) return
        executeControl(
            action = ControlAction.SteeringWheelHeat(turnOn = turnOn),
            actionLabel = if (turnOn) "开启方向盘加热" else "关闭方向盘加热",
        )
    }

    fun toggleFrontWindshield(turnOn: Boolean, minutes: Int = 15) {
        if (!_uiState.value.cabinCapabilities.frontDefrost) return
        executeControl(
            action = ControlAction.FrontWindshield(turnOn = turnOn, minutes = minutes),
            actionLabel = if (turnOn) "开启前挡除霜" else "关闭前挡除霜",
        )
    }

    fun toggleRearDefrost(turnOn: Boolean) {
        if (!_uiState.value.cabinCapabilities.rearDefrost) return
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
        val activeSeats = snapshot.cabinComfort.seats.entries
            .mapNotNull { (pos, st) ->
                val sdkMode = st.mode.toSdkModeOrNull()
                if (st.isActive && sdkMode != null) (pos to sdkMode) else null
            }
        if (activeSeats.isEmpty()) return
        val isLegacyV2 = !snapshot.isDemoMode &&
            snapshot.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
        if (activeSeats.size == 1 || isLegacyV2) {
            val (pos, sdkMode) = activeSeats.first()
            val modeLabel = if (sdkMode == SdkSeatThermalMode.HEATING) "加热" else "通风"
            executeControl(
                action = ControlAction.SeatThermal(
                    position = pos.sdkPosition,
                    mode = sdkMode,
                    level = 0,
                    minutes = 15,
                    autoFallbackToAirOnNoPermission = true,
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
     * 当云端明确返回无权限 / 不支持（如 A00084 / 你无权）时：
     * - 座椅单通道 / 方向盘加热在自动识别模式下自动隐藏该未配备通道，避免死按钮残留；
     * - 哨兵模式给出清晰可操作提示（未配备或需先在奇瑞官方 App 激活哨兵协议）。
     */
    private fun recordDeniedSeatIfApplicable(
        vehicle: VehicleInfo,
        action: ControlAction,
        rawMessage: String,
        code: String,
    ): String? {
        val snap = _uiState.value
        if (snap.isDemoMode) return null
        val combined = "$code $rawMessage".lowercase(java.util.Locale.ROOT)
        val isNoPermission = code.equals("A00084", ignoreCase = true) ||
            combined.contains("a00084") ||
            combined.contains("无权") ||
            combined.contains("权限不足") ||
            combined.contains("不支持") ||
            combined.contains("未配备") ||
            combined.contains("未开通") ||
            combined.contains("no permission") ||
            combined.contains("not support")
        if (!isNoPermission) return null

        if (action is ControlAction.SentinelMode) {
            diagnosticLogger.warn("CTRL", "sentinel no-permission vin=${vehicle.vinMasked} platform=${vehicle.platform} code=$code")
            return "当前车辆暂无远程哨兵权限（可能未配备，或需先在奇瑞官方 App 激活哨兵模式）"
        }

        val seatOverride = snap.settings.seatLayoutOverrides[vehicle.vinKey] ?: SeatLayoutOverride.Auto
        if (seatOverride != SeatLayoutOverride.Auto) return null

        if (action is ControlAction.SteeringWheelHeat) {
            updateSettings { cur ->
                val existing = cur.deniedSeatChannels[vehicle.vinKey].orEmpty()
                if (STEERING_HEAT_DENIED_KEY in existing) cur
                else cur.copy(deniedSeatChannels = cur.deniedSeatChannels + (vehicle.vinKey to (existing + STEERING_HEAT_DENIED_KEY)))
            }
            diagnosticLogger.info("CABIN", "auto-hide denied steering heat vin=${vehicle.vinMasked}")
            return "方向盘加热无控车权限，已自动隐藏"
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
        diagnosticLogger.info("CABIN", "auto-hide denied seat channel=$channelKey vin=${vehicle.vinMasked}")
        return "${pos.label}${mode.label}无控车权限，已自动隐藏"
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
        if (snap.isDemoMode || vehicle.platform != PlatformKind.NTSP_V3) return
        if (!force && !probedAirStatusVinKeys.add(vehicle.vinKey)) return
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
                probedAirStatusVinKeys.remove(vehicle.vinKey)
                val err = airResult.exceptionOrNull()
                if (err != null) {
                    diagnosticLogger.warn("CABIN_AIR", "getAirStatus failed ${RuiLogSanitizer.describeThrowable(err)}")
                }
                return@launch
            }
            val hints = parseAirStatusCabinSnapshot(payload)
            airHintsByVin[vehicle.vinKey] = hints
            diagnosticLogger.info(
                "CABIN_AIR",
                "vin=${vehicle.vinMasked} heat=${hints.seatHeatPresent.map { it.id }} vent=${hints.seatVentPresent.map { it.id }} steer=${hints.steeringHeatPresent} purify=${hints.airPurifyPresent} payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 600)}",
            )
            _uiState.update { cur ->
                if (cur.selectedVehicle?.vinKey != vehicle.vinKey) return@update cur
                val seatOverride = cur.settings.seatLayoutOverrides[vehicle.vinKey] ?: SeatLayoutOverride.Auto
                cur.copy(
                    cabinComfort = syncCabinComfortFromState(cur.vehicleState, cur.cabinComfort, hints),
                    cabinCapabilities = resolveCabinCapabilities(
                        state = cur.vehicleState,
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
        }
    }

    // ------------------------------------------------------------------
    // 消息通知中心（「我的」右上角红点 + 车辆告警 / 官方收件箱 / 控车记录）
    // ------------------------------------------------------------------

    /**
     * 自适应调用奇瑞 BFF 消息接口：
     * - 优先严格按官方 App 协议走 `https://mobile-consumer.chery.cn`（`encryptFlag: true` + `?encryptParam=...`）；
     * - 遇网关信封/方式差异时按序回退至明文或 `mobile-consumer-sapp`；
     * - 命中成功后按路径缓存通信方式，后续 1 RTT 直出；遇 429 / 401(802) / 网络超时立即停止，绝不放大请求。
     */
    private suspend fun callBffAdaptive(
        path: String,
        query: Map<String, String> = emptyMap(),
        postBody: Map<String, Any?>? = null,
        allowPost: Boolean = false,
        forcePost: Boolean = false,
    ): Result<Any?> {
        val cacheKey = if (forcePost) "POST:$path" else path
        val baseOrder = buildList {
            preferredMessageModeByPath[cacheKey]?.let(::add)
            if (forcePost) {
                add("CONSUMER_POST_ENC")
                add("CONSUMER_POST_PLAIN")
                add("SAPP_POST_ENC")
                add("SAPP_POST_PLAIN")
            } else {
                add("CONSUMER_GET_ENC")
                add("CONSUMER_GET_PLAIN")
                add("SAPP_GET_ENC")
                add("SAPP_GET_PLAIN")
                if (allowPost && postBody != null) {
                    add("CONSUMER_POST_ENC")
                    add("CONSUMER_POST_PLAIN")
                    add("SAPP_POST_ENC")
                }
            }
        }.distinct()

        var lastError: Throwable? = null
        for (mode in baseOrder) {
            val attempt = runCatching {
                val token = cherySdk.session.appAccessToken
                if (token.isBlank()) throw AuthExpiredException("appAccessToken missing")
                when (mode) {
                    "CONSUMER_GET_ENC" -> consumerMessageClient.request(path, "GET", token, query = query, encrypted = true)
                    "CONSUMER_GET_PLAIN" -> consumerMessageClient.request(path, "GET", token, query = query, encrypted = false)
                    "SAPP_GET_ENC" -> sappMessageClient.request(path, "GET", token, query = query, encrypted = true)
                    "SAPP_GET_PLAIN" -> sappMessageClient.request(path, "GET", token, query = query, encrypted = false)
                    "CONSUMER_POST_ENC" -> consumerMessageClient.request(path, "POST", token, query = query, body = postBody, encrypted = true)
                    "CONSUMER_POST_PLAIN" -> consumerMessageClient.request(path, "POST", token, query = query, body = postBody, encrypted = false)
                    "SAPP_POST_ENC" -> sappMessageClient.request(path, "POST", token, query = query, body = postBody, encrypted = true)
                    "SAPP_POST_PLAIN" -> sappMessageClient.request(path, "POST", token, query = query, body = postBody, encrypted = false)
                    else -> null
                }
            }
            if (attempt.isSuccess) {
                if (preferredMessageModeByPath.put(cacheKey, mode) != mode) {
                    diagnosticLogger.info("NOTIFY", "endpoint=$path resolved via=$mode")
                }
                return attempt
            }
            val err = attempt.exceptionOrNull() ?: continue
            if (err is CancellationException) throw err
            lastError = err
            if (err is RateLimitException || err is AuthExpiredException || err is TransportException) {
                return Result.failure(err)
            }
            if (err is BffMessageHttpException && (err.httpCode == 401 || err.httpCode == 429)) {
                return Result.failure(err)
            }
            if (!isBffEnvelopeOrMethodMismatch(err)) {
                return Result.failure(err)
            }
        }
        return Result.failure(lastError ?: IOException("BFF message request failed"))
    }

    private fun formatNotificationErrorCopy(err: Throwable?): String = when {
        err == null -> "消息拉取失败，请稍后重试"
        err is AuthExpiredException || (err is BffMessageHttpException && err.httpCode == 401) ->
            "登录态已过期，请在「我的」重新登录后重试"
        err is RateLimitException || (err is BffMessageHttpException && err.httpCode == 429) ->
            "请求过于频繁，请稍后再试"
        err is TransportException || err is java.net.SocketTimeoutException || err is java.net.UnknownHostException ->
            "网络连接不稳定，请下拉重试"
        err is BusinessRejectedException -> {
            val detail = err.serverMessage.trim().takeIf { it.isNotEmpty() && it.length <= 28 }
            if (detail != null) "云端返回：$detail" else "云端消息接口暂不可用（${err.code}）"
        }
        err is BffMessageHttpException -> {
            val detail = err.serverMessage.trim().takeIf { it.isNotEmpty() && !it.startsWith("<") && it.length <= 28 }
            when {
                detail != null -> "云端返回：$detail"
                err.bizCode.isNotBlank() && err.bizCode != err.httpCode.toString() ->
                    "云端消息接口异常（状态码 ${err.bizCode}）"
                else -> "云端消息接口暂不可用（HTTP ${err.httpCode}）"
            }
        }
        else -> "消息拉取失败，请稍后重试"
    }

    fun refreshNotificationUnreadCount(force: Boolean = false) {
        val snap = _uiState.value
        if (snap.isDemoMode || !snap.isLoggedIn) return
        if (!cherySdk.session.hasNtspSdk) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastUnreadCheckAtMs < 45_000L) return
        lastUnreadCheckAtMs = now
        val accountRev = snap.accountRevision
        val selectedVin = snap.selectedVehicle?.vin?.trim()?.uppercase(java.util.Locale.ROOT)
        appScope.launch(Dispatchers.IO) {
            try {
                val (tspUnread, inboxUnread) = coroutineScope {
                    val tspJob = async {
                        val tspQuery = if (!selectedVin.isNullOrBlank()) mapOf("vin" to selectedVin) else emptyMap()
                        callBffAdaptive("web/chery/car-service/tsp-message/getUnread", query = tspQuery)
                            .getOrNull()?.let(::parseNotificationUnreadCount)
                    }
                    val inboxJob = async {
                        callBffAdaptive(
                            path = "web/message/getInboxMessageUnreadCount",
                            query = mapOf("type" to "2"),
                        ).getOrNull()?.let(::parseNotificationUnreadCount)
                    }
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
        if (!cherySdk.session.hasNtspSdk) {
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
                _notifications.update { it.copy(isLoading = true, errorMessage = null, categoryErrors = emptyMap()) }
                try {
                    val tspPrimaryQuery = mapOf(
                        "messageTypeCode" to OFFICIAL_TSP_ALL_TYPE_CODES,
                        "isSetRead" to "false",
                        "pageNo" to "1",
                        "pageSize" to "40",
                    )
                    val opQuery = buildMap {
                        put("pageNo", "1")
                        put("pageSize", "20")
                        if (!selectedVin.isNullOrBlank()) put("vin", selectedVin)
                        if (rawPhone.isNotBlank()) put("phone", rawPhone)
                    }
                    val tspUnreadQuery = if (!selectedVin.isNullOrBlank()) mapOf("vin" to selectedVin) else emptyMap()

                    val (tspOutcome, inboxOutcome, opRes, tspUnreadRes, inboxUnreadRes) = coroutineScope {
                        val tspJob = async<Result<List<RuiNotificationItem>>> {
                            val primaryRes = callBffAdaptive(
                                path = "web/chery/car-service/tsp-message/list",
                                query = tspPrimaryQuery,
                            )
                            val primaryItems = primaryRes.getOrNull()?.let(::parseTspMessages).orEmpty()
                            if (primaryItems.isNotEmpty() || selectedVin.isNullOrBlank()) {
                                if (primaryRes.isSuccess) Result.success(primaryItems)
                                else Result.failure(primaryRes.exceptionOrNull() ?: IOException("tsp-message failed"))
                            } else {
                                val sentinelRes = callBffAdaptive(
                                    path = "web/chery/car-service/tsp-message/list",
                                    query = mapOf(
                                        "messageTypeCode" to OFFICIAL_TSP_SENTINEL_TYPE_CODES,
                                        "isSetRead" to "false",
                                        "channel" to "2",
                                        "vin" to selectedVin,
                                        "pageNo" to "1",
                                        "pageSize" to "20",
                                    ),
                                )
                                val sentinelItems = sentinelRes.getOrNull()?.let(::parseTspMessages).orEmpty()
                                when {
                                    primaryRes.isSuccess || sentinelRes.isSuccess -> {
                                        val merged = (primaryItems + sentinelItems).distinctBy { it.id }
                                        Result.success(merged)
                                    }
                                    else -> Result.failure(primaryRes.exceptionOrNull() ?: sentinelRes.exceptionOrNull() ?: IOException("tsp-message failed"))
                                }
                            }
                        }

                        val inboxJob = async<Result<List<RuiNotificationItem>>> {
                            val summaryRes = callBffAdaptive(path = "web/message/getMessage")
                            val discoveredCodes = summaryRes.getOrNull()
                                ?.let(::parseInboxMessageTypeCodes)
                                .orEmpty()
                                .take(3)
                            val targetCodes = discoveredCodes.ifEmpty { listOf("SYSTEM_MESSAGE") }
                            val pageResults = targetCodes.map { code ->
                                async {
                                    callBffAdaptive(
                                        path = "web/message/inbox/pagingToC",
                                        query = mapOf(
                                            "messageTypeCode" to code,
                                            "isSetRead" to "false",
                                            "pageNo" to "1",
                                            "pageSize" to "20",
                                        ),
                                    )
                                }
                            }.map { it.await() }
                            val pagedItems = pageResults
                                .mapNotNull { it.getOrNull() }
                                .flatMap(::parseInboxMessages)
                                .distinctBy { it.id }
                            when {
                                pagedItems.isNotEmpty() -> Result.success(pagedItems)
                                pageResults.any { it.isSuccess } -> {
                                    val fallbackSummary = summaryRes.getOrNull()?.let(::parseInboxMessages).orEmpty()
                                    Result.success(fallbackSummary)
                                }
                                summaryRes.isSuccess -> Result.success(parseInboxMessages(summaryRes.getOrNull()))
                                else -> Result.failure(
                                    pageResults.firstNotNullOfOrNull { it.exceptionOrNull() }
                                        ?: summaryRes.exceptionOrNull()
                                        ?: IOException("inbox failed"),
                                )
                            }
                        }

                        val opJob = async {
                            if (!selectedVin.isNullOrBlank()) {
                                callBffAdaptive(
                                    path = "web/chery/car-service/car-carshare/getOperateRecordList",
                                    query = opQuery,
                                )
                            } else {
                                null
                            }
                        }
                        val tspUnreadJob = async {
                            callBffAdaptive("web/chery/car-service/tsp-message/getUnread", query = tspUnreadQuery)
                        }
                        val inboxUnreadJob = async {
                            callBffAdaptive(
                                path = "web/message/getInboxMessageUnreadCount",
                                query = mapOf("type" to "2"),
                            )
                        }
                        NotifyFetchBundle(
                            tsp = tspJob.await(),
                            inbox = inboxJob.await(),
                            op = opJob.await(),
                            tspUnread = tspUnreadJob.await(),
                            inboxUnread = inboxUnreadJob.await(),
                        )
                    }
                    if (_uiState.value.accountRevision != accountRev || !_uiState.value.isLoggedIn) return@withLock

                    val alerts = tspOutcome.getOrNull()
                    val inbox = inboxOutcome.getOrNull()
                    val ops = opRes?.getOrNull()?.let(::parseCarOperateRecords)

                    val tspUnread = tspUnreadRes.getOrNull()?.let(::parseNotificationUnreadCount)
                        ?: alerts?.count { !it.isRead }
                    val inboxUnread = inboxUnreadRes.getOrNull()?.let(::parseNotificationUnreadCount)
                        ?: inbox?.count { !it.isRead }

                    val catErrors = buildMap {
                        tspOutcome.exceptionOrNull()?.let { put(NotificationCategory.VehicleAlert, formatNotificationErrorCopy(it)) }
                        inboxOutcome.exceptionOrNull()?.let { put(NotificationCategory.Inbox, formatNotificationErrorCopy(it)) }
                        opRes?.exceptionOrNull()?.let { put(NotificationCategory.OperateLog, formatNotificationErrorCopy(it)) }
                    }
                    val allFailed = tspOutcome.isFailure && inboxOutcome.isFailure && (opRes == null || opRes.isFailure)
                    val firstErr = tspOutcome.exceptionOrNull() ?: inboxOutcome.exceptionOrNull() ?: opRes?.exceptionOrNull()
                    val globalError = if (allFailed && firstErr != null) formatNotificationErrorCopy(firstErr) else null

                    diagnosticLogger.info(
                        "NOTIFY",
                        "refresh alerts=${alerts?.size ?: -1} inbox=${inbox?.size ?: -1} ops=${ops?.size ?: -1} unread=(${tspUnread ?: -1},${inboxUnread ?: -1}) " +
                            "tspErr=${tspOutcome.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"} " +
                            "inboxErr=${inboxOutcome.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"} " +
                            "opErr=${opRes?.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable) ?: "ok"}",
                    )
                    lastUnreadCheckAtMs = SystemClock.elapsedRealtime()
                    _notifications.update { cur ->
                        val nextAlerts = alerts ?: cur.vehicleAlerts
                        val nextInbox = inbox ?: cur.inboxMessages
                        val nextOps = ops ?: cur.operateRecords
                        val nextTspU = tspUnread ?: cur.tspUnreadCount
                        val nextInboxU = inboxUnread ?: cur.inboxUnreadCount
                        cur.copy(
                            isLoading = false,
                            lastLoadedAtMs = System.currentTimeMillis(),
                            errorMessage = globalError,
                            categoryErrors = catErrors,
                            vehicleAlerts = nextAlerts,
                            inboxMessages = nextInbox,
                            operateRecords = nextOps,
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

    fun markNotificationRead(item: RuiNotificationItem) {
        if (item.isRead) return
        _notifications.update { cur ->
            val nextAlerts = if (item.category == NotificationCategory.VehicleAlert) {
                cur.vehicleAlerts.map { if (it.id == item.id) it.copy(isRead = true) else it }
            } else cur.vehicleAlerts
            val nextInbox = if (item.category == NotificationCategory.Inbox) {
                cur.inboxMessages.map { if (it.id == item.id) it.copy(isRead = true) else it }
            } else cur.inboxMessages
            val nextTspU = if (item.category == NotificationCategory.VehicleAlert) (cur.tspUnreadCount - 1).coerceAtLeast(0) else cur.tspUnreadCount
            val nextInboxU = if (item.category == NotificationCategory.Inbox) (cur.inboxUnreadCount - 1).coerceAtLeast(0) else cur.inboxUnreadCount
            cur.copy(
                vehicleAlerts = nextAlerts,
                inboxMessages = nextInbox,
                tspUnreadCount = nextTspU,
                inboxUnreadCount = nextInboxU,
                unreadCount = (nextTspU + nextInboxU).coerceAtLeast(0),
            )
        }
        val snap = _uiState.value
        if (!snap.isDemoMode && snap.isLoggedIn && item.category == NotificationCategory.Inbox && item.canMarkRead) {
            appScope.launch(Dispatchers.IO) {
                callBffAdaptive(
                    path = "web/message/readInboxMessage",
                    query = mapOf("type" to "1", "id" to item.id),
                    postBody = emptyMap(),
                    forcePost = true,
                ).onFailure {
                    diagnosticLogger.warn("NOTIFY", "markInboxMessageRead failed ${RuiLogSanitizer.describeThrowable(it)}")
                }
            }
        }
    }

    fun markAllInboxRead() {
        val unreadInbox = _notifications.value.inboxMessages.filter { !it.isRead }
        if (unreadInbox.isEmpty() && _notifications.value.inboxUnreadCount <= 0) return
        _notifications.update { cur ->
            cur.copy(
                inboxMessages = cur.inboxMessages.map { it.copy(isRead = true) },
                inboxUnreadCount = 0,
                unreadCount = cur.tspUnreadCount.coerceAtLeast(0),
            )
        }
        val snap = _uiState.value
        if (!snap.isDemoMode && snap.isLoggedIn) {
            appScope.launch(Dispatchers.IO) {
                callBffAdaptive(
                    path = "web/message/readInboxMessage",
                    query = mapOf("type" to "1"),
                    postBody = emptyMap(),
                    forcePost = true,
                ).onFailure {
                    diagnosticLogger.warn("NOTIFY", "markAllInboxRead failed ${RuiLogSanitizer.describeThrowable(it)}")
                }
            }
        }
    }

    fun triggerQuickCool(turnOn: Boolean = true, minutes: Int = 15) {
        val stateSnap = _uiState.value
        val caps = stateSnap.cabinCapabilities
        val isLegacyV2 = !stateSnap.isDemoMode &&
            stateSnap.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
        executeControl(
            action = if (isLegacyV2) {
                ControlAction.Climate(turnOn = turnOn, temperatureC = 18.0, minutes = minutes)
            } else {
                ControlAction.QuickCool(
                    turnOn = turnOn,
                    minutes = minutes,
                    temperatureC = 18.0,
                    seatVentPositions = caps.equippedVentSdkSeats,
                )
            },
            actionLabel = if (turnOn) "一键极速降温" else "关闭极速降温",
        )
    }

    fun triggerQuickHeat(turnOn: Boolean = true, minutes: Int = 15) {
        val caps = _uiState.value.cabinCapabilities
        executeControl(
            action = ControlAction.QuickHeat(
                turnOn = turnOn,
                minutes = minutes,
                temperatureC = 28.0,
                frontWindshield = caps.frontDefrost,
                rearDefrost = caps.rearDefrost,
                steeringWheel = caps.steeringHeat,
                seatHeatPositions = caps.equippedHeatSdkSeats,
            ),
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
            if (probedLegacyV2PermsVinKeys.add(selected.vinKey)) {
                val extra = buildMap<String, Any?> {
                    put("appRoleTypeList", listOf(1))
                    if (selected.vehicleTypeId.isNotBlank()) {
                        put("vehicleTypeId", selected.vehicleTypeId)
                    }
                }
                val permOutcome = withTimeoutOrNull(4_000L) {
                    runCatching {
                        cherySdk.callLegacyV2Data(
                            "/cheryAppData/baseData/vehicle/permissionList",
                            selected.vin,
                            extra,
                        ).first
                    }
                }
                when {
                    permOutcome == null -> {
                        probedLegacyV2PermsVinKeys.remove(selected.vinKey)
                        diagnosticLogger.warn("LEGACY_V2_PERMS", "vin=${selected.vinMasked} export-probe timeout")
                    }
                    permOutcome.isSuccess -> {
                        val payload = permOutcome.getOrNull()
                        val nodes = parseLegacyV2Permissions(payload)
                        diagnosticLogger.info(
                            "LEGACY_V2_PERMS",
                            "vin=${selected.vinMasked} payload=${RuiLogSanitizer.sanitizePayload(payload, maxChars = 5600, maxDepth = 10)}",
                        )
                        diagnosticLogger.info(
                            "LEGACY_V2_PERMS_NODES",
                            "vin=${selected.vinMasked} count=${nodes.size} nodes=[${nodes.take(40).joinToString(",") { "${it.code}:${it.text}" }}]",
                        )
                        applyLegacyV2Permissions(selected, nodes)
                    }
                    else -> {
                        probedLegacyV2PermsVinKeys.remove(selected.vinKey)
                        diagnosticLogger.warn(
                            "LEGACY_V2_PERMS",
                            "vin=${selected.vinMasked} failed=${permOutcome.exceptionOrNull()?.let(RuiLogSanitizer::describeThrowable)}",
                        )
                    }
                }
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
                "外观与设置: model=${resolvedModel.id}(override=$hasModelOverride) paint=${ui.settings.carPaint.name} theme=${ui.settings.themeMode.name}/${ui.settings.colorPaletteMode.name}/oled=${ui.settings.pureBlackDark} hero=${ui.settings.carHeroDisplayMode.name} rangeStd=${ui.settings.rangeStandard.name} customNames=${ui.settings.customVehicleNames.size}",
            )
            add(
                "会话状态: loggedIn=${ui.isLoggedIn} demo=${ui.isDemoMode} hasNtsp=${session.hasNtspSdk} hasZhiyun=${session.hasZhiyun} hasRefresh=${session.refreshToken.isNotBlank()} legacyGw=${session.zhiyunUseLegacyGateway} phone=${ui.accountPhoneMasked.ifBlank { "(none)" }}",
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
                add(
                    "最近车况: soc=${st.socPercent} fuel=${st.fuelPercent} evKm=${st.evRangeDynKm} fuelKm=${st.fuelRangeKm} totalKm=${st.totalRangeKm} hvV=${st.packVoltageV} chg=${st.isCharging} chgKw=${st.dcStationPowerKw ?: st.packPowerKw} lock=${st.doorLocked} eng=${st.engineRunning} ac=${st.acOn} tyres=${st.tyres.size}",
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
        probedZhiyunMenuVinKeys.clear()
        probedZhiyunUserInfoVinKeys.clear()
        probedLegacyV2PermsVinKeys.clear()
        lastRawStatePayloadByVin.clear()
        lastConnectivitySummary = null
        diagnosticLogger.info("DIAG", "logs cleared by user")
    }

    // ------------------------------------------------------------------
    // 千里眼远程影像三步实验探测（先纯只读探路，仅确认支持后可手动测唤醒推流）
    // ------------------------------------------------------------------

    /**
     * 第一步（v2 补参纯只读探针）：
     * 1) 并发拉取只读身份与绑车上下文（getTspUserInfoV2 / bindData / bindList / sentinelStatus / rncStatus / permissions），
     *    自动识别可用 tuserId / dtspUserId / sdkUserId（严格脱敏，永不输出明文 ID）；
     * 2) 分别用 Body 参数与 Header 补全后只读探测 /ast/v1/sbx/box/detail 与 /ast/clairvoyance/room/apply，
     *    0 副作用、不会唤醒车机、遇 429 立即止步。
     */
    suspend fun runEagleEyeReadOnlyProbe(): EagleEyeProbeReport = withContext(Dispatchers.IO) {
        val snap = _uiState.value
        val vehicle = snap.selectedVehicle
        if (!snap.isLoggedIn || snap.isDemoMode || vehicle == null || vehicle.vin.isBlank()) {
            val tip = "请先在「我的」登录真实奇瑞账号并选定车辆后再执行千里眼探测。"
            return@withContext EagleEyeProbeReport(
                vehicleMasked = vehicle?.vinMasked ?: "未登录",
                platformLabel = vehicle?.platform?.name ?: "-",
                verdict = EagleEyeVerdict.NetworkOrOther,
                verdictDetail = tip,
                roomApplySummary = "未执行（当前为演示或未登录状态）",
                sbxDetailSummary = "未执行",
                eyePermsSummary = "未执行",
                reportText = "=== 西瓜千里眼只读探测报告 v2（已自动脱敏） ===\n状态: $tip",
            )
        }
        val vin = vehicle.vin.trim().uppercase(java.util.Locale.ROOT)
        val session = cherySdk.session
        val sdkJwt = runCatching { CheryCrypto.parseJwtMeta(session.sdkToken) }.getOrNull()
        val appJwt = runCatching { CheryCrypto.parseJwtMeta(session.appAccessToken) }.getOrNull()

        // 阶段一：纯只读上下文探测（0 副作用）
        val (tspUserInfoRes, bindDataRes, bindListRes, sentinelRes, rncRes, permsRes) = coroutineScope {
            val tspUserJob = async { runCatching { cherySdk.getTspUserInfoV2().first } }
            val bindDataJob = async { runCatching { cherySdk.getBindData(vin).first } }
            val bindListJob = async { runCatching { cherySdk.getBindList(vin).first } }
            val sentinelJob = async { runCatching { cherySdk.getSentinelStatus(vin).first } }
            val rncJob = async { runCatching { cherySdk.getRncStatus(vin).first } }
            val permsJob = async { runCatching { cherySdk.getPermissions(vin) } }
            EagleEyeContextBundle(
                tspUserInfo = tspUserJob.await(),
                bindData = bindDataJob.await(),
                bindList = bindListJob.await(),
                sentinelStatus = sentinelJob.await(),
                rncStatus = rncJob.await(),
                permissions = permsJob.await(),
            )
        }

        val candidates = extractEagleEyeIdentityCandidates(
            sdkUserId = session.sdkUserId,
            sdkJwtUserId = sdkJwt?.userId,
            sdkJwtDtspUserId = sdkJwt?.dtspUserId,
            appJwtUserId = appJwt?.userId,
            appJwtDtspUserId = appJwt?.dtspUserId,
            tspUserInfo = tspUserInfoRes.getOrNull(),
            bindData = bindDataRes.getOrNull(),
            bindList = bindListRes.getOrNull(),
        )
        val identityTags = candidates.map { (src, raw) -> "$src(len=${raw.length})" }

        // 阶段二：带参/带头只读对照探测（仅白名单只读路径，遇成功或 429 立即止步）
        val sbxAttempts = mutableListOf<EagleEyeAttemptResult>()
        val roomAttempts = mutableListOf<EagleEyeAttemptResult>()
        var hitRateLimit = false

        val primary = candidates.firstOrNull()
        val secondary = candidates.getOrNull(1)

        if (primary != null) {
            val s1 = runCatching {
                cherySdk.callNtsp("/ast/v1/sbx/box/detail", vin, mapOf("tuserId" to primary.second)).first
            }
            sbxAttempts += EagleEyeAttemptResult("body(tuserId@${primary.first})", s1)
            if (s1.exceptionOrNull() is RateLimitException) hitRateLimit = true

            if (s1.isFailure && !hitRateLimit) {
                val s2 = runCatching {
                    cherySdk.callNtsp(
                        "/ast/v1/sbx/box/detail",
                        vin,
                        mapOf(
                            "tuserId" to primary.second,
                            "tUserId" to primary.second,
                            "TuserID" to primary.second,
                            "userId" to primary.second,
                        ),
                    ).first
                }
                sbxAttempts += EagleEyeAttemptResult("body(multiKey@${primary.first})", s2)
                if (s2.exceptionOrNull() is RateLimitException) hitRateLimit = true

                if (s2.isFailure && !hitRateLimit) {
                    val s3 = runCatching {
                        postNtspReadOnlyWithExtraHeaders(
                            path = "/ast/v1/sbx/box/detail",
                            body = linkedMapOf(
                                "vin" to vin,
                                "tuserId" to primary.second,
                                "userId" to primary.second,
                            ),
                            headerUserId = primary.second,
                            extraHeaders = linkedMapOf(
                                "TuserID" to primary.second,
                                "tuserId" to primary.second,
                                "tUserId" to primary.second,
                            ),
                        )
                    }
                    sbxAttempts += EagleEyeAttemptResult("hdr(TuserID+tuserId@${primary.first})", s3)
                    if (s3.exceptionOrNull() is RateLimitException) hitRateLimit = true

                    if (s3.isFailure && !hitRateLimit && secondary != null) {
                        val s4 = runCatching {
                            postNtspReadOnlyWithExtraHeaders(
                                path = "/ast/v1/sbx/box/detail",
                                body = linkedMapOf(
                                    "vin" to vin,
                                    "tuserId" to secondary.second,
                                    "userId" to secondary.second,
                                ),
                                headerUserId = secondary.second,
                                extraHeaders = linkedMapOf(
                                    "TuserID" to secondary.second,
                                    "tuserId" to secondary.second,
                                    "tUserId" to secondary.second,
                                ),
                            )
                        }
                        sbxAttempts += EagleEyeAttemptResult("altHdr+body(@${secondary.first})", s4)
                        if (s4.exceptionOrNull() is RateLimitException) hitRateLimit = true
                    }
                }
            }

            if (!hitRateLimit) {
                val r1 = runCatching {
                    cherySdk.applyClairvoyanceRoom(
                        vin,
                        mapOf("tuserId" to primary.second, "userId" to primary.second),
                    ).first
                }
                roomAttempts += EagleEyeAttemptResult("body(tuserId+userId@${primary.first})", r1)
                if (r1.exceptionOrNull() is RateLimitException) hitRateLimit = true

                if (r1.isFailure && !hitRateLimit) {
                    val r2 = runCatching {
                        postNtspReadOnlyWithExtraHeaders(
                            path = "/ast/clairvoyance/room/apply",
                            body = linkedMapOf(
                                "vin" to vin,
                                "vinCode" to vin,
                                "tuserId" to primary.second,
                                "userId" to primary.second,
                            ),
                            headerUserId = primary.second,
                            extraHeaders = linkedMapOf(
                                "TuserID" to primary.second,
                                "tuserId" to primary.second,
                                "tUserId" to primary.second,
                            ),
                        )
                    }
                    roomAttempts += EagleEyeAttemptResult("hdr+vinCode(@${primary.first})", r2)
                    if (r2.exceptionOrNull() is RateLimitException) hitRateLimit = true

                    if (r2.isFailure && !hitRateLimit && secondary != null) {
                        val r3 = runCatching {
                            postNtspReadOnlyWithExtraHeaders(
                                path = "/ast/clairvoyance/room/apply",
                                body = linkedMapOf(
                                    "vin" to vin,
                                    "vinCode" to vin,
                                    "tuserId" to secondary.second,
                                    "userId" to secondary.second,
                                ),
                                headerUserId = secondary.second,
                                extraHeaders = linkedMapOf(
                                    "TuserID" to secondary.second,
                                    "tuserId" to secondary.second,
                                    "tUserId" to secondary.second,
                                ),
                            )
                        }
                        roomAttempts += EagleEyeAttemptResult("altHdr+body(@${secondary.first})", r3)
                    }
                }
            }
        } else {
            val s0 = runCatching { cherySdk.getSentinelBoxDetail(vin).first }
            sbxAttempts += EagleEyeAttemptResult("default(noUid)", s0)
            if (s0.exceptionOrNull() !is RateLimitException) {
                val r0 = runCatching { cherySdk.applyClairvoyanceRoom(vin).first }
                roomAttempts += EagleEyeAttemptResult("default(noUid)", r0)
            }
        }

        val report = buildEagleEyeProbeReport(
            vehicleMasked = vehicle.vinMasked,
            platformLabel = "${vehicle.platform}(raw=${vehicle.platformRaw})",
            roomAttempts = roomAttempts,
            sbxAttempts = sbxAttempts,
            permissionsResult = permsRes,
            identityTags = identityTags,
            tspUserInfoResult = tspUserInfoRes,
            bindDataResult = bindDataRes,
            bindListResult = bindListRes,
            sentinelStatusResult = sentinelRes,
            rncStatusResult = rncRes,
        )
        diagnosticLogger.info(
            "EAGLE_EYE_TEST",
            "vin=${vehicle.vinMasked} verdict=${report.verdict.name} ids=$identityTags protocols=${report.detectedProtocols} " +
                "room=${report.roomApplySummary.take(460)} sbx=${report.sbxDetailSummary.take(420)} perms=${report.eyePermsSummary.take(220)}",
        )
        report
    }

    /**
     * 仅限白名单只读路径（/ast/v1/sbx/box/detail 与 /ast/clairvoyance/room/apply）的补充 Header 签名探测。
     * 严禁触碰任何 /asc/ 控车或写入路径；POST 严禁自动重试。
     */
    private fun postNtspReadOnlyWithExtraHeaders(
        path: String,
        body: Map<String, Any?>,
        headerUserId: String,
        extraHeaders: Map<String, String>,
    ): Any? {
        require(path == "/ast/v1/sbx/box/detail" || path == "/ast/clairvoyance/room/apply") {
            "仅允许只读白名单路径: $path"
        }
        val session = cherySdk.session
        if (!session.hasNtspSdk) {
            throw AuthExpiredException("缺少 NTSP sdk_token 或 userId，请重新登录")
        }
        val cfg = cherySdk.config
        val ts = System.currentTimeMillis().toString()
        val nonce = CheryCrypto.randomNonce()
        val sign = CheryCrypto.ntspSign(body, cfg.ntspAppSecret, nonce, ts, cfg.brand)
        val url = "${cfg.ntspBase.trimEnd('/')}$path"
        val jsonBody = StrictJson.compact(body)
        val reqBuilder = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("userId", headerUserId.ifBlank { session.sdkUserId })
            .header("Authorization", session.sdkToken)
            .header("x-App-Id", cfg.brand)
            .header("x-App-Sys", "Android")
            .header("x-App-Sys-Version", "33")
            .header("x-Mobile-Model", "Pixel 5")
            .header("timestamp", ts)
            .header("nonce", nonce)
            .header("sign", sign)
        for ((k, v) in extraHeaders) {
            if (v.isNotBlank()) reqBuilder.header(k, v)
        }
        eagleEyeProbeHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw TransportException("$path HTTP ${resp.code}", resp.code, null)
            }
            val parsed = runCatching { StrictJson.parseObject(raw) }.getOrElse { err ->
                throw TransportException("$path JSON 解析失败: ${err.message}", resp.code, err)
            }
            val code = parsed["code"]?.toString()?.trim().orEmpty()
            val msg = (parsed["message"] ?: parsed["msg"] ?: parsed["description"])?.toString()?.trim().orEmpty()
            return when {
                code in setOf("401", "A00401", "A01001", "A01002", "TOKEN_EXPIRED") ->
                    throw AuthExpiredException("$path 认证失效 ($code): $msg")
                code in setOf("429", "A00429") ->
                    throw RateLimitException("$path 触发限流 ($code): $msg", 30_000L)
                code.isEmpty() || code in setOf("000000", "0", "200") ->
                    parsed["data"] ?: parsed
                else ->
                    throw BusinessRejectedException(code = code, serverMessage = msg, operation = path)
            }
        }
    }

    /**
     * 第三步：仅在第一步确认云端已返回房间后，由用户手动触发单发不重试的唤醒/关闭推流测试。
     * 严守单发不重试安全红线，且开启前强制校验电量 > 25%。
     */
    suspend fun runEagleEyeStreamControl(
        turnOn: Boolean,
        roomId: String?,
        onEvent: (String) -> Unit,
    ): CommandTicket? = withContext(Dispatchers.IO) {
        val snap = _uiState.value
        val vehicle = snap.selectedVehicle
        if (!snap.isLoggedIn || snap.isDemoMode || vehicle == null || vehicle.vin.isBlank()) {
            onEvent("错误：请先登录真实奇瑞账号")
            return@withContext null
        }
        if (turnOn) {
            val soc = snap.vehicleState?.socPercent
            if (soc != null && soc <= 25) {
                onEvent("安全拦截：当前电量 ${soc}%，需大于 25% 才可测试唤醒推流")
                return@withContext null
            }
        }
        val vin = vehicle.vin.trim().uppercase(java.util.Locale.ROOT)
        val params = buildMap<String, Any?> {
            put("state", if (turnOn) "1" else "0")
            if (turnOn && !roomId.isNullOrBlank()) {
                put("roomId", roomId)
            }
        }
        val actionText = if (turnOn) "开启推流 (state=1${if (!roomId.isNullOrBlank()) ", 携带 roomId" else ""})" else "关闭推流 (state=0)"
        onEvent("下发: /asc/v1/vc/eagle/eye · $actionText")
        diagnosticLogger.info("EAGLE_EYE_CTRL", "vin=${vehicle.vinMasked} start turnOn=$turnOn hasRoomId=${!roomId.isNullOrBlank()}")
        var uncertainTicket: CommandTicket? = null
        try {
            cherySdk.controlFlow(
                vin = vin,
                action = ControlAction.Raw("/asc/v1/vc/eagle/eye", params),
            ).collect { ev ->
                val cleanMsg = RuiLogSanitizer.sanitizeStreamText(ev.message)
                val line = "回执[${ev.type}] (${ev.elapsedMs}ms) ${cleanMsg.ifBlank { "-" }}"
                onEvent(line)
                diagnosticLogger.info("EAGLE_EYE_CTRL", "vin=${vehicle.vinMasked} $line")
            }
        } catch (e: CommandUncertainException) {
            uncertainTicket = e.ticket
            val line = "状态不确定（严禁盲目重发，可点「仅查回执」核验）：${RuiLogSanitizer.describeThrowable(e)}"
            onEvent(line)
            diagnosticLogger.warn("EAGLE_EYE_CTRL", "vin=${vehicle.vinMasked} uncertain $line")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val line = "失败：${RuiLogSanitizer.describeThrowable(e)}"
            onEvent(line)
            diagnosticLogger.warn("EAGLE_EYE_CTRL", "vin=${vehicle.vinMasked} failed $line")
        }
        uncertainTicket
    }

    /** 针对千里眼不确定态回执执行单次只读查询（绝不重新发控）。 */
    suspend fun pollEagleEyeReceipt(
        ticket: CommandTicket,
        onEvent: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        onEvent("仅查回执中…")
        try {
            cherySdk.pollReceiptFlow(ticket).collect { ev ->
                val cleanMsg = RuiLogSanitizer.sanitizeStreamText(ev.message)
                val line = "查回执[${ev.type}] (${ev.elapsedMs}ms) ${cleanMsg.ifBlank { "-" }}"
                onEvent(line)
                diagnosticLogger.info("EAGLE_EYE_CTRL", "poll $line")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val line = "查回执失败：${RuiLogSanitizer.describeThrowable(e)}"
            onEvent(line)
            diagnosticLogger.warn("EAGLE_EYE_CTRL", "poll failed $line")
        }
    }
}

enum class EagleEyeVerdict(val label: String) {
    NotSupported("情况 1 · 云端未开通或无权限"),
    MissingParams("情况 2 · 接口已通，缺少参数"),
    Ready("情况 3 · 已拿到房间，支持千里眼"),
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
    val roomApplySummary: String,
    val sbxDetailSummary: String,
    val eyePermsSummary: String,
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

    val contextLines = buildList {
        tspUserInfoResult?.let { add("tspUserInfo: ${summarizeResult(it, includePayload = false).first}") }
        bindDataResult?.let { add("bindData: ${summarizeResult(it, includePayload = false).first}") }
        bindListResult?.let { add("bindList: ${summarizeResult(it, includePayload = false).first}") }
        sentinelStatusResult?.let { add("sentinelStatus: ${summarizeResult(it, includePayload = true, maxChars = 600).first}") }
        rncStatusResult?.let { add("rncStatus: ${summarizeResult(it, includePayload = true, maxChars = 400).first}") }
    }

    val eyePerms = permissionsResult.getOrDefault(emptyList()).filter { node ->
        node.code.contains("eagle", ignoreCase = true) ||
            node.code.contains("clairvoy", ignoreCase = true) ||
            node.text.contains("千里眼") ||
            node.text.contains("影像") ||
            node.text.contains("哨兵")
    }
    val eyePermsSummary = if (permissionsResult.isSuccess) {
        val total = permissionsResult.getOrDefault(emptyList()).size
        val matched = eyePerms.joinToString(", ") {
            "${it.id}:${it.code}:${RuiLogSanitizer.sanitizeText(it.text)}(enabled=${it.enabled})"
        }
        "OK | totalPerms=$total | matched=${eyePerms.size} [$matched]"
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

    fun isMissingParamErr(err: Throwable?): Boolean {
        if (err !is BusinessRejectedException) return false
        val code = err.code.trim().uppercase(java.util.Locale.ROOT)
        val combined = "$code ${err.serverMessage}".lowercase(java.util.Locale.ROOT)
        return code == "400" ||
            code == "A00471" ||
            combined.contains("tuserid") ||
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
            combined.contains("无权") ||
            combined.contains("未开通") ||
            combined.contains("不支持") ||
            combined.contains("no permission")
    }

    val (verdict, detail) = when {
        succeededRoomAttempt != null && (detectedRoomId != null || allProtocols.isNotEmpty() || hasStreamOrRoomField) -> {
            EagleEyeVerdict.Ready to "云端已通过 ${succeededRoomAttempt!!.label} 返回千里眼房间或流地址字段，可在下方谨慎测试第三步推流（请确保电量 > 25%，测完立即关闭）。"
        }
        succeededRoomAttempt != null -> {
            EagleEyeVerdict.Ready to "房间申请接口通过 ${succeededRoomAttempt!!.label} 返回成功，请复制下方脱敏报告核对返回字段。"
        }
        isNoPermErr(lastRoomErr) -> {
            val rej = lastRoomErr as BusinessRejectedException
            EagleEyeVerdict.NotSupported to "云端返回无权限或车型不支持（${rej.code}: ${RuiLogSanitizer.sanitizeText(rej.serverMessage).ifBlank { "无权限" }}），该车未开通千里眼。"
        }
        isMissingParamErr(lastRoomErr) || (succeededSbxAttempt == null && isMissingParamErr(lastSbxErr)) -> {
            val rej = (if (isMissingParamErr(lastRoomErr)) lastRoomErr else lastSbxErr) as BusinessRejectedException
            EagleEyeVerdict.MissingParams to "接口已通但仍缺少或未识别必填参数（${rej.code}: ${RuiLogSanitizer.sanitizeText(rej.serverMessage)}），复制报告发给我即可核对协议。"
        }
        lastRoomErr is BusinessRejectedException -> {
            val sbxNote = if (succeededSbxAttempt != null) {
                "哨兵盒接口已通过 ${succeededSbxAttempt!!.label} 返回数据；"
            } else {
                ""
            }
            EagleEyeVerdict.NetworkOrOther to "${sbxNote}房间申请返回（${lastRoomErr.code}: ${RuiLogSanitizer.sanitizeText(lastRoomErr.serverMessage).ifBlank { "未通过" }}），复制下方脱敏报告即可继续判断。"
        }
        else -> {
            EagleEyeVerdict.NetworkOrOther to "请求未成功（${lastRoomErr?.javaClass?.simpleName ?: "未知错误"}），请检查网络或复制下方脱敏报告排查。"
        }
    }

    val reportText = buildString {
        appendLine("=== 西瓜千里眼只读探测报告 v2（已自动脱敏） ===")
        appendLine("车辆: $vehicleMasked | 平台: $platformLabel")
        appendLine("结论: ${verdict.label}")
        if (identityTags.isNotEmpty()) {
            appendLine("候选身份(仅来源与长度): ${identityTags.joinToString(", ")}")
        }
        appendLine("协议头: ${if (allProtocols.isEmpty()) "(none)" else allProtocols.joinToString(", ")}")
        appendLine("roomId: ${if (detectedRoomId != null) "[PRESENT len=${detectedRoomId.length}]" else "(none)"}")
        if (contextLines.isNotEmpty()) {
            appendLine("0) 身份与绑车只读上下文:")
            contextLines.forEach { appendLine("   - $it") }
        }
        appendLine("1) roomApply (/ast/clairvoyance/room/apply):")
        appendLine("   $roomSummary")
        appendLine("2) sbxDetail (/ast/v1/sbx/box/detail):")
        appendLine("   $boxSummary")
        appendLine("3) eyePerms (权限树筛选):")
        appendLine("   $eyePermsSummary")
    }.trimEnd()

    return EagleEyeProbeReport(
        vehicleMasked = vehicleMasked,
        platformLabel = platformLabel,
        verdict = verdict,
        verdictDetail = detail,
        roomId = detectedRoomId,
        detectedProtocols = allProtocols.toList(),
        roomApplySummary = roomSummary,
        sbxDetailSummary = boxSummary,
        eyePermsSummary = eyePermsSummary,
        reportText = reportText,
    )
}

private const val OFFICIAL_TSP_ALL_TYPE_CODES =
    "1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,181,182,201,202,996,997,999"
private const val OFFICIAL_TSP_SENTINEL_TYPE_CODES = "14,15,996,997"

private data class NotifyFetchBundle(
    val tsp: Result<List<RuiNotificationItem>>,
    val inbox: Result<List<RuiNotificationItem>>,
    val op: Result<Any?>?,
    val tspUnread: Result<Any?>,
    val inboxUnread: Result<Any?>,
)

/**
 * 将逻辑控车指令映射到当前平台云端真实协议参数（严格对齐奇瑞官方 NTSP/DTSP 反编译定义）：
 * - 三代 NTSP_V3 哨兵模式：官方 `/asc/v1/vc/sentinel/mode` 要求 `controlType` 为 JSON 整数 `1`/`0`（SDK 默认发送字符串 `"1"`/`"0"`）；
 * - 二代 LEGACY_TSP_V2 哨兵模式：官方 `/vehicleRemoteControl/vehicleCommand/sentinelSwitch` 字段名为 `switchState`（SDK 默认误发 `sentinelSwitch`）；
 * - 二代 LEGACY_TSP_V2 方向盘加热：官方 `/vehicleRemoteControl/vehicleCommand/steeringWheelHeat` 字段名为 `switchState`（SDK 默认误发 `steeringWheelHeat`）；
 * - 二代 LEGACY_TSP_V2 关窗：实测 `windowState="0"` 与同协议其他开关一致（SDK 默认 `"2"` 必被拒码 `[1] 1`）。
 */
internal fun resolveWireControlAction(
    platform: PlatformKind,
    action: ControlAction,
): ControlAction = when {
    platform == PlatformKind.NTSP_V3 && action is ControlAction.SentinelMode -> {
        ControlAction.Raw(
            kindOrPath = "/asc/v1/vc/sentinel/mode",
            params = mapOf("controlType" to if (action.turnOn) 1 else 0),
        )
    }
    platform == PlatformKind.LEGACY_TSP_V2 && action is ControlAction.SentinelMode -> {
        ControlAction.Raw(
            kindOrPath = "sentinelSwitch",
            params = mapOf("switchState" to if (action.turnOn) 1 else 0),
        )
    }
    platform == PlatformKind.LEGACY_TSP_V2 && action is ControlAction.SteeringWheelHeat -> {
        ControlAction.Raw(
            kindOrPath = "steeringWheelHeat",
            params = mapOf("switchState" to if (action.turnOn) 1 else 0),
        )
    }
    platform == PlatformKind.LEGACY_TSP_V2 && action === ControlAction.WindowClose -> {
        ControlAction.Raw(
            kindOrPath = "windowState",
            params = mapOf("windowState" to "0"),
        )
    }
    else -> action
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
            is ControlAction.Climate -> "二代平台空调协议参数待适配，暂无法远程开启"
            is ControlAction.EngineStart, ControlAction.EngineStop -> "二代平台远程启停协议参数待适配，暂无法执行"
            ControlAction.TailgateOpen, ControlAction.TailgateClose -> "二代平台尾门协议参数待适配，暂无法执行"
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
        return "二代平台空调协议参数待适配，暂无法远程开启"
    }
    if (trimmed.contains("/vehicleCommand/engineState") && trimmed.contains("请求参数格式不正确")) {
        return "二代平台远程启停协议参数待适配，暂无法执行"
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
