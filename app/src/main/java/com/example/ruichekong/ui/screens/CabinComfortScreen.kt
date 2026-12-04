package com.example.ruichekong.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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

private val SeatHeatGlowTint = Color(0xFFFF7A45)
private val SeatVentGlowTint = Color(0xFF38BDF8)

private data class OfficialSeatAnchor(
    val x: Float,
    val heatY: Float,
    val ventY: Float,
    val singleY: Float,
)

// 去掉底部面板后俯视座舱拥有全高画布，按官方 5 座 (900x1383) 与 6 座 (581x1100) 精确校准双图标间距
private val FIVE_SEAT_STEERING_ANCHOR = 0.275f to 0.152f
private val FIVE_SEAT_ANCHORS: Map<SeatPosition, OfficialSeatAnchor> = mapOf(
    SeatPosition.Driver to OfficialSeatAnchor(x = 0.275f, heatY = 0.292f, ventY = 0.412f, singleY = 0.352f),
    SeatPosition.Passenger to OfficialSeatAnchor(x = 0.725f, heatY = 0.292f, ventY = 0.412f, singleY = 0.352f),
    SeatPosition.RearLeft to OfficialSeatAnchor(x = 0.268f, heatY = 0.652f, ventY = 0.772f, singleY = 0.712f),
    SeatPosition.RearCenter to OfficialSeatAnchor(x = 0.500f, heatY = 0.652f, ventY = 0.772f, singleY = 0.712f),
    SeatPosition.RearRight to OfficialSeatAnchor(x = 0.732f, heatY = 0.652f, ventY = 0.772f, singleY = 0.712f),
)

private val SIX_SEAT_STEERING_ANCHOR = 0.262f to 0.108f
private val SIX_SEAT_ANCHORS: Map<SeatPosition, OfficialSeatAnchor> = mapOf(
    SeatPosition.Driver to OfficialSeatAnchor(x = 0.262f, heatY = 0.204f, ventY = 0.312f, singleY = 0.258f),
    SeatPosition.Passenger to OfficialSeatAnchor(x = 0.738f, heatY = 0.204f, ventY = 0.312f, singleY = 0.258f),
    SeatPosition.RearLeft to OfficialSeatAnchor(x = 0.262f, heatY = 0.488f, ventY = 0.596f, singleY = 0.542f),
    SeatPosition.RearRight to OfficialSeatAnchor(x = 0.738f, heatY = 0.488f, ventY = 0.596f, singleY = 0.542f),
    SeatPosition.ThirdLeft to OfficialSeatAnchor(x = 0.348f, heatY = 0.778f, ventY = 0.882f, singleY = 0.830f),
    SeatPosition.ThirdRight to OfficialSeatAnchor(x = 0.652f, heatY = 0.778f, ventY = 0.882f, singleY = 0.830f),
)

@DrawableRes
private fun officialSteeringHeatIconRes(active: Boolean, isDark: Boolean): Int = when {
    active -> R.drawable.cabin_steering_heat_on
    isDark -> R.drawable.cabin_steering_heat_off_dark
    else -> R.drawable.cabin_steering_heat_off_light
}

/** 官方座椅加热图标严格随档位变化：1/2/3 档分别点亮 1/2/3 条白色热浪。 */
@DrawableRes
private fun officialSeatHeatIconRes(level: Int, isDark: Boolean): Int = when (level) {
    1 -> R.drawable.cabin_seat_heat_1
    2 -> R.drawable.cabin_seat_heat_2
    3 -> R.drawable.cabin_seat_heat_3
    else -> if (isDark) R.drawable.cabin_seat_heat_off_dark else R.drawable.cabin_seat_heat_off_light
}

