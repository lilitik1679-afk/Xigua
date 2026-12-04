package com.example.ruichekong.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chery.sdk.PlatformKind
import com.example.ruichekong.data.EnergySegmentBreakdown
import com.example.ruichekong.data.HomeMapStyle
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
import com.example.ruichekong.ui.components.RuiTripRouteMapView
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.RuiShowroomCard
import com.example.ruichekong.ui.components.expressive.RuiShowroomDivider
import com.example.ruichekong.ui.components.expressive.RuiShowroomToggleRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val TripOriginDotColor = Color(0xFF22C55E)
private val TripDestDotColor = Color(0xFF3B82F6)

/**
 * 「我的」二级全屏页面：行程助手（实景高德路线地图、行程足迹、按日回看、驾驶分析与实时分段能耗）。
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
    var localMapStyle by rememberSaveable(uiState.settings.homeMapStyle) {
        mutableStateOf(uiState.settings.homeMapStyle)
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

    val currentCarPoint = remember(uiState.vehicleState) {
        val st = uiState.vehicleState
        val lat = st?.gcj02Lat ?: st?.wgs84Lat
        val lon = st?.gcj02Lon ?: st?.wgs84Lon
        if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
            TripTrackPoint(lat = lat, lon = lon)
        } else {
            null
        }
    }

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
    val switchPromotedToTop = tripState.isSupported && !isLegacyV2 && tripState.recordSwitchOn == false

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
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (uiState.isDemoMode) {
                    item(key = "demoTip") {
                        Text(
                            text = "当前为演示模式示例行程，登录奇瑞账号后同步实车轨迹与能耗。",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }

                // 若云端行程开关明确处于关闭状态，置顶提醒引导开启
                if (switchPromotedToTop) {
                    item(key = "switchCardTop") {
                        TripRecordingStatusCard(
                            tripState = tripState,
                            isLegacyV2 = false,
                            onToggleSwitch = { repository?.setTripRecordingEnabled(it) },
                        )
                    }
                }

                // 1. 首屏实景地图主角卡（有最近轨迹绘路线；无轨迹但有实时车位绘停车实景图）
                val heroTrip = tripState.lastTrip
                val heroTrack = tripState.lastTripTrack.ifEmpty { heroTrip?.trackPoints.orEmpty() }
                val heroMapPoints = when {
                    heroTrack.size >= 2 -> heroTrack
                    currentCarPoint != null -> listOf(currentCarPoint)
                    else -> emptyList()
                }
                if (heroTrip != null || heroMapPoints.isNotEmpty()) {
                    item(key = "heroMapCard") {
                        TripHeroMapCard(
                            trip = heroTrip,
                            mapPoints = heroMapPoints,
                            mapStyle = localMapStyle,
                            powertrain = uiState.powertrain,
                            onToggleMapStyle = {
                                localMapStyle = if (localMapStyle == HomeMapStyle.ShowroomSlate) {
                                    HomeMapStyle.Satellite
                                } else {
                                    HomeMapStyle.ShowroomSlate
                                }
                            },
                            onOpenDetail = heroTrip?.let { trip -> { inspectingTrip = trip } },
                        )
                    }
                }

                // 2. 车辆里程与能耗仪表卡（直接消费实时车况，0 网络等待）
                if (energyBreakdown.hasAnyMetrics || energyBreakdown.hasEnergyRates) {
                    item(key = "energyDashboardCard") {
                        EnergyDashboardCard(
                            breakdown = energyBreakdown,
                            powertrain = uiState.powertrain,
                        )
                    }
                }

                // 3. 智云只读提示或二代平台说明
                if (!tripState.isSupported || isLegacyV2) {
                    item(key = "platformCard") {
                        TripRecordingStatusCard(
                            tripState = tripState,
                            isLegacyV2 = isLegacyV2,
                            onToggleSwitch = { repository?.setTripRecordingEnabled(it) },
                        )
                    }
                }

                // 4. 云端历史行程 / 按日回看 / 驾驶分析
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

                // 正常开启或待查态时，将「云端行程记录开关」置于列表底部，不侵占首屏地图视域
                if (tripState.isSupported && !isLegacyV2 && !switchPromotedToTop) {
                    item(key = "switchCardBottom") {
                        TripRecordingStatusCard(
                            tripState = tripState,
                            isLegacyV2 = false,
                            onToggleSwitch = { repository?.setTripRecordingEnabled(it) },
                        )
                    }
                }

                item(key = "tripNavSpacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }

    // 单段行程详情弹窗（内嵌真实高德路线地图）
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
                RuiTripRouteMapView(
                    points = trip.trackPoints,
                    mapStyle = localMapStyle,
                    bottomPaddingFraction = 0.16f,
                    aspectRatioValue = 1.65f,
                    modifier = Modifier.clip(RoundedCornerShape(18.dp)),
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

    // 脱敏接口字段结构弹窗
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

/**
 * 首屏实景地图主角卡片：全画幅高德路网/卫星实景 + 精准轨迹叠加 + 悬浮里程与起终点 footer。
 */
