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
import com.chery.sdk.PlatformKind
import com.example.ruichekong.data.HomeMapStyle
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.TripRecordItem
import com.example.ruichekong.data.TripTrackPoint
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

/**
 * 底部上滑展开的「行程详情」全景抽屉：
 * - 上半区全宽展示真实高德路线地图（支持路网/卫星即时切换）与大字里程/评分概览；
 * - 中段清晰展示起终点垂直路线时间轴；
 * - 下半区按「行驶表现」「能耗与费用参考」「驾驶行为与记录信息」分组排版呈现全部维度。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TripDetailBottomSheet(
    trip: TripRecordItem,
    fallbackCarPoint: TripTrackPoint?,
    powertrain: PowertrainType,
    platform: PlatformKind,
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
            // 顶部标题栏：行程详情 + 行程时间 + 关闭按钮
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
                    val subtitle = buildList {
                        if (trip.dateKey.isNotBlank()) add(trip.dateKey)
                        val clockSpan = buildDetailClockRange(trip)
                        if (clockSpan.isNotBlank()) add(clockSpan)
                    }.joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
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
                            bottomPaddingFraction = 0.14f,
                            aspectRatioValue = 1.56f,
                        ) {
                            // 左上轨迹状态徽标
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
                                        trip.trackPoints.size >= 2 -> "实景轨迹 · ${trip.trackPoints.size} 点"
                                        trip.effectiveMapPoints.size >= 2 -> "起终点直连预览"
                                        else -> "位置预览"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = pillText,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }

                            // 右上路网/卫星一键切换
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
                    }

                    // 地图正下方：干净无遮挡的大字距离 + 时长/评分头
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
                                    text = trip.distanceKm?.let(::sheetFmt1) ?: "—",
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
                            val paceLine = buildList {
                                trip.durationMin?.let { add("耗时 ${sheetFmtDuration(it)}") }
                                trip.avgSpeedKmh?.let { add("均速 ${sheetFmt1(it)} km/h") }
                            }.joinToString(" · ")
                            if (paceLine.isNotBlank()) {
                                Text(
                                    text = paceLine,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        trip.score?.let { score ->
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(scheme.primaryContainer)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = "$score",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = scheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = scoreGradeLabel(score),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                // 2. 起终点路线时间轴卡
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
                            place = trip.startLabel.ifBlank { "出发地点（云端未上报路名）" },
                            isPlaceholder = trip.startLabel.isBlank(),
                            timeText = startClock,
                        )
                        // 垂直连接引导线
                        Box(
                            modifier = Modifier
                                .padding(start = 3.5.dp, top = 2.dp, bottom = 2.dp)
                                .width(1.5.dp)
                                .height(18.dp)
                                .background(scheme.outlineVariant.copy(alpha = 0.55f)),
                        )
                        DetailRouteNodeRow(
                            dotColor = SheetDestDot,
                            roleTag = "到达",
                            place = trip.endLabel.ifBlank { "到达地点（云端未上报路名）" },
                            isPlaceholder = trip.endLabel.isBlank(),
                            timeText = endClock,
                        )
                    }
                }

                // 3. 行驶表现（2×2 清晰十字网格）
                DetailMetricsGridCard(
                    sectionTitle = "行驶表现",
                    cells = listOf(
                        DetailMetricCell("行驶里程", trip.distanceKm?.let { "${sheetFmt1(it)} km" } ?: "—", "本次实跑"),
                        DetailMetricCell("行驶时长", sheetFmtDuration(trip.durationMin), "点火至熄火"),
                        DetailMetricCell("平均车速", trip.avgSpeedKmh?.let { "${sheetFmt1(it)} km/h" } ?: "—", "全程均速"),
                        DetailMetricCell("最高车速", trip.maxSpeedKmh?.let { "${sheetFmt1(it)} km/h" } ?: "—", "峰值速度"),
                    ),
                )

                // 4. 能耗与参考花费（按动力类型自动精简展示全部可用项）
                val energyCells = buildList {
                    if (powertrain != PowertrainType.ICE) {
                        add(
                            DetailMetricCell(
                                label = "百公里电耗",
                                value = trip.avgElecKwh100km?.let { "${sheetFmt1(it)} kWh" } ?: "—",
                                sub = "每百公里电耗",
                            ),
                        )
                        add(
                            DetailMetricCell(
                                label = "本次耗电",
                                value = trip.energyUsedKwh?.let { "${sheetFmt1(it)} kWh" }
                                    ?: if (trip.distanceKm != null && trip.avgElecKwh100km != null) {
                                        "约 ${sheetFmt1(trip.distanceKm * trip.avgElecKwh100km / 100.0)} kWh"
                                    } else "—",
                                sub = if (trip.energyUsedKwh != null) "云端统计" else "按均耗推算",
                            ),
                        )
                    }
                    if (powertrain != PowertrainType.BEV) {
                        add(
                            DetailMetricCell(
                                label = "百公里油耗",
                                value = trip.avgFuelL100km?.let { "${sheetFmt1(it)} L" } ?: "—",
                                sub = "每百公里油耗",
                            ),
                        )
                        add(
                            DetailMetricCell(
                                label = "本次耗油",
                                value = trip.fuelUsedL?.let { "${sheetFmt1(it)} L" }
                                    ?: if (trip.distanceKm != null && trip.avgFuelL100km != null) {
                                        "约 ${sheetFmt1(trip.distanceKm * trip.avgFuelL100km / 100.0)} L"
                                    } else "—",
                                sub = if (trip.fuelUsedL != null) "云端统计" else "按均耗推算",
                            ),
                        )
                    }
                    if (estCost != null) {
                        add(
                            DetailMetricCell(
                                label = "本程参考花费",
                                value = "约 ¥${sheetFmt1(estCost)}",
                                sub = "电 0.8/度 · 油 7.8/L",
                            ),
                        )
                    }
                    if (estCo2 != null) {
                        add(
                            DetailMetricCell(
                                label = "纯电减碳估算",
                                value = "约 ${sheetFmt1(estCo2)} kg",
                                sub = "较同程纯油参考",
                            ),
                        )
                    }
                }
                if (energyCells.isNotEmpty()) {
                    DetailMetricsGridCard(
                        sectionTitle = "能耗与费用参考",
                        cells = energyCells,
                    )
                }

                // 5. 驾驶行为与记录信息
                RuiShowroomCard(cornerRadius = 22.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "驾驶行为与记录",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )

                        if (trip.rapidAccelCount != null || trip.rapidDecelCount != null || trip.sharpTurnCount != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                BehaviorMiniBadge(
                                    label = "急加速",
                                    countText = trip.rapidAccelCount?.let { "$it 次" } ?: "—",
                                    modifier = Modifier.weight(1f),
                                )
                                BehaviorMiniBadge(
                                    label = "急减速",
                                    countText = trip.rapidDecelCount?.let { "$it 次" } ?: "—",
                                    modifier = Modifier.weight(1f),
                                )
                                BehaviorMiniBadge(
                                    label = "急转弯",
                                    countText = trip.sharpTurnCount?.let { "$it 次" } ?: "—",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            RuiShowroomDivider(horizontalPadding = 0.dp)
                        }

                        DetailInfoKeyValue("行程日期", trip.dateKey.ifBlank { "未标注" })
                        DetailInfoKeyValue(
                            "轨迹采样",
                            when {
                                trip.trackPoints.size >= 2 -> "${trip.trackPoints.size} 个路线坐标点"
                                trip.startPoint != null || trip.endPoint != null -> "仅含起终点坐标"
                                else -> "云端未下发轨迹点"
                            },
                        )
                        DetailInfoKeyValue(
                            "车辆通道",
                            when (platform) {
                                PlatformKind.NTSP_V3 -> "奇瑞三代新平台"
                                PlatformKind.LEGACY_TSP_V2 -> "奇瑞二代平台"
                                else -> "实时车况通道"
                            },
                        )
                    }
                }

                // 底部操作区：删除记录（需二次确认）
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
        }
    }
}

@Composable
private fun DetailRouteNodeRow(
    dotColor: Color,
    roleTag: String,
    place: String,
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

private fun buildDetailClockRange(trip: TripRecordItem): String {
    val s = extractClockOnly(trip.startTimeText)
    val e = extractClockOnly(trip.endTimeText)
    return when {
        s.isNotBlank() && e.isNotBlank() -> "$s – $e"
        s.isNotBlank() -> s
        else -> ""
    }
}

private fun sheetFmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

private fun sheetFmtDuration(min: Int?): String = when {
    min == null -> "—"
    min >= 60 -> "${min / 60}小时${min % 60}分"
    else -> "$min 分钟"
}