/** 官方座椅通风图标严格随档位变化：1/2/3 档分别实心点亮 1/2/3 片风叶。 */
@DrawableRes
private fun officialSeatVentIconRes(level: Int, isDark: Boolean): Int = when (level) {
    1 -> R.drawable.cabin_seat_vent_1
    2 -> R.drawable.cabin_seat_vent_2
    3 -> R.drawable.cabin_seat_vent_3
    else -> if (isDark) R.drawable.cabin_seat_vent_off_dark else R.drawable.cabin_seat_vent_off_light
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

/** 默认聚焦座位辅助函数（供座椅能力探测与单测复用）。 */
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
 * - 座椅页回归纯净官方直点循环样式（去掉底部面板与生硬选中框），单点即「3档 → 2档 → 1档 → 关闭」，图标随档位平滑过渡并带按压回弹与克制冷暖微光；
 * - 空调页采用与座舱图无缝一体化的无框大字温控区 + 极简净色胶囊滑条，彻底消除卡片与彩色条造成的割裂感。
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
                .fillMaxHeight(0.84f),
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
 * 纯净官方俯视座椅直控页（无底部大面板、无选中外框）：
 * - 官方圆形图标严格随档位点亮（1/2/3 条白色热浪 / 1/2/3 片实心风叶）；
 * - 单点即循环「3档 → 2档 → 1档 → 关」，附按压弹簧回弹、丝滑淡入过渡与克制冷暖微光。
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
    val scheme = MaterialTheme.colorScheme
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
    val seatAnchors = if (useSixSeatCanvas) SIX_SEAT_ANCHORS else FIVE_SEAT_ANCHORS

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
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
            val buttonSize = if (useSixSeatCanvas) 46.dp else 48.dp
            val glowSize = buttonSize + 24.dp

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

                // 方向盘加热官方圆钮（单点直控）
                if (capabilities.steeringHeat) {
                    val steerBusy = busy && activeActionLabel.contains("方向盘")
                    val steerOn = comfortState.steeringHeatOn
                    if (steerOn) {
                        SeatButtonRadialGlow(
                            color = SeatHeatGlowTint,
                            alpha = 0.22f,
                            modifier = Modifier
                                .size(glowSize)
                                .offset(
                                    x = fittedW * steeringAnchor.first - glowSize / 2,
                                    y = fittedH * steeringAnchor.second - glowSize / 2,
                                ),
                        )
                    }
                    OfficialSeatDirectIconButton(
                        iconRes = officialSteeringHeatIconRes(active = steerOn, isDark = isDark),
                        contentDescription = if (steerOn) "方向盘加热已开启，点击关闭" else "方向盘加热已关闭，点击开启",
                        active = steerOn,
                        busy = steerBusy,
                        enabled = canRemoteControl && !busy,
                        onClick = onToggleSteeringHeat,
                        modifier = Modifier
                            .size(buttonSize)
                            .offset(
                                x = fittedW * steeringAnchor.first - buttonSize / 2,
                                y = fittedH * steeringAnchor.second - buttonSize / 2,
                            ),
                    )
                }

                // 各座位加热 / 通风官方圆钮：单点即循环 3档 → 2档 → 1档 → 关闭
                seatAnchors.forEach { (position, anchor) ->
                    val seatCap = capabilities.seat(position)
                    if (!seatCap.any) return@forEach
                    val seatState = comfortState.seat(position)
                    val heatLevel = if (seatState.mode == SeatThermalMode.Heat && seatState.isActive) seatState.level.coerceIn(1, 3) else 0
                    val ventLevel = if (seatState.mode == SeatThermalMode.Vent && seatState.isActive) seatState.level.coerceIn(1, 3) else 0
                    val bothEquipped = seatCap.heat && seatCap.vent

                    if (seatCap.heat) {
                        val yFrac = if (bothEquipped) anchor.heatY else anchor.singleY
                        val isSeatBusy = busy && activeActionLabel.contains(position.label) && activeActionLabel.contains("加热")
                        if (heatLevel > 0) {
                            SeatButtonRadialGlow(
                                color = SeatHeatGlowTint,
                                alpha = 0.12f + 0.05f * heatLevel,
                                modifier = Modifier
                                    .size(glowSize)
                                    .offset(
                                        x = fittedW * anchor.x - glowSize / 2,
                                        y = fittedH * yFrac - glowSize / 2,
                                    ),
                            )
                        }
                        OfficialSeatDirectIconButton(
                            iconRes = officialSeatHeatIconRes(level = heatLevel, isDark = isDark),
                            contentDescription = "${position.label}座椅加热，当前${if (heatLevel > 0) "${heatLevel}档" else "关闭"}，点击切换档位",
                            active = heatLevel > 0,
                            busy = isSeatBusy,
                            enabled = canRemoteControl && !busy,
                            onClick = {
                                val nextLv = nextSeatThermalLevel(seatState, SeatThermalMode.Heat)
                                onSetSeatThermalLevel(position, SeatThermalMode.Heat, nextLv)
                            },
                            modifier = Modifier
                                .size(buttonSize)
                                .offset(
                                    x = fittedW * anchor.x - buttonSize / 2,
                                    y = fittedH * yFrac - buttonSize / 2,
                                ),
                        )
                    }

                    if (seatCap.vent) {
                        val yFrac = if (bothEquipped) anchor.ventY else anchor.singleY
                        val isSeatBusy = busy && activeActionLabel.contains(position.label) && activeActionLabel.contains("通风")
                        if (ventLevel > 0) {
                            SeatButtonRadialGlow(
                                color = SeatVentGlowTint,
                                alpha = 0.12f + 0.05f * ventLevel,
                                modifier = Modifier
                                    .size(glowSize)
                                    .offset(
                                        x = fittedW * anchor.x - glowSize / 2,
                                        y = fittedH * yFrac - glowSize / 2,
                                    ),
                            )
                        }
                        OfficialSeatDirectIconButton(
                            iconRes = officialSeatVentIconRes(level = ventLevel, isDark = isDark),
                            contentDescription = "${position.label}座椅通风，当前${if (ventLevel > 0) "${ventLevel}档" else "关闭"}，点击切换档位",
                            active = ventLevel > 0,
                            busy = isSeatBusy,
                            enabled = canRemoteControl && !busy,
                            onClick = {
                                val nextLv = nextSeatThermalLevel(seatState, SeatThermalMode.Vent)
                                onSetSeatThermalLevel(position, SeatThermalMode.Vent, nextLv)
                            },
                            modifier = Modifier
                                .size(buttonSize)
                                .offset(
                                    x = fittedW * anchor.x - buttonSize / 2,
                                    y = fittedH * yFrac - buttonSize / 2,
                                ),
                        )
                    }
                }
            }
        }

        // 底部极简无卡片轻操作栏（零臃肿面板，不侵占座舱图空间）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            if (!capabilities.hasAnySeatThermal) {
                Text(
                    text = if (capabilities.steeringHeat) "仅检出方向盘加热" else "未检出座椅温控",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            } else if (comfortState.hasAnySeatActive && canRemoteControl) {
                val offAllInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .alpha(if (busy) 0.50f else 1f)
                        .ruiPressScale(offAllInteraction, pressedScale = 0.94f, enabled = !busy)
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainerHigh)
                        .clickable(
                            interactionSource = offAllInteraction,
                            indication = null,
                            enabled = !busy,
                            role = Role.Button,
                            onClick = onTurnOffAllSeats,
                        )
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "全部关闭",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            val calInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .ruiPressScale(calInteraction, pressedScale = 0.94f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainerLow)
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
                    text = if (capabilities.hasAnySeatThermal) "座椅校准" else "手动校准",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun SeatButtonRadialGlow(
    color: Color,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    color.copy(alpha = alpha),
                    color.copy(alpha = alpha * 0.35f),
                    Color.Transparent,
                ),
                center = center,
                radius = size.minDimension / 2f,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OfficialSeatDirectIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    active: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .alpha(if (enabled || busy) 1f else 0.56f)
            .ruiPressScale(interaction, pressedScale = 0.88f, enabled = enabled)
            .clip(CircleShape)
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Button
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(
            targetState = iconRes,
            animationSpec = tween(160),
            label = "officialSeatIconCrossfade",
        ) { res ->
            Image(
                painter = painterResource(id = res),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (busy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(if (active) Color.Black.copy(alpha = 0.24f) else scheme.surface.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator(
                    modifier = Modifier.size(20.dp),
                    color = if (active) Color.White else scheme.onSurface,
                )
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

    val handleTempChange: (Double) -> Unit = { next ->
        val snapped = snapClimateTempC(next)
        if (abs(snapped - targetTemp) >= 0.25) {
            RuiHaptics.tick(view)
            targetTemp = snapped
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. 一体化无框展厅温控主视觉（中控实景 + 居中大字温度 + 净色胶囊滑条无缝衔接，零外框割裂感）
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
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

                Spacer(modifier = Modifier.height(6.dp))

                Image(
                    painter = painterResource(id = climateDrawable),
                    contentDescription = "座舱空调视图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(750f / 385f),
                )

                if (capabilities.supportsCustomClimateTemp) {
                    Spacer(modifier = Modifier.height(6.dp))

                    // 无框大字等宽温度与对称步进钮
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CabinTempStepButton(
                            icon = RuiIcons.Minus,
                            contentDescription = "降低温度",
                            enabled = targetTemp > CLIMATE_MIN_TEMP_C,
                            onStep = { handleTempChange(targetTemp - 0.5) },
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.1f", targetTemp),
                                    style = MaterialTheme.typography.displayMedium.copy(
                                        fontSize = 46.sp,
                                        lineHeight = 50.sp,
                                        fontWeight = FontWeight.Medium,
                                        letterSpacing = (-1.6).sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = "°C",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Normal,
                                    ),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(bottom = 7.dp),
                                )
                            }
                            Text(
                                text = climateThermalZoneLabel(targetTemp),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        CabinTempStepButton(
                            icon = RuiIcons.Plus,
                            contentDescription = "升高温度",
                            enabled = targetTemp < CLIMATE_MAX_TEMP_C,
                            onStep = { handleTempChange(targetTemp + 0.5) },
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 极简净色精密胶囊温控条（零 31 麻点、零突兀彩虹渐变、零外凸牛眼圆点）
                    CabinMonochromePillSlider(
                        value = targetTemp,
                        onValueChange = handleTempChange,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isAcOn) "空调已开启" else "空调已关闭",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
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

            // 极速温控与除霜净化芯片（严格按本车能力显示）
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
                .padding(horizontal = 20.dp, vertical = 12.dp),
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
 * 极简净色精密胶囊温控条（与黑灰展厅座舱完全同源，彻底消除割裂感）：
 * - 36dp 全圆角凹槽 + 纯正主题主色平滑填充 + 尾端内嵌阻尼握把细线（零 31 麻点、零外凸牛眼圆点、零投影）；
 * - 左右内嵌 `16°` 与 `32°` 轻刻度，随填充进度自动切换高对比文字色；
 * - 水平拖动跟手不抢外层垂直滚动，支持点击任意位置直达，每 0.5°C 触觉棘轮反馈。
 */
@Composable
private fun CabinMonochromePillSlider(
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
    val pillShape = RoundedCornerShape(16.dp)

    val grooveColor = scheme.surfaceContainerHigh
    val fillColor = scheme.primary
    val handleColor = scheme.onPrimary.copy(alpha = if (isDragging) 0.96f else 0.80f)
    val borderColor = scheme.outlineVariant.copy(alpha = if (isDark) 0.34f else 0.52f)
    val quickMarks = remember { listOf(16.0, 24.0, 32.0) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .onSizeChanged { widthPx = it.width }
                .semantics {
                    contentDescription = "目标温度 ${String.format(Locale.US, "%.1f", value)} 度，可左右拖动调节"
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { offset ->
                            if (widthPx <= 0) return@detectTapGestures
                            val f = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            latestOnChange(climateTempFromFraction(f))
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (widthPx <= 0) return@detectHorizontalDragGestures
                            val f = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            isDragging = true
                            dragFraction = f
                            latestOnChange(climateTempFromFraction(f))
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            if (widthPx <= 0) return@detectHorizontalDragGestures
                            val f = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                            dragFraction = f
                            latestOnChange(climateTempFromFraction(f))
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .clip(pillShape)
                    .background(grooveColor)
                    .border(0.75.dp, borderColor, pillShape),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val h = size.height
                    val minCapW = h
                    val fillW = (minCapW + (size.width - minCapW) * displayFraction).coerceIn(minCapW, size.width)
                    val r = CornerRadius(h / 2f, h / 2f)

                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset.Zero,
                        size = Size(fillW, h),
                        cornerRadius = r,
                    )

                    // 内嵌极简阻尼竖条握把（克制、精密、零割裂）
                    val gripW = 3.dp.toPx()
                    val gripH = (if (isDragging) 15.dp else 12.dp).toPx()
                    val gripCenterX = (fillW - 10.dp.toPx()).coerceAtLeast(h / 2f)
                    drawRoundRect(
                        color = handleColor,
                        topLeft = Offset(gripCenterX - gripW / 2f, (h - gripH) / 2f),
                        size = Size(gripW, gripH),
                        cornerRadius = CornerRadius(gripW / 2f, gripW / 2f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            quickMarks.forEach { mark ->
                val active = abs(value - mark) <= 0.75
                val markInteraction = remember(mark) { MutableInteractionSource() }
                Text(
                    text = "${mark.roundToInt()}°C",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (active) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.72f),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = markInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = { latestOnChange(mark) },
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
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
            .alpha(if (enabled) 1f else 0.34f)
            .ruiPressScale(interaction, pressedScale = 0.90f, enabled = enabled)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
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
            modifier = Modifier.size(18.dp),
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
