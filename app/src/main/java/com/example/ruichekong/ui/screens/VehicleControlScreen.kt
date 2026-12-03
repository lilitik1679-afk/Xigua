package com.example.ruichekong.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.chery.sdk.CacheMode
import com.chery.sdk.ControlAction
import com.chery.sdk.ControlEventType
import com.chery.sdk.PlatformKind
import com.chery.sdk.VehicleState
import com.example.ruichekong.data.CarHeroDisplayMode
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CarPaintStyle
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.RangeStandard
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.VehicleControlCapabilities
import com.example.ruichekong.data.isRemoteControlSupported
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.effectiveTyreBar
import com.example.ruichekong.data.formatRelativeSyncTime
import com.example.ruichekong.data.isAllTyres255Sentinel
import com.example.ruichekong.data.preferredEvRangeKm
import com.example.ruichekong.data.primaryRangeKm
import com.example.ruichekong.data.resolveCarModelPreset
import com.example.ruichekong.data.resolveVehicleDisplayName
import com.example.ruichekong.data.resolvedEvRangeStandard
import com.example.ruichekong.data.summarizeWindowsState
import com.example.ruichekong.ui.components.CarAppearancePickerDialog
import com.example.ruichekong.ui.components.RuiHeroCornerMapOverlay
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.RuiPageTitle
import com.example.ruichekong.ui.components.expressive.RuiSegmentedActionRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.expressive.ruiTactileBorderBrush
import com.example.ruichekong.ui.components.expressive.ruiTactileSurfaceBrush
import com.example.ruichekong.ui.components.formatCarAppearanceTrailing
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.components.heroDrawableRes
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.components.rememberCachedCarBitmap
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.LocalReducedMotion
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.ui.theme.RuiSpacing
import com.example.ruichekong.ui.theme.RuiStroke
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private data class PendingHighRiskAction(
    val action: ControlAction,
    val label: String,
    val description: String,
)

private enum class HeroMotionKind {
    FullArrival,
    TabReturn,
}

