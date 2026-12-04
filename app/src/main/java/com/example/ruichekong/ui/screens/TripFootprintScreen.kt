package com.example.ruichekong.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chery.sdk.PlatformKind
import com.example.ruichekong.data.EnergySegmentBreakdown
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.TripAnalysisItem
import com.example.ruichekong.data.TripFootprintState
import com.example.ruichekong.data.TripPeriodSummary
import com.example.ruichekong.data.TripRecordItem
import com.example.ruichekong.data.TripTab
import com.example.ruichekong.data.TripTrackPoint
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.currentChinaDateKey
import com.example.ruichekong.data.extractEnergySegmentBreakdown
import com.example.ruichekong.data.formatChinaDateLabel
import com.example.ruichekong.data.shiftChinaDateKey
import com.example.ruichekong.data.summarizeTripPeriod
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.RuiShowroomCard
import com.example.ruichekong.ui.components.expressive.RuiShowroomDivider
import com.example.ruichekong.ui.components.expressive.RuiShowroomToggleRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.RuiHaptics
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 「我的」二级全屏页面：行程助手（行程足迹、轨迹预览、按日回看、驾驶分析与实时分段能耗）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TripFootprintScreen(
    uiState: RuiUiState,
    repository: VehicleRepository?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val tripState by if (repository != null) {
        repository.tripFootprint.collectAsState()
    } else {
        remember { mutableStateOf(TripFootprintState()) }
    }

    val isLegacyV2 = !uiState.isDemoMode && uiState.selectedVehicle?.platform == PlatformKind.LEGACY_TSP_V2
    var selectedTab by rememberSaveable(isLegacyV2) {
        mutableStateOf(if (isLegacyV2) TripTab.Daily else TripTab.Records)
    }
    var inspectingTrip by remember { mutableStateOf<TripRecordItem?>(null) }
    var confirmDeleteTrip by remember { mutableStateOf<TripRecordItem?>(null) }
    var showSchemaDialog by remember { mutableStateOf(false) }
    var copiedSchemaNotice by remember { mutableStateOf(false) }

    val energyBreakdown = remember(uiState.vehicleState) {
        extractEnergySegmentBreakdown(uiState.vehicleState)
    }
    val recordsSummary = remember(tripState.records) { summarizeTripPeriod(tripState.records) }
    val dailySummary = remember(tripState.dailyRecords) { summarizeTripPeriod(tripState.dailyRecords) }
    val tabLabels = remember { TripTab.entries.map { it.label } }
    val todayKey = remember { currentChinaDateKey() }

    LaunchedEffect(repository, uiState.selectedVehicle?.vinKey, uiState.isDemoMode) {
        repository?.refreshTripFootprint(force = false)
    }

    LaunchedEffect(tripState.actionFeedback) {
        if (!tripState.actionFeedback.isNullOrBlank()) {
            delay(4_200L)
            repository?.clearTripActionFeedback()
        }
    }

    val pullRefreshState = rememberPullToRefreshState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.surface),
    ) {
        // 顶栏：返回 + 标题 + 字段脱敏报告 + 刷新
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val backInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .ruiPressScale(backInteraction, pressedScale = 0.92f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = backInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.click(view)
                            onBack()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RuiIcons.ArrowBack,
                    contentDescription = "返回",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }

            Text(
                text = "行程助手",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            )

            if (tripState.sanitizedSchemaReport.isNotBlank()) {
                TextButton(
                    onClick = {
                        RuiHaptics.click(view)
                        copiedSchemaNotice = false
                        showSchemaDialog = true
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "字段",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            val refreshInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .ruiPressScale(refreshInteraction, pressedScale = 0.92f, enabled = !tripState.isLoading)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = refreshInteraction,
                        indication = null,
                        enabled = !tripState.isLoading,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.click(view)
                            repository?.refreshTripFootprint(force = true)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (tripState.isLoading) {
                    LoadingIndicator(
                        modifier = Modifier.size(18.dp),
                        color = scheme.primary,
                    )
                } else {
                    Icon(
                        imageVector = RuiIcons.Refresh,
                        contentDescription = "刷新行程",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // 操作反馈轻提示条（无操作时零占位）
        tripState.actionFeedback?.takeIf { it.isNotBlank() }?.let { feedback ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainerHigh)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = feedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        RuiHaptics.click(view)
                        repository?.clearTripActionFeedback()
                    },
                    modifier = Modifier.heightIn(min = 36.dp),
                ) {
                    Text(
                        text = "知道了",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = tripState.isLoading,
            onRefresh = {
                RuiHaptics.tick(view)
                repository?.refreshTripFootprint(force = true)
            },
            state = pullRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullRefreshState,
                    isRefreshing = tripState.isLoading,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = scheme.surfaceContainerHigh,
                    color = scheme.primary,
                )
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 6.dp,
                    bottom = 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isDemoMode) {
                    item(key = "demoTip") {
                        Text(
                            text = "当前为演示模式示例行程，登录奇瑞账号后同步实车足迹与能耗。",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }

                // 1. 行程记录开关 / 平台能力卡片
                item(key = "switchCard") {
                    TripRecordingStatusCard(
                        tripState = tripState,
                        isLegacyV2 = isLegacyV2,
                        onToggleSwitch = { enabled ->
                            repository?.setTripRecordingEnabled(enabled)
                        },
                    )
                }

                // 2. 表显分段里程与能耗分布（直接复用实时车况，0 额外等待）
                if (energyBreakdown.hasAnyMetrics || energyBreakdown.hasEnergyRates) {
                    item(key = "energyBreakdownCard") {
                        EnergyBreakdownCard(
                            breakdown = energyBreakdown,
                            powertrain = uiState.powertrain,
                        )
                    }
                }

                // 3. 最近一次行程与轨迹预览卡片（仅云端行程可用且有最近行程时展示）
                val lastTrip = tripState.lastTrip
                if (tripState.isSupported && lastTrip != null) {
                    item(key = "lastTripCard") {
                        LastTripPreviewCard(
                            trip = lastTrip,
                            trackPoints = tripState.lastTripTrack.ifEmpty { lastTrip.trackPoints },
                            powertrain = uiState.powertrain,
                            onClick = { inspectingTrip = lastTrip },
                        )
                    }
                }

                // 4. 云端历史行程分页 / 按日回看 / 驾驶分析
                if (tripState.isSupported) {
                    if (!isLegacyV2) {
                        item(key = "tabSelector") {
                            RuiConnectedSelectorRow(
                                options = tabLabels,
                                selectedIndex = selectedTab.ordinal,
                                onSelect = { idx ->
                                    val next = TripTab.entries[idx]
                                    if (next != selectedTab) {
                                        RuiHaptics.tick(view)
                                        selectedTab = next
                                    }
                                },
                            )
                        }
                    }

                    val activeTab = if (isLegacyV2) TripTab.Daily else selectedTab
                    when (activeTab) {
                        TripTab.Records -> {
                            val recordsErr = tripState.sectionErrors["records"] ?: tripState.globalError
                            if (!recordsErr.isNullOrBlank() && tripState.records.isNotEmpty()) {
                                item(key = "recordsInlineErr") {
                                    TripInlineErrorBanner(
                                        message = recordsErr,
                                        onRetry = { repository?.refreshTripFootprint(force = true) },
                                    )
                                }
                            }
                            if (tripState.records.isNotEmpty()) {
                                item(key = "recordsSummary") {
                                    TripSummaryStrip(
                                        prefix = "已加载 ${recordsSummary.tripCount} 段",
                                        summary = recordsSummary,
                                        powertrain = uiState.powertrain,
                                    )
                                }
                                itemsIndexed(
                                    items = tripState.records,
                                    key = { index, item -> "rec_${item.id}_$index" },
                                ) { _, item ->
                                    TripRecordCard(
                                        item = item,
                                        powertrain = uiState.powertrain,
                                        onClick = { inspectingTrip = item },
                                    )
                                }
                                if (tripState.recordsHasNext) {
                                    item(key = "loadMoreRecords") {
                                        TripLoadMoreRow(
                                            loading = tripState.isLoadingMoreRecords,
                                            onClick = { repository?.loadMoreTripRecords() },
                                        )
                                    }
                                }
                            } else if (!tripState.isLoading) {
                                item(key = "recordsEmptyOrErr") {
                                    if (!recordsErr.isNullOrBlank()) {
                                        TripSectionErrorCard(
                                            title = "行程记录加载失败",
                                            detail = recordsErr,
                                            onRetry = { repository?.refreshTripFootprint(force = true) },
                                        )
                                    } else {
                                        TripSectionEmptyCard(
                                            title = if (tripState.recordSwitchOn == false) "行程记录尚未开启" else "暂无历史行程",
                                            detail = if (tripState.recordSwitchOn == false) {
                                                "打开上方「云端行程记录」开关后，将在下次熄火自动同步新行程（历史行程不可补录）。"
                                            } else {
                                                "云端暂未返回历史行程记录，完成一次熄火出行后下拉刷新即可查看。"
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        TripTab.Daily -> {
                            item(key = "dayNavigator") {
                                TripDayNavigatorCard(
                                    selectedDay = tripState.selectedDay,
                                    todayKey = todayKey,
                                    loading = tripState.isLoadingDaily,
                                    onPrevDay = {
                                        val prev = shiftChinaDateKey(tripState.selectedDay, -1L, maxDateKey = todayKey)
                                        repository?.selectTripDay(prev)
                                    },
                                    onNextDay = {
                                        val next = shiftChinaDateKey(tripState.selectedDay, 1L, maxDateKey = todayKey)
                                        if (next != tripState.selectedDay) {
                                            repository?.selectTripDay(next)
                                        }
                                    },
                                )
                            }

                            val dailyErr = tripState.sectionErrors["daily"] ?: tripState.globalError
                            if (tripState.isLoadingDaily) {
                                item(key = "dailyLoading") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 28.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        LoadingIndicator(
                                            modifier = Modifier.size(26.dp),
                                            color = scheme.primary,
                                        )
                                    }
                                }
                            } else if (tripState.dailyRecords.isNotEmpty()) {
                                item(key = "dailySummary") {
                                    TripSummaryStrip(
                                        prefix = "当日 ${dailySummary.tripCount} 段",
                                        summary = dailySummary,
                                        powertrain = uiState.powertrain,
                                    )
                                }
                                itemsIndexed(
                                    items = tripState.dailyRecords,
                                    key = { index, item -> "day_${tripState.selectedDay}_${item.id}_$index" },
                                ) { _, item ->
                                    TripRecordCard(
                                        item = item,
                                        powertrain = uiState.powertrain,
                                        onClick = { inspectingTrip = item },
                                    )
                                }
                            } else if (!tripState.isLoading) {
                                item(key = "dailyEmptyOrErr") {
                                    if (!dailyErr.isNullOrBlank()) {
                                        TripSectionErrorCard(
                                            title = "当日行程加载失败",
                                            detail = dailyErr,
                                            onRetry = { repository?.selectTripDay(tripState.selectedDay) },
                                        )
                                    } else {
                                        TripSectionEmptyCard(
                                            title = "该日暂无行程",
                                            detail = "当前日期未查到云端行程记录，可点击左侧按钮查看前一天。",
                                        )
                                    }
                                }
                            }
                        }

                        TripTab.Analysis -> {
                            val anaErr = tripState.sectionErrors["analysis"] ?: tripState.globalError
                            if (!anaErr.isNullOrBlank() && tripState.analysisItems.isNotEmpty()) {
                                item(key = "analysisInlineErr") {
                                    TripInlineErrorBanner(
                                        message = anaErr,
                                        onRetry = { repository?.refreshTripFootprint(force = true) },
                                    )
                                }
                            }
                            if (tripState.analysisItems.isNotEmpty()) {
                                itemsIndexed(
                                    items = tripState.analysisItems,
                                    key = { index, item -> "ana_${item.id}_$index" },
                                ) { _, item ->
                                    TripAnalysisCard(
                                        item = item,
                                        powertrain = uiState.powertrain,
                                    )
                                }
                                if (tripState.analysisHasNext) {
                                    item(key = "loadMoreAnalysis") {
                                        TripLoadMoreRow(
                                            loading = tripState.isLoadingMoreAnalysis,
                                            onClick = { repository?.loadMoreTripAnalysis() },
                                        )
                                    }
                                }
                            } else if (!tripState.isLoading) {
                                item(key = "analysisEmptyOrErr") {
                                    if (!anaErr.isNullOrBlank()) {
                                        TripSectionErrorCard(
                                            title = "驾驶分析加载失败",
                                            detail = anaErr,
                                            onRetry = { repository?.refreshTripFootprint(force = true) },
                                        )
                                    } else {
                                        TripSectionEmptyCard(
                                            title = "暂无驾驶分析报告",
                                            detail = "累计一定行驶里程后，奇瑞云端将生成驾驶评分与能耗分析报告。",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "tripNavSpacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }

    // 单段行程详情弹窗
    inspectingTrip?.let { trip ->
        val isDeleting = tripState.deletingTripId == trip.id
        RuiLiquidDialog(
            onDismissRequest = { inspectingTrip = null },
            title = "行程详情",
            message = buildTripTimeRange(trip).ifBlank { "行程统计与能耗明细" },
            confirmText = "关闭",
            onConfirm = { inspectingTrip = null },
            dismissText = if (trip.canDelete && !isLegacyV2) "删除记录" else null,
            onDismissAction = if (trip.canDelete && !isLegacyV2) {
                {
                    inspectingTrip = null
                    confirmDeleteTrip = trip
                }
            } else {
                null
            },
            confirmLoading = isDeleting,
        ) {
            if (trip.trackPoints.size >= 2) {
                TripRoutePreviewCanvas(
                    points = trip.trackPoints,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TripDetailStatLine("行驶里程", formatKm(trip.distanceKm))
                TripDetailStatLine("行驶时长", formatDurationMin(trip.durationMin))
                trip.avgSpeedKmh?.let { TripDetailStatLine("平均车速", "${formatOneDecimal(it)} km/h") }
                trip.maxSpeedKmh?.let { TripDetailStatLine("最高车速", "${formatOneDecimal(it)} km/h") }
                if (uiState.powertrain != PowertrainType.ICE) {
                    trip.avgElecKwh100km?.let { TripDetailStatLine("百公里电耗", "${formatOneDecimal(it)} kWh") }
                    trip.energyUsedKwh?.let { TripDetailStatLine("本次耗电", "${formatOneDecimal(it)} kWh") }
                }
                if (uiState.powertrain != PowertrainType.BEV) {
                    trip.avgFuelL100km?.let { TripDetailStatLine("百公里油耗", "${formatOneDecimal(it)} L") }
                    trip.fuelUsedL?.let { TripDetailStatLine("本次耗油", "${formatOneDecimal(it)} L") }
                }
                trip.score?.let { TripDetailStatLine("驾驶评分", "$it 分") }
                if (trip.startLabel.isNotBlank()) TripDetailStatLine("起点", trip.startLabel)
                if (trip.endLabel.isNotBlank()) TripDetailStatLine("终点", trip.endLabel)
            }
        }
    }

    // 删除行程二次确认弹窗
    confirmDeleteTrip?.let { target ->
        RuiLiquidDialog(
            onDismissRequest = { confirmDeleteTrip = null },
            title = "删除该条行程记录",
            message = "删除后将从奇瑞云端移除该次行程记录，且不可恢复。",
            confirmText = "确认删除",
            onConfirm = {
                confirmDeleteTrip = null
                repository?.deleteTripRecord(target)
            },
            dismissText = "取消",
            onDismissAction = { confirmDeleteTrip = null },
        )
    }

    // 脱敏接口字段结构弹窗（便于核对实车接口字段，不含任何个人位置与车架号）
    if (showSchemaDialog) {
        RuiLiquidDialog(
            onDismissRequest = { showSchemaDialog = false },
            title = "行程接口字段（已脱敏）",
            message = if (copiedSchemaNotice) {
                "已复制到剪贴板，不含车架号、具体地址与经纬度。"
            } else {
                "仅记录接口返回字段名、类型与轨迹点数，不含位置与车架号，便于进一步精调适配。"
            },
            confirmText = if (copiedSchemaNotice) "已复制" else "复制报告",
            onConfirm = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("trip_schema", tripState.sanitizedSchemaReport))
                copiedSchemaNotice = true
            },
            dismissText = "关闭",
            onDismissAction = { showSchemaDialog = false },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainerLow)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = tripState.sanitizedSchemaReport,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum",
                        lineHeight = 18.sp,
                    ),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TripRecordingStatusCard(
    tripState: TripFootprintState,
    isLegacyV2: Boolean,
    onToggleSwitch: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    RuiShowroomCard(elevated = true) {
        when {
            !tripState.isSupported -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "实时表显模式",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = "当前智云老车通道不提供云端历史行程列表，下方展示实时车况中的总里程与分段能耗。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            isLegacyV2 -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "二代平台行程回看",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = "支持按日查询历史行程；行程记录开关需通过单次远程车控下发。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (tripState.recordSwitchSupported) {
                    RuiShowroomDivider()
                    RuiShowroomToggleRow(
                        title = "行程记录开关",
                        summary = "切换后走单次远程指令，请在首页确认回执",
                        checked = tripState.recordSwitchOn == true,
                        enabled = !tripState.isTogglingSwitch,
                        onCheckedChange = onToggleSwitch,
                    )
                }
            }

            else -> {
                val stateErr = tripState.sectionErrors["state"]
                val summary = when {
                    tripState.isTogglingSwitch -> "正在同步开关状态…"
                    tripState.recordSwitchOn == true -> "已开启 · 每次熄火后自动同步新行程"
                    tripState.recordSwitchOn == false -> "已关闭 · 开启后记录后续行程（历史不补录）"
                    !stateErr.isNullOrBlank() -> "状态读取受限（$stateErr）"
                    else -> "开启后自动记录后续熄火行程与轨迹"
                }
                RuiShowroomToggleRow(
                    title = "云端行程记录",
                    summary = summary,
                    checked = tripState.recordSwitchOn == true,
                    enabled = !tripState.isTogglingSwitch && tripState.recordSwitchSupported,
                    onCheckedChange = onToggleSwitch,
                )
            }
        }
    }
}

@Composable
private fun EnergyBreakdownCard(
    breakdown: EnergySegmentBreakdown,
    powertrain: PowertrainType,
) {
    val scheme = MaterialTheme.colorScheme
    RuiShowroomCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "表显里程与能耗",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "实时车况",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            val topMetrics = buildList {
                add("总里程" to formatOdometer(breakdown.odometerKm))
                if (powertrain != PowertrainType.ICE) {
                    add("充后里程" to formatKm(breakdown.afterChargeKm))
                }
                if (powertrain != PowertrainType.BEV) {
                    add("油后里程" to formatKm(breakdown.afterOilKm))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                topMetrics.forEach { (label, value) ->
                    MetricTile(
                        label = label,
                        value = value,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val subMetrics = buildList {
                if (powertrain != PowertrainType.ICE && breakdown.avgElecKwh100km != null) {
                    add("平均电耗" to "${formatOneDecimal(breakdown.avgElecKwh100km)} kWh")
                }
                if (powertrain != PowertrainType.BEV && breakdown.avgFuelL100km != null) {
                    add("平均油耗" to "${formatOneDecimal(breakdown.avgFuelL100km)} L")
                }
                val avgSpeed = breakdown.afterChargeAvgSpeedKmh ?: breakdown.afterOilAvgSpeedKmh
                if (avgSpeed != null) {
                    add("分段均速" to "${formatOneDecimal(avgSpeed)} km/h")
                }
            }
            if (subMetrics.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    subMetrics.forEach { (label, value) ->
                        MetricTile(
                            label = label,
                            value = value,
                            compact = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (breakdown.hasEnergyRates) {
                EnergyRateStackedBar(breakdown = breakdown)
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = (if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall).copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EnergyRateStackedBar(breakdown: EnergySegmentBreakdown) {
    val scheme = MaterialTheme.colorScheme
    val segments = listOf(
        Triple("行驶", breakdown.travelRatePct ?: 0.0, scheme.primary),
        Triple("空调温控", breakdown.thermalRatePct ?: 0.0, scheme.secondary),
        Triple("低压", breakdown.lowVoltageRatePct ?: 0.0, scheme.tertiary),
        Triple("其他", breakdown.otherRatePct ?: 0.0, scheme.outline),
    ).filter { it.second > 0.0 }
    val total = segments.sumOf { it.second }.takeIf { it > 0.0 } ?: return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(scheme.surfaceContainerHigh),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            segments.forEach { (_, pct, color) ->
                Box(
                    modifier = Modifier
                        .weight((pct / total).toFloat().coerceAtLeast(0.03f))
                        .fillMaxSize()
                        .background(color),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            segments.forEach { (label, pct, color) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                    Text(
                        text = "$label ${pct.roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun LastTripPreviewCard(
    trip: TripRecordItem,
    trackPoints: List<TripTrackPoint>,
    powertrain: PowertrainType,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }

    RuiShowroomCard(
        modifier = Modifier
            .ruiPressScale(interaction, pressedScale = 0.985f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    RuiHaptics.click(view)
                    onClick()
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = RuiIcons.TripRoute,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "最近一次行程",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
                val timeRange = buildTripTimeRange(trip)
                if (timeRange.isNotBlank()) {
                    Text(
                        text = timeRange,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Icon(
                    imageVector = RuiIcons.ChevronRight,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(16.dp),
                )
            }

            if (trackPoints.size >= 2) {
                TripRoutePreviewCanvas(
                    points = trackPoints,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(124.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricTile(
                    label = "里程",
                    value = formatKm(trip.distanceKm),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "时长",
                    value = formatDurationMin(trip.durationMin),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = consumptionMetricLabel(trip, powertrain),
                    value = consumptionMetricValue(trip, powertrain),
                    modifier = Modifier.weight(1f),
                )
            }

            if (trip.startLabel.isNotBlank() || trip.endLabel.isNotBlank()) {
                val routeText = buildString {
                    append(trip.startLabel.ifBlank { "起点" })
                    append("  →  ")
                    append(trip.endLabel.ifBlank { "终点" })
                }
                Text(
                    text = routeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 纯矢量轨迹预览画布（自适应深浅色与 OLED，零第三方地图依赖、零精确坐标文字暴露）。
 */
@Composable
private fun TripRoutePreviewCanvas(
    points: List<TripTrackPoint>,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val sampled = remember(points) { downsampleTrack(points, maxPoints = 220) }
    val gridColor = scheme.outlineVariant.copy(alpha = 0.28f)
    val routeColor = scheme.primary
    val haloColor = scheme.primary.copy(alpha = 0.16f)
    val surfaceBg = scheme.surfaceContainerLow

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(surfaceBg)
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.32f), RoundedCornerShape(16.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padX = 22.dp.toPx()
            val padY = 18.dp.toPx()
            val drawW = (size.width - padX * 2f).coerceAtLeast(1f)
            val drawH = (size.height - padY * 2f).coerceAtLeast(1f)

            // 极轻背景参考网格
            val gridStroke = 0.6.dp.toPx()
            for (i in 1..3) {
                val y = size.height * i / 4f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = gridStroke)
            }
            for (i in 1..4) {
                val x = size.width * i / 5f
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = gridStroke)
            }

            if (sampled.size < 2) return@Canvas
            val minLat = sampled.minOf { it.lat }
            val maxLat = sampled.maxOf { it.lat }
            val minLon = sampled.minOf { it.lon }
            val maxLon = sampled.maxOf { it.lon }
            val spanLat = max(abs(maxLat - minLat), 0.0004)
            val spanLon = max(abs(maxLon - minLon), 0.0004)

            // 保持地理纵横比居中缩放，避免短途路线被拉扁
            val scale = minOf(drawW / spanLon.toFloat(), drawH / spanLat.toFloat())
            val usedW = spanLon.toFloat() * scale
            val usedH = spanLat.toFloat() * scale
            val offsetX = (size.width - usedW) / 2f
            val offsetY = (size.height - usedH) / 2f

            val offsets = sampled.map { pt ->
                val x = offsetX + ((pt.lon - minLon).toFloat() * scale)
                val y = offsetY + ((maxLat - pt.lat).toFloat() * scale)
                Offset(x, y)
            }

            val routePath = Path().apply {
                offsets.forEachIndexed { idx, p ->
                    if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                }
            }
            drawPath(
                path = routePath,
                color = haloColor,
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = routePath,
                color = routeColor,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            // 起点空心圆 + 终点实心圆
            val start = offsets.first()
            val end = offsets.last()
            drawCircle(color = surfaceBg, radius = 5.dp.toPx(), center = start)
            drawCircle(color = routeColor, radius = 4.2.dp.toPx(), center = start, style = Stroke(width = 2.dp.toPx()))
            drawCircle(color = surfaceBg, radius = 5.5.dp.toPx(), center = end)
            drawCircle(color = routeColor, radius = 4.dp.toPx(), center = end)
        }

        Text(
            text = "轨迹预览 · ${points.size} 点",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontFeatureSettings = "tnum",
            ),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun TripDayNavigatorCard(
    selectedDay: String,
    todayKey: String,
    loading: Boolean,
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val canGoNext = selectedDay < todayKey && !loading
    val prevInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }

    RuiShowroomCard(cornerRadius = 20.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .ruiPressScale(prevInteraction, pressedScale = 0.9f, enabled = !loading)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = prevInteraction,
                        indication = null,
                        enabled = !loading,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.tick(view)
                            onPrevDay()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RuiIcons.ChevronLeft,
                    contentDescription = "前一天",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }

            Text(
                text = formatChinaDateLabel(selectedDay, todayKey),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .alpha(if (canGoNext) 1f else 0.32f)
                    .ruiPressScale(nextInteraction, pressedScale = 0.9f, enabled = canGoNext)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = nextInteraction,
                        indication = null,
                        enabled = canGoNext,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.tick(view)
                            onNextDay()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RuiIcons.ChevronRight,
                    contentDescription = "后一天",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TripSummaryStrip(
    prefix: String,
    summary: TripPeriodSummary,
    powertrain: PowertrainType,
) {
    val scheme = MaterialTheme.colorScheme
    val parts = buildList {
        add(prefix)
        if (summary.totalDistanceKm > 0.0) add("共 ${formatOneDecimal(summary.totalDistanceKm)} km")
        if (summary.totalDurationMin > 0) add("${summary.totalDurationMin} 分钟")
        if (powertrain != PowertrainType.ICE && summary.avgElecKwh100km != null) {
            add("均电耗 ${formatOneDecimal(summary.avgElecKwh100km)}")
        } else if (powertrain != PowertrainType.BEV && summary.avgFuelL100km != null) {
            add("均油耗 ${formatOneDecimal(summary.avgFuelL100km)}")
        }
    }
    Text(
        text = parts.joinToString(" · "),
        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        color = scheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun TripRecordCard(
    item: TripRecordItem,
    powertrain: PowertrainType,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }

    RuiShowroomCard(
        cornerRadius = 22.dp,
        modifier = Modifier
            .ruiPressScale(interaction, pressedScale = 0.985f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    RuiHaptics.click(view)
                    onClick()
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = buildTripTimeRange(item).ifBlank { item.dateKey.ifBlank { "历史行程" } },
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                item.score?.let { score ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "$score 分",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = item.distanceKm?.let { formatOneDecimal(it) } ?: "—",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = "km",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }

                val detailTags = buildList {
                    item.durationMin?.let { add("${it}分钟") }
                    item.avgSpeedKmh?.let { add("${it.roundToInt()}km/h") }
                    if (powertrain != PowertrainType.ICE) {
                        item.avgElecKwh100km?.let { add("${formatOneDecimal(it)}度/百km") }
                    }
                    if (powertrain != PowertrainType.BEV) {
                        item.avgFuelL100km?.let { add("${formatOneDecimal(it)}L/百km") }
                    }
                }
                if (detailTags.isNotEmpty()) {
                    Text(
                        text = detailTags.take(3).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (item.startLabel.isNotBlank() || item.endLabel.isNotBlank()) {
                val route = "${item.startLabel.ifBlank { "起点" }}  →  ${item.endLabel.ifBlank { "终点" }}"
                Text(
                    text = route,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TripAnalysisCard(
    item: TripAnalysisItem,
    powertrain: PowertrainType,
) {
    val scheme = MaterialTheme.colorScheme
    RuiShowroomCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = item.periodLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val badge = buildString {
                    item.score?.let { append("$it 分") }
                    if (!item.grade.isNullOrBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(item.grade)
                    }
                }
                if (badge.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            val stats = buildList {
                item.distanceKm?.let { add("里程 ${formatOneDecimal(it)} km") }
                item.durationMin?.let { add("时长 ${it} 分钟") }
                if (powertrain != PowertrainType.ICE) {
                    item.avgElecKwh100km?.let { add("电耗 ${formatOneDecimal(it)} kWh") }
                }
                if (powertrain != PowertrainType.BEV) {
                    item.avgFuelL100km?.let { add("油耗 ${formatOneDecimal(it)} L") }
                }
            }
            if (stats.isNotEmpty()) {
                Text(
                    text = stats.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
            }

            if (item.highlights.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item.highlights.forEach { line ->
                        Text(
                            text = "· $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TripLoadMoreRow(
    loading: Boolean,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            LoadingIndicator(
                modifier = Modifier.size(22.dp),
                color = scheme.primary,
            )
        } else {
            FilledTonalButton(
                onClick = {
                    RuiHaptics.click(view)
                    onClick()
                },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = scheme.surfaceContainerHigh,
                    contentColor = scheme.onSurface,
                ),
            ) {
                Text(
                    text = "加载更多",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun TripInlineErrorBanner(
    message: String,
    onRetry: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.errorContainer)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onErrorContainer,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = {
                RuiHaptics.click(view)
                onRetry()
            },
        ) {
            Text(
                text = "重试",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onErrorContainer,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun TripSectionErrorCard(
    title: String,
    detail: String,
    onRetry: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    RuiShowroomCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            FilledTonalButton(
                onClick = {
                    RuiHaptics.click(view)
                    onRetry()
                },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = scheme.surfaceContainerHigh,
                    contentColor = scheme.onSurface,
                ),
            ) {
                Text(
                    text = "重新加载",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun TripSectionEmptyCard(
    title: String,
    detail: String,
) {
    val scheme = MaterialTheme.colorScheme
    RuiShowroomCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = RuiIcons.TripRoute,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TripDetailStatLine(label: String, value: String) {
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
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun buildTripTimeRange(trip: TripRecordItem): String = when {
    trip.startTimeText.isNotBlank() && trip.endTimeText.isNotBlank() ->
        "${trip.startTimeText} – ${trip.endTimeText}"
    trip.startTimeText.isNotBlank() -> trip.startTimeText
    else -> trip.dateKey
}

private fun consumptionMetricLabel(trip: TripRecordItem, powertrain: PowertrainType): String = when {
    powertrain == PowertrainType.BEV -> "电耗"
    powertrain == PowertrainType.ICE -> "油耗"
    trip.avgElecKwh100km != null -> "电耗"
    trip.avgFuelL100km != null -> "油耗"
    else -> "均速"
}

private fun consumptionMetricValue(trip: TripRecordItem, powertrain: PowertrainType): String = when {
    powertrain == PowertrainType.BEV -> trip.avgElecKwh100km?.let { "${formatOneDecimal(it)} kWh" } ?: "—"
    powertrain == PowertrainType.ICE -> trip.avgFuelL100km?.let { "${formatOneDecimal(it)} L" } ?: "—"
    trip.avgElecKwh100km != null -> "${formatOneDecimal(trip.avgElecKwh100km)} kWh"
    trip.avgFuelL100km != null -> "${formatOneDecimal(trip.avgFuelL100km)} L"
    trip.avgSpeedKmh != null -> "${formatOneDecimal(trip.avgSpeedKmh)} km/h"
    else -> "—"
}

private fun formatOneDecimal(v: Double): String = String.format(Locale.US, "%.1f", v)

private fun formatKm(km: Double?): String = if (km != null) "${formatOneDecimal(km)} km" else "—"

private fun formatOdometer(km: Double?): String = if (km != null) "${km.roundToInt()} km" else "—"

private fun formatDurationMin(min: Int?): String = when {
    min == null -> "—"
    min >= 60 -> "${min / 60}h ${min % 60}m"
    else -> "$min 分钟"
}

private fun downsampleTrack(points: List<TripTrackPoint>, maxPoints: Int): List<TripTrackPoint> {
    if (points.size <= maxPoints || maxPoints < 2) return points
    val step = (points.size - 1).toDouble() / (maxPoints - 1)
    return List(maxPoints) { idx ->
        points[(idx * step).roundToInt().coerceIn(0, points.lastIndex)]
    }
}
