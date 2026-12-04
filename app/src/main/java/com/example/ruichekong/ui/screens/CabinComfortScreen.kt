package com.example.ruichekong.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chery.sdk.ControlAction
import com.chery.sdk.PlatformKind
import com.example.ruichekong.R
import com.example.ruichekong.data.CabinCapabilities
import com.example.ruichekong.data.CabinComfortState
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.SeatCapability
import com.example.ruichekong.data.SeatLayoutOverride
import com.example.ruichekong.data.SeatPosition
import com.example.ruichekong.data.SeatThermalMode
import com.example.ruichekong.data.SeatThermalState
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.resolveCarModelPreset
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.RuiSegmentedActionRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.expressive.ruiTactileBorderBrush
import com.example.ruichekong.ui.components.expressive.ruiTactileSurfaceBrush
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.LocalReducedMotion
import com.example.ruichekong.ui.theme.RuiHaptics
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CabinComfortTab(val label: String) {
    Climate("空调"),
    Seats("座椅"),
}

private const val CLIMATE_MIN_TEMP_C = 16.0
private const val CLIMATE_MAX_TEMP_C = 32.0

// 语义温控色谱（WCAG AA 对比度校核，深浅双主题自适应）
private fun seatHeatFillColor(isDark: Boolean): Color =
    if (isDark) Color(0xFFD64C1F) else Color(0xFFC84519)

private fun seatHeatAccentColor(isDark: Boolean): Color =
    if (isDark) Color(0xFFFF8A5B) else Color(0xFFC2410C)

private fun seatVentFillColor(isDark: Boolean): Color =
    if (isDark) Color(0xFF0E7DC4) else Color(0xFF0277BD)

private fun seatVentAccentColor(isDark: Boolean): Color =
    if (isDark) Color(0xFF56C6FF) else Color(0xFF0369A1)

private fun climateCoolColor(isDark: Boolean): Color =
    if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)

private fun climateComfortColor(isDark: Boolean): Color =
    if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)

private fun climateWarmColor(isDark: Boolean): Color =
    if (isDark) Color(0xFFFF7849) else Color(0xFFEA580C)

private fun interpolateClimateColor(fraction: Float, isDark: Boolean): Color {
    val t = fraction.coerceIn(0f, 1f)
    val cool = climateCoolColor(isDark)
    val neutral = climateComfortColor(isDark)
    val warm = climateWarmColor(isDark)
    return if (t <= 0.5f) {
        lerpColor(cool, neutral, t / 0.5f)
    } else {
        lerpColor(neutral, warm, (t - 0.5f) / 0.5f)
    }
}

private data class SeatCenterAnchor(
    val x: Float,
    val y: Float,
)

// 基于官方 5 座 (900x1383) 与 6 座 (581x1100) 俯视座舱图校准的座椅坐垫中心坐标（每座单节点，绝不重叠）
private val FIVE_SEAT_STEERING_ANCHOR = SeatCenterAnchor(x = 0.275f, y = 0.148f)
private val FIVE_SEAT_CENTERS: Map<SeatPosition, SeatCenterAnchor> = mapOf(
    SeatPosition.Driver to SeatCenterAnchor(x = 0.275f, y = 0.345f),
    SeatPosition.Passenger to SeatCenterAnchor(x = 0.725f, y = 0.345f),
    SeatPosition.RearLeft to SeatCenterAnchor(x = 0.268f, y = 0.705f),
    SeatPosition.RearCenter to SeatCenterAnchor(x = 0.500f, y = 0.705f),
    SeatPosition.RearRight to SeatCenterAnchor(x = 0.732f, y = 0.705f),
)

private val SIX_SEAT_STEERING_ANCHOR = SeatCenterAnchor(x = 0.262f, y = 0.104f)
private val SIX_SEAT_CENTERS: Map<SeatPosition, SeatCenterAnchor> = mapOf(
    SeatPosition.Driver to SeatCenterAnchor(x = 0.262f, y = 0.255f),
    SeatPosition.Passenger to SeatCenterAnchor(x = 0.738f, y = 0.255f),
    SeatPosition.RearLeft to SeatCenterAnchor(x = 0.262f, y = 0.545f),
    SeatPosition.RearRight to SeatCenterAnchor(x = 0.738f, y = 0.545f),
    SeatPosition.ThirdLeft to SeatCenterAnchor(x = 0.348f, y = 0.825f),
    SeatPosition.ThirdRight to SeatCenterAnchor(x = 0.652f, y = 0.825f),
)

private fun seatNodeShortLabel(position: SeatPosition): String = when (position) {
    SeatPosition.Driver -> "主驾"
    SeatPosition.Passenger -> "副驾"
    SeatPosition.RearLeft -> "二排左"
    SeatPosition.RearCenter -> "二排中"
    SeatPosition.RearRight -> "二排右"
    SeatPosition.ThirdLeft -> "三排左"
    SeatPosition.ThirdRight -> "三排右"
}

/**
 * 座椅加热/通风单键循环档位：关 → 3档 → 2档 → 1档 → 关；切换另一模式时直接从 3 档起步。
 */
internal fun nextSeatThermalLevel(
    current: SeatThermalState,
    tappedMode: SeatThermalMode,
): Int {
    if (current.mode != tappedMode || !current.isActive) return 3
    return when (current.level) {
        3 -> 2
        2 -> 1
        else -> 0
    }
}

/** 将任意温度输入吸附至 16.0°C ~ 32.0°C 的 0.5°C 步进档位。 */
internal fun snapClimateTempC(rawTempC: Double): Double {
    val clamped = rawTempC.coerceIn(CLIMATE_MIN_TEMP_C, CLIMATE_MAX_TEMP_C)
    return ((clamped * 2.0).roundToInt() / 2.0).coerceIn(CLIMATE_MIN_TEMP_C, CLIMATE_MAX_TEMP_C)
}

/** 将温度（16.0..32.0°C）归一化为滑块比例（0f..1f）。 */
internal fun climateTempFraction(tempC: Double): Float {
    val span = CLIMATE_MAX_TEMP_C - CLIMATE_MIN_TEMP_C
    return ((tempC.coerceIn(CLIMATE_MIN_TEMP_C, CLIMATE_MAX_TEMP_C) - CLIMATE_MIN_TEMP_C) / span).toFloat()
}

