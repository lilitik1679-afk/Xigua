package com.example.ruichekong.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ruichekong.data.HomeMapStyle
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.TripRecordItem
import com.example.ruichekong.data.TripTrackPoint
import com.example.ruichekong.data.describeTripCostBasis
import com.example.ruichekong.data.estimateTripCo2SavedKg
import com.example.ruichekong.data.estimateTripCostYuan
import com.example.ruichekong.ui.components.RuiTripRouteMapView
import com.example.ruichekong.ui.components.expressive.RuiShowroomCard
import com.example.ruichekong.ui.components.expressive.RuiShowroomDivider
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics
import java.util.Locale
import kotlin.math.roundToInt

private val SheetOriginDot = Color(0xFF22C55E)
private val SheetDestDot = Color(0xFF3B82F6)
private val SheetPureEvTint = Color(0xFF16A34A)
private val SheetPureEvTintDark = Color(0xFF4ADE80)

/**
 * 底部上滑展开的「行程详情」全景抽屉：
 * - 上半区全宽展示严苛裁切、零溢出的真实高德路线地图（支持路网/卫星切换）与大字里程头；
 * - 中段清晰展示起终点完整地址与时间轴；
 * - 下半区按真实可用字段动态排版：行驶表现 + 车速分布条、能耗/纯电零油耗表现、驾驶行为与记录信息（杜绝成片空横杠）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TripDetailBottomSheet(
    trip: TripRecordItem,
    fallbackCarPoint: TripTrackPoint?,
    powertrain: PowertrainType,
    mapStyle: HomeMapStyle,
    canDelete: Boolean,
    isDeleting: Boolean,
    onToggleMapStyle: () -> Unit,
    onRequestDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val mapPoints = remember(trip, fallbackCarPoint) {
        trip.effectiveMapPoints.ifEmpty { listOfNotNull(fallbackCarPoint) }
    }
    val estCost = remember(trip, powertrain) { estimateTripCostYuan(trip, powertrain) }
    val estCo2 = remember(trip, powertrain) { estimateTripCo2SavedKg(trip, powertrain) }
    val overlayDark = isDark || mapStyle == HomeMapStyle.Satellite
    val pillBg = if (overlayDark) Color(0xBD0D1016) else Color(0xEBFFFFFF)
    val pillBorder = if (overlayDark) Color.White.copy(alpha = 0.14f) else scheme.outlineVariant.copy(alpha = 0.55f)
    val pillText = if (overlayDark) Color(0xFFF3F6FA) else Color(0xFF141820)
    val pureEvAccent = if (isDark) SheetPureEvTintDark else SheetPureEvTint

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = scheme.surface,
        contentColor = scheme.onSurface,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = 0.48f),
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
                .fillMaxHeight(0.88f),
        ) {
            // 顶部标题栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "行程详情",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    val dateLabel = sheetFormatShortDate(trip.dateKey)
                    val clockSpan = buildDetailClockRange(trip)
                    if (dateLabel.isNotBlank() || clockSpan.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (dateLabel.isNotBlank()) {
                                Text(
                                    text = dateLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (clockSpan.isNotBlank()) {
                                Text(
                                    text = clockSpan,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                val closeInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .ruiPressScale(closeInteraction, pressedScale = 0.9f)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = closeInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.click(view)
                                onDismiss()
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RuiIcons.Close,
                        contentDescription = "关闭详情",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // 详情滚动主体
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. 顶部地图预览 + 距离总览整合卡
                RuiShowroomCard(cornerRadius = 24.dp, elevated = true) {
                    if (mapPoints.isNotEmpty()) {
                        RuiTripRouteMapView(
                            points = mapPoints,
                            mapStyle = mapStyle,
                            bottomPaddingFraction = 0.16f,
                            aspectRatioValue = 1.56f,
                        ) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(start = 12.dp, top = 12.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(pillBg)
                                    .border(0.75.dp, pillBorder, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.5.dp)
                                        .clip(CircleShape)
                                        .background(if (trip.trackPoints.size >= 2) SheetOriginDot else SheetDestDot),
                                )
                                Text(
                                    text = when {
                                        trip.trackPoints.size >= 2 -> "全程路线"
                                        trip.effectiveMapPoints.size >= 2 -> "起终点路线"
                                        else -> "位置预览"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = pillText,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }

                            val styleInteraction = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = 4.dp, top = 4.dp)
                                    .size(width = 64.dp, height = 44.dp)
                                    .ruiPressScale(styleInteraction, pressedScale = 0.92f)
                                    .clickable(
                                        interactionSource = styleInteraction,
                                        indication = null,
                                        role = Role.Button,
                                        onClick = {
                                            RuiHaptics.tick(view)
                                            onToggleMapStyle()
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(pillBg)
                                        .border(0.75.dp, pillBorder, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = if (mapStyle == HomeMapStyle.ShowroomSlate) "卫星" else "路网",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = pillText,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        RuiShowroomDivider(horizontalPadding = 0.dp)
                    }

                    // 地图正下方：干净无遮挡的大字距离 + 节奏/纯电/评分标签
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = trip.distanceKm?.let(::sheetFmt1) ?: "--",
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontSize = 36.sp,
                                        lineHeight = 40.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = (-1.0).sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = "km",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(bottom = 5.dp),
                                )
                            }
                            val paceParts = buildList {
                                trip.durationMin?.let { add(sheetFmtDuration(it)) }
                                trip.avgSpeedKmh?.let { add("均速 ${sheetFmt1(it)} km/h") }
                            }
                            if (paceParts.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    paceParts.forEach { part ->
                                        Text(
                                            text = part,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        when {
                            trip.score != null -> {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(scheme.primaryContainer)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = "${trip.score}",
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = scheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = scoreGradeLabel(trip.score),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onPrimaryContainer.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            trip.isZeroFuelTrip && powertrain == PowertrainType.PHEV -> {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(pureEvAccent.copy(alpha = if (isDark) 0.16f else 0.10f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = "纯电",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = pureEvAccent,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = "零油耗",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pureEvAccent.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            else -> {
                                val roadStyle = inferTripRoadStyle(trip.avgSpeedKmh, trip.maxSpeedKmh)
                                if (roadStyle != null) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(scheme.surfaceContainerHigh)
                                            .padding(horizontal = 11.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = roadStyle,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. 起终点完整路线时间轴卡
                RuiShowroomCard(cornerRadius = 22.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "行程路线",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )

                        val startClock = extractClockOnly(trip.startTimeText)
                        val endClock = extractClockOnly(trip.endTimeText)
                        DetailRouteNodeRow(
                            dotColor = SheetOriginDot,
                            roleTag = "出发",
                            place = trip.startLabel.ifBlank { "起点" },
                            fullAddress = trip.startFullAddress.takeIf { it.isNotBlank() && it != trip.startLabel },
                            isPlaceholder = trip.startLabel.isBlank(),
                            timeText = startClock,
                        )
                        Box(
                            modifier = Modifier
                                .padding(start = 3.5.dp, top = 2.dp, bottom = 2.dp)
                                .width(1.5.dp)
                                .height(20.dp)
                                .background(scheme.outlineVariant.copy(alpha = 0.55f)),
                        )
                        DetailRouteNodeRow(
                            dotColor = SheetDestDot,
                            roleTag = "到达",
                            place = trip.endLabel.ifBlank { "终点" },
                            fullAddress = trip.endFullAddress.takeIf { it.isNotBlank() && it != trip.endLabel },
                            isPlaceholder = trip.endLabel.isBlank(),
                            timeText = endClock,
                        )
                    }
                }

                // 3. 行驶表现（仅展示真实有值维度 + 车速分布可视化条）
                val perfCells = buildList {
                    trip.distanceKm?.let { add(DetailMetricCell("行驶里程", "${sheetFmt1(it)} km", "本程实跑距离")) }
                    trip.durationMin?.let { add(DetailMetricCell("行驶时长", sheetFmtDuration(it), "点火至熄火用时")) }
                    trip.avgSpeedKmh?.let { add(DetailMetricCell("平均车速", "${sheetFmt1(it)} km/h", inferTripRoadStyle(it, trip.maxSpeedKmh) ?: "全程均速")) }
                    trip.maxSpeedKmh?.let { add(DetailMetricCell("最高车速", "${sheetFmt1(it)} km/h", "本程峰值车速")) }
                    trip.odometerAtEndKm?.let { add(DetailMetricCell("结束表显", "${it.roundToInt()} km", "熄火时累计总里程")) }
                }
                if (perfCells.isNotEmpty()) {
                    DetailMetricsGridCard(
                        sectionTitle = "行驶表现",
                        cells = perfCells,
                        footer = if (trip.avgSpeedKmh != null && trip.maxSpeedKmh != null && trip.maxSpeedKmh > 0.0) {
                            {
                                SpeedSpectrumBar(
                                    avgSpeedKmh = trip.avgSpeedKmh,
                                    maxSpeedKmh = trip.maxSpeedKmh,
                                )
                            }
                        } else null,
                    )
                }

                // 4. 能耗表现（按燃油 / 纯电 / 插混增程精准区分，绝不堆砌空横杠或张冠李戴）
                val energyCells = buildList {
                    if (powertrain != PowertrainType.ICE) {
                        trip.avgElecKwh100km?.takeIf { it > 0.0 }?.let {
                            add(DetailMetricCell("百公里电耗", "${sheetFmt1(it)} kWh", "每百公里耗电"))
                        }
                        val elecUsed = trip.energyUsedKwh?.takeIf { it > 0.0 } ?: if (trip.distanceKm != null && trip.avgElecKwh100km != null && trip.avgElecKwh100km > 0.0) {
                            trip.distanceKm * trip.avgElecKwh100km / 100.0
                        } else null
                        elecUsed?.let {
                            add(
                                DetailMetricCell(
                                    "本次耗电",
                                    "${sheetFmt1(it)} kWh",
                                    if (trip.energyUsedKwh != null) "云端统计" else "按均耗推算",
                                ),
                            )
                        }
                    }
                    if (powertrain == PowertrainType.PHEV) {
                        trip.avgFuelL100km?.let {
                            val valText = if (it == 0.0) "0.0 L" else "${sheetFmt1(it)} L"
                            val labelText = if (it == 0.0) "燃油消耗" else "百公里油耗"
                            val subText = if (it == 0.0) "纯电零油耗" else "每百公里耗油"
                            add(DetailMetricCell(labelText, valText, subText))
                        }
                    } else if (powertrain == PowertrainType.ICE) {
                        trip.avgFuelL100km?.takeIf { it > 0.0 }?.let {
                            add(DetailMetricCell("百公里油耗", "${sheetFmt1(it)} L", "每百公里耗油"))
                        }
                    }
                    if (powertrain != PowertrainType.BEV) {
                        val fuelUsed = trip.fuelUsedL?.takeIf { it > 0.0 } ?: if (trip.distanceKm != null && trip.avgFuelL100km != null && trip.avgFuelL100km > 0.0) {
                            trip.distanceKm * trip.avgFuelL100km / 100.0
                        } else null
                        fuelUsed?.let {
                            add(
                                DetailMetricCell(
                                    "本次耗油",
                                    "${sheetFmt1(it)} L",
                                    if (trip.fuelUsedL != null) "云端统计" else "按均耗推算",
                                ),
                            )
                        }
                    }
                    estCost?.let {
                        val costLabel = if (powertrain == PowertrainType.ICE) "参考油费" else "参考花费"
                        add(DetailMetricCell(costLabel, "约 ¥${sheetFmt1(it)}", describeTripCostBasis(trip, powertrain)))
                    }
                    estCo2?.let {
                        add(DetailMetricCell("减碳估算", "约 ${sheetFmt1(it)} kg", "较同程燃油车参考"))
                    }
                }
                if (energyCells.isNotEmpty()) {
                    val energySectionTitle = when (powertrain) {
                        PowertrainType.ICE -> "燃油消耗与花费"
                        PowertrainType.BEV -> "电耗与费用"
                        PowertrainType.PHEV -> "油电能耗与费用"
                    }
                    DetailMetricsGridCard(
                        sectionTitle = energySectionTitle,
                        cells = energyCells,
                    )
                }

                // 5. 驾驶行为与行程时间（精简非技术性字段）
                val hasBehavior = trip.rapidAccelCount != null || trip.rapidDecelCount != null || trip.sharpTurnCount != null
                val timeSpan = buildDetailClockRange(trip)
                if (hasBehavior || trip.dateKey.isNotBlank() || timeSpan.isNotBlank()) {
                    RuiShowroomCard(cornerRadius = 22.dp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (hasBehavior) "驾驶行为与时间" else "行程时间",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )

                            if (hasBehavior) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    BehaviorMiniBadge(
                                        label = "急加速",
                                        countText = trip.rapidAccelCount?.let { "${it}次" } ?: "--",
                                        modifier = Modifier.weight(1f),
                                    )
                                    BehaviorMiniBadge(
                                        label = "急减速",
                                        countText = trip.rapidDecelCount?.let { "${it}次" } ?: "--",
                                        modifier = Modifier.weight(1f),
                                    )
                                    BehaviorMiniBadge(
                                        label = "急转弯",
                                        countText = trip.sharpTurnCount?.let { "${it}次" } ?: "--",
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                RuiShowroomDivider(horizontalPadding = 0.dp)
                            }

                            if (trip.dateKey.isNotBlank()) {
                                DetailInfoKeyValue("行程日期", trip.dateKey)
                            }
                            if (timeSpan.isNotBlank()) {
                                DetailInfoKeyValue("起止时间", timeSpan)
                            }
                        }
                    }
                }

                // 底部操作区：删除记录
                if (canDelete) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isDeleting) {
                            LoadingIndicator(
                                modifier = Modifier.size(22.dp),
                                color = scheme.error,
                            )
                        } else {
                            TextButton(
                                onClick = {
                                    RuiHaptics.click(view)
                                    onRequestDelete()
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(
                                    imageVector = RuiIcons.Trash,
                                    contentDescription = null,
                                    tint = scheme.error,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "删除此行程记录",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.error,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp).navigationBarsPadding())
            }
        }
    }
}

private data class DetailMetricCell(
    val label: String,
    val value: String,
    val sub: String,
)

@Composable
private fun DetailMetricsGridCard(
    sectionTitle: String,
    cells: List<DetailMetricCell>,
    footer: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    RuiShowroomCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = sectionTitle,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )

            cells.chunked(2).forEachIndexed { rowIdx, rowCells ->
                if (rowIdx > 0) {
                    RuiShowroomDivider(horizontalPadding = 0.dp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowCells.forEachIndexed { colIdx, cell ->
                        if (colIdx > 0) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .width(0.75.dp)
                                    .height(44.dp)
                                    .background(scheme.outlineVariant.copy(alpha = 0.40f)),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = cell.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = cell.value,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = scheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = cell.sub,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (rowCells.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (footer != null) {
                RuiShowroomDivider(horizontalPadding = 0.dp)
                footer()
            }
        }
    }
}

/** 极简克制的均速/极速横向比例刻度条（无彩虹渐变，跟随主题色阶）。 */
@Composable
private fun SpeedSpectrumBar(
    avgSpeedKmh: Double,
    maxSpeedKmh: Double,
) {
    val scheme = MaterialTheme.colorScheme
    val ceiling = maxOf(120.0, maxSpeedKmh * 1.12)
    val avgFraction = (avgSpeedKmh / ceiling).toFloat().coerceIn(0.06f, 0.96f)
    val maxFraction = (maxSpeedKmh / ceiling).toFloat().coerceIn(avgFraction + 0.04f, 1.0f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "车速区间",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "均速 ${avgSpeedKmh.roundToInt()} km/h",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "峰值 ${maxSpeedKmh.roundToInt()} km/h",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(scheme.surfaceContainerHigh),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(maxFraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(scheme.primary.copy(alpha = 0.28f)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(avgFraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(scheme.primary),
            )
        }
    }
}

@Composable
private fun DetailRouteNodeRow(
    dotColor: Color,
    roleTag: String,
    place: String,
    fullAddress: String?,
    isPlaceholder: Boolean,
    timeText: String,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(8.5.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = roleTag,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = place,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isPlaceholder) FontWeight.Normal else FontWeight.Medium,
                ),
                color = if (isPlaceholder) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!fullAddress.isNullOrBlank()) {
                Text(
                    text = fullAddress,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.80f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (timeText.isNotBlank()) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun BehaviorMiniBadge(
    label: String,
    countText: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = countText,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun DetailInfoKeyValue(label: String, value: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun inferTripRoadStyle(avgSpeedKmh: Double?, maxSpeedKmh: Double?): String? = when {
    maxSpeedKmh != null && maxSpeedKmh >= 95.0 -> "高速巡航"
    avgSpeedKmh != null && avgSpeedKmh >= 48.0 -> "畅通路段"
    avgSpeedKmh != null && avgSpeedKmh >= 24.0 -> "城区通勤"
    avgSpeedKmh != null && avgSpeedKmh > 0.0 -> "缓行路段"
    else -> null
}

private fun scoreGradeLabel(score: Int): String = when {
    score >= 92 -> "极佳"
    score >= 85 -> "优秀"
    score >= 75 -> "良好"
    else -> "一般"
}

private fun extractClockOnly(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val spaceIdx = trimmed.lastIndexOf(' ')
    return if (spaceIdx in 0 until trimmed.lastIndex) trimmed.substring(spaceIdx + 1) else trimmed
}

private fun sheetFormatShortDate(dateKey: String): String {
    if (dateKey.length >= 10 && dateKey[4] == '-' && dateKey[7] == '-') {
        val m = dateKey.substring(5, 7).toIntOrNull()
        val d = dateKey.substring(8, 10).toIntOrNull()
        if (m != null && d != null) return "${m}月${d}日"
    }
    return dateKey
}

private fun buildDetailClockRange(trip: TripRecordItem): String {
    val s = extractClockOnly(trip.startTimeText)
    val e = extractClockOnly(trip.endTimeText)
    return when {
        s.isNotBlank() && e.isNotBlank() -> "$s - $e"
        s.isNotBlank() -> s
        else -> ""
    }
}

private fun sheetFmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

private fun sheetFmtDuration(min: Int?): String = when {
    min == null -> "--"
    min >= 60 && min % 60 == 0 -> "${min / 60}小时"
    min >= 60 -> "${min / 60}小时${min % 60}分"
    else -> "${min}分钟"
}