private val DriveInDecelerateEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * 瑞行车控首页。
 * - 车名下方的状态行展示锁车或充电状态、车内温度和同步时间，控车期间优先显示回执。
 * - 车图靠右，车名下方留白，右上角显示停车地图。冷启与切页返回时车辆减速入场。
 * - 车图下方依次展示两行控车操作（含方向盘加热、哨兵模式）、续航双卡与车窗胎压摘要。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VehicleControlScreen(
    uiState: RuiUiState,
    repository: VehicleRepository?,
    bottomClearance: Dp,
    isTabActive: Boolean = true,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    resetSignal: Int = 0,
) {
    val view = LocalView.current
    val pullRefreshState = rememberPullToRefreshState()
    val state = uiState.vehicleState
    val vehicle = uiState.selectedVehicle
    val powertrain = uiState.powertrain
    val scheme = MaterialTheme.colorScheme
    val confirmHighRiskActions = uiState.settings.confirmHighRiskActions
    val doorLocked = state?.doorLocked
    val trunkOpen = state?.doorsOpen?.get("trunk") == true
    val showRefresh = isTabActive && uiState.isRefreshing

    var showVehicleDialog by remember { mutableStateOf(false) }
    var showCarAppearanceDialog by remember { mutableStateOf(false) }
    var showWindowDialog by remember { mutableStateOf(false) }
    var showClimateDialog by remember { mutableStateOf(false) }
    var lastDrivenHeroKey by rememberSaveable { mutableStateOf("") }
    var pendingConfirm by remember { mutableStateOf<PendingHighRiskAction?>(null) }

    LaunchedEffect(resetSignal) {
        if (resetSignal > 0) {
            showVehicleDialog = false
            showCarAppearanceDialog = false
            showWindowDialog = false
            showClimateDialog = false
            pendingConfirm = null
        }
    }

    val carModel = remember(vehicle, uiState.settings.customVehicleNames, uiState.settings.carModelOverrides) {
        resolveCarModelPreset(
            vehicle = vehicle,
            customNames = uiState.settings.customVehicleNames,
            modelOverrides = uiState.settings.carModelOverrides,
        )
    }
    val autoMatchedModel = remember(vehicle, uiState.settings.customVehicleNames) {
        resolveCarModelPreset(
            vehicle = vehicle,
            customNames = uiState.settings.customVehicleNames,
            modelOverrides = emptyMap(),
        )
    }

    // 触觉闭环 + 执行结果短暂停留于标题状态行后自动复原（零弹窗打扰）
    val progress = uiState.controlProgress
    LaunchedEffect(progress) {
        when {
            progress.uncertain -> RuiHaptics.reject(view)
            progress.phase == ControlEventType.ACCEPTED -> RuiHaptics.confirm(view)
            progress.phase == ControlEventType.SUCCESS -> {
                RuiHaptics.confirm(view)
                delay(2400L)
                repository?.dismissControlBanner(progress)
            }
            progress.phase == ControlEventType.STATE_SYNCED -> {
                RuiHaptics.confirm(view)
                delay(2200L)
                repository?.dismissControlBanner(progress)
            }
            progress.phase == ControlEventType.FAILED -> {
                RuiHaptics.reject(view)
                delay(4200L)
                repository?.dismissControlBanner(progress)
            }
            else -> Unit
        }
    }

    LaunchedEffect(uiState.bannerMessage) {
        if (!uiState.bannerMessage.isNullOrBlank()) {
            delay(4200L)
            repository?.clearBannerError(uiState.bannerMessage)
        }
    }

    fun dispatchControl(
        action: ControlAction,
        label: String,
        highRisk: Boolean = false,
        confirmMessage: String = "",
        toggleHaptic: Boolean? = null,
    ) {
        if (repository == null) return
        if (highRisk && confirmHighRiskActions) {
            RuiHaptics.click(view)
            pendingConfirm = PendingHighRiskAction(
                action = action,
                label = label,
                description = confirmMessage.ifBlank { "确认向车辆发送「$label」指令？" },
            )
        } else {
            if (toggleHaptic != null) {
                RuiHaptics.toggle(view, toggleHaptic)
            } else {
                RuiHaptics.click(view)
            }
            repository.executeControl(action, label)
        }
    }

    fun triggerLockToggle() {
        if (doorLocked == true) {
            dispatchControl(
                action = ControlAction.Unlock,
                label = "解锁车门",
                highRisk = true,
                confirmMessage = "解锁后车门将处于未落锁状态，请确认车辆周围安全。",
                toggleHaptic = false,
            )
        } else {
            dispatchControl(
                action = ControlAction.Lock,
                label = "锁闭车门",
                toggleHaptic = true,
            )
        }
    }

    val customNames = uiState.settings.customVehicleNames
    val modelName = remember(vehicle, customNames, uiState.isDemoMode) {
        resolveVehicleDisplayName(
            vehicle = vehicle,
            customNames = customNames,
            fallback = if (uiState.isDemoMode) "风云 A9L" else "奇瑞车辆",
        )
    }
    val syncLabel = state?.let { formatRelativeSyncTime(it.fetchedAtMs) } ?: "未同步"

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.surface),
    ) {
        PullToRefreshBox(
            isRefreshing = showRefresh,
            onRefresh = {
                RuiHaptics.click(view)
                repository?.refreshState(CacheMode.LIVE)
            },
            state = pullRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullRefreshState,
                    isRefreshing = showRefresh,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding(),
                )
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomClearance),
            ) {
                // 1. 展厅包含车型、车内温度、停车地图与实车图。
                item(key = "heroStage") {
                    val heroAnimKey = "${vehicle?.vinKey ?: "demo"}|${carModel.id}|${uiState.settings.carPaint.name}|${uiState.settings.carHeroDisplayMode.name}"
                    StudioHeroStage(
                        modelName = modelName,
                        heroAnimKey = heroAnimKey,
                        alreadyDriven = lastDrivenHeroKey == heroAnimKey,
                        onMarkDriven = { lastDrivenHeroKey = it },
                        isTabActive = isTabActive,
                        carModel = carModel,
                        carPaint = uiState.settings.carPaint,
                        displayMode = uiState.settings.carHeroDisplayMode,
                        state = state,
                        uiState = uiState,
                        syncLabel = syncLabel,
                        canSwitchVehicle = uiState.vehicles.size > 1,
                        onOpenVehiclePicker = {
                            RuiHaptics.click(view)
                            showVehicleDialog = true
                        },
                        onPollReceipt = { ticket ->
                            RuiHaptics.click(view)
                            repository?.pollUncertainReceipt(ticket)
                        },
                        onDismissNotice = {
                            repository?.dismissControlBanner(uiState.controlProgress)
                            repository?.clearBannerError(uiState.bannerMessage)
                        },
                    )
                }

                // 2. 按当前车辆真实硬件能力动态展示控车操作（无对应硬件自动隐藏，仅查看车型不展示死按钮）
                val controlCaps = uiState.controlCapabilities
                if (uiState.canRemoteControl) {
                    item(key = "symmetricalDock") {
                        SymmetricalFourTileDock(
                            capabilities = controlCaps,
                            enabled = !uiState.controlProgress.inProgress,
                            activeLabel = if (isTabActive && uiState.controlProgress.inProgress) {
                                uiState.controlProgress.actionLabel
                            } else "",
                            doorLocked = doorLocked,
                            isAcOn = state?.acOn == true,
                            acTargetTempC = state?.acTargetTempC,
                            isTrunkOpen = trunkOpen,
                            isEngineRunning = state?.engineRunning == true,
                            isSteeringHeatOn = state?.steeringHeatOn == true,
                            isSentinelOn = state?.sentinelMode == true,
                            onToggleLock = ::triggerLockToggle,
                            onOpenClimateMenu = {
                                RuiHaptics.click(view)
                                showClimateDialog = true
                            },
                            onToggleTailgate = {
                                if (trunkOpen) {
                                    dispatchControl(
                                        action = ControlAction.TailgateClose,
                                        label = "关闭尾门",
                                        toggleHaptic = false,
                                    )
                                } else {
                                    dispatchControl(
                                        action = ControlAction.TailgateOpen,
                                        label = "开启尾门",
                                        highRisk = true,
                                        confirmMessage = "请确认车尾空间充足且无障碍物，确认开启电动尾门？",
                                        toggleHaptic = true,
                                    )
                                }
                            },
                            onFindCar = {
                                dispatchControl(
                                    action = ControlAction.FindCar(),
                                    label = "寻车闪灯鸣笛",
                                )
                            },
                            onToggleEngine = {
                                val running = state?.engineRunning == true
                                if (running) {
                                    dispatchControl(
                                        action = ControlAction.EngineStop,
                                        label = "远程熄火",
                                        toggleHaptic = false,
                                    )
                                } else {
                                    dispatchControl(
                                        action = ControlAction.EngineStart(minutes = 10),
                                        label = "远程启动",
                                        highRisk = true,
                                        confirmMessage = "请确认车辆停放于通风良好处且位于 P 挡，确认远程启动发动机？",
                                        toggleHaptic = true,
                                    )
                                }
                            },
                            onToggleSteeringHeat = {
                                val turnOn = state?.steeringHeatOn != true
                                dispatchControl(
                                    action = ControlAction.SteeringWheelHeat(turnOn = turnOn),
                                    label = if (turnOn) "开启方向盘加热" else "关闭方向盘加热",
                                    toggleHaptic = turnOn,
                                )
                            },
                            onToggleSentinel = {
                                val turnOn = state?.sentinelMode != true
                                dispatchControl(
                                    action = ControlAction.SentinelMode(turnOn = turnOn),
                                    label = if (turnOn) "开启哨兵模式" else "关闭哨兵模式",
                                    toggleHaptic = turnOn,
                                )
                            },
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                    }
                } else if (!uiState.isDemoMode && vehicle != null) {
                    item(key = "readOnlyNotice") {
                        val readOnlyText = when (vehicle.platform) {
                            PlatformKind.ZHIYUN_V0300 -> "智云通道仅支持查车况；二代雄狮车型在「我的」改用奇瑞账号登录可开启远控"
                            PlatformKind.LEGACY_TSP_V2 -> "当前二代平台车辆暂未开通远程控车权限"
                            else -> "当前车型仅支持查看车况，不支持远程控车"
                        }
                        Text(
                            text = readOnlyText,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }

                // 3. 插混/纯电/燃油自适应双核心大数卡（燃油车零电池字样，纯电车零油箱字样）
                item(key = "bentoRangeCards") {
                    Column {
                        Spacer(modifier = Modifier.height(RuiSpacing.md))
                        DualTelemetryBentoRow(
                            powertrain = powertrain,
                            state = state,
                            rangeStandard = uiState.settings.rangeStandard,
                            onCycleRangeStandard = {
                                RuiHaptics.tick(view)
                                val all = RangeStandard.entries
                                val next = all[(all.indexOf(uiState.settings.rangeStandard) + 1) % all.size]
                                repository?.updateSettings { it.copy(rangeStandard = next) }
                            },
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                    }
                }

                // 4. 按实车硬件动态展示车窗与胎压单行摘要条（无对应硬件自动隐藏对应半区或整条）
                if (state != null) {
                    val hasWindowTelemetry = state.windowsState.values.any {
                        it.lowercase(Locale.ROOT) in setOf("open", "vent", "closed")
                    }
                    val showWindowsSection = (uiState.canRemoteControl && controlCaps.windows) || hasWindowTelemetry
                    val showTyresSection = controlCaps.tyres
                    if (showWindowsSection || showTyresSection) {
                        item(key = "compactMetaBar") {
                            Column {
                                Spacer(modifier = Modifier.height(RuiSpacing.xs))
                                CompactCockpitSummaryBar(
                                    state = state,
                                    showWindows = showWindowsSection,
                                    canControlWindows = uiState.canRemoteControl && controlCaps.windows,
                                    showTyres = showTyresSection,
                                    onOpenWindows = {
                                        RuiHaptics.click(view)
                                        showWindowDialog = true
                                    },
                                    modifier = Modifier.padding(horizontal = 18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Liquid Glass 同窗口弹窗（仅弹窗本体用液态玻璃，内部按钮全为原生 M3E）
    // ------------------------------------------------------------------

    if (showVehicleDialog) {
        val displayModeOptions = remember { CarHeroDisplayMode.entries.map { it.label } }
        RuiLiquidDialog(
            onDismissRequest = { showVehicleDialog = false },
            title = "车辆设置",
            dismissText = "关闭",
            onDismissAction = { showVehicleDialog = false },
        ) {
            if (uiState.vehicles.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    uiState.vehicles.forEachIndexed { idx, item ->
                        val isCurrent = item.vinKey == vehicle?.vinKey
                        val conciseName = resolveVehicleDisplayName(
                            vehicle = item,
                            customNames = uiState.settings.customVehicleNames,
                            fallback = item.vinMasked,
                        )
                        RuiSegmentedActionRow(
                            title = conciseName,
                            summary = "${item.vinMasked} · ${if (item.isRemoteControlSupported) "支持控车" else "仅查看"}",
                            trailingText = if (isCurrent) "当前" else null,
                            selected = isCurrent,
                            index = idx,
                            count = uiState.vehicles.size,
                            onClick = {
                                repository?.selectVehicle(item)
                                showVehicleDialog = false
                            },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            Text(
                text = "车型外观",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            RuiSegmentedActionRow(
                title = formatCarAppearanceTrailing(carModel, uiState.settings.carPaint),
                summary = "奇瑞官网 28 款官方实车图 · 同步桌面小组件",
                trailingText = "更换",
                selected = false,
                index = 0,
                count = 1,
                onClick = {
                    showVehicleDialog = false
                    showCarAppearanceDialog = true
                },
            )
            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "首页车图",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            RuiConnectedSelectorRow(
                options = displayModeOptions,
                selectedIndex = CarHeroDisplayMode.entries.indexOf(uiState.settings.carHeroDisplayMode).coerceAtLeast(0),
                onSelect = { idx ->
                    repository?.updateSettings {
                        it.copy(carHeroDisplayMode = CarHeroDisplayMode.entries[idx])
                    }
                },
            )
        }
    }

    if (showCarAppearanceDialog && vehicle != null) {
        val vehicleKey = vehicle.vinKey
        val isOverridden = uiState.settings.carModelOverrides.containsKey(vehicleKey)
        CarAppearancePickerDialog(
            selectedModel = carModel,
            autoMatchedModel = autoMatchedModel,
            isManuallyOverridden = isOverridden,
            selectedPaint = uiState.settings.carPaint,
            onSelectModel = { preset ->
                repository?.updateSettings { cur ->
                    val next = cur.carModelOverrides.toMutableMap()
                    if (preset == autoMatchedModel) {
                        next.remove(vehicleKey)
                    } else {
                        next[vehicleKey] = preset
                    }
                    cur.copy(carModelOverrides = next.toMap())
                }
            },
            onResetToAuto = {
                repository?.updateSettings { cur ->
                    cur.copy(carModelOverrides = cur.carModelOverrides - vehicleKey)
                }
            },
            onSelectPaint = { paint ->
                repository?.updateSettings { cur -> cur.copy(carPaint = paint) }
            },
            onDismiss = { showCarAppearanceDialog = false },
        )
    }

    if (showWindowDialog) {
        RuiLiquidDialog(
            onDismissRequest = { showWindowDialog = false },
            title = "车窗控制",
            dismissText = "取消",
            onDismissAction = { showWindowDialog = false },
        ) {
            Button(
                onClick = {
                    showWindowDialog = false
                    dispatchControl(ControlAction.WindowClose, "一键关窗")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                enabled = uiState.canRemoteControl,
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text("一键全关车窗", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            if (uiState.controlCapabilities.windowVent) {
                FilledTonalButton(
                    onClick = {
                        showWindowDialog = false
                        dispatchControl(ControlAction.WindowVent, "车窗透气")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    enabled = uiState.canRemoteControl,
                    shapes = ButtonDefaults.shapes(),
                    elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) {
                    Text("微降留缝透气", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
            FilledTonalButton(
                onClick = {
                    showWindowDialog = false
                    dispatchControl(
                        action = ControlAction.WindowOpen,
                        label = "一键降窗",
                        highRisk = true,
                        confirmMessage = "降下全部车窗存在进雨或财物安全风险，确认执行？",
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                enabled = uiState.canRemoteControl,
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text("一键降下车窗", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }

    pendingConfirm?.let { pending ->
        RuiLiquidDialog(
            onDismissRequest = { pendingConfirm = null },
            title = "安全确认 · ${pending.label}",
            message = pending.description,
            confirmText = "确认执行",
            onConfirm = {
                val target = pending
                pendingConfirm = null
                repository?.executeControl(target.action, target.label)
            },
            dismissText = "取消",
            onDismissAction = { pendingConfirm = null },
        )
    }

    RemoteClimateMenuDialog(
        visible = { isTabActive && showClimateDialog },
        isAcOn = state?.acOn == true,
        targetTempC = state?.acTargetTempC,
        frontDefrostOn = state?.frontDefrostOn,
        supportsFrontDefrost = uiState.controlCapabilities.frontDefrost,
        cabinTempC = state?.cabinTempC,
        canRemoteControl = uiState.canRemoteControl && !uiState.controlProgress.inProgress,
        onDismiss = { showClimateDialog = false },
        onSubmitClimate = { turnOn, tempC, minutes, frontDefrost ->
            showClimateDialog = false
            dispatchControl(
                action = ControlAction.Climate(
                    turnOn = turnOn,
                    temperatureC = tempC,
                    minutes = minutes,
                    frontDefrosting = frontDefrost,
                ),
                label = if (turnOn) "开启空调 ${String.format(Locale.US, "%.1f", tempC)}°C" else "关闭空调",
                toggleHaptic = turnOn,
            )
        },
    )
}

/**
 * 极简远程空调菜单弹窗（复用同窗口液态玻璃弹窗 + 全原生 M3E 交互按钮，零座椅冗余项）：
 * - 支持轻点 0.5° 微调与按住连续调温、10/15/30 分钟定时及联动前挡除霜
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RemoteClimateMenuDialog(
    visible: () -> Boolean,
    isAcOn: Boolean,
    targetTempC: Double?,
    frontDefrostOn: Boolean?,
    supportsFrontDefrost: Boolean,
    cabinTempC: Double?,
    canRemoteControl: Boolean,
    onDismiss: () -> Unit,
    onSubmitClimate: (turnOn: Boolean, tempC: Double, minutes: Int, frontDefrost: Boolean) -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val subtitle = remember(cabinTempC, isAcOn) {
        buildString {
            cabinTempC?.let { append("车内 ${String.format(Locale.US, "%.1f", it)}°C · ") }
            append(if (isAcOn) "当前运行中" else "当前已关闭")
        }
    }

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "远程空调",
        message = subtitle,
        dismissText = "取消",
        onDismissAction = onDismiss,
        visible = visible,
    ) {
        val syncedTemp = (targetTempC ?: 24.0).coerceIn(16.0, 32.0)
        val syncedDefrost = supportsFrontDefrost && frontDefrostOn == true
        var targetTemp by remember(targetTempC) { mutableDoubleStateOf(syncedTemp) }
        var durationIdx by remember { mutableIntStateOf(1) }
        var frontDefrost by remember(frontDefrostOn, supportsFrontDefrost) { mutableStateOf(syncedDefrost) }
        val durationOptions = remember { listOf(10, 15, 30) }
        val durationLabels = remember { listOf("10 分钟", "15 分钟", "30 分钟") }
        val modeLabels = remember { listOf("常规空调", "同步前除霜") }
        val hasPendingChange = isAcOn && (abs(targetTemp - syncedTemp) >= 0.25 || frontDefrost != syncedDefrost)

        // 1. 大字等宽温度步进（支持轻点 0.5° 与按住连调）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        ) {
            DialogTempStepButton(
                icon = RuiIcons.Minus,
                contentDescription = "降低温度",
                enabled = targetTemp > 16.0,
                onStep = {
                    val next = (targetTemp - 0.5).coerceIn(16.0, 32.0)
                    if (next != targetTemp) {
                        RuiHaptics.tick(view)
                        targetTemp = next
                        true
                    } else {
                        false
                    }
                },
            )
            Text(
                text = "${String.format(Locale.US, "%.1f", targetTemp)}°C",
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 34.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-1.0).sp,
                    fontFeatureSettings = "tnum",
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            DialogTempStepButton(
                icon = RuiIcons.Plus,
                contentDescription = "升高温度",
                enabled = targetTemp < 32.0,
                onStep = {
                    val next = (targetTemp + 0.5).coerceIn(16.0, 32.0)
                    if (next != targetTemp) {
                        RuiHaptics.tick(view)
                        targetTemp = next
                        true
                    } else {
                        false
                    }
                },
            )
        }

        // 2. 运行时长与除霜模式
        RuiConnectedSelectorRow(
            options = durationLabels,
            selectedIndex = durationIdx,
            onSelect = { idx ->
                RuiHaptics.tick(view)
                durationIdx = idx
            },
        )
        if (supportsFrontDefrost) {
            RuiConnectedSelectorRow(
                options = modeLabels,
                selectedIndex = if (frontDefrost) 1 else 0,
                onSelect = { idx ->
                    RuiHaptics.tick(view)
                    frontDefrost = idx == 1
                },
            )
        }

        // 3. 原生 M3E 主操作按钮
        if (!isAcOn) {
            Button(
                onClick = {
                    onSubmitClimate(true, targetTemp, durationOptions[durationIdx], frontDefrost)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                enabled = canRemoteControl,
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text(
                    text = "开启空调 · ${String.format(Locale.US, "%.1f", targetTemp)}°C",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        } else if (hasPendingChange) {
            Button(
                onClick = {
                    onSubmitClimate(true, targetTemp, durationOptions[durationIdx], frontDefrost)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                enabled = canRemoteControl,
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text(
                    text = "应用 ${String.format(Locale.US, "%.1f", targetTemp)}°C",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            FilledTonalButton(
                onClick = {
                    onSubmitClimate(false, targetTemp, durationOptions[durationIdx], false)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                enabled = canRemoteControl,
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text("关闭空调", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            }
        } else {
            Button(
                onClick = {
                    onSubmitClimate(false, targetTemp, durationOptions[durationIdx], false)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                enabled = canRemoteControl,
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text("关闭空调", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun DialogTempStepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onStep: () -> Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val latestOnStep by rememberUpdatedState(onStep)

    Box(
        modifier = Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.40f)
            .ruiPressScale(interaction, pressedScale = 0.88f, enabled = enabled)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.42f), CircleShape)
            .indication(interaction, ripple(bounded = true))
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
                if (enabled) onClick { latestOnStep() } else disabled()
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interaction.tryEmit(press)
                        var released = false
                        try {
                            val steppedFirst = latestOnStep()
                            coroutineScope {
                                val repeatJob = if (steppedFirst) {
                                    launch {
                                        delay(340L)
                                        while (latestOnStep()) delay(95L)
                                    }
                                } else null
                                try {
                                    released = tryAwaitRelease()
                                } finally {
                                    repeatJob?.cancel()
                                }
                            }
                        } finally {
                            interaction.tryEmit(
                                if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                            )
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = scheme.onSurface,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 轻点车型可切换车辆或展厅设置，轻点右上停车地图可导航找车。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StudioHeroStage(
    modelName: String,
    heroAnimKey: String,
    alreadyDriven: Boolean,
    onMarkDriven: (String) -> Unit,
    isTabActive: Boolean,
    carModel: CarModelPreset,
    carPaint: CarPaintStyle,
    displayMode: CarHeroDisplayMode,
    state: VehicleState?,
    uiState: RuiUiState,
    syncLabel: String,
    canSwitchVehicle: Boolean,
    onOpenVehiclePicker: () -> Unit,
    onPollReceipt: (com.chery.sdk.CommandTicket) -> Unit,
    onDismissNotice: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val reducedMotion = LocalReducedMotion.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val stageHeight = (screenWidthDp * 0.57f).dp.coerceIn(186.dp, 258.dp)
    // 右上角地图画幅扩大 30%（0.68 -> 0.88），配合左/底五次平滑羽化与左下柔角融入展厅背景
    val cornerMapWidth = (screenWidthDp * 0.88f).dp.coerceAtMost(484.dp)
    val showLocationMap = uiState.settings.includeLocation
    val mapLat = if (showLocationMap) state?.gcj02Lat ?: state?.wgs84Lat else null
    val mapLon = if (showLocationMap) state?.gcj02Lon ?: state?.wgs84Lon else null
    val hasMapCoords = mapLat != null && mapLon != null

    val titleInteraction = remember { MutableInteractionSource() }
    val carTapInteraction = remember { MutableInteractionSource() }
    val mapTapInteraction = remember { MutableInteractionSource() }

    val progress = uiState.controlProgress
    val isCharging = uiState.powertrain != PowertrainType.ICE && state?.isCharging == true
    val hasFeedback = progress.isVisible || !uiState.bannerMessage.isNullOrBlank() || uiState.rateLimitRemainingSec > 0L
    val isAlertFeedback = progress.uncertain ||
        progress.phase == ControlEventType.FAILED ||
        uiState.rateLimitRemainingSec > 0L ||
        !uiState.bannerMessage.isNullOrBlank()
    val isSuccessFeedback = !isAlertFeedback && (
        progress.phase == ControlEventType.SUCCESS ||
            progress.phase == ControlEventType.STATE_SYNCED
        )

    val statusDotColor = when {
        hasFeedback && isAlertFeedback -> scheme.error
        hasFeedback && isSuccessFeedback -> scheme.tertiary
        hasFeedback -> scheme.onSurface
        isCharging -> scheme.tertiary
        state?.doorLocked == false -> scheme.error
        else -> scheme.onSurfaceVariant
    }

    val subStatusText = when {
        progress.isVisible -> progress.message.ifBlank { progress.actionLabel }
        uiState.rateLimitRemainingSec > 0L -> "操作过于频繁，请在 ${uiState.rateLimitRemainingSec} 秒后再试"
        !uiState.bannerMessage.isNullOrBlank() -> uiState.bannerMessage
        else -> buildString {
            if (isCharging) {
                append(if (state.dcGunConnected) "直流快充中" else "充电中")
            } else if (state?.engineRunning == true) {
                append("发动机运行中")
            } else {
                append(when (state?.doorLocked) {
                    true -> "已上锁"
                    false -> "未上锁"
                    null -> "车锁状态未知"
                })
            }
            state?.cabinTempC?.takeIf { it.isFinite() && it in -35.0..75.0 }?.let { temperature ->
                val degrees = String.format(Locale.US, "%.1f", temperature).removeSuffix(".0")
                append(" · 车内 $degrees°C")
            }
            append(" · $syncLabel")
        }
    }

    val carDrawableRes = carModel.heroDrawableRes(carPaint)
    val heroBitmap by rememberCachedCarBitmap(carDrawableRes)
    val bitmapReady = heroBitmap != null

    val useDriveInMotion = displayMode == CarHeroDisplayMode.DriveInMotion && !reducedMotion
    var motionKind by remember { mutableStateOf(HeroMotionKind.FullArrival) }
    val motionProgress = remember { Animatable(if (useDriveInMotion && !alreadyDriven) 0f else 1f) }
    var tabReturnPending by remember { mutableStateOf(false) }
    var replaySeq by remember(heroAnimKey) { mutableIntStateOf(0) }
    var lastReplay by remember(heroAnimKey) { mutableIntStateOf(0) }

    // 图片就绪即开始入场，离开首页时取消本次动画。
    LaunchedEffect(isTabActive, uiState.isInitialized, heroAnimKey, useDriveInMotion, bitmapReady, replaySeq) {
        if (!useDriveInMotion) {
            tabReturnPending = false
            motionProgress.snapTo(1f)
            return@LaunchedEffect
        }
        if (!isTabActive) {
            tabReturnPending = true
            lastReplay = replaySeq
            motionKind = HeroMotionKind.TabReturn
            motionProgress.snapTo(0f)
            return@LaunchedEffect
        }
        if (!uiState.isInitialized || !bitmapReady) return@LaunchedEffect
        val replay = replaySeq != lastReplay
        val fullArrival = replay || !alreadyDriven
        if (!fullArrival && !tabReturnPending) {
            motionProgress.snapTo(1f)
            return@LaunchedEffect
        }
        lastReplay = replaySeq
        tabReturnPending = false
        motionKind = if (fullArrival) HeroMotionKind.FullArrival else HeroMotionKind.TabReturn
        if (!alreadyDriven) onMarkDriven(heroAnimKey)
        motionProgress.snapTo(0f)
        motionProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = if (fullArrival) 720 else 520, easing = DriveInDecelerateEasing),
        )
    }

    val surfaceColor = scheme.surface
    val onSurfaceColor = scheme.onSurface

    Box(modifier = Modifier.fillMaxWidth()) {
        // 右上地图快照按原始 4:3 比例显示。
        if (hasMapCoords) {
            RuiHeroCornerMapOverlay(
                lat = mapLat,
                lon = mapLon,
                isDemoMode = uiState.isDemoMode,
                mapStyle = uiState.settings.homeMapStyle,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .width(cornerMapWidth)
                    .aspectRatio(4f / 3f)
                    .alpha(if (isDark) 0.88f else 0.96f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding(),
        ) {
            // 顶栏：纯净左上精简型号 + 行内状态与无弹窗控车回执
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier
                        .ruiPressScale(titleInteraction, pressedScale = 0.98f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            interactionSource = titleInteraction,
                            indication = ripple(),
                            role = Role.Button,
                            onClick = onOpenVehiclePicker,
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    RuiPageTitle(modelName)
                    Icon(
                        imageVector = RuiIcons.ChevronDown,
                        contentDescription = if (canSwitchVehicle) "切换车辆或设置车图" else "设置车图",
                        tint = scheme.onSurfaceVariant.copy(alpha = if (canSwitchVehicle) 0.85f else 0.56f),
                        modifier = Modifier.size(16.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (hasFeedback && !progress.inProgress && !progress.uncertain) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onDismissNotice,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                    Text(
                        text = subStatusText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            letterSpacing = 0.1.sp,
                        ),
                        color = when {
                            hasFeedback && isAlertFeedback -> scheme.error
                            hasFeedback && isSuccessFeedback -> scheme.tertiary
                            hasFeedback -> scheme.onSurface
                            else -> scheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )

                    val ticket = progress.ticket
                    if (progress.uncertain && ticket != null) {
                        Text(
                            text = "仅查回执",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.error,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.errorContainer)
                                .clickable(role = Role.Button) { onPollReceipt(ticket) }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(stageHeight)
                    .clipToBounds()
                    .drawWithCache {
                        val floorY = size.height * 0.89f
                        val horizonBrush = Brush.horizontalGradient(
                            0.00f to Color.Transparent,
                            0.16f to onSurfaceColor.copy(alpha = if (isDark) 0.08f else 0.10f),
                            0.55f to onSurfaceColor.copy(alpha = if (isDark) 0.11f else 0.13f),
                            0.92f to onSurfaceColor.copy(alpha = if (isDark) 0.08f else 0.10f),
                            1.00f to Color.Transparent,
                        )
                        val floorSheenTop = (floorY - 22.dp.toPx()).coerceAtLeast(0f)
                        val floorSheenHeight = (size.height - floorSheenTop).coerceAtLeast(1f)
                        val floorSheenBrush = Brush.radialGradient(
                            colors = listOf(
                                onSurfaceColor.copy(alpha = if (isDark) 0.036f else 0.030f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.74f, floorY),
                            radius = size.width * 0.44f,
                        )
                        val bottomFadeHeight = 22.dp.toPx()
                        val bottomFadeBrush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                surfaceColor.copy(alpha = 0.65f),
                                surfaceColor,
                            ),
                            startY = (size.height - bottomFadeHeight).coerceAtLeast(0f),
                            endY = size.height,
                        )
                        val lineStrokePx = 0.75.dp.toPx()
                        onDrawWithContent {
                            drawRect(
                                brush = floorSheenBrush,
                                topLeft = Offset(0f, floorSheenTop),
                                size = Size(size.width, floorSheenHeight),
                            )
                            drawLine(
                                brush = horizonBrush,
                                start = Offset(0f, floorY),
                                end = Offset(size.width, floorY),
                                strokeWidth = lineStrokePx,
                            )
                            drawContent()
                            drawRect(
                                brush = bottomFadeBrush,
                                topLeft = Offset(0f, (size.height - bottomFadeHeight).coerceAtLeast(0f)),
                                size = Size(size.width, bottomFadeHeight),
                            )
                        }
                    },
            ) {
                val bitmap = heroBitmap
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "$modelName 实车外观",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .layout { measurable, constraints ->
                                val stageW = constraints.maxWidth.coerceAtLeast(1)
                                val stageH = constraints.maxHeight.coerceAtLeast(1)
                                val aspect = bitmap.width.toFloat() / bitmap.height
                                val carW = minOf(stageW * 0.97f, stageH * aspect).roundToInt().coerceAtLeast(1)
                                val carH = (carW / aspect).roundToInt().coerceAtLeast(1)
                                val placeable = measurable.measure(Constraints.fixed(carW, carH))
                                // 图片右侧 35% 延伸到屏外，车头停在竖屏中线附近。
                                val placeX = stageW - (carW * 0.65f).roundToInt()
                                // 棚拍图的轮胎接地点在图高约 79% 处，与展厅地面线对齐。
                                val placeY = (stageH * 0.89f - carH * 0.79f).roundToInt()
                                layout(stageW, stageH) {
                                    placeable.place(placeX, placeY)
                                }
                            }
                            .graphicsLayer {
                                val t = motionProgress.value
                                if (t < 0.999f) {
                                    val isFull = motionKind == HeroMotionKind.FullArrival
                                    val scale = lerp(if (isFull) 0.78f else 0.92f, 1f, t)
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = lerp(size.width * (if (isFull) 0.42f else 0.24f), 0f, t)
                                    translationY = lerp(-size.height * (if (isFull) 0.03f else 0.012f), 0f, t)
                                    alpha = if (isFull) lerp(0.50f, 1f, t) else 1f
                                }
                            }
                            .then(
                                if (useDriveInMotion) {
                                    Modifier.clickable(
                                        interactionSource = carTapInteraction,
                                        indication = null,
                                        onClickLabel = "重播车辆入场动画",
                                        onClick = {
                                            RuiHaptics.tick(view)
                                            replaySeq += 1
                                        },
                                    )
                                } else Modifier,
                            ),
                    )
                }
            }
        }

        // 点击区域随右上角地图缩放，覆盖停车标点。
        if (hasMapCoords) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .width((cornerMapWidth * 0.48f).coerceAtLeast(48.dp))
                    .height((cornerMapWidth * 0.50f).coerceAtLeast(48.dp))
                    .semantics { contentDescription = "查看停车位置" }
                    .clickable(
                        interactionSource = mapTapInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.click(view)
                            runCatching {
                                val encodedLabel = Uri.encode(modelName)
                                val uri = Uri.parse("geo:$mapLat,$mapLon?q=$mapLat,$mapLon($encodedLabel)")
                                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            }
                        },
                    ),
            )
        }
    }
}

private data class HomeDockTileSpec(
    val icon: ImageVector,
    val label: String,
    val wideLabel: String? = null,
    val active: Boolean,
    val busy: Boolean,
    val enabled: Boolean,
    val onClick: () -> Unit,
)

/**
 * 控车栏按下一步操作命名，并严格依据当前车辆真实硬件能力动态显隐：
 * - 有配备的硬件项才显示，无电动尾门/无方向盘加热/无哨兵模式时自动隐藏对应格位
 * - 1..4 项单行均分排布，第 5 项单行时展示横向紧凑操作条，6 项及以上保持双行等宽对称
 */
@Composable
private fun SymmetricalFourTileDock(
    capabilities: VehicleControlCapabilities,
    enabled: Boolean,
    activeLabel: String,
    doorLocked: Boolean?,
    isAcOn: Boolean,
    acTargetTempC: Double?,
    isTrunkOpen: Boolean,
    isEngineRunning: Boolean,
    isSteeringHeatOn: Boolean,
    isSentinelOn: Boolean,
    onToggleLock: () -> Unit,
    onOpenClimateMenu: () -> Unit,
    onToggleTailgate: () -> Unit,
    onFindCar: () -> Unit,
    onToggleEngine: () -> Unit,
    onToggleSteeringHeat: () -> Unit,
    onToggleSentinel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLocked = doorLocked == true
    val tiles = buildList {
        if (capabilities.lock) {
            add(
                HomeDockTileSpec(
                    icon = if (isLocked) RuiIcons.Unlock else RuiIcons.Lock,
                    label = if (isLocked) "解锁" else "锁车",
                    active = doorLocked == false,
                    busy = activeLabel.contains("锁"),
                    enabled = enabled,
                    onClick = onToggleLock,
                ),
            )
        }
        if (capabilities.climate) {
            add(
                HomeDockTileSpec(
                    icon = RuiIcons.Climate,
                    label = if (isAcOn) String.format(Locale.US, "%.1f°", acTargetTempC ?: 24.0) else "空调",
                    active = isAcOn,
                    busy = activeLabel.contains("空调") || activeLabel.contains("除霜"),
                    enabled = true,
                    onClick = onOpenClimateMenu,
                ),
            )
        }
        if (capabilities.tailgate) {
            add(
                HomeDockTileSpec(
                    icon = RuiIcons.Tailgate,
                    label = if (isTrunkOpen) "关尾门" else "开尾门",
                    active = isTrunkOpen,
                    busy = activeLabel.contains("尾门"),
                    enabled = enabled,
                    onClick = onToggleTailgate,
                ),
            )
        }
        if (capabilities.findCar) {
            add(
                HomeDockTileSpec(
                    icon = RuiIcons.FindCar,
                    label = "鸣笛寻车",
                    active = false,
                    busy = activeLabel.contains("寻车"),
                    enabled = enabled,
                    onClick = onFindCar,
                ),
            )
        }
        if (capabilities.engineStart) {
            add(
                HomeDockTileSpec(
                    icon = RuiIcons.EngineStart,
                    label = if (isEngineRunning) "远程熄火" else "远程启动",
                    wideLabel = if (isEngineRunning) "发动机运行中 · 点击熄火" else "远程启动发动机",
                    active = isEngineRunning,
                    busy = activeLabel.contains("启动") || activeLabel.contains("熄火") || activeLabel.contains("发动机"),
                    enabled = enabled,
                    onClick = onToggleEngine,
                ),
            )
        }
        if (capabilities.steeringHeat) {
            add(
                HomeDockTileSpec(
                    icon = RuiIcons.SteeringWheel,
                    label = "方向盘加热",
                    active = isSteeringHeatOn,
                    busy = activeLabel.contains("方向盘"),
                    enabled = enabled,
                    onClick = onToggleSteeringHeat,
                ),
            )
        }
        if (capabilities.sentinel) {
            add(
                HomeDockTileSpec(
                    icon = RuiIcons.Shield,
                    label = "哨兵模式",
                    active = isSentinelOn,
                    busy = activeLabel.contains("哨兵"),
                    enabled = enabled,
                    onClick = onToggleSentinel,
                ),
            )
        }
    }
    if (tiles.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        tiles.chunked(4).forEach { rowTiles ->
            if (rowTiles.size == 1) {
                val tile = rowTiles.first()
                DockWideControlBar(
                    icon = tile.icon,
                    label = tile.wideLabel ?: tile.label,
                    active = tile.active,
                    busy = tile.busy,
                    enabled = tile.enabled,
                    onClick = tile.onClick,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    rowTiles.forEach { tile ->
                        DockControlTile(
                            icon = tile.icon,
                            label = tile.label,
                            active = tile.active,
                            busy = tile.busy,
                            enabled = tile.enabled,
                            onClick = tile.onClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockWideControlBar(
    icon: ImageVector,
    label: String,
    active: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val activeAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(200),
        label = "dockWideActiveAlpha",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) scheme.onPrimary else scheme.onSurface,
        animationSpec = tween(200),
        label = "dockWideFg",
    )
    val idleSurfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
    val idleBorderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
    val barShape = RoundedCornerShape(20.dp)
    val activeBackground = scheme.primary

    Box(
        modifier = modifier
            .height(52.dp)
            .alpha(if (enabled || busy) 1f else 0.55f)
            .ruiPressScale(interaction, pressedScale = 0.96f, enabled = enabled)
            .clip(barShape)
            .background(idleSurfaceBrush)
            .border(0.75.dp, idleBorderBrush, barShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .drawBehind {
                val alpha = activeAlpha
                if (alpha > 0.005f) drawRect(activeBackground, alpha = alpha)
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (busy) {
                LoadingIndicator(
                    modifier = Modifier.size(18.dp),
                    color = contentColor,
                )
            } else {
                Icon(
                    painter = rememberVectorPainter(icon),
                    contentDescription = null,
                    tint = { contentColor },
                    modifier = Modifier.size(19.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = { if (active) contentColor else contentColor.copy(alpha = 0.92f) },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockControlTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val activeAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(200),
        label = "dockActiveAlpha",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) scheme.onPrimary else scheme.onSurface,
        animationSpec = tween(200),
        label = "dockFg",
    )
    val idleSurfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
    val idleBorderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
    val tileShape = RoundedCornerShape(22.dp)
    val activeBackground = scheme.primary

    Box(
        modifier = modifier
            .height(74.dp)
            .alpha(if (enabled || busy) 1f else 0.55f)
            .ruiPressScale(interaction, pressedScale = 0.93f, enabled = enabled)
            .clip(tileShape)
            .background(idleSurfaceBrush)
            .border(0.75.dp, idleBorderBrush, tileShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .drawBehind {
                val alpha = activeAlpha
                if (alpha > 0.005f) drawRect(activeBackground, alpha = alpha)
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
        ) {
            if (busy) {
                LoadingIndicator(
                    modifier = Modifier.size(20.dp),
                    color = contentColor,
                )
            } else {
                Icon(
                    painter = rememberVectorPainter(icon),
                    contentDescription = null,
                    tint = { contentColor },
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = { if (active) contentColor else contentColor.copy(alpha = 0.88f) },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * 插混（兼顾纯电/燃油）双大数卡片行（最初确认的固定版双卡）：
 * - 每卡仅突出 1 个 44sp Light 等宽主数字，单位与标签轻描淡写
 * - 实际充电时左卡自动切换为「正在充电 + 剩 XX 分钟 + 84/100 + 柔和发亮翠绿进度条」
 */
@Composable
private fun DualTelemetryBentoRow(
    powertrain: PowertrainType,
    state: VehicleState?,
    rangeStandard: RangeStandard,
    onCycleRangeStandard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val odometerKm = state?.odometerKm?.roundToInt()
    var mileageExpanded by rememberSaveable(state?.vinKey) { mutableStateOf(false) }
    val view = LocalView.current

    fun toggleMileage() {
        RuiHaptics.click(view)
        mileageExpanded = !mileageExpanded
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LeftEnergyBentoCard(
                powertrain = powertrain,
                state = state,
                rangeStandard = rangeStandard,
                onCycleRangeStandard = onCycleRangeStandard,
                modifier = Modifier.weight(1f),
            )
            RightRangeBentoCard(
                powertrain = powertrain,
                state = state,
                rangeStandard = rangeStandard,
                mileageExpanded = mileageExpanded,
                onToggleMileage = if (odometerKm != null) ::toggleMileage else null,
                modifier = Modifier.weight(1f),
            )
        }
        if (odometerKm != null) {
            AnimatedVisibility(visible = mileageExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = RuiSpacing.md, vertical = RuiSpacing.sm),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "总里程",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = String.format(Locale.CHINA, "%,d km", odometerKm),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun LeftEnergyBentoCard(
    powertrain: PowertrainType,
    state: VehicleState?,
    rangeStandard: RangeStandard,
    onCycleRangeStandard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val cardSurface = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = false) }
    val cardShape = RoundedCornerShape(24.dp)
    val cardInteraction = remember { MutableInteractionSource() }
    val isCharging = state?.isCharging == true && powertrain != PowertrainType.ICE
    val canCycleStandard = powertrain != PowertrainType.ICE && !isCharging
    val soc = state?.socPercent
    val fuel = state?.fuelPercent
    val evRange = state?.preferredEvRangeKm(rangeStandard)?.roundToInt()
    val gunConnected = state?.dcGunConnected == true || state?.acGunConnected == true
    val mainNumber = when {
        isCharging -> soc?.toString() ?: "--"
        powertrain == PowertrainType.ICE -> fuel?.toString() ?: "--"
        else -> evRange?.toString() ?: "--"
    }

    val levelPercent = if (powertrain == PowertrainType.ICE) fuel else soc
    val fillRatio by animateFloatAsState(
        targetValue = ((levelPercent ?: 0) / 100f).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
        label = "leftCardBar",
    )

    Column(
        modifier = modifier
            .height(148.dp)
            .ruiPressScale(cardInteraction, pressedScale = 0.97f, enabled = canCycleStandard)
            .clip(cardShape)
            .background(cardSurface)
            .border(RuiStroke.Hairline, scheme.outlineVariant.copy(alpha = 0.22f), cardShape)
            .then(
                if (canCycleStandard) {
                    Modifier.clickable(
                        interactionSource = cardInteraction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onCycleRangeStandard,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (powertrain == PowertrainType.ICE) RuiIcons.Fuel else RuiIcons.Bolt,
                    contentDescription = null,
                    tint = if (isCharging) scheme.tertiary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = when {
                        isCharging -> "正在充电"
                        powertrain == PowertrainType.ICE -> "燃油余量"
                        else -> "纯电续航"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCharging) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = when {
                    isCharging -> state.remainingChargeMin?.let { "剩 $it 分钟" } ?: "充电中"
                    powertrain == PowertrainType.ICE -> "油箱"
                    else -> "电量 ${soc ?: "--"}%"
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (isCharging) FontWeight.Medium else FontWeight.Normal,
                ),
                color = if (isCharging) scheme.onSurface else scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }

        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = mainNumber,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 44.sp,
                    lineHeight = 46.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-1.6).sp,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = when {
                    isCharging -> "/ 100"
                    powertrain == PowertrainType.ICE -> "%"
                    else -> "km"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isCharging && soc != null) {
                ChargingGlowProgressBar(
                    fraction = { fillRatio },
                    trackColor = scheme.surfaceContainerHighest,
                    glowColor = scheme.tertiary,
                )
            } else {
                EnergyLevelBar(
                    fraction = { if (levelPercent == null) null else fillRatio },
                    fillColor = scheme.onSurface.copy(alpha = 0.88f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        isCharging -> {
                            val kw = state.dcStationPowerKw ?: state.packPowerKw
                            val modeTag = if (state.dcGunConnected) "快充" else "慢充"
                            kw?.let { "${String.format(Locale.US, "%.1f", it)} kW $modeTag" } ?: "实时充电"
                        }
                        powertrain == PowertrainType.ICE -> state?.avgFuelL100km?.let {
                            "油耗 ${String.format(Locale.US, "%.1f", it)}L"
                        } ?: "燃油"
                        else -> {
                            val actualStd = state?.resolvedEvRangeStandard(rangeStandard) ?: rangeStandard
                            "${actualStd.label}口径"
                        }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isCharging) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = if (isCharging) scheme.tertiary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = when {
                        isCharging -> evRange?.let { "纯电 $it km" } ?: "--"
                        powertrain == PowertrainType.ICE -> state?.fuelRangeKm?.let { "${it.roundToInt()} km" } ?: "--"
                        gunConnected -> "已插枪"
                        else -> "未插枪"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun RightRangeBentoCard(
    powertrain: PowertrainType,
    state: VehicleState?,
    rangeStandard: RangeStandard,
    mileageExpanded: Boolean,
    onToggleMileage: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val cardSurface = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = false) }
    val cardShape = RoundedCornerShape(24.dp)
    val interaction = remember { MutableInteractionSource() }
    val totalRange = state?.primaryRangeKm(powertrain, rangeStandard)
    val fuelRange = state?.fuelRangeKm?.roundToInt()
    val fuelPct = state?.fuelPercent
    val socPct = state?.socPercent
    val phevFuelRangeMissing = powertrain == PowertrainType.PHEV && fuelRange == null && fuelPct != null
    val levelPercent = if (powertrain == PowertrainType.BEV) socPct else fuelPct
    val rightMainNumber = when {
        powertrain == PowertrainType.BEV -> socPct?.toString() ?: "--"
        phevFuelRangeMissing -> fuelPct?.toString() ?: "--"
        else -> totalRange?.toString() ?: "--"
    }

    val mileageAction = if (onToggleMileage != null) {
        Modifier.clickable(
            interactionSource = interaction,
            indication = ripple(),
            role = Role.Button,
            onClickLabel = if (mileageExpanded) "收起总里程" else "展开总里程",
            onClick = onToggleMileage,
        )
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .height(148.dp)
            .ruiPressScale(interaction, pressedScale = 0.97f, enabled = onToggleMileage != null)
            .clip(cardShape)
            .background(cardSurface)
            .border(RuiStroke.Hairline, scheme.outlineVariant.copy(alpha = 0.22f), cardShape)
            .then(mileageAction)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when {
                    phevFuelRangeMissing -> "燃油余量"
                    powertrain == PowertrainType.PHEV -> "综合续航"
                    powertrain == PowertrainType.BEV -> "剩余电量"
                    else -> "燃油续航"
                },
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = when {
                    phevFuelRangeMissing -> "油箱"
                    powertrain == PowertrainType.PHEV -> "油量 ${fuelPct ?: "--"}%"
                    powertrain == PowertrainType.BEV -> state?.batteryTempC?.let { "电池 ${it.roundToInt()}°C" } ?: "纯电"
                    else -> "油量 ${fuelPct ?: "--"}%"
                },
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }

        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = rightMainNumber,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 44.sp,
                    lineHeight = 46.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-1.6).sp,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = if (powertrain == PowertrainType.BEV || phevFuelRangeMissing) "%" else "km",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EnergyLevelBar(
                fraction = { levelPercent?.let { it / 100f } },
                fillColor = scheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (powertrain) {
                        PowertrainType.PHEV -> fuelRange?.let { "其中燃油 $it km" } ?: "油续航未上报"
                        PowertrainType.BEV -> state?.avgElecKwh100km?.let {
                            "电耗 ${String.format(Locale.US, "%.1f", it)}"
                        } ?: "电耗 --"
                        PowertrainType.ICE -> state?.afterOilKm?.let { "油后 ${it.roundToInt()} km" } ?: "燃油"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onToggleMileage != null) {
                    Icon(
                        imageVector = RuiIcons.ChevronDown,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer { rotationZ = if (mileageExpanded) 180f else 0f },
                    )
                }
            }
        }
    }
}

@Composable
private fun EnergyLevelBar(fraction: () -> Float?, fillColor: Color) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)) {
        val level = fraction() ?: return@Canvas
        drawRect(trackColor)
        val width = (size.width * level.coerceIn(0f, 1f)).roundToInt().toFloat()
        if (width > 0f) {
            val radius = minOf(width, size.height) / 2f
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f, 0f),
                size = Size(width, size.height),
                cornerRadius = CornerRadius(radius),
            )
        }
    }
}

/**
 * 充电态柔和翠绿进度条（无阴影 API，纯 Canvas 轻量微辉光）。
 */
@Composable
private fun ChargingGlowProgressBar(
    fraction: () -> Float,
    trackColor: Color,
    glowColor: Color,
) {
    val glowBrush = remember(glowColor) {
        Brush.verticalGradient(listOf(Color.Transparent, glowColor.copy(alpha = 0.28f), Color.Transparent))
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(11.dp),
    ) {
        val barH = 5.dp.toPx()
        val topY = (size.height - barH) / 2f
        val radius = CornerRadius(barH / 2f, barH / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, topY),
            size = Size(size.width, barH),
            cornerRadius = radius,
        )
        val level = fraction().coerceIn(0f, 1f)
        val fillW = (size.width * level).coerceAtLeast(if (level > 0f) barH else 0f)
        if (fillW > 0f) {
            drawRoundRect(
                brush = glowBrush,
                topLeft = Offset(0f, 0f),
                size = Size(fillW, size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
            )
            drawRoundRect(
                color = glowColor,
                topLeft = Offset(0f, topY),
                size = Size(fillW, barH),
                cornerRadius = radius,
            )
        }
    }
}

/**
 * 首屏底部极轻车窗与胎压单行摘要条（左侧进控窗弹窗并准确区分通风中，右侧轻点原位展开/收起四轮独立胎压）。
 */
@Composable
private fun CompactCockpitSummaryBar(
    state: VehicleState,
    showWindows: Boolean,
    canControlWindows: Boolean,
    showTyres: Boolean,
    onOpenWindows: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val windowInteraction = remember { MutableInteractionSource() }
    val tyreInteraction = remember { MutableInteractionSource() }
    var tyresExpanded by remember { mutableStateOf(false) }

    val winSummary = remember(state.windowsState) { summarizeWindowsState(state.windowsState) }
    val windowLabel = when {
        winSummary.openCount > 0 -> "${winSummary.openCount} 扇车窗未闭"
        winSummary.isVentOnly -> "车窗通风中"
        winSummary.isAllClosed -> "车窗全闭"
        else -> "车窗状态未知"
    }
    val all255Tyres = remember(state.tyres) { isAllTyres255Sentinel(state.tyres) }
    val fl = effectiveTyreBar(state.tyres["fl"], all255Tyres)
    val fr = effectiveTyreBar(state.tyres["fr"], all255Tyres)
    val rl = effectiveTyreBar(state.tyres["rl"], all255Tyres)
    val rr = effectiveTyreBar(state.tyres["rr"], all255Tyres)
    val tyreVals = listOfNotNull(fl, fr, rl, rr)
    val lowTyre = tyreVals.any { it < 2.0 }
    val tyreLabel = when {
        tyreVals.isEmpty() -> "--"
        lowTyre -> "${String.format(Locale.US, "%.1f", tyreVals.min())} bar 偏低"
        else -> "${String.format(Locale.US, "%.1f", tyreVals.average())} bar"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showWindows) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .ruiPressScale(windowInteraction, pressedScale = 0.97f, enabled = canControlWindows)
                        .clip(RoundedCornerShape(14.dp))
                        .then(
                            if (canControlWindows) {
                                Modifier.clickable(
                                    interactionSource = windowInteraction,
                                    indication = ripple(),
                                    role = Role.Button,
                                    onClick = onOpenWindows,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = RuiIcons.Window,
                        contentDescription = null,
                        tint = when {
                            winSummary.openCount > 0 -> scheme.error
                            winSummary.isVentOnly -> scheme.primary
                            else -> scheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = windowLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            winSummary.openCount > 0 -> scheme.error
                            winSummary.isVentOnly -> scheme.primary
                            else -> scheme.onSurface.copy(alpha = 0.86f)
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (canControlWindows) {
                        Icon(
                            imageVector = RuiIcons.ChevronRight,
                            contentDescription = "打开车窗控制",
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            if (showWindows && showTyres) {
                Box(
                    modifier = Modifier
                        .width(0.75.dp)
                        .height(16.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.42f)),
                )
            }

            if (showTyres) {
                val tyreChevronRotation by animateFloatAsState(
                    targetValue = if (tyresExpanded) 180f else 0f,
                    animationSpec = tween(220),
                    label = "tyreChevron",
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .ruiPressScale(tyreInteraction, pressedScale = 0.97f, enabled = tyreVals.isNotEmpty())
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(
                            interactionSource = tyreInteraction,
                            indication = ripple(),
                            enabled = tyreVals.isNotEmpty(),
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.tick(view)
                                tyresExpanded = !tyresExpanded
                            },
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(
                        5.dp,
                        if (showWindows) Alignment.End else Alignment.Start,
                    ),
                ) {
                    Text(
                        text = "四轮胎压",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = tyreLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (lowTyre) scheme.error else scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (tyreVals.isNotEmpty()) {
                        Icon(
                            imageVector = RuiIcons.ChevronDown,
                            contentDescription = if (tyresExpanded) "收起四轮胎压" else "展开四轮胎压",
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier
                                .size(14.dp)
                                .graphicsLayer { rotationZ = tyreChevronRotation },
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showTyres && tyresExpanded && tyreVals.isNotEmpty(),
            enter = expandVertically(tween(200)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(0.75.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.42f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    InlineTyreValue(label = "左前", bar = fl, modifier = Modifier.weight(1f))
                    InlineTyreValue(label = "右前", bar = fr, modifier = Modifier.weight(1f))
                    InlineTyreValue(label = "左后", bar = rl, modifier = Modifier.weight(1f))
                    InlineTyreValue(label = "右后", bar = rr, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun InlineTyreValue(
    label: String,
    bar: Double?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isLow = bar != null && bar < 2.0
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = fmtBar(bar),
            style = MaterialTheme.typography.labelMedium,
            color = if (isLow) scheme.error else scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun fmtBar(value: Double?): String = value?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