/** 将滑块比例（0f..1f）换算并吸附为 0.5°C 步进温度。 */
internal fun climateTempFromFraction(fraction: Float): Double {
    val t = fraction.coerceIn(0f, 1f).toDouble()
    return snapClimateTempC(CLIMATE_MIN_TEMP_C + t * (CLIMATE_MAX_TEMP_C - CLIMATE_MIN_TEMP_C))
}

/** 按目标温度返回简洁温感分区标签。 */
internal fun climateThermalZoneLabel(tempC: Double): String = when {
    tempC <= 18.5 -> "强冷"
    tempC <= 21.5 -> "清凉"
    tempC <= 25.5 -> "舒适"
    tempC <= 28.5 -> "温暖"
    else -> "强暖"
}

/** 默认聚焦座位：优先选当前正在运行温控的座位，其次按顺序选首个具备温控能力的座位。 */
internal fun resolveDefaultSelectedSeat(
    capabilities: CabinCapabilities,
    comfortState: CabinComfortState,
): SeatPosition? {
    for (pos in SeatPosition.entries) {
        val st = comfortState.seat(pos)
        if (st.isActive && capabilities.seat(pos).any) return pos
    }
    for (pos in SeatPosition.entries) {
        if (capabilities.seat(pos).any) return pos
    }
    return null
}

/**
 * 底部可拖拽「空调 | 座椅」座舱抽屉：
 * - 座椅页采用「座位聚焦 + 底部双模直控台」：每座一枚矢量冷暖胶囊与热感微光，告别双贴纸重叠与反直觉二次点击；
 * - 空调页采用自研冷暖精密温控滑块与 5 点刻度标尺，彻底取代密集 31 点原版滑块。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CabinComfortBottomSheet(
    uiState: RuiUiState,
    repository: VehicleRepository?,
    initialTab: CabinComfortTab,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var showCalibrationPanel by remember { mutableStateOf(false) }

    val vehicle = uiState.selectedVehicle
    val state = uiState.vehicleState
    val seatOverride = vehicle?.vinKey?.let { uiState.settings.seatLayoutOverrides[it] } ?: SeatLayoutOverride.Auto
    val carModel = remember(vehicle, uiState.settings.customVehicleNames, uiState.settings.carModelOverrides) {
        resolveCarModelPreset(
            vehicle = vehicle,
            customNames = uiState.settings.customVehicleNames,
            modelOverrides = uiState.settings.carModelOverrides,
        )
    }

    LaunchedEffect(vehicle?.vinKey, uiState.isDemoMode) {
        repository?.probeCabinAirStatus()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = scheme.surface,
        contentColor = scheme.onSurface,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = 0.44f),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 4.dp)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(scheme.outlineVariant.copy(alpha = 0.65f)),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f),
        ) {
            CabinSheetTabHeader(
                selectedTab = selectedTab,
                onSelectTab = { tab ->
                    if (tab != selectedTab) {
                        RuiHaptics.tick(view)
                        selectedTab = tab
                        showCalibrationPanel = false
                    }
                },
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AnimatedContent(
                    targetState = if (showCalibrationPanel && selectedTab == CabinComfortTab.Seats) -1 else selectedTab.ordinal,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    label = "cabinSheetTabSwitch",
                    modifier = Modifier.fillMaxSize(),
                ) { pane ->
                    when (pane) {
                        -1 -> {
                            SeatCalibrationInlinePane(
                                currentOverride = seatOverride,
                                capabilities = uiState.cabinCapabilities,
                                onSelect = { next ->
                                    RuiHaptics.click(view)
                                    repository?.setSeatLayoutOverride(next)
                                    showCalibrationPanel = false
                                },
                                onClose = { showCalibrationPanel = false },
                            )
                        }

                        CabinComfortTab.Climate.ordinal -> {
                            val isLegacyV2 = !uiState.isDemoMode && uiState.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
                            CabinClimatePane(
                                isAcOn = state?.acOn == true,
                                targetTempC = state?.acTargetTempC,
                                cabinTempC = state?.cabinTempC,
                                frontDefrostOn = state?.frontDefrostOn == true,
                                rearDefrostOn = uiState.cabinComfort.rearDefrostOn || state?.rearDefrostOn == true,
                                airPurifyOn = uiState.cabinComfort.airPurifyOn,
                                capabilities = uiState.cabinCapabilities,
                                isLegacyV2 = isLegacyV2,
                                canRemoteControl = uiState.canRemoteControl,
                                busy = uiState.controlProgress.inProgress,
                                activeActionLabel = uiState.controlProgress.actionLabel,
                                onSubmitClimate = { turnOn, tempC, minutes, frontDefrost, airPurify ->
                                    RuiHaptics.toggle(view, turnOn)
                                    val customSupported = uiState.cabinCapabilities.supportsCustomClimateTemp
                                    repository?.executeControl(
                                        action = if (customSupported) {
                                            ControlAction.Climate(
                                                turnOn = turnOn,
                                                temperatureC = tempC,
                                                minutes = minutes,
                                                frontDefrosting = frontDefrost,
                                                airPurify = airPurify,
                                            )
                                        } else {
                                            ControlAction.Climate(
                                                turnOn = turnOn,
                                                temperatureC = 24.0,
                                                minutes = 15,
                                            )
                                        },
                                        actionLabel = when {
                                            !turnOn -> "关闭空调"
                                            customSupported -> "开启空调 ${String.format(Locale.US, "%.1f", tempC)}°C"
                                            else -> "开启空调"
                                        },
                                    )
                                },
                                onQuickCool = { minutes ->
                                    RuiHaptics.toggle(view, true)
                                    repository?.triggerQuickCool(turnOn = true, minutes = minutes)
                                },
                                onQuickHeat = { minutes ->
                                    RuiHaptics.toggle(view, true)
                                    repository?.triggerQuickHeat(turnOn = true, minutes = minutes)
                                },
                                onToggleFrontDefrost = { next ->
                                    RuiHaptics.toggle(view, next)
                                    repository?.toggleFrontWindshield(turnOn = next)
                                },
                                onToggleRearDefrost = { next ->
                                    RuiHaptics.toggle(view, next)
                                    repository?.toggleRearDefrost(turnOn = next)
                                },
                            )
                        }

                        else -> {
                            CabinSeatMapPane(
                                capabilities = uiState.cabinCapabilities,
                                comfortState = uiState.cabinComfort,
                                useSixSeatCanvas = uiState.cabinCapabilities.prefersSixSeatCanvas(carModel, seatOverride),
                                canRemoteControl = uiState.canRemoteControl,
                                busy = uiState.controlProgress.inProgress,
                                activeActionLabel = uiState.controlProgress.actionLabel,
                                onSetSeatThermalLevel = { position, mode, targetLevel ->
                                    RuiHaptics.toggle(view, targetLevel > 0)
                                    repository?.setSeatThermal(
                                        position = position,
                                        mode = mode,
                                        level = targetLevel,
                                    )
                                },
                                onToggleSteeringHeat = {
                                    val next = !uiState.cabinComfort.steeringHeatOn
                                    RuiHaptics.toggle(view, next)
                                    repository?.toggleSteeringHeat(turnOn = next)
                                },
                                onTurnOffAllSeats = {
                                    RuiHaptics.click(view)
                                    repository?.turnOffAllCabinSeats()
                                },
                                onOpenCalibration = {
                                    RuiHaptics.click(view)
                                    showCalibrationPanel = true
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CabinSheetTabHeader(
    selectedTab: CabinComfortTab,
    onSelectTab: (CabinComfortTab) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CabinComfortTab.entries.forEach { tab ->
            val isSelected = tab == selectedTab
            val textColor by animateColorAsState(
                targetValue = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant,
                animationSpec = tween(180),
                label = "cabinTabTextColor",
            )
            val indicatorWidth by animateDpAsState(
                targetValue = if (isSelected) 24.dp else 0.dp,
                animationSpec = tween(200),
                label = "cabinTabIndicatorW",
            )
            val tabInteraction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(
                        interactionSource = tabInteraction,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelectTab(tab) },
                    )
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = textColor,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(indicatorWidth)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                )
            }
        }
    }
}

/**
 * 重构后的座椅页（Seat-First 聚焦交互）：
 * - 上半区：官方 3D 座舱俯视图，每个具备温控能力的座位仅置 1 枚纯净矢量胶囊节点（加热暖橙 / 通风冰蓝 + 3 格档位指示 + 坐垫热感微光），彻底消除双贴纸重叠；
 * - 点击任意座位仅柔和聚焦该座位（绝不误发 3 档物理车控），并在底部专属控制台直接点选加热/通风与精确档位（关 / 1档 / 2档 / 3档）。
 */