@Composable
private fun TripHeroMapCard(
    trip: TripRecordItem?,
    mapPoints: List<TripTrackPoint>,
    mapStyle: HomeMapStyle,
    powertrain: PowertrainType,
    onToggleMapStyle: () -> Unit,
    onOpenDetail: (() -> Unit)?,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val styleToggleInteraction = remember { MutableInteractionSource() }
    val hasTrack = mapPoints.size >= 2
    val overlayDarkSurface = isDark || mapStyle == HomeMapStyle.Satellite
    val pillBg = if (overlayDarkSurface) Color(0xBD0D1016) else Color(0xE8FFFFFF)
    val pillBorder = if (overlayDarkSurface) Color.White.copy(alpha = 0.14f) else scheme.outlineVariant.copy(alpha = 0.55f)
    val pillText = if (overlayDarkSurface) Color(0xFFF3F6FA) else Color(0xFF141820)
    val scrimBottomColor = if (isDark) scheme.surfaceContainer else scheme.surfaceContainerLow

    RuiShowroomCard(
        cornerRadius = 26.dp,
        elevated = true,
        modifier = Modifier
            .then(
                if (onOpenDetail != null) {
                    Modifier
                        .ruiPressScale(interaction, pressedScale = 0.988f)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.click(view)
                                onOpenDetail()
                            },
                        )
                } else {
                    Modifier
                },
            ),
    ) {
        if (mapPoints.isNotEmpty()) {
            RuiTripRouteMapView(
                points = mapPoints,
                mapStyle = mapStyle,
                bottomPaddingFraction = if (trip != null) 0.34f else 0.22f,
                aspectRatioValue = 1.48f,
            ) {
                // 底部丝滑融入卡片底色，确保大字里程在任何路网/卫星底图上清晰锐利
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(108.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.58f to scrimBottomColor.copy(alpha = 0.80f),
                                    1.0f to scrimBottomColor,
                                ),
                            ),
                        ),
                )

                // 左上状态胶囊（最近行程时间或当前位置）
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 12.dp, top = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(pillBg)
                        .border(0.75.dp, pillBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (hasTrack) TripOriginDotColor else TripDestDotColor),
                    )
                    Text(
                        text = when {
                            trip != null -> {
                                val t = buildTripTimeRange(trip)
                                if (t.isNotBlank()) "最近行程 · $t" else "最近一次行程"
                            }
                            else -> "当前车辆位置"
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

                // 右上路网/卫星切换（48dp 隐形触控热区）
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 4.dp, top = 4.dp)
                        .size(width = 64.dp, height = 44.dp)
                        .ruiPressScale(styleToggleInteraction, pressedScale = 0.92f)
                        .clickable(
                            interactionSource = styleToggleInteraction,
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
                            .clip(RoundedCornerShape(14.dp))
                            .background(pillBg)
                            .border(0.75.dp, pillBorder, RoundedCornerShape(14.dp))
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

                // 底部左侧大字里程 + 时长均速
                if (trip != null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 14.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = trip.distanceKm?.let(::formatOneDecimal) ?: "—",
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontSize = 34.sp,
                                        lineHeight = 38.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = (-0.8).sp,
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
                            val sub = buildList {
                                trip.durationMin?.let { add(formatDurationMin(it)) }
                                trip.avgSpeedKmh?.let { add("均速 ${formatOneDecimal(it)} km/h") }
                            }.joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        if (onOpenDetail != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(bottom = 4.dp),
                            ) {
                                Text(
                                    text = "详情",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Icon(
                                    imageVector = RuiIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else if (trip != null) {
            // 无轨迹坐标且未开定位时的干净排版头部
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "最近一次行程",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = buildTripTimeRange(trip),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = trip.distanceKm?.let(::formatOneDecimal) ?: "—",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = "km",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
        }

        // 卡片底部：起终点视觉标点 + 3 列精简能耗/评分指标（无嵌套套娃框）
        if (trip != null) {
            val hasRouteText = trip.startLabel.isNotBlank() || trip.endLabel.isNotBlank()
            val footerStats = buildHeroFooterStats(trip, powertrain)
            if (hasRouteText || footerStats.isNotEmpty()) {
                RuiShowroomDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (hasRouteText) {
                        TripOriginDestLine(
                            startLabel = trip.startLabel,
                            endLabel = trip.endLabel,
                        )
                    }
                    if (footerStats.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            footerStats.forEachIndexed { idx, (label, value) ->
                                if (idx > 0) {
                                    Box(
                                        modifier = Modifier
                                            .width(0.75.dp)
                                            .height(26.dp)
                                            .background(scheme.outlineVariant.copy(alpha = 0.40f)),
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = if (idx == 0) 0.dp else 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = value,
                                        style = MaterialTheme.typography.titleSmall.copy(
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
                        }
                    }
                }
            }
        }
    }
}

/** 绿点起点 → 蓝点终点紧凑路线标识行。 */
@Composable
private fun TripOriginDestLine(
    startLabel: String,
    endLabel: String,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.5.dp)
                .clip(CircleShape)
                .background(TripOriginDotColor),
        )
        Text(
            text = startLabel.ifBlank { "起点" },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            text = "→",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
            maxLines = 1,
            softWrap = false,
        )
        Box(
            modifier = Modifier
                .size(6.5.dp)
                .clip(CircleShape)
                .background(TripDestDotColor),
        )
        Text(
            text = endLabel.ifBlank { "终点" },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/**
 * 车辆表显里程与分段能耗仪表卡（去套娃框、双列大字排版 + 四项能耗占比条）。
 */
@Composable
private fun EnergyDashboardCard(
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
                    text = "里程与能耗",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                breakdown.odometerKm?.let { odo ->
                    Text(
                        text = "总里程 ${odo.roundToInt()} km",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            val columns = buildList {
                if (powertrain != PowertrainType.ICE) {
                    val sub = buildList {
                        breakdown.avgElecKwh100km?.let { add("电耗 ${formatOneDecimal(it)} kWh") }
                        breakdown.afterChargeAvgSpeedKmh?.let { add("均速 ${it.roundToInt()} km/h") }
                    }.joinToString(" · ")
                    add(Triple("充后里程", formatKm(breakdown.afterChargeKm), sub))
                }
                if (powertrain != PowertrainType.BEV) {
                    val sub = buildList {
                        breakdown.avgFuelL100km?.let { add("油耗 ${formatOneDecimal(it)} L") }
                        breakdown.afterOilAvgSpeedKmh?.let { add("均速 ${it.roundToInt()} km/h") }
                    }.joinToString(" · ")
                    add(Triple("油后里程", formatKm(breakdown.afterOilKm), sub))
                }
            }
            if (columns.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    columns.forEachIndexed { idx, (label, value, sub) ->
                        if (idx > 0) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .width(0.75.dp)
                                    .height(44.dp)
                                    .background(scheme.outlineVariant.copy(alpha = 0.42f)),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = scheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (breakdown.hasEnergyRates) {
                RuiShowroomDivider(horizontalPadding = 0.dp)
                EnergyRateStackedBar(breakdown = breakdown)
            }
        }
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
private fun TripRecordingStatusCard(
    tripState: TripFootprintState,
    isLegacyV2: Boolean,
    onToggleSwitch: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    RuiShowroomCard(elevated = tripState.recordSwitchOn == false) {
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
                        text = "当前智云老车通道不提供云端历史行程列表，以上展示实时车况中的总里程与分段能耗。",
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
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                if (item.trackPoints.size >= 2) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.primaryContainer.copy(alpha = 0.72f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "轨迹",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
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
                        text = item.distanceKm?.let(::formatOneDecimal) ?: "—",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.5).sp,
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
                    item.durationMin?.let { add(formatDurationMin(it)) }
                    if (powertrain != PowertrainType.ICE) {
                        item.avgElecKwh100km?.let { add("${formatOneDecimal(it)}度/百km") }
                    }
                    if (powertrain != PowertrainType.BEV) {
                        item.avgFuelL100km?.let { add("${formatOneDecimal(it)}L/百km") }
                    }
                    if (size < 2) item.avgSpeedKmh?.let { add("${it.roundToInt()}km/h") }
                }
                if (detailTags.isNotEmpty()) {
                    Text(
                        text = detailTags.take(2).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (item.startLabel.isNotBlank() || item.endLabel.isNotBlank()) {
                TripOriginDestLine(
                    startLabel = item.startLabel,
                    endLabel = item.endLabel,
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
                item.durationMin?.let { add("时长 ${formatDurationMin(it)}") }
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

private fun buildHeroFooterStats(
    trip: TripRecordItem,
    powertrain: PowertrainType,
): List<Pair<String, String>> = buildList {
    if (powertrain != PowertrainType.ICE) {
        trip.avgElecKwh100km?.let { add("百公里电耗" to "${formatOneDecimal(it)} kWh") }
    }
    if (powertrain != PowertrainType.BEV) {
        trip.avgFuelL100km?.let { add("百公里油耗" to "${formatOneDecimal(it)} L") }
    }
    if (size < 3) {
        trip.score?.let { add("驾驶评分" to "$it 分") }
    }
    if (size < 3) {
        trip.maxSpeedKmh?.let { add("最高车速" to "${it.roundToInt()} km/h") }
    }
}.take(3)

private fun buildTripTimeRange(trip: TripRecordItem): String = when {
    trip.startTimeText.isNotBlank() && trip.endTimeText.isNotBlank() ->
        "${trip.startTimeText} – ${trip.endTimeText}"
    trip.startTimeText.isNotBlank() -> trip.startTimeText
    else -> trip.dateKey
}

private fun formatOneDecimal(v: Double): String = String.format(Locale.US, "%.1f", v)

private fun formatKm(km: Double?): String = if (km != null) "${formatOneDecimal(km)} km" else "—"

private fun formatDurationMin(min: Int?): String = when {
    min == null -> "—"
    min >= 60 -> "${min / 60}h ${min % 60}m"
    else -> "$min 分钟"
}
