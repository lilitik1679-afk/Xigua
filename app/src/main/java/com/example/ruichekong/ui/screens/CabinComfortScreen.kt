package com.example.ruichekong.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import com.chery.sdk.CacheMode
import com.chery.sdk.CommandTicket
import com.chery.sdk.ControlAction
import com.chery.sdk.ControlEventType
import com.example.ruichekong.R
import com.example.ruichekong.data.CabinCapabilities
import com.example.ruichekong.data.CabinComfortState
import com.example.ruichekong.data.ControlProgressState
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

private data class SeatAnchor(
    val x: Float,
    val heatY: Float,
    val ventY: Float,
    val singleY: Float,
)

// 基于官方 5 座 (900x1383) 与 6 座 (581x1100) 俯视座舱图精确校准的相对坐标，严格对齐奇瑞官方视觉轴线
private val FIVE_SEAT_STEERING_ANCHOR = 0.275f to 0.160f
private val FIVE_SEAT_ANCHORS: Map<SeatPosition, SeatAnchor> = mapOf(
    SeatPosition.Driver to SeatAnchor(x = 0.275f, heatY = 0.300f, ventY = 0.422f, singleY = 0.355f),
    SeatPosition.Passenger to SeatAnchor(x = 0.725f, heatY = 0.300f, ventY = 0.422f, singleY = 0.355f),
    SeatPosition.RearLeft to SeatAnchor(x = 0.268f, heatY = 0.658f, ventY = 0.774f, singleY = 0.715f),
    SeatPosition.RearCenter to SeatAnchor(x = 0.500f, heatY = 0.658f, ventY = 0.774f, singleY = 0.715f),
    SeatPosition.RearRight to SeatAnchor(x = 0.732f, heatY = 0.658f, ventY = 0.774f, singleY = 0.715f),
)

private val SIX_SEAT_STEERING_ANCHOR = 0.262f to 0.112f
private val SIX_SEAT_ANCHORS: Map<SeatPosition, SeatAnchor> = mapOf(
    SeatPosition.Driver to SeatAnchor(x = 0.262f, heatY = 0.208f, ventY = 0.312f, singleY = 0.260f),
    SeatPosition.Passenger to SeatAnchor(x = 0.738f, heatY = 0.208f, ventY = 0.312f, singleY = 0.260f),
    SeatPosition.RearLeft to SeatAnchor(x = 0.262f, heatY = 0.494f, ventY = 0.598f, singleY = 0.545f),
    SeatPosition.RearRight to SeatAnchor(x = 0.738f, heatY = 0.494f, ventY = 0.598f, singleY = 0.545f),
    SeatPosition.ThirdLeft to SeatAnchor(x = 0.348f, heatY = 0.785f, ventY = 0.880f, singleY = 0.832f),
    SeatPosition.ThirdRight to SeatAnchor(x = 0.652f, heatY = 0.785f, ventY = 0.880f, singleY = 0.832f),
)

@DrawableRes
private fun officialSteeringHeatIconRes(active: Boolean, isDark: Boolean): Int = when {
    active -> R.drawable.cabin_steering_heat_on
    isDark -> R.drawable.cabin_steering_heat_off_dark
    else -> R.drawable.cabin_steering_heat_off_light
}

@DrawableRes
private fun officialSeatHeatIconRes(level: Int, isDark: Boolean): Int = when (level) {
    1 -> R.drawable.cabin_seat_heat_1
    2 -> R.drawable.cabin_seat_heat_2
    3 -> R.drawable.cabin_seat_heat_3
    else -> if (isDark) R.drawable.cabin_seat_heat_off_dark else R.drawable.cabin_seat_heat_off_light
}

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