@Composable
private fun CabinSeatMapPane(
    capabilities: CabinCapabilities,
    comfortState: CabinComfortState,
    useSixSeatCanvas: Boolean,
    canRemoteControl: Boolean,
    busy: Boolean,
    activeActionLabel: String,
    onSetSeatThermalLevel: (SeatPosition, SeatThermalMode, Int) -> Unit,
    onToggleSteeringHeat: () -> Unit,
    onTurnOffAllSeats: () -> Unit,
    onOpenCalibration: () -> Unit,
) {
    val view = LocalView.current
    val isDark = LocalDarkTheme.current
    val drawableRes = remember(useSixSeatCanvas, isDark) {
        when {
            useSixSeatCanvas && isDark -> R.drawable.cabin_seat_6_dark
            useSixSeatCanvas -> R.drawable.cabin_seat_6_light
            isDark -> R.drawable.cabin_seat_5_dark
            else -> R.drawable.cabin_seat_5_light
        }
    }
    val imageAspectRatio = if (useSixSeatCanvas) 581f / 1100f else 900f / 1383f
    val steeringAnchor = if (useSixSeatCanvas) SIX_SEAT_STEERING_ANCHOR else FIVE_SEAT_STEERING_ANCHOR
    val seatCenters = if (useSixSeatCanvas) SIX_SEAT_CENTERS else FIVE_SEAT_CENTERS

    var pickedSeat by remember { mutableStateOf<SeatPosition?>(null) }
    val selectedSeat = remember(pickedSeat, capabilities, comfortState) {
        val current = pickedSeat
        if (current != null && capabilities.seat(current).any && current in seatCenters) {
            current
        } else {
            resolveDefaultSelectedSeat(capabilities, comfortState)?.takeIf { it in seatCenters }
                ?: seatCenters.keys.firstOrNull { capabilities.seat(it).any }
        }
    }
    val anySeatDualMode = remember(capabilities) {
        SeatPosition.entries.any { pos ->
            val cap = capabilities.seat(pos)
            cap.heat && cap.vent
        }
    }
    val dockHeight = when {
        selectedSeat == null -> 96.dp
        anySeatDualMode -> 168.dp
        else -> 118.dp
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            val containerW = maxWidth
            val containerH = maxHeight
            val fittedW: Dp
            val fittedH: Dp
            if (containerW / containerH > imageAspectRatio) {
                fittedH = containerH
                fittedW = containerH * imageAspectRatio
            } else {
                fittedW = containerW
                fittedH = containerW / imageAspectRatio
            }

            val compactNode = useSixSeatCanvas || capabilities.seat(SeatPosition.RearCenter).any
            val seatNodeW = if (compactNode) 56.dp else 68.dp
            val seatNodeH = 50.dp
            val auraSize = if (compactNode) 78.dp else 94.dp
            val steerTouchW = 78.dp
            val steerTouchH = 48.dp

            Box(
                modifier = Modifier
                    .width(fittedW)
                    .height(fittedH),
            ) {
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = if (useSixSeatCanvas) "六座座舱俯视图" else "五座座舱俯视图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )

                // 运行中座位的静态径向冷暖微光（零阴影、零后台循环动画）
                seatCenters.forEach { (position, anchor) ->
                    if (!capabilities.seat(position).any) return@forEach
                    val st = comfortState.seat(position)
                    if (!st.isActive) return@forEach
                    val glowTint = if (st.mode == SeatThermalMode.Heat) {
                        seatHeatAccentColor(isDark)
                    } else {
                        seatVentAccentColor(isDark)
                    }
                    val glowStrength = (0.14f + 0.06f * st.level.coerceIn(1, 3)).coerceAtMost(0.34f)
                    Canvas(
                        modifier = Modifier
                            .size(auraSize)
                            .offset(
                                x = fittedW * anchor.x - auraSize / 2,
                                y = fittedH * anchor.y - auraSize / 2,
                            ),
                    ) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    glowTint.copy(alpha = glowStrength),
                                    glowTint.copy(alpha = glowStrength * 0.35f),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = size.minDimension / 2f,
                            ),
                        )
                    }
                }

                // 方向盘加热直控胶囊（单点直控）
                if (capabilities.steeringHeat) {
                    val steerBusy = busy && activeActionLabel.contains("方向盘")
                    CabinSteeringHeatPill(
                        active = comfortState.steeringHeatOn,
                        busy = steerBusy,
                        enabled = canRemoteControl && !busy,
                        onClick = onToggleSteeringHeat,
                        modifier = Modifier
                            .size(width = steerTouchW, height = steerTouchH)
                            .offset(
                                x = fittedW * steeringAnchor.x - steerTouchW / 2,
                                y = fittedH * steeringAnchor.y - steerTouchH / 2,
                            ),
                    )
                }

                // 每座单一矢量聚焦胶囊（加热暖橙 / 通风冰蓝 / 关闭中性 + 3 格档位条）
                seatCenters.forEach { (position, anchor) ->
                    val seatCap = capabilities.seat(position)
                    if (!seatCap.any) return@forEach
                    val seatState = comfortState.seat(position)
                    val isSeatBusy = busy && activeActionLabel.contains(position.label)
                    val isSelected = selectedSeat == position

                    CabinSeatFocusNode(
                        shortLabel = seatNodeShortLabel(position),
                        fullLabel = position.label,
                        capabilities = seatCap,
                        state = seatState,
                        selected = isSelected,
                        busy = isSeatBusy,
                        onClick = {
                            RuiHaptics.tick(view)
                            pickedSeat = position
                        },
                        modifier = Modifier
                            .size(width = seatNodeW, height = seatNodeH)
                            .offset(
                                x = fittedW * anchor.x - seatNodeW / 2,
                                y = fittedH * anchor.y - seatNodeH / 2,
                            ),
                    )
                }
            }
        }

        // 底部固定高度专属控制台：切换座位绝不跳动上方座舱图，加热与通风一屏直选
        SeatControlDock(
            capabilities = capabilities,
            comfortState = comfortState,
            selectedSeat = selectedSeat,
            canRemoteControl = canRemoteControl,
            busy = busy,
            activeActionLabel = activeActionLabel,
            onSelectLevel = onSetSeatThermalLevel,
            onTurnOffAllSeats = onTurnOffAllSeats,
            onOpenCalibration = onOpenCalibration,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp)
                .height(dockHeight),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CabinSteeringHeatPill(
    active: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val fill by animateColorAsState(
        targetValue = if (active) {
            seatHeatFillColor(isDark)
        } else if (isDark) {
            scheme.surfaceContainerHigh.copy(alpha = 0.92f)
        } else {
            scheme.surfaceContainerLowest.copy(alpha = 0.96f)
        },
        animationSpec = tween(180),
        label = "steerPillBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) Color.White else scheme.onSurface,
        animationSpec = tween(180),
        label = "steerPillFg",
    )
    val borderColor = if (active) {
        Color.White.copy(alpha = 0.22f)
    } else {
        scheme.outlineVariant.copy(alpha = if (isDark) 0.55f else 0.72f)
    }

    Box(
        modifier = modifier
            .semantics {
                contentDescription = if (active) "方向盘加热已开启，点击关闭" else "方向盘加热已关闭，点击开启"
                role = Role.Button
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .alpha(if (enabled || busy) 1f else 0.52f)
                .ruiPressScale(interaction, pressedScale = 0.92f, enabled = enabled)
                .clip(RoundedCornerShape(14.dp))
                .background(fill)
                .border(0.85.dp, borderColor, RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (busy) {
                LoadingIndicator(
                    modifier = Modifier.size(14.dp),
                    color = contentColor,
                )
            } else {
                Icon(
                    imageVector = RuiIcons.SteeringWheel,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = if (active) "热" else "方向盘",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CabinSeatFocusNode(
    shortLabel: String,
    fullLabel: String,
    capabilities: SeatCapability,
    state: SeatThermalState,
    selected: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val reducedMotion = LocalReducedMotion.current
    val interaction = remember { MutableInteractionSource() }

    val isHeat = state.isActive && state.mode == SeatThermalMode.Heat
    val isVent = state.isActive && state.mode == SeatThermalMode.Vent
    val level = if (state.isActive) state.level.coerceIn(1, 3) else 0

    val focusScale by animateFloatAsState(
        targetValue = if (selected && !reducedMotion) 1.05f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
        label = "seatNodeFocusScale",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            isHeat -> seatHeatFillColor(isDark)
            isVent -> seatVentFillColor(isDark)
            selected && isDark -> scheme.surfaceContainerHighest.copy(alpha = 0.96f)
            selected -> scheme.surfaceContainerLowest
            isDark -> scheme.surfaceContainerHigh.copy(alpha = 0.88f)
            else -> scheme.surfaceContainerLowest.copy(alpha = 0.94f)
        },
        animationSpec = tween(180),
        label = "seatNodeBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (state.isActive) Color.White else scheme.onSurface,
        animationSpec = tween(180),
        label = "seatNodeFg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected && state.isActive -> Color.White.copy(alpha = 0.90f)
            selected -> scheme.primary
            state.isActive -> Color.White.copy(alpha = 0.24f)
            else -> scheme.outlineVariant.copy(alpha = if (isDark) 0.50f else 0.72f)
        },
        animationSpec = tween(160),
        label = "seatNodeBorder",
    )
    val borderWidth = if (selected) 2.dp else 0.85.dp
    val nodeShape = RoundedCornerShape(16.dp)
    val stateDesc = when {
        isHeat -> "${fullLabel}座椅加热${level}档"
        isVent -> "${fullLabel}座椅通风${level}档"
        else -> "${fullLabel}座椅未开启"
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = focusScale
                scaleY = focusScale
            }
            .ruiPressScale(interaction, pressedScale = 0.92f)
            .clip(nodeShape)
            .background(bgColor)
            .border(width = borderWidth, color = borderColor, shape = nodeShape)
            .semantics {
                contentDescription = if (selected) "$stateDesc，当前已选中" else "$stateDesc，点击调节"
                role = Role.RadioButton
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            LoadingIndicator(
                modifier = Modifier.size(20.dp),
                color = fgColor,
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                ) {
                    if (isHeat || isVent) {
                        Icon(
                            imageVector = if (isHeat) RuiIcons.SeatHeat else RuiIcons.SeatVent,
                            contentDescription = null,
                            tint = fgColor,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    Text(
                        text = shortLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (selected || state.isActive) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = fgColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                if (state.isActive) {
                    // 3 格精密档位微柱，档位一目了然
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (bar in 1..3) {
                            Box(
                                modifier = Modifier
                                    .size(width = 9.dp, height = 3.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (bar <= level) Color.White else Color.White.copy(alpha = 0.30f),
                                    ),
                            )
                        }
                    }
                } else {
                    // 未开启时以微缩线性图标清晰标明该座支持的温控能力
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (capabilities.heat) {
                            Icon(
                                imageVector = RuiIcons.SeatHeat,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant.copy(alpha = if (selected) 0.90f else 0.64f),
                                modifier = Modifier.size(12.dp),
                            )
                        }
                        if (capabilities.vent) {
                            Icon(
                                imageVector = RuiIcons.SeatVent,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant.copy(alpha = if (selected) 0.90f else 0.64f),
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeatControlDock(
    capabilities: CabinCapabilities,
    comfortState: CabinComfortState,
    selectedSeat: SeatPosition?,
    canRemoteControl: Boolean,
    busy: Boolean,
    activeActionLabel: String,
    onSelectLevel: (SeatPosition, SeatThermalMode, Int) -> Unit,
    onTurnOffAllSeats: () -> Unit,
    onOpenCalibration: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val cardShape = RoundedCornerShape(24.dp)
    val surfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
    val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }

    if (selectedSeat == null) {
        Row(
            modifier = modifier
                .clip(cardShape)
                .background(surfaceBrush)
                .border(0.75.dp, borderBrush, cardShape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (capabilities.steeringHeat) "仅配备方向盘加热" else "未检出座椅温控硬件",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "如实车已配备座椅加热或通风，可点右侧校准",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val calInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .ruiPressScale(calInteraction, pressedScale = 0.94f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.secondaryContainer)
                    .clickable(
                        interactionSource = calInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onOpenCalibration,
                    )
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "手动校准",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSecondaryContainer,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        return
    }

    val seatState = comfortState.seat(selectedSeat)
    val isHeat = seatState.isActive && seatState.mode == SeatThermalMode.Heat
    val isVent = seatState.isActive && seatState.mode == SeatThermalMode.Vent
    val isSelectedSeatBusy = busy && activeActionLabel.contains(selectedSeat.label)

    val statusText = when {
        isHeat -> "加热 ${seatState.level} 档"
        isVent -> "通风 ${seatState.level} 档"
        else -> "已关闭"
    }
    val statusBg = when {
        isHeat -> seatHeatAccentColor(isDark).copy(alpha = if (isDark) 0.18f else 0.11f)
        isVent -> seatVentAccentColor(isDark).copy(alpha = if (isDark) 0.18f else 0.11f)
        else -> scheme.surfaceContainerHigh
    }
    val statusFg = when {
        isHeat -> seatHeatAccentColor(isDark)
        isVent -> seatVentAccentColor(isDark)
        else -> scheme.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .clip(cardShape)
            .background(surfaceBrush)
            .border(0.75.dp, borderBrush, cardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶栏：当前聚焦座位名称 + 冷暖状态胶囊 + 全关 / 校准
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${selectedSeat.label}座椅",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(statusBg)
                    .padding(horizontal = 8.dp, vertical = 2.5.dp),
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = statusFg,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (isSelectedSeatBusy) {
                LoadingIndicator(
                    modifier = Modifier.size(15.dp),
                    color = statusFg,
                )
            }
            Spacer(modifier = Modifier.weight(1f))

            if (comfortState.hasAnySeatActive && canRemoteControl) {
                val offAllInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .ruiPressScale(offAllInteraction, pressedScale = 0.94f, enabled = !busy)
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceContainerHigh)
                        .clickable(
                            interactionSource = offAllInteraction,
                            indication = null,
                            enabled = !busy,
                            role = Role.Button,
                            onClick = onTurnOffAllSeats,
                        )
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "全关",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = if (busy) scheme.onSurfaceVariant.copy(alpha = 0.45f) else scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            val calInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .ruiPressScale(calInteraction, pressedScale = 0.94f)
                    .clickable(
                        interactionSource = calInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onOpenCalibration,
                    )
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "校准",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // 直控区：同屏直接调节当前座位的「加热」与「通风」档位（单点直达，零来回切换）
        AnimatedContent(
            targetState = selectedSeat,
            transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
            label = "seatDockTargetSwitch",
        ) { targetPos ->
            val targetCap = capabilities.seat(targetPos)
            val targetState = comfortState.seat(targetPos)
            val heatLevel = if (targetState.isActive && targetState.mode == SeatThermalMode.Heat) {
                targetState.level.coerceIn(1, 3)
            } else {
                0
            }
            val ventLevel = if (targetState.isActive && targetState.mode == SeatThermalMode.Vent) {
                targetState.level.coerceIn(1, 3)
            } else {
                0
            }
            val rowControlsEnabled = canRemoteControl && !busy

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (targetCap.heat) {
                    SeatThermalControlRow(
                        mode = SeatThermalMode.Heat,
                        icon = RuiIcons.SeatHeat,
                        activeLevel = heatLevel,
                        otherModeActive = ventLevel > 0,
                        enabled = rowControlsEnabled,
                        onSelectLevel = { lv ->
                            if (lv != heatLevel) {
                                onSelectLevel(targetPos, SeatThermalMode.Heat, lv)
                            }
                        },
                    )
                }
                if (targetCap.vent) {
                    SeatThermalControlRow(
                        mode = SeatThermalMode.Vent,
                        icon = RuiIcons.SeatVent,
                        activeLevel = ventLevel,
                        otherModeActive = heatLevel > 0,
                        enabled = rowControlsEnabled,
                        onSelectLevel = { lv ->
                            if (lv != ventLevel) {
                                onSelectLevel(targetPos, SeatThermalMode.Vent, lv)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SeatThermalControlRow(
    mode: SeatThermalMode,
    icon: ImageVector,
    activeLevel: Int,
    otherModeActive: Boolean,
    enabled: Boolean,
    onSelectLevel: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val isHeat = mode == SeatThermalMode.Heat
    val activeFill = if (isHeat) seatHeatFillColor(isDark) else seatVentFillColor(isDark)
    val accentTint = if (isHeat) seatHeatAccentColor(isDark) else seatVentAccentColor(isDark)
    val levels = remember { listOf(0 to "关", 1 to "1档", 2 to "2档", 3 to "3档") }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.width(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (activeLevel > 0) accentTint else scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = mode.label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (activeLevel > 0) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (activeLevel > 0) accentTint else scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            levels.forEachIndexed { idx, (lv, label) ->
                val isActiveGear = lv > 0 && activeLevel == lv
                val isOffSelected = lv == 0 && activeLevel == 0 && !otherModeActive
                val shape = when (idx) {
                    0 -> RoundedCornerShape(topStart = 13.dp, bottomStart = 13.dp, topEnd = 6.dp, bottomEnd = 6.dp)
                    levels.lastIndex -> RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 13.dp, bottomEnd = 13.dp)
                    else -> RoundedCornerShape(6.dp)
                }
                val bg by animateColorAsState(
                    targetValue = when {
                        isActiveGear -> activeFill
                        isOffSelected -> scheme.surfaceContainerHighest
                        else -> scheme.surfaceContainer
                    },
                    animationSpec = tween(150),
                    label = "seatRowGearBg",
                )
                val fg by animateColorAsState(
                    targetValue = when {
                        isActiveGear -> Color.White
                        isOffSelected -> scheme.onSurface
                        else -> scheme.onSurfaceVariant
                    },
                    animationSpec = tween(150),
                    label = "seatRowGearFg",
                )
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .alpha(if (enabled || isActiveGear) 1f else 0.50f)
                        .ruiPressScale(interaction, pressedScale = 0.94f, enabled = enabled)
                        .clip(shape)
                        .background(bg)
                        .semantics { role = Role.RadioButton }
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            enabled = enabled,
                            onClick = { onSelectLevel(lv) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isActiveGear || isOffSelected) FontWeight.SemiBold else FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = fg,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CabinClimatePane(
    isAcOn: Boolean,
    targetTempC: Double?,
    cabinTempC: Double?,
    frontDefrostOn: Boolean,
    rearDefrostOn: Boolean,
    airPurifyOn: Boolean,
    capabilities: CabinCapabilities,
    isLegacyV2: Boolean,
    canRemoteControl: Boolean,
    busy: Boolean,
    activeActionLabel: String,
    onSubmitClimate: (turnOn: Boolean, tempC: Double, minutes: Int, frontDefrost: Boolean, airPurify: Boolean) -> Unit,
    onQuickCool: (minutes: Int) -> Unit,
    onQuickHeat: (minutes: Int) -> Unit,
    onToggleFrontDefrost: (Boolean) -> Unit,
    onToggleRearDefrost: (Boolean) -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current

    val syncedTemp = snapClimateTempC(targetTempC ?: 24.0)
    val syncedFrontDefrost = capabilities.frontDefrost && frontDefrostOn
    val syncedAirPurify = capabilities.airPurify && airPurifyOn

    var targetTemp by remember(targetTempC) { mutableDoubleStateOf(syncedTemp) }
    var durationIdx by rememberSaveable { mutableIntStateOf(1) }
    var frontDefrostDraft by remember(frontDefrostOn, capabilities.frontDefrost) { mutableStateOf(syncedFrontDefrost) }
    var airPurifyDraft by remember(airPurifyOn, capabilities.airPurify) { mutableStateOf(syncedAirPurify) }

    val durationOptions = remember { listOf(10, 15, 30) }
    val durationLabels = remember { listOf("10 分钟", "15 分钟", "30 分钟") }
    val selectedDuration = durationOptions[durationIdx]
    val hasPendingChange = isAcOn && (
        abs(targetTemp - syncedTemp) >= 0.25 ||
            frontDefrostDraft != syncedFrontDefrost ||
            airPurifyDraft != syncedAirPurify
        )
    val climateDrawable = if (isDark) R.drawable.cabin_climate_dark else R.drawable.cabin_climate_light

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(modifier = Modifier.height(2.dp))

            // 1. 顶部座舱状态与官方中控视觉
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isAcOn) scheme.tertiary else scheme.outlineVariant),
                    )
                    Text(
                        text = buildString {
                            cabinTempC?.let { append("车内 ${String.format(Locale.US, "%.1f", it)}°C · ") }
                            append(if (isAcOn) "空调运行中" else "空调已关闭")
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Image(
                    painter = painterResource(id = climateDrawable),
                    contentDescription = "座舱空调视图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(750f / 385f),
                )
            }

            // 2. 温控主卡（自研冷暖精密滑块 + 5 点刻度标尺 + 步进旋钮，零 31 麻点噪声）
            if (capabilities.supportsCustomClimateTemp) {
                CabinTemperatureControlCard(
                    targetTemp = targetTemp,
                    onTempChange = { next ->
                        val snapped = snapClimateTempC(next)
                        if (abs(snapped - targetTemp) >= 0.25) {
                            RuiHaptics.tick(view)
                            targetTemp = snapped
                        }
                    },
                )
            } else {
                val cardShape = RoundedCornerShape(22.dp)
                val surfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
                val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(surfaceBrush)
                        .border(0.75.dp, borderBrush, cardShape)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (isAcOn) "空调已开启" else "空调已关闭",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = if (isLegacyV2) {
                            "二代平台空调协议参数待适配，建议优先用首页「远程启动」"
                        } else {
                            "当前平台支持远程一键开关空调"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }

            if (capabilities.supportsCustomClimateTemp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "运行时长",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                    RuiConnectedSelectorRow(
                        options = durationLabels,
                        selectedIndex = durationIdx,
                        onSelect = { durationIdx = it },
                    )
                }
            }

            // 3. 极速温控与除霜净化芯片（严格按本车能力显示）
            val chipItems = buildList {
                if (capabilities.quickCool) {
                    add(
                        CabinQuickChipSpec(
                            icon = RuiIcons.Snowflake,
                            label = "极速降温",
                            subtitle = "18°C 强冷",
                            active = false,
                            busy = busy && activeActionLabel.contains("降温"),
                            onClick = { onQuickCool(selectedDuration) },
                        ),
                    )
                }
                if (capabilities.quickHeat) {
                    add(
                        CabinQuickChipSpec(
                            icon = RuiIcons.HeatWave,
                            label = "极速升温",
                            subtitle = "28°C 强暖",
                            active = false,
                            busy = busy && activeActionLabel.contains("制热"),
                            onClick = { onQuickHeat(selectedDuration) },
                        ),
                    )
                }
                if (capabilities.frontDefrost) {
                    add(
                        CabinQuickChipSpec(
                            icon = RuiIcons.DefrostFront,
                            label = "前挡除霜",
                            subtitle = if (frontDefrostDraft) "已选同步" else "一键除雾",
                            active = frontDefrostDraft,
                            busy = busy && activeActionLabel.contains("前挡"),
                            onClick = {
                                if (isAcOn) {
                                    onToggleFrontDefrost(!frontDefrostOn)
                                } else {
                                    RuiHaptics.tick(view)
                                    frontDefrostDraft = !frontDefrostDraft
                                }
                            },
                        ),
                    )
                }
                if (capabilities.rearDefrost) {
                    add(
                        CabinQuickChipSpec(
                            icon = RuiIcons.DefrostRear,
                            label = "后挡除霜",
                            subtitle = if (rearDefrostOn) "加热中" else "已关闭",
                            active = rearDefrostOn,
                            busy = busy && activeActionLabel.contains("后挡"),
                            onClick = { onToggleRearDefrost(!rearDefrostOn) },
                        ),
                    )
                }
                if (capabilities.airPurify) {
                    add(
                        CabinQuickChipSpec(
                            icon = RuiIcons.AirPurify,
                            label = "空气净化",
                            subtitle = if (airPurifyDraft) "随空调开启" else "未开启",
                            active = airPurifyDraft,
                            busy = false,
                            onClick = {
                                RuiHaptics.tick(view)
                                airPurifyDraft = !airPurifyDraft
                            },
                        ),
                    )
                }
            }

            if (chipItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "座舱快捷功能",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                    chipItems.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { item ->
                                CabinQuickChipCard(
                                    spec = item,
                                    enabled = canRemoteControl && !busy,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }

        // 底部原生 M3E 空调主控按钮栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isAcOn) {
                FilledTonalButton(
                    onClick = { onSubmitClimate(false, targetTemp, selectedDuration, false, false) },
                    enabled = canRemoteControl && !busy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                    shapes = ButtonDefaults.shapes(),
                    elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) {
                    Text("关闭空调", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
                if (capabilities.supportsCustomClimateTemp && hasPendingChange) {
                    Button(
                        onClick = {
                            onSubmitClimate(true, targetTemp, selectedDuration, frontDefrostDraft, airPurifyDraft)
                        },
                        enabled = canRemoteControl && !busy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                        shapes = ButtonDefaults.shapes(),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                    ) {
                        Text(
                            "应用 ${String.format(Locale.US, "%.1f", targetTemp)}°C",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            } else {
                Button(
                    onClick = {
                        onSubmitClimate(true, targetTemp, selectedDuration, frontDefrostDraft, airPurifyDraft)
                    },
                    enabled = canRemoteControl && !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shapes = ButtonDefaults.shapes(),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) {
                    Text(
                        if (capabilities.supportsCustomClimateTemp) {
                            "开启空调 · ${String.format(Locale.US, "%.1f", targetTemp)}°C"
                        } else {
                            "开启空调"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * 汽车级精密温度控制主卡：
 * - 上段：左右 0.5°C 步进按钮 + 等宽大字温度读数 + 语义冷暖分区标签；
 * - 中段：无麻点冷暖连续滑轨（冰蓝 → 舒适中性 → 暖橙渐变，双环旋钮跟手零断层，零阴影）；
 * - 下段：5 点可点击快捷刻度标尺（16° / 20° / 24° / 28° / 32°）。
 */
@Composable
private fun CabinTemperatureControlCard(
    targetTemp: Double,
    onTempChange: (Double) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val cardShape = RoundedCornerShape(24.dp)
    val surfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
    val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
    val tempFraction = climateTempFraction(targetTemp)
    val thermalTint = interpolateClimateColor(tempFraction, isDark)
    val zoneLabel = climateThermalZoneLabel(targetTemp)
    val presetMarks = remember { listOf(16.0, 20.0, 24.0, 28.0, 32.0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(surfaceBrush)
            .border(0.75.dp, borderBrush, cardShape)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. 步进旋钮 + 大字温度 + 冷暖语义胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CabinTempStepButton(
                icon = RuiIcons.Minus,
                contentDescription = "降低温度",
                enabled = targetTemp > CLIMATE_MIN_TEMP_C,
                onStep = { onTempChange(targetTemp - 0.5) },
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", targetTemp),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 40.sp,
                            lineHeight = 44.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-1.0).sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = "°C",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(thermalTint.copy(alpha = if (isDark) 0.18f else 0.12f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = zoneLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = thermalTint,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            CabinTempStepButton(
                icon = RuiIcons.Plus,
                contentDescription = "升高温度",
                enabled = targetTemp < CLIMATE_MAX_TEMP_C,
                onStep = { onTempChange(targetTemp + 0.5) },
            )
        }

        // 2. 自研平滑冷暖温控轨道（零 31 颗密集刻度麻点、零阴影、水平跟手不抢垂直滚动）
        CabinThermalSlider(
            value = targetTemp,
            onValueChange = onTempChange,
            modifier = Modifier.fillMaxWidth(),
        )

        // 3. 5 点精密刻度标尺（点击任意刻度直接跳至对应温度）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            presetMarks.forEach { mark ->
                val isClosest = abs(targetTemp - mark) <= 0.75
                val markInteraction = remember(mark) { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = markInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = { onTempChange(mark) },
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = if (isClosest) 2.dp else 1.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(
                                if (isClosest) thermalTint else scheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                    )
                    Text(
                        text = "${mark.roundToInt()}°",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (isClosest) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (isClosest) scheme.onSurface else scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun CabinThermalSlider(
    value: Double,
    onValueChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val latestOnChange by rememberUpdatedState(onValueChange)

    var widthPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(climateTempFraction(value)) }

    val committedFraction = climateTempFraction(value)
    val displayFraction = if (isDragging) dragFraction else committedFraction
    val thumbDiameter by animateDpAsState(
        targetValue = if (isDragging) 28.dp else 24.dp,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 620f),
        label = "climateThumbSize",
    )

    val coolColor = climateCoolColor(isDark)
    val midColor = climateComfortColor(isDark)
    val warmColor = climateWarmColor(isDark)
    val activeTint = interpolateClimateColor(displayFraction, isDark)
    val grooveColor = scheme.surfaceContainerHighest
    val grooveOutline = scheme.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.55f)
    val thumbCenterColor = if (isDark) Color(0xFFF8FAFC) else Color.White

    Box(
        modifier = modifier
            .height(44.dp)
            .onSizeChanged { widthPx = it.width }
            .semantics {
                contentDescription = "目标温度 ${String.format(Locale.US, "%.1f", value)} 度，可左右拖动调节"
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        if (widthPx <= 0) return@detectTapGestures
                        val padPx = 16.dp.toPx()
                        val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
                        val f = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                        latestOnChange(climateTempFromFraction(f))
                    },
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (widthPx <= 0) return@detectHorizontalDragGestures
                        val padPx = 16.dp.toPx()
                        val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
                        val f = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                        isDragging = true
                        dragFraction = f
                        latestOnChange(climateTempFromFraction(f))
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        if (widthPx <= 0) return@detectHorizontalDragGestures
                        val padPx = 16.dp.toPx()
                        val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
                        val f = ((change.position.x - padPx) / usable).coerceIn(0f, 1f)
                        dragFraction = f
                        latestOnChange(climateTempFromFraction(f))
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padX = 16.dp.toPx()
            val trackLeft = padX
            val trackRight = (size.width - padX).coerceAtLeast(trackLeft + 1f)
            val trackW = trackRight - trackLeft
            val trackH = 12.dp.toPx()
            val trackTop = (size.height - trackH) / 2f
            val cornerR = CornerRadius(trackH / 2f, trackH / 2f)

            // 1. 柔和中性底轨 + 极细凹槽描边
            drawRoundRect(
                color = grooveColor,
                topLeft = Offset(trackLeft, trackTop),
                size = Size(trackW, trackH),
                cornerRadius = cornerR,
            )
            drawRoundRect(
                color = grooveOutline,
                topLeft = Offset(trackLeft, trackTop),
                size = Size(trackW, trackH),
                cornerRadius = cornerR,
                style = Stroke(width = 0.75.dp.toPx()),
            )

            // 2. 全轨冷暖物理光谱渐变，仅渲染至当前旋钮中心，绝不割裂断层
            val thumbCenterX = trackLeft + trackW * displayFraction
            val fillWidth = (thumbCenterX - trackLeft).coerceAtLeast(trackH)
            val spectrumBrush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to coolColor,
                    0.48f to midColor,
                    1.0f to warmColor,
                ),
                startX = trackLeft,
                endX = trackRight,
            )
            drawRoundRect(
                brush = spectrumBrush,
                topLeft = Offset(trackLeft, trackTop),
                size = Size(fillWidth.coerceAtMost(trackW), trackH),
                cornerRadius = cornerR,
            )

            // 3. 汽车级精密双环旋钮（零投影，外环颜色实时跟随当前温度色相）
            val thumbRadius = thumbDiameter.toPx() / 2f
            val thumbCenter = Offset(thumbCenterX, size.height / 2f)
            drawCircle(
                color = thumbCenterColor,
                radius = thumbRadius,
                center = thumbCenter,
            )
            drawCircle(
                color = activeTint,
                radius = thumbRadius - 1.5.dp.toPx(),
                center = thumbCenter,
                style = Stroke(width = 3.dp.toPx()),
            )
            drawCircle(
                color = activeTint,
                radius = 3.dp.toPx(),
                center = thumbCenter,
            )
        }
    }
}

private data class CabinQuickChipSpec(
    val icon: ImageVector,
    val label: String,
    val subtitle: String,
    val active: Boolean,
    val busy: Boolean,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CabinQuickChipCard(
    spec: CabinQuickChipSpec,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    val surfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
    val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
    val bgColor = if (spec.active) scheme.primary else Color.Transparent
    val fgColor = if (spec.active) scheme.onPrimary else scheme.onSurface
    val subColor = if (spec.active) scheme.onPrimary.copy(alpha = 0.78f) else scheme.onSurfaceVariant

    Row(
        modifier = modifier
            .heightIn(min = 58.dp)
            .alpha(if (enabled || spec.busy) 1f else 0.55f)
            .ruiPressScale(interaction, pressedScale = 0.96f, enabled = enabled)
            .clip(shape)
            .then(
                if (spec.active) {
                    Modifier.background(bgColor)
                } else {
                    Modifier
                        .background(surfaceBrush)
                        .border(0.75.dp, borderBrush, shape)
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = spec.onClick,
            )
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (spec.busy) {
            LoadingIndicator(
                modifier = Modifier.size(19.dp),
                color = fgColor,
            )
        } else {
            Icon(
                painter = rememberVectorPainter(spec.icon),
                contentDescription = null,
                tint = { fgColor },
                modifier = Modifier.size(20.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = spec.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = subColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CabinTempStepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onStep: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val latestOnStep by rememberUpdatedState(onStep)

    Box(
        modifier = Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.36f)
            .ruiPressScale(interaction, pressedScale = 0.90f, enabled = enabled)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.50f), CircleShape)
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Button
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interaction.tryEmit(press)
                        latestOnStep()
                        coroutineScope {
                            val repeatJob = launch {
                                delay(360L)
                                while (true) {
                                    latestOnStep()
                                    delay(90L)
                                }
                            }
                            val released = tryAwaitRelease()
                            repeatJob.cancel()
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
            modifier = Modifier.size(19.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeatCalibrationInlinePane(
    currentOverride: SeatLayoutOverride,
    capabilities: CabinCapabilities,
    onSelect: (SeatLayoutOverride) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val options = remember {
        listOf(
            SeatLayoutOverride.Auto to "优先按实车权限树、车况遥测与空调状态自动识别",
            SeatLayoutOverride.FrontOnly to "仅显示主驾与副驾（适合低配车后排误报 0）",
            SeatLayoutOverride.FourSeats to "强制显示前排 + 二排左右共四座",
            SeatLayoutOverride.SixSeats to "切换 2+2+2 六座俯视图并显示三排座椅",
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "座椅配置校准",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurface,
        )
        Text(
            text = "当前识别方式：${capabilities.sourceLabel}。可为当前车辆单独固定座椅规格。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            options.forEachIndexed { idx, (mode, summary) ->
                RuiSegmentedActionRow(
                    title = mode.label,
                    summary = summary,
                    trailingText = if (mode == currentOverride) "当前" else null,
                    selected = mode == currentOverride,
                    index = idx,
                    count = options.size,
                    onClick = { onSelect(mode) },
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        FilledTonalButton(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shapes = ButtonDefaults.shapes(),
            elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            Text("完成", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        }
    }
}
