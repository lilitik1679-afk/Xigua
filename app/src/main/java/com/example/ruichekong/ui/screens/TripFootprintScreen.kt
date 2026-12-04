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
import com.example.ruichekong.data.buildTripWeekCalendar
import com.example.ruichekong.data.currentChinaDateKey
import com.example.ruichekong.data.extractEnergySegmentBreakdown
import com.example.ruichekong.data.formatChinaMonthTitle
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
 * 「我的」二级全屏页面：行程助手
 * - 首屏干净无遮挡的实景路线地图主角卡（点卡片或「详情」从底部上滑展开完整行程详情抽屉）；
 * - 按日回看采用 7 天周日历条 + 活跃日期圆点标记，告别单日箭头连点；
 * - 每条行程记录以「出发地 → 到达地」垂直路线时间轴为核心，清晰展示起终点与里程能耗。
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

    // 若后台逆地理补齐了正在查看行程的地名，同步刷新详情抽屉中的数据
    val liveInspectingTrip = remember(inspectingTrip, tripState.lastTrip, tripState.records, tripState.dailyRecords) {
        val cur = inspectingTrip ?: return@remember null
        (listOfNotNull(tripState.lastTrip) + tripState.records + tripState.dailyRecords)
            .firstOrNull { it.id == cur.id }
            ?: cur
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
    val toggleMapStyleAction: () -> Unit = {
        localMapStyle = if (localMapStyle == HomeMapStyle.ShowroomSlate) {
            HomeMapStyle.Satellite
        } else {
            HomeMapStyle.ShowroomSlate
        }
    }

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

                // 若云端行程开关明确处于关闭状态，置顶提醒
                if (switchPromotedToTop) {
                    item(key = "switchCardTop") {
                        TripRecordingStatusCard(
                            tripState = tripState,
                            isLegacyV2 = false,
                            onToggleSwitch = { repository?.setTripRecordingEnabled(it) },
                        )
                    }
                }

                // 1. 首屏最近行程实景主角卡（地图零重阴影遮挡 + 清晰排版信息区 + 点击上滑详情抽屉）
                val heroTrip = tripState.lastTrip
                val heroTrack = tripState.lastTripTrack.ifEmpty { heroTrip?.effectiveMapPoints.orEmpty() }
                val heroMapPoints = when {
                    heroTrack.isNotEmpty() -> heroTrack
                    currentCarPoint != null -> listOf(currentCarPoint)
                    else -> emptyList()
                }
                if (heroTrip != null || heroMapPoints.isNotEmpty()) {
                    item(key = "heroMapCard") {
                        LatestTripHeroCard(
                            trip = heroTrip,
                            mapPoints = heroMapPoints,
                            mapStyle = localMapStyle,
                            powertrain = uiState.powertrain,
                            onToggleMapStyle = toggleMapStyleAction,
                            onOpenDetail = heroTrip?.let { trip -> { inspectingTrip = trip } },
                        )
                    }
                }

                // 2. 车辆里程与能耗仪表卡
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

                // 4. 云端行程记录 / 按日回看 / 驾驶分析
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
                                    val totalTag = tripState.cloudTotalDistanceKm?.let {
                                        " · 云端累计 ${formatOneDecimal(it)} km"
                                    }.orEmpty()
                                    TripSummaryStrip(
                                        prefix = "已加载 ${recordsSummary.tripCount} 段$totalTag",
                                        summary = recordsSummary,
                                        powertrain = uiState.powertrain,
                                    )
                                }
                                val groupedByDate = tripState.records.groupBy { it.dateKey.ifBlank { "最近" } }
                                groupedByDate.forEach { (groupDate, groupTrips) ->
                                    item(key = "rec_hdr_$groupDate") {
                                        TripDateGroupHeader(
                                            dateKey = groupDate,
                                            todayKey = todayKey,
                                            trips = groupTrips,
                                        )
                                    }
                                    itemsIndexed(
                                        items = groupTrips,
                                        key = { index, item -> "rec_${groupDate}_${item.id}_$index" },
                                    ) { _, item ->
                                        TripRecordRouteCard(
                                            item = item,
                                            powertrain = uiState.powertrain,
                                            onClick = { inspectingTrip = item },
                                        )
                                    }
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
                                            title = if (tripState.recordSwitchOn == false) "行程记录尚未开启" else "云端暂未查到历史行程",
                                            detail = if (tripState.recordSwitchOn == false) {
                                                "开启上方「云端行程记录」开关后，系统会自动记录后续出行轨迹。"
                                            } else {
                                                "可切至「按日回看」选择往日日期，或点右上角「字段」查看接口返回结构。"
                                            },
                                            actionLabel = if (tripState.recordSwitchOn != false) "切到按日回看" else null,
                                            onAction = if (tripState.recordSwitchOn != false) {
                                                { selectedTab = TripTab.Daily }
                                            } else null,
                                        )
                                    }
                                }
                            }
                        }

                        TripTab.Daily -> {
                            item(key = "weekCalendarStrip") {
                                TripWeekCalendarCard(
                                    selectedDay = tripState.selectedDay,
                                    todayKey = todayKey,
                                    activeTripDates = tripState.activeTripDates,
                                    loading = tripState.isLoadingDaily,
                                    onSelectDay = { day ->
                                        repository?.selectTripDay(day)
                                    },
                                )
                            }

                            val dailyErr = tripState.sectionErrors["daily"] ?: tripState.globalError
                            if (tripState.isLoadingDaily && tripState.dailyRecords.isEmpty()) {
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
                                        prefix = "当日 ${dailySummary.tripCount} 段行程",
                                        summary = dailySummary,
                                        powertrain = uiState.powertrain,
                                    )
                                }
                                itemsIndexed(
                                    items = tripState.dailyRecords,
                                    key = { index, item -> "day_${tripState.selectedDay}_${item.id}_$index" },
                                ) { _, item ->
                                    TripRecordRouteCard(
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
                                        val latestActive = tripState.activeTripDates
                                            .filter { it != tripState.selectedDay }
                                            .maxOrNull()
                                        TripSectionEmptyCard(
                                            title = "${tripState.selectedDay} 无出行记录",
                                            detail = if (latestActive != null) {
                                                "日历条下方带圆点的日期均有记录，可直接点击切换。"
                                            } else {
                                                "点击上方日历条中的其他日期，或切换「上周」查看更早行程。"
                                            },
                                            actionLabel = latestActive?.let { "跳到 $it" },
                                            onAction = latestActive?.let { day ->
                                                { repository?.selectTripDay(day) }
                                            },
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

                // 正常开启态下，将记录开关置于页面底部，不抢占首屏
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

    // 底部上滑展开的完整行程详情抽屉（真实地图 + 全维度数据 + 路线时间轴）
    liveInspectingTrip?.let { trip ->
        TripDetailBottomSheet(
            trip = trip,
            fallbackCarPoint = currentCarPoint,
            powertrain = uiState.powertrain,
            platform = tripState.platform,
            mapStyle = localMapStyle,
            canDelete = trip.canDelete && !isLegacyV2,
            isDeleting = tripState.deletingTripId == trip.id,
            onToggleMapStyle = toggleMapStyleAction,
            onRequestDelete = {
                inspectingTrip = null
                confirmDeleteTrip = trip
            },
            onDismiss = { inspectingTrip = null },
        )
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

    // 脱敏接口字段结构弹窗（现位于 zIndex=20f 顶层，点击立现）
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
 * 重设计后的首屏「最近一次行程」主角卡：
 * - 上半区：纯净无遮挡的真实高德路线地图（仅保留左上轻标签与右上路网/卫星切换，绝不用大块黑灰遮罩糊掉地图）；
 * - 下半区：大字里程 + 「查看详情」胶囊、清晰两行垂直起终点路线、3 列精简行驶与能耗指标。
 */
@Composable
private fun LatestTripHeroCard(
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
    val overlayDark = isDark || mapStyle == HomeMapStyle.Satellite
    val pillBg = if (overlayDark) Color(0xBD0D1016) else Color(0xEBFFFFFF)
    val pillBorder = if (overlayDark) Color.White.copy(alpha = 0.14f) else scheme.outlineVariant.copy(alpha = 0.55f)
    val pillText = if (overlayDark) Color(0xFFF3F6FA) else Color(0xFF141820)

    RuiShowroomCard(
        cornerRadius = 26.dp,
        elevated = true,
        modifier = Modifier.then(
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
                bottomPaddingFraction = 0.18f,
                aspectRatioValue = 1.62f,
            ) {
                // 左上极轻状态胶囊（不遮挡路线主体）
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 12.dp, top = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(pillBg)
                        .border(0.75.dp, pillBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(if (hasTrack) TripOriginDotColor else TripDestDotColor),
                    )
                    Text(
                        text = when {
                            trip != null && hasTrack -> "最近行程 · ${mapPoints.size} 点"
                            trip != null -> "最近行程"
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

                // 右上路网/卫星一键切换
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
            // 地图底缘精致分割线，彻底隔离地图画面与下方遥测区
            RuiShowroomDivider(horizontalPadding = 0.dp)
        }

        if (trip != null) {
            val pureEvAccent = if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 第一行：大字里程 + 纯电/评分微标 + 右侧「详情」高对比胶囊
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = trip.distanceKm?.let(::formatOneDecimal) ?: "—",
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontSize = 35.sp,
                                        lineHeight = 39.sp,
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
                            if (trip.isZeroFuelTrip && powertrain != PowertrainType.ICE) {
                                Box(
                                    modifier = Modifier
                                        .padding(bottom = 5.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(pureEvAccent.copy(alpha = if (isDark) 0.16f else 0.11f))
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = "纯电零油耗",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = pureEvAccent,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        val timeMeta = buildList {
                            val r = buildTripTimeRange(trip)
                            if (r.isNotBlank()) add(r)
                            trip.durationMin?.let { add(formatDurationMin(it)) }
                        }.joinToString(" · ")
                        if (timeMeta.isNotBlank()) {
                            Text(
                                text = timeMeta,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    if (onOpenDetail != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(scheme.surfaceContainerHigh)
                                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "详情",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                color = scheme.onSurface,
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

                // 第二行：柔和内嵌式起终点车票条（右对齐起止时刻，一目了然）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(scheme.surfaceContainerLow)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    VerticalOriginDestBlock(
                        startLabel = trip.startLabel,
                        endLabel = trip.endLabel,
                        startTime = extractClockLabel(trip.startTimeText),
                        endTime = extractClockLabel(trip.endTimeText),
                        showInlineTimes = true,
                    )
                }

                // 第三行：精简动态行驶指标（仅展示真实有值维度）
                val footerStats = buildHeroFooterStats(trip, powertrain)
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
                                        .height(24.dp)
                                        .background(scheme.outlineVariant.copy(alpha = 0.36f)),
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = if (idx == 0) 2.dp else 10.dp),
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

/**
 * 垂直两行起终点路线区块（绿点出发 + 竖向引导线 + 蓝点到达），彻底取代看不清起终点的裸数字卡片。
 */
@Composable
private fun VerticalOriginDestBlock(
    startLabel: String,
    endLabel: String,
    startTime: String,
    endTime: String,
    modifier: Modifier = Modifier,
    showInlineTimes: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val startDisplay = startLabel.ifBlank {
        if (startTime.isNotBlank() && !showInlineTimes) "出发点（$startTime）" else "出发点（未上报路名）"
    }
    val endDisplay = endLabel.ifBlank {
        if (endTime.isNotBlank() && !showInlineTimes) "到达点（$endTime）" else "到达点（未上报路名）"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(TripOriginDotColor),
            )
            Text(
                text = startDisplay,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (startLabel.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                ),
                color = if (startLabel.isNotBlank()) scheme.onSurface else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showInlineTimes && startTime.isNotBlank()) {
                Text(
                    text = startTime,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Box(
            modifier = Modifier
                .padding(start = 3.dp, top = 1.dp, bottom = 1.dp)
                .width(1.2.dp)
                .height(10.dp)
                .background(scheme.outlineVariant.copy(alpha = 0.55f)),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(TripDestDotColor),
            )
            Text(
                text = endDisplay,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (endLabel.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                ),
                color = if (endLabel.isNotBlank()) scheme.onSurface else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showInlineTimes && endTime.isNotBlank()) {
                Text(
                    text = endTime,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 行程记录日期分组头（如「今天 · 4 段 · 52.3 km」）。 */
@Composable
private fun TripDateGroupHeader(
    dateKey: String,
    todayKey: String,
    trips: List<TripRecordItem>,
) {
    val scheme = MaterialTheme.colorScheme
    val yesterdayKey = remember(todayKey) { shiftChinaDateKey(todayKey, -1L, maxDateKey = todayKey) }
    val dayTitle = when (dateKey) {
        todayKey -> "今天 · ${dateKey.substring(5)}"
        yesterdayKey -> "昨天 · ${dateKey.substring(5)}"
        else -> if (dateKey.length == 10) dateKey.substring(5) else dateKey
    }
    val totalKm = trips.mapNotNull { it.distanceKm }.sum()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = dayTitle,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = if (totalKm > 0.0) "${trips.size} 段 · ${formatOneDecimal(totalKm)} km" else "${trips.size} 段",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 重设计后的 7 天周日历回看条：
 * - 顶栏显示「YYYY年M月」+ 快捷「今天」跳转 + 上周/下周翻页；
 * - 7 列等宽日期胶囊，有行程的日期下方显示醒目小圆点，一按直达目标日，告别低效的单日左右箭头连点。
 */
@Composable
private fun TripWeekCalendarCard(
    selectedDay: String,
    todayKey: String,
    activeTripDates: Set<String>,
    loading: Boolean,
    onSelectDay: (String) -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val weekDays = remember(selectedDay, todayKey, activeTripDates) {
        buildTripWeekCalendar(
            anchorDateKey = selectedDay,
            todayKey = todayKey,
            activeTripDates = activeTripDates,
        )
    }
    val monthTitle = remember(selectedDay) { formatChinaMonthTitle(selectedDay) }
    val canGoNextWeek = remember(weekDays, todayKey) {
        val lastDayOfWeek = weekDays.lastOrNull()?.dateKey ?: todayKey
        lastDayOfWeek < todayKey
    }
    val prevWeekInteraction = remember { MutableInteractionSource() }
    val nextWeekInteraction = remember { MutableInteractionSource() }

    RuiShowroomCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = monthTitle,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )

                if (selectedDay != todayKey) {
                    TextButton(
                        onClick = {
                            RuiHaptics.tick(view)
                            onSelectDay(todayKey)
                        },
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Text(
                            text = "回今天",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .ruiPressScale(prevWeekInteraction, pressedScale = 0.9f, enabled = !loading)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = prevWeekInteraction,
                            indication = null,
                            enabled = !loading,
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.tick(view)
                                val target = shiftChinaDateKey(selectedDay, -7L, maxDateKey = todayKey)
                                onSelectDay(target)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RuiIcons.ChevronLeft,
                        contentDescription = "上一周",
                        tint = scheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .alpha(if (canGoNextWeek && !loading) 1f else 0.28f)
                        .ruiPressScale(nextWeekInteraction, pressedScale = 0.9f, enabled = canGoNextWeek && !loading)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = nextWeekInteraction,
                            indication = null,
                            enabled = canGoNextWeek && !loading,
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.tick(view)
                                val target = shiftChinaDateKey(selectedDay, 7L, maxDateKey = todayKey)
                                onSelectDay(target)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RuiIcons.ChevronRight,
                        contentDescription = "下一周",
                        tint = scheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                weekDays.forEach { day ->
                    val isSelected = day.dateKey == selectedDay
                    val dayInteraction = remember(day.dateKey) { MutableInteractionSource() }
                    val clickable = !day.isFuture && !loading

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .alpha(if (day.isFuture) 0.30f else 1f)
                            .ruiPressScale(dayInteraction, pressedScale = 0.92f, enabled = clickable)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) scheme.primary else Color.Transparent)
                            .then(
                                if (day.isToday && !isSelected) {
                                    Modifier.border(
                                        1.dp,
                                        scheme.primary.copy(alpha = 0.45f),
                                        RoundedCornerShape(14.dp),
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clickable(
                                interactionSource = dayInteraction,
                                indication = null,
                                enabled = clickable,
                                role = Role.RadioButton,
                                onClick = {
                                    if (!isSelected) {
                                        RuiHaptics.tick(view)
                                        onSelectDay(day.dateKey)
                                    }
                                },
                            )
                            .padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (day.isToday) "今" else day.weekdayLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = if (isSelected) scheme.onPrimary.copy(alpha = 0.85f) else scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = day.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = if (isSelected || day.isToday) FontWeight.SemiBold else FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (isSelected) scheme.onPrimary else scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Box(
                            modifier = Modifier
                                .size(4.5.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        !day.hasTrips -> Color.Transparent
                                        isSelected -> scheme.onPrimary
                                        else -> TripOriginDotColor
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 车辆表显里程与分段能耗仪表卡。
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
                        text = "支持通过上方周日历按日查询历史行程；记录开关走单次远程指令。",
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
private fun TripSummaryStrip(
    prefix: String,
    summary: TripPeriodSummary,
    powertrain: PowertrainType,
) {
    val scheme = MaterialTheme.colorScheme
    val parts = buildList {
        add(prefix)
        if (summary.totalDistanceKm > 0.0) add("共 ${formatOneDecimal(summary.totalDistanceKm)} km")
        if (summary.totalDurationMin > 0) add(formatDurationMin(summary.totalDurationMin))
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

/**
 * 重设计后的路线优先行程卡片：
 * - 左侧核心突出「从哪出发 → 到哪结束」垂直路线时间轴，一眼分辨每段行程去向；
 * - 右侧醒目展示里程与时长；底栏汇总车速与能耗；整卡点击从底部上滑展开完整地图详情抽屉。
 */
@Composable
private fun TripRecordRouteCard(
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部：行程时间 + 地图/评分轻标签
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
                if (item.isZeroFuelTrip && powertrain != PowertrainType.ICE) {
                    val isDark = LocalDarkTheme.current
                    val pureEvAccent = if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(pureEvAccent.copy(alpha = if (isDark) 0.16f else 0.11f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "纯电",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = pureEvAccent,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                if (item.effectiveMapPoints.size >= 2) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.primaryContainer.copy(alpha = 0.72f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "地图",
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

            // 中段核心：左起终点垂直路线 + 右醒目里程/时长
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VerticalOriginDestBlock(
                    startLabel = item.startLabel,
                    endLabel = item.endLabel,
                    startTime = extractClockLabel(item.startTimeText),
                    endTime = extractClockLabel(item.endTimeText),
                    modifier = Modifier.weight(1f),
                )

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = item.distanceKm?.let(::formatOneDecimal) ?: "—",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 23.sp,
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
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    item.durationMin?.let { min ->
                        Text(
                            text = formatDurationMin(min),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // 底栏：车速与能耗摘要 + 右侧轻箭头
            val footerTags = buildList {
                item.avgSpeedKmh?.let { add("均速 ${it.roundToInt()} km/h") }
                item.maxSpeedKmh?.let { add("极速 ${it.roundToInt()} km/h") }
                if (item.isZeroFuelTrip && powertrain != PowertrainType.ICE) {
                    add("纯电零油耗")
                } else {
                    if (powertrain != PowertrainType.ICE) {
                        item.avgElecKwh100km?.let { add("电耗 ${formatOneDecimal(it)} kWh") }
                    }
                    if (powertrain != PowertrainType.BEV) {
                        item.avgFuelL100km?.takeIf { it > 0.0 }?.let { add("油耗 ${formatOneDecimal(it)} L") }
                    }
                }
            }
            if (footerTags.isNotEmpty()) {
                RuiShowroomDivider(horizontalPadding = 0.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = footerTags.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = RuiIcons.ChevronRight,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(15.dp),
                    )
                }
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
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val view = LocalView.current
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
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                FilledTonalButton(
                    onClick = {
                        RuiHaptics.click(view)
                        onAction()
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurface,
                    ),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

private fun buildHeroFooterStats(
    trip: TripRecordItem,
    powertrain: PowertrainType,
): List<Pair<String, String>> = buildList {
    trip.avgSpeedKmh?.let { add("平均车速" to "${formatOneDecimal(it)} km/h") }
    trip.maxSpeedKmh?.let { add("最高车速" to "${it.roundToInt()} km/h") }
    if (powertrain != PowertrainType.ICE) {
        trip.avgElecKwh100km?.let { add("百公里电耗" to "${formatOneDecimal(it)} kWh") }
    }
    if (powertrain != PowertrainType.BEV && size < 3) {
        trip.avgFuelL100km?.let {
            val label = if (it == 0.0) "燃油消耗" else "本程油耗"
            val value = if (it == 0.0) "0.0 L" else "${formatOneDecimal(it)} L"
            add(label to value)
        }
    }
    if (size < 3) {
        trip.score?.let { add("驾驶评分" to "$it 分") }
    }
}.take(3)

private fun buildTripTimeRange(trip: TripRecordItem): String = when {
    trip.startTimeText.isNotBlank() && trip.endTimeText.isNotBlank() ->
        "${trip.startTimeText} – ${trip.endTimeText}"
    trip.startTimeText.isNotBlank() -> trip.startTimeText
    else -> trip.dateKey
}

private fun extractClockLabel(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val idx = trimmed.lastIndexOf(' ')
    return if (idx in 0 until trimmed.lastIndex) trimmed.substring(idx + 1) else trimmed
}

private fun formatOneDecimal(v: Double): String = String.format(Locale.US, "%.1f", v)

private fun formatKm(km: Double?): String = if (km != null) "${formatOneDecimal(km)} km" else "—"

private fun formatDurationMin(min: Int?): String = when {
    min == null -> "—"
    min >= 60 -> "${min / 60}h ${min % 60}m"
    else -> "$min 分钟"
}