/**
 * 底部可拖拽「空调 | 座椅」座舱抽屉：
 * - 从底部拉出，操作完毕直接下滑或点击上方遮罩收起，无需返回键；
 * - 顶栏仅保留拖动手柄与居中「空调 | 座椅」切换，零多余装饰图标；
 * - 座椅俯视图直接使用奇瑞官方原版圆形状态图标（无底部圆点、无点击背景涟漪）。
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
            // 极简居中双 Tab 栏（无返回键、无右上角多余按钮，下拉即可关闭）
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

            // 内容区与顶部浮层回执共享同一容器：回执弹出/消失绝不挤压下方座椅俯视图，彻底消除画面缩放跳动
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
                            CabinClimatePane(
                                isAcOn = state?.acOn == true,
                                targetTempC = state?.acTargetTempC,
                                cabinTempC = state?.cabinTempC,
                                frontDefrostOn = state?.frontDefrostOn == true,
                                rearDefrostOn = uiState.cabinComfort.rearDefrostOn || state?.rearDefrostOn == true,
                                airPurifyOn = uiState.cabinComfort.airPurifyOn,
                                capabilities = uiState.cabinCapabilities,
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
                                            // 二代空调仅支持开关，严禁传自定义温度/时长/除霜/净化扩展项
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

                // 顶部悬浮临时控车回执条（纯淡入淡出浮层，绝不改变下方座舱布局尺寸）
                CabinControlFeedbackStrip(
                    progress = uiState.controlProgress,
                    bannerMessage = uiState.bannerMessage,
                    onPollReceipt = { ticket ->
                        RuiHaptics.click(view)
                        repository?.pollUncertainReceipt(ticket)
                    },
                    onRefreshState = {
                        RuiHaptics.click(view)
                        repository?.refreshState(CacheMode.LIVE)
                    },
                    onDismiss = {
                        repository?.dismissControlBanner(uiState.controlProgress)
                        repository?.clearBannerError(uiState.bannerMessage)
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CabinControlFeedbackStrip(
    progress: ControlProgressState,
    bannerMessage: String?,
    onPollReceipt: (CommandTicket) -> Unit,
    onRefreshState: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val visible = progress.isVisible || !bannerMessage.isNullOrBlank()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(120)),
        modifier = modifier.fillMaxWidth(),
    ) {
        val isError = progress.uncertain ||
            progress.phase == ControlEventType.FAILED ||
            (!progress.isVisible && !bannerMessage.isNullOrBlank())
        val containerColor = if (isError) scheme.errorContainer else scheme.surfaceContainerHigh
        val contentColor = if (isError) scheme.onErrorContainer else scheme.onSurface
        val text = when {
            progress.isVisible -> {
                val msg = progress.message.ifBlank { progress.actionLabel }
                if (progress.actionLabel.isNotBlank() && !msg.contains(progress.actionLabel)) {
                    "${progress.actionLabel} · $msg"
                } else msg
            }
            else -> bannerMessage.orEmpty()
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(containerColor)
                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (progress.inProgress) {
                LoadingIndicator(
                    modifier = Modifier.size(18.dp),
                    color = contentColor,
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val ticket = progress.ticket
            if (progress.canQueryReceipt && ticket != null) {
                TextButton(
                    onClick = { onPollReceipt(ticket) },
                    modifier = Modifier.heightIn(min = 36.dp),
                ) {
                    Text(
                        text = "仅查回执",
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else if (progress.uncertain) {
                TextButton(
                    onClick = onRefreshState,
                    modifier = Modifier.heightIn(min = 36.dp),
                ) {
                    Text(
                        text = "刷新车况",
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else if (!progress.inProgress) {
                val closeInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clickable(
                            interactionSource = closeInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = onDismiss,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RuiIcons.Close,
                        contentDescription = "关闭提示",
                        tint = contentColor.copy(alpha = 0.78f),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

private fun resolveDefaultSeatChannel(
    capabilities: CabinCapabilities,
    comfortState: CabinComfortState,
): Pair<SeatPosition, SeatThermalMode>? {
    for (pos in SeatPosition.entries) {
        val st = comfortState.seat(pos)
        val cap = capabilities.seat(pos)
        if (st.isActive && st.mode == SeatThermalMode.Heat && cap.heat) return pos to SeatThermalMode.Heat
        if (st.isActive && st.mode == SeatThermalMode.Vent && cap.vent) return pos to SeatThermalMode.Vent
    }
    for (pos in SeatPosition.entries) {
        val cap = capabilities.seat(pos)
        if (cap.heat) return pos to SeatThermalMode.Heat
        if (cap.vent) return pos to SeatThermalMode.Vent
    }
    return null
}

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
    val seatAnchors = if (useSixSeatCanvas) SIX_SEAT_ANCHORS else FIVE_SEAT_ANCHORS

    var selectedChannel by remember { mutableStateOf<Pair<SeatPosition, SeatThermalMode>?>(null) }
    val effectiveChannel = remember(selectedChannel, capabilities, comfortState) {
        val picked = selectedChannel
        val pickedValid = picked != null && when (picked.second) {
            SeatThermalMode.Heat -> capabilities.seat(picked.first).heat
            SeatThermalMode.Vent -> capabilities.seat(picked.first).vent
            SeatThermalMode.Off -> false
        }
        if (pickedValid) picked else resolveDefaultSeatChannel(capabilities, comfortState)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        // 中央官方俯视座舱图 + 精准锚点悬浮圆形控键（全程零缩放跳动、零涟漪）
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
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
            val buttonSize = 50.dp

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

                // 方向盘加热官方圆形图标浮钮（开关态直控）
                if (capabilities.steeringHeat) {
                    val steerBusy = busy && activeActionLabel.contains("方向盘")
                    val steerOn = comfortState.steeringHeatOn
                    OfficialCabinIconButton(
                        iconRes = officialSteeringHeatIconRes(active = steerOn, isDark = isDark),
                        contentDescription = if (steerOn) "方向盘加热已开启，点击关闭" else "方向盘加热已关闭，点击开启",
                        active = steerOn,
                        selected = false,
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

                // 各座位加热 / 通风官方圆形图标浮钮（轻点选中并在底部直选 关闭/1档/2档/3档；再次点已选图标快捷循环档位）
                seatAnchors.forEach { (position, anchor) ->
                    val seatCap = capabilities.seat(position)
                    if (!seatCap.any) return@forEach
                    val seatState = comfortState.seat(position)
                    val heatLevel = if (seatState.mode == SeatThermalMode.Heat) seatState.level else 0
                    val ventLevel = if (seatState.mode == SeatThermalMode.Vent) seatState.level else 0
                    val bothEquipped = seatCap.heat && seatCap.vent

                    if (seatCap.heat) {
                        val yFrac = if (bothEquipped) anchor.heatY else anchor.singleY
                        val isSeatBusy = busy && activeActionLabel.contains(position.label) && activeActionLabel.contains("加热")
                        val isSelected = effectiveChannel == (position to SeatThermalMode.Heat)
                        OfficialCabinIconButton(
                            iconRes = officialSeatHeatIconRes(level = heatLevel, isDark = isDark),
                            contentDescription = "${position.label}座椅加热，当前${if (heatLevel > 0) "${heatLevel}档" else "关闭"}",
                            active = heatLevel > 0,
                            selected = isSelected,
                            busy = isSeatBusy,
                            enabled = canRemoteControl || !isSelected,
                            onClick = {
                                if (!isSelected) {
                                    RuiHaptics.tick(view)
                                    selectedChannel = position to SeatThermalMode.Heat
                                } else if (canRemoteControl && !busy) {
                                    val nextLv = nextSeatThermalLevel(seatState, SeatThermalMode.Heat)
                                    onSetSeatThermalLevel(position, SeatThermalMode.Heat, nextLv)
                                }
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
                        val isSelected = effectiveChannel == (position to SeatThermalMode.Vent)
                        OfficialCabinIconButton(
                            iconRes = officialSeatVentIconRes(level = ventLevel, isDark = isDark),
                            contentDescription = "${position.label}座椅通风，当前${if (ventLevel > 0) "${ventLevel}档" else "关闭"}",
                            active = ventLevel > 0,
                            selected = isSelected,
                            busy = isSeatBusy,
                            enabled = canRemoteControl || !isSelected,
                            onClick = {
                                if (!isSelected) {
                                    RuiHaptics.tick(view)
                                    selectedChannel = position to SeatThermalMode.Vent
                                } else if (canRemoteControl && !busy) {
                                    val nextLv = nextSeatThermalLevel(seatState, SeatThermalMode.Vent)
                                    onSetSeatThermalLevel(position, SeatThermalMode.Vent, nextLv)
                                }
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

        // 固定高度底部档位调节栏（关闭 / 1档 / 2档 / 3档），切换座椅绝不改变上方俯视图高度
        SeatMapBottomBar(
            capabilities = capabilities,
            comfortState = comfortState,
            selectedChannel = effectiveChannel,
            canRemoteControl = canRemoteControl,
            busy = busy,
            onSelectLevel = onSetSeatThermalLevel,
            onTurnOffAllSeats = onTurnOffAllSeats,
            onOpenCalibration = onOpenCalibration,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp)
                .height(112.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OfficialCabinIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    active: Boolean,
    selected: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val ringColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else Color.Transparent,
        animationSpec = tween(150),
        label = "cabinIconSelectionRing",
    )

    Box(
        modifier = modifier
            .alpha(if (enabled || busy) 1f else 0.54f)
            .clip(CircleShape)
            .border(width = 2.dp, color = ringColor, shape = CircleShape)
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
        Image(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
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

@Composable
private fun SeatMapBottomBar(
    capabilities: CabinCapabilities,
    comfortState: CabinComfortState,
    selectedChannel: Pair<SeatPosition, SeatThermalMode>?,
    canRemoteControl: Boolean,
    busy: Boolean,
    onSelectLevel: (SeatPosition, SeatThermalMode, Int) -> Unit,
    onTurnOffAllSeats: () -> Unit,
    onOpenCalibration: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val cardShape = RoundedCornerShape(22.dp)
    val surfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
    val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }

    if (selectedChannel == null) {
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

    val (position, mode) = selectedChannel
    val seatState = comfortState.seat(position)
    val currentLevel = if (seatState.mode == mode && seatState.isActive) seatState.level.coerceIn(1, 3) else 0
    val statusText = if (currentLevel > 0) "当前 ${currentLevel} 档" else "已关闭"

    Column(
        modifier = modifier
            .clip(cardShape)
            .background(surfaceBrush)
            .border(0.75.dp, borderBrush, cardShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${position.label} · 座椅${mode.label}",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = if (currentLevel > 0) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f),
            )
            if (comfortState.hasAnySeatActive && canRemoteControl) {
                val offAllInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .clickable(
                            interactionSource = offAllInteraction,
                            indication = null,
                            enabled = !busy,
                            role = Role.Button,
                            onClick = onTurnOffAllSeats,
                        )
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "全部关闭",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (busy) scheme.onSurfaceVariant.copy(alpha = 0.45f) else scheme.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            val calInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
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

        SeatGearSelectorRow(
            currentLevel = currentLevel,
            enabled = canRemoteControl && !busy,
            onSelectLevel = { targetLevel ->
                if (targetLevel != currentLevel) {
                    onSelectLevel(position, mode, targetLevel)
                }
            },
        )
    }
}

@Composable
private fun SeatGearSelectorRow(
    currentLevel: Int,
    enabled: Boolean,
    onSelectLevel: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val levels = remember { listOf(0 to "关闭", 1 to "1档", 2 to "2档", 3 to "3档") }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        levels.forEachIndexed { idx, (lv, label) ->
            val selected = currentLevel == lv
            val shape = when (idx) {
                0 -> RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp, topEnd = 6.dp, bottomEnd = 6.dp)
                levels.lastIndex -> RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 14.dp, bottomEnd = 14.dp)
                else -> RoundedCornerShape(6.dp)
            }
            val bg by animateColorAsState(
                targetValue = if (selected) scheme.primary else scheme.surfaceContainerHigh,
                animationSpec = tween(150),
                label = "seatGearBg",
            )
            val fg by animateColorAsState(
                targetValue = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                animationSpec = tween(150),
                label = "seatGearFg",
            )
            val interaction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .alpha(if (enabled || selected) 1f else 0.52f)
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
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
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

    val syncedTemp = (targetTempC ?: 24.0).coerceIn(16.0, 32.0)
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

            // 顶部官方座舱中控视觉 + 大字温度读数
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (capabilities.supportsCustomClimateTemp) {
                    // 温度步进主读数（轻点 0.5° / 按住连调）
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
                    ) {
                        CabinTempStepButton(
                            icon = RuiIcons.Minus,
                            contentDescription = "降低温度",
                            enabled = targetTemp > 16.0,
                            onStep = {
                                val next = (targetTemp - 0.5).coerceIn(16.0, 32.0)
                                if (next != targetTemp) {
                                    RuiHaptics.tick(view)
                                    targetTemp = next
                                }
                            },
                        )
                        Text(
                            text = "${String.format(Locale.US, "%.1f", targetTemp)}°C",
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                        CabinTempStepButton(
                            icon = RuiIcons.Plus,
                            contentDescription = "升高温度",
                            enabled = targetTemp < 32.0,
                            onStep = {
                                val next = (targetTemp + 0.5).coerceIn(16.0, 32.0)
                                if (next != targetTemp) {
                                    RuiHaptics.tick(view)
                                    targetTemp = next
                                }
                            },
                        )
                    }

                    Slider(
                        value = targetTemp.toFloat(),
                        onValueChange = { raw ->
                            val snapped = (raw * 2f).roundToInt() / 2.0
                            if (abs(snapped - targetTemp) >= 0.25) {
                                RuiHaptics.tick(view)
                                targetTemp = snapped.coerceIn(16.0, 32.0)
                            }
                        },
                        valueRange = 16f..32f,
                        steps = 31,
                        colors = SliderDefaults.colors(
                            thumbColor = scheme.primary,
                            activeTrackColor = scheme.primary,
                            inactiveTrackColor = scheme.surfaceContainerHighest,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                    )
                } else {
                    Text(
                        text = if (isAcOn) "空调已开启" else "空调已关闭",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "当前平台支持远程一键开关空调",
                        style = MaterialTheme.typography.bodySmall,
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

            if (capabilities.supportsCustomClimateTemp) {
                // 运行时长选择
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
