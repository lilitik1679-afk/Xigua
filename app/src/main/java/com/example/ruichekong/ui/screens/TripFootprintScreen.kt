package com.example.ruichekong.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import com.example.ruichekong.data.buildTripMonthCalendar
import com.example.ruichekong.data.buildTripWeekCalendar
import com.example.ruichekong.data.canGoNextChinaMonth
import com.example.ruichekong.data.currentChinaDateKey
import com.example.ruichekong.data.extractEnergySegmentBreakdown
import com.example.ruichekong.data.formatChinaMonthTitle
import com.example.ruichekong.data.resolveTripPowertrainLabel
import com.example.ruichekong.data.shiftChinaDateKey
import com.example.ruichekong.data.shiftChinaMonthAnchor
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
    var showMonthCalendar by remember { mutableStateOf(false) }
    var showSchemaDialog by remember { mutableStateOf(false) }
    var copiedSchemaNotice by remember { mutableStateOf(false) }

    val energyBreakdown = remember(uiState.vehicleState) {
        extractEnergySegmentBreakdown(uiState.vehicleState)
    }
    val powertrainLabel = remember(uiState.powertrain, uiState.selectedVehicle?.vehicleName) {
        resolveTripPowertrainLabel(uiState.powertrain, uiState.selectedVehicle?.vehicleName)
    }
    val recordsSummary = remember(tripState.records) { summarizeTripPeriod(tripState.records) }
    val dailySummary = remember(tripState.dailyRecords) { summarizeTripPeriod(tripState.dailyRecords) }
    val tabLabels = remember { TripTab.entries.map { it.label } }
    val todayKey = remember { currentChinaDateKey() }
    val lastTelemetryDate = remember(uiState.vehicleState?.dataTime, todayKey) {
        uiState.vehicleState?.dataTime
            ?.trim()
            ?.takeIf { it.length >= 10 && it[4] == '-' && it[7] == '-' }
            ?.substring(0, 10)
            ?.takeIf { it <= todayKey }
    }
    val quickJumpDates = remember(tripState.activeTripDates, lastTelemetryDate) {
        (tripState.activeTripDates + listOfNotNull(lastTelemetryDate))
            .distinct()
            .sortedDescending()
            .take(6)
    }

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

                // 2. 车辆里程与能耗仪表卡（按燃油 / 纯电 / 插混增程精准分区，拒绝空横杠占位）
                val showEnergyCard = energyBreakdown.hasAnyMetrics ||
                    (uiState.powertrain != PowertrainType.ICE && energyBreakdown.hasEnergyRates)
                if (showEnergyCard) {
                    item(key = "energyDashboardCard") {
                        EnergyDashboardCard(
                            breakdown = energyBreakdown,
                            powertrain = uiState.powertrain,
                            powertrainLabel = powertrainLabel,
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
                                    TripSummaryStrip(
                                        prefix = "共 ${recordsSummary.tripCount} 段行程",
                                        summary = recordsSummary,
                                        powertrain = uiState.powertrain,
                                        cloudTotalDistanceKm = tripState.cloudTotalDistanceKm,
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
                                            showDatePrefix = false,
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
                                    quickJumpDates = quickJumpDates,
                                    loading = tripState.isLoadingDaily,
                                    onSelectDay = { day ->
                                        repository?.selectTripDay(day)
                                    },
                                    onOpenMonthPicker = {
                                        showMonthCalendar = true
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
                                        cloudTotalDistanceKm = null,
                                    )
                                }
                                itemsIndexed(
                                    items = tripState.dailyRecords,
                                    key = { index, item -> "day_${tripState.selectedDay}_${item.id}_$index" },
                                ) { _, item ->
                                    TripRecordRouteCard(
                                        item = item,
                                        powertrain = uiState.powertrain,
                                        showDatePrefix = false,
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
                                        val latestActive = quickJumpDates
                                            .firstOrNull { it != tripState.selectedDay }
                                        TripSectionEmptyCard(
                                            title = "${formatShortMonthDay(tripState.selectedDay)} 无出行记录",
                                            detail = if (latestActive != null) {
                                                "点上方月份可展开整月日历定位，或直接跳至最近有数据的日期。"
                                            } else {
                                                "点击上方月份可展开整月日历快速定位，或切换周次查看更早行程。"
                                            },
                                            actionLabel = latestActive?.let { "跳到 ${formatShortMonthDay(it)}" },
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

    // 整月日历快速定位弹窗
    if (showMonthCalendar) {
        TripMonthCalendarDialog(
            selectedDay = tripState.selectedDay,
            todayKey = todayKey,
            activeTripDates = tripState.activeTripDates,
            onSelectDay = { day ->
                showMonthCalendar = false
                repository?.selectTripDay(day)
            },
            onDismiss = { showMonthCalendar = false },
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
                        text = if (trip != null) "最近行程" else "当前位置",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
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
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 第一行：大字里程 + 轻量纯电状态 + 右侧「详情」入口
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = trip.distanceKm?.let(::formatOneDecimal) ?: "--",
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
                            when {
                                trip.isZeroFuelTrip && powertrain == PowertrainType.PHEV -> {
                                    Box(
                                        modifier = Modifier
                                            .padding(bottom = 5.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(pureEvAccent.copy(alpha = if (isDark) 0.16f else 0.10f))
                                            .padding(horizontal = 7.dp, vertical = 2.5.dp),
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
                                powertrain == PowertrainType.PHEV && (trip.avgFuelL100km ?: 0.0) > 0.0 -> {
                                    Box(
                                        modifier = Modifier
                                            .padding(bottom = 5.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(scheme.surfaceContainerHigh)
                                            .padding(horizontal = 7.dp, vertical = 2.5.dp),
                                    ) {
                                        Text(
                                            text = "混动",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                        val dateClock = buildTripDateClockRange(trip)
                        val durText = trip.durationMin?.let(::formatDurationMin).orEmpty()
                        if (dateClock.isNotBlank() || durText.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (dateClock.isNotBlank()) {
                                    Text(
                                        text = dateClock,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                if (durText.isNotBlank()) {
                                    Text(
                                        text = durText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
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

                // 第二行：干净无冗余嵌套盒的起终点路线（右对齐起止时刻）
                RuiShowroomDivider(horizontalPadding = 0.dp)
                VerticalOriginDestBlock(
                    startLabel = trip.startLabel,
                    endLabel = trip.endLabel,
                    startTime = extractClockLabel(trip.startTimeText),
                    endTime = extractClockLabel(trip.endTimeText),
                    showInlineTimes = true,
                )

                // 第三行：等宽仪器排布的行驶与能耗指标（数字与单位层次清晰）
                val footerStats = buildHeroFooterStats(trip, powertrain)
                if (footerStats.isNotEmpty()) {
                    RuiShowroomDivider(horizontalPadding = 0.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        footerStats.forEachIndexed { idx, stat ->
                            if (idx > 0) {
                                Box(
                                    modifier = Modifier
                                        .width(0.75.dp)
                                        .height(26.dp)
                                        .background(scheme.outlineVariant.copy(alpha = 0.36f)),
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = if (idx == 0) 0.dp else 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = stat.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stat.number,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    if (stat.unit.isNotEmpty()) {
                                        Text(
                                            text = stat.unit,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(bottom = 1.dp),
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
}

/**
 * 垂直两行起终点路线区块（绿点出发 + 竖向引导线 + 蓝点到达）。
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
        if (startTime.isNotBlank() && !showInlineTimes) "起点 $startTime" else "起点"
    }
    val endDisplay = endLabel.ifBlank {
        if (endTime.isNotBlank() && !showInlineTimes) "终点 $endTime" else "终点"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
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
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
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
                .height(11.dp)
                .background(scheme.outlineVariant.copy(alpha = 0.55f)),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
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
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 行程记录日期分组头（零中点清爽排布，如左「今天  12月4日」，右「4段  52.3 km」）。 */
@Composable
private fun TripDateGroupHeader(
    dateKey: String,
    todayKey: String,
    trips: List<TripRecordItem>,
) {
    val scheme = MaterialTheme.colorScheme
    val yesterdayKey = remember(todayKey) { shiftChinaDateKey(todayKey, -1L, maxDateKey = todayKey) }
    val shortDate = remember(dateKey) { formatShortMonthDay(dateKey) }
    val primaryTitle = when (dateKey) {
        todayKey -> "今天"
        yesterdayKey -> "昨天"
        else -> shortDate
    }
    val secondaryDate = if (dateKey == todayKey || dateKey == yesterdayKey) shortDate else ""
    val totalKm = trips.mapNotNull { it.distanceKm }.sum()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = primaryTitle,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            if (secondaryDate.isNotEmpty()) {
                Text(
                    text = secondaryDate,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "${trips.size}段",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            if (totalKm > 0.0) {
                Text(
                    text = "${formatOneDecimal(totalKm)} km",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private val TripWeekHeaderLabels = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * 极简表达性日期选择卡片：
 * - 顶栏左：可点击月份胶囊（「2026年12月 v」），点击展开整月日历弹窗一键定位历史月份；
 * - 顶栏右：「今天」回跳胶囊 + 对称一体式「< | >」周翻页切换器；
 * - 中段：星期标头与 36dp 正圆日期胶囊分离排布，活跃出行日下方附绿点标记；
 * - 底栏：自动汇总最近有行程/遥测数据的快捷日期胶囊，跨月也可一点直达。
 */
@Composable
private fun TripWeekCalendarCard(
    selectedDay: String,
    todayKey: String,
    activeTripDates: Set<String>,
    quickJumpDates: List<String>,
    loading: Boolean,
    onSelectDay: (String) -> Unit,
    onOpenMonthPicker: () -> Unit,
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
    val monthInteraction = remember { MutableInteractionSource() }
    val todayInteraction = remember { MutableInteractionSource() }
    val prevWeekInteraction = remember { MutableInteractionSource() }
    val nextWeekInteraction = remember { MutableInteractionSource() }

    RuiShowroomCard(cornerRadius = 24.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 顶栏：月份下拉胶囊 + 回今天 + 对称周翻页器
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .ruiPressScale(monthInteraction, pressedScale = 0.96f, enabled = !loading)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainerHigh)
                        .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable(
                            interactionSource = monthInteraction,
                            indication = null,
                            enabled = !loading,
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.tick(view)
                                onOpenMonthPicker()
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                    )
                    Icon(
                        imageVector = RuiIcons.ChevronDown,
                        contentDescription = "展开整月日历",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (selectedDay != todayKey) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .ruiPressScale(todayInteraction, pressedScale = 0.94f, enabled = !loading)
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.primaryContainer)
                            .clickable(
                                interactionSource = todayInteraction,
                                indication = null,
                                enabled = !loading,
                                role = Role.Button,
                                onClick = {
                                    RuiHaptics.tick(view)
                                    onSelectDay(todayKey)
                                },
                            )
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "今天",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainerHigh)
                        .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 38.dp, height = 36.dp)
                            .ruiPressScale(prevWeekInteraction, pressedScale = 0.88f, enabled = !loading)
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
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(0.75.dp)
                            .height(16.dp)
                            .background(scheme.outlineVariant.copy(alpha = 0.48f)),
                    )

                    Box(
                        modifier = Modifier
                            .size(width = 38.dp, height = 36.dp)
                            .alpha(if (canGoNextWeek && !loading) 1f else 0.28f)
                            .ruiPressScale(nextWeekInteraction, pressedScale = 0.88f, enabled = canGoNextWeek && !loading)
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
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // 2. 独立星期标头 + 正圆日期胶囊
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    TripWeekHeaderLabels.forEach { label ->
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    weekDays.forEach { day ->
                        val isSelected = day.dateKey == selectedDay
                        val dayInteraction = remember(day.dateKey) { MutableInteractionSource() }
                        val clickable = !day.isFuture && !loading

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .alpha(if (day.isFuture) 0.28f else 1f)
                                .ruiPressScale(dayInteraction, pressedScale = 0.9f, enabled = clickable)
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
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> scheme.primary
                                            day.isToday -> scheme.primaryContainer.copy(alpha = 0.45f)
                                            else -> Color.Transparent
                                        },
                                    )
                                    .then(
                                        if (day.isToday && !isSelected) {
                                            Modifier.border(1.25.dp, scheme.primary, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = day.dayOfMonth.toString(),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected || day.isToday) FontWeight.SemiBold else FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = when {
                                        isSelected -> scheme.onPrimary
                                        day.isToday -> scheme.primary
                                        else -> scheme.onSurface
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(if (day.hasTrips) TripOriginDotColor else Color.Transparent),
                            )
                        }
                    }
                }
            }

            // 3. 快捷活跃日期胶囊条（跨月也能一键定位最近有行程/遥测的日期）
            if (quickJumpDates.isNotEmpty()) {
                RuiShowroomDivider(horizontalPadding = 0.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "最近",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                    quickJumpDates.forEach { dateKey ->
                        val isSelected = dateKey == selectedDay
                        val hasTrips = dateKey in activeTripDates
                        val chipInteraction = remember(dateKey) { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .heightIn(min = 32.dp)
                                .ruiPressScale(chipInteraction, pressedScale = 0.94f, enabled = !loading)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) scheme.primaryContainer else scheme.surfaceContainerHigh)
                                .clickable(
                                    interactionSource = chipInteraction,
                                    indication = null,
                                    enabled = !loading,
                                    role = Role.RadioButton,
                                    onClick = {
                                        if (!isSelected) {
                                            RuiHaptics.tick(view)
                                            onSelectDay(dateKey)
                                        }
                                    },
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (hasTrips && !isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(TripOriginDotColor),
                                )
                            }
                            Text(
                                text = if (dateKey == todayKey) "今天" else formatShortMonthDay(dateKey),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 整月日历快速定位弹窗（使用全局同窗口 `RuiLiquidDialog`，零阴影、深浅/动态色自适应）。
 */
@Composable
private fun TripMonthCalendarDialog(
    selectedDay: String,
    todayKey: String,
    activeTripDates: Set<String>,
    onSelectDay: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    var monthAnchor by remember(selectedDay, todayKey) {
        mutableStateOf(shiftChinaMonthAnchor(selectedDay, 0L, todayKey = todayKey))
    }
    val canNextMonth = remember(monthAnchor, todayKey) {
        canGoNextChinaMonth(monthAnchor, todayKey = todayKey)
    }
    val monthCells = remember(monthAnchor, todayKey, activeTripDates) {
        buildTripMonthCalendar(
            monthAnchorDateKey = monthAnchor,
            todayKey = todayKey,
            activeTripDates = activeTripDates,
        )
    }
    val prevMonthInteraction = remember { MutableInteractionSource() }
    val nextMonthInteraction = remember { MutableInteractionSource() }

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "选择出行日期",
        confirmText = "关闭",
        onConfirm = onDismiss,
        dismissText = if (selectedDay != todayKey) "回到今天" else null,
        onDismissAction = if (selectedDay != todayKey) {
            {
                RuiHaptics.tick(view)
                onSelectDay(todayKey)
            }
        } else null,
    ) {
        // 月份切换条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .ruiPressScale(prevMonthInteraction, pressedScale = 0.9f)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainer)
                    .clickable(
                        interactionSource = prevMonthInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.tick(view)
                            monthAnchor = shiftChinaMonthAnchor(monthAnchor, -1L, todayKey = todayKey)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RuiIcons.ChevronLeft,
                    contentDescription = "上一个月",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }

            Text(
                text = formatChinaMonthTitle(monthAnchor),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .alpha(if (canNextMonth) 1f else 0.28f)
                    .ruiPressScale(nextMonthInteraction, pressedScale = 0.9f, enabled = canNextMonth)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainer)
                    .clickable(
                        interactionSource = nextMonthInteraction,
                        indication = null,
                        enabled = canNextMonth,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.tick(view)
                            monthAnchor = shiftChinaMonthAnchor(monthAnchor, 1L, todayKey = todayKey)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RuiIcons.ChevronRight,
                    contentDescription = "下一个月",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // 星期头
        Row(modifier = Modifier.fillMaxWidth()) {
            TripWeekHeaderLabels.forEach { label ->
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // 整月网格
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            monthCells.chunked(7).forEach { weekRow ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekRow.forEach { day ->
                        if (day == null) {
                            Spacer(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            )
                        } else {
                            val isSelected = day.dateKey == selectedDay
                            val cellInteraction = remember(day.dateKey) { MutableInteractionSource() }
                            val clickable = !day.isFuture

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .alpha(if (day.isFuture) 0.28f else 1f)
                                    .ruiPressScale(cellInteraction, pressedScale = 0.9f, enabled = clickable)
                                    .clickable(
                                        interactionSource = cellInteraction,
                                        indication = null,
                                        enabled = clickable,
                                        role = Role.RadioButton,
                                        onClick = {
                                            RuiHaptics.tick(view)
                                            onSelectDay(day.dateKey)
                                        },
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isSelected -> scheme.primary
                                                day.isToday -> scheme.primaryContainer.copy(alpha = 0.45f)
                                                else -> Color.Transparent
                                            },
                                        )
                                        .then(
                                            if (day.isToday && !isSelected) {
                                                Modifier.border(1.25.dp, scheme.primary, CircleShape)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = day.dayOfMonth.toString(),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSelected || day.isToday) FontWeight.SemiBold else FontWeight.Medium,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = when {
                                            isSelected -> scheme.onPrimary
                                            day.isToday -> scheme.primary
                                            else -> scheme.onSurface
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(4.dp)
                                        .clip(CircleShape)
                                        .background(if (day.hasTrips) TripOriginDotColor else Color.Transparent),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 图例说明
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(TripOriginDotColor),
            )
            Text(
                text = "圆点表示已同步到行程记录的日期",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private data class EnergyMetricColumn(
    val label: String,
    val number: String,
    val unit: String,
    val subs: List<String> = emptyList(),
)

/**
 * 车辆表显里程与分段能耗仪表卡（严格区分燃油 / 纯电 / 插混增程，无数据时自动提升有效主指标，杜绝巨型「--」）。
 */
@Composable
private fun EnergyDashboardCard(
    breakdown: EnergySegmentBreakdown,
    powertrain: PowertrainType,
    powertrainLabel: String,
) {
    val scheme = MaterialTheme.colorScheme
    val cardTitle = when (powertrain) {
        PowertrainType.ICE -> "里程与油耗"
        PowertrainType.BEV -> "里程与电耗"
        PowertrainType.PHEV -> "里程与能耗"
    }

    var odometerPromoted = false
    val columns = buildList {
        when (powertrain) {
            PowertrainType.ICE -> {
                breakdown.avgFuelL100km?.let { fuel ->
                    add(
                        EnergyMetricColumn(
                            label = "百公里油耗",
                            number = formatOneDecimal(fuel),
                            unit = "L",
                            subs = listOf("综合表显"),
                        ),
                    )
                }
                val afterOil = breakdown.afterOilKm
                if (afterOil != null) {
                    add(
                        EnergyMetricColumn(
                            label = "加油后里程",
                            number = formatOneDecimal(afterOil),
                            unit = "km",
                            subs = breakdown.afterOilAvgSpeedKmh?.let { listOf("均速 ${it.roundToInt()} km/h") } ?: emptyList(),
                        ),
                    )
                } else {
                    breakdown.odometerKm?.let { odo ->
                        odometerPromoted = true
                        add(
                            EnergyMetricColumn(
                                label = "累计总里程",
                                number = "${odo.roundToInt()}",
                                unit = "km",
                                subs = listOf("仪表当前读数"),
                            ),
                        )
                    }
                }
            }

            PowertrainType.BEV -> {
                breakdown.avgElecKwh100km?.let { elec ->
                    add(
                        EnergyMetricColumn(
                            label = "百公里电耗",
                            number = formatOneDecimal(elec),
                            unit = "kWh",
                            subs = listOf("平均电耗"),
                        ),
                    )
                }
                val afterCharge = breakdown.afterChargeKm
                if (afterCharge != null) {
                    add(
                        EnergyMetricColumn(
                            label = "充电后里程",
                            number = formatOneDecimal(afterCharge),
                            unit = "km",
                            subs = breakdown.afterChargeAvgSpeedKmh?.let { listOf("均速 ${it.roundToInt()} km/h") } ?: emptyList(),
                        ),
                    )
                } else {
                    breakdown.odometerKm?.let { odo ->
                        odometerPromoted = true
                        add(
                            EnergyMetricColumn(
                                label = "累计总里程",
                                number = "${odo.roundToInt()}",
                                unit = "km",
                                subs = listOf("仪表当前读数"),
                            ),
                        )
                    }
                }
            }

            PowertrainType.PHEV -> {
                val afterCharge = breakdown.afterChargeKm
                if (afterCharge != null) {
                    val subs = buildList {
                        breakdown.avgElecKwh100km?.let { add("电耗 ${formatOneDecimal(it)} kWh") }
                        breakdown.afterChargeAvgSpeedKmh?.let { add("均速 ${it.roundToInt()} km/h") }
                    }
                    add(EnergyMetricColumn("充电后里程", formatOneDecimal(afterCharge), "km", subs))
                } else {
                    breakdown.avgElecKwh100km?.let { elec ->
                        val subs = breakdown.afterChargeAvgSpeedKmh?.let { listOf("均速 ${it.roundToInt()} km/h") } ?: emptyList()
                        add(EnergyMetricColumn("百公里电耗", formatOneDecimal(elec), "kWh", subs))
                    }
                }

                val afterOil = breakdown.afterOilKm
                if (afterOil != null) {
                    val subs = buildList {
                        breakdown.avgFuelL100km?.let { add("油耗 ${formatOneDecimal(it)} L") }
                        breakdown.afterOilAvgSpeedKmh?.let { add("均速 ${it.roundToInt()} km/h") }
                    }
                    add(EnergyMetricColumn("加油后里程", formatOneDecimal(afterOil), "km", subs))
                } else {
                    breakdown.avgFuelL100km?.let { fuel ->
                        val subs = breakdown.afterOilAvgSpeedKmh?.let { listOf("均速 ${it.roundToInt()} km/h") } ?: emptyList()
                        add(EnergyMetricColumn("百公里油耗", formatOneDecimal(fuel), "L", subs))
                    }
                }

                if (isEmpty()) {
                    breakdown.odometerKm?.let { odo ->
                        odometerPromoted = true
                        add(EnergyMetricColumn("累计总里程", "${odo.roundToInt()}", "km", listOf("仪表当前读数")))
                    }
                }
            }
        }
    }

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = cardTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = powertrainLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                if (!odometerPromoted) {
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
            }

            if (columns.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    columns.forEachIndexed { idx, col ->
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
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = col.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = col.number,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = col.unit,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                            if (col.subs.isNotEmpty()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    col.subs.forEach { s ->
                                        Text(
                                            text = s,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = scheme.onSurfaceVariant,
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

            if (powertrain != PowertrainType.ICE && breakdown.hasEnergyRates) {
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
        Text(
            text = "电能去向",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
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
                        text = "二代平台支持通过上方日历按日查询历史行程；行程采集开关请在奇瑞官方 App 中管理。",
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
                    tripState.recordSwitchOn == true -> "已开启，每次熄火后自动同步新行程"
                    tripState.recordSwitchOn == false -> "已关闭，开启后记录后续行程（历史不补录）"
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
    cloudTotalDistanceKm: Double?,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = prefix,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            if (summary.totalDistanceKm > 0.0) {
                Text(
                    text = "${formatOneDecimal(summary.totalDistanceKm)} km",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        val avgEnergyText = when (powertrain) {
            PowertrainType.ICE -> summary.avgFuelL100km?.takeIf { it > 0.0 }?.let { "均油耗 ${formatOneDecimal(it)} L" }
            PowertrainType.BEV -> summary.avgElecKwh100km?.takeIf { it > 0.0 }?.let { "均电耗 ${formatOneDecimal(it)} kWh" }
            PowertrainType.PHEV -> summary.avgElecKwh100km?.takeIf { it > 0.0 }?.let { "均电耗 ${formatOneDecimal(it)} kWh" }
                ?: summary.avgFuelL100km?.takeIf { it > 0.0 }?.let { "均油耗 ${formatOneDecimal(it)} L" }
        }
        val rightText = when {
            cloudTotalDistanceKm != null && cloudTotalDistanceKm > summary.totalDistanceKm ->
                "累计 ${formatOneDecimal(cloudTotalDistanceKm)} km"
            !avgEnergyText.isNullOrBlank() -> avgEnergyText
            summary.totalDurationMin > 0 ->
                "用时 ${formatDurationMin(summary.totalDurationMin)}"
            else -> ""
        }
        if (rightText.isNotEmpty()) {
            Text(
                text = rightText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * 路线优先行程卡片：
 * - 顶部只显示干净的起止时刻与至多 1 个轻状态标（零堆砌标签）；
 * - 中段以「起点 → 终点」垂直路线与大字里程/时长形成左右清晰呼应；
 * - 底栏以均衡间距列示车速与能耗，整卡点击从底部上滑展开完整详情抽屉。
 */
@Composable
private fun TripRecordRouteCard(
    item: TripRecordItem,
    powertrain: PowertrainType,
    showDatePrefix: Boolean = true,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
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
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            // 顶部：纯净时刻区间 + 至多 1 个轻量标签
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val timeHeading = if (showDatePrefix) {
                    buildTripDateClockRange(item).ifBlank { formatShortMonthDay(item.dateKey).ifBlank { "行程记录" } }
                } else {
                    buildTripClockRange(item).ifBlank { formatShortMonthDay(item.dateKey).ifBlank { "行程记录" } }
                }
                Text(
                    text = timeHeading,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                when {
                    item.score != null -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.surfaceContainerHigh)
                                .padding(horizontal = 8.dp, vertical = 2.5.dp),
                        ) {
                            Text(
                                text = "${item.score}分",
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
                    item.isZeroFuelTrip && powertrain == PowertrainType.PHEV -> {
                        val pureEvAccent = if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(pureEvAccent.copy(alpha = if (isDark) 0.16f else 0.10f))
                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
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
                    powertrain == PowertrainType.PHEV && (item.avgFuelL100km ?: 0.0) > 0.0 -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.surfaceContainerHigh)
                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
                        ) {
                            Text(
                                text = "混动",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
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
                            text = item.distanceKm?.let(::formatOneDecimal) ?: "--",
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

            // 底栏：均衡间距的车速与按动力区分的能耗摘要 + 右侧轻箭头（零中点拼接）
            val footerItems = buildList {
                item.avgSpeedKmh?.let { add("均速 ${it.roundToInt()} km/h") }
                item.maxSpeedKmh?.let { add("极速 ${it.roundToInt()} km/h") }
                when (powertrain) {
                    PowertrainType.ICE -> {
                        val fuelMetric = item.avgFuelL100km?.takeIf { it > 0.0 }?.let { "油耗 ${formatOneDecimal(it)} L" }
                            ?: item.fuelUsedL?.takeIf { it > 0.0 }?.let { "耗油 ${formatOneDecimal(it)} L" }
                        if (fuelMetric != null) add(fuelMetric)
                    }
                    PowertrainType.BEV -> {
                        val elecMetric = item.avgElecKwh100km?.takeIf { it > 0.0 }?.let { "电耗 ${formatOneDecimal(it)} kWh" }
                            ?: item.energyUsedKwh?.takeIf { it > 0.0 }?.let { "耗电 ${formatOneDecimal(it)} kWh" }
                        if (elecMetric != null) add(elecMetric)
                    }
                    PowertrainType.PHEV -> {
                        item.avgElecKwh100km?.takeIf { it > 0.0 }?.let { add("电耗 ${formatOneDecimal(it)} kWh") }
                        if (size < 3) {
                            item.avgFuelL100km?.takeIf { it > 0.0 }?.let { add("油耗 ${formatOneDecimal(it)} L") }
                        }
                    }
                }
            }.take(3)
            if (footerItems.isNotEmpty()) {
                RuiShowroomDivider(horizontalPadding = 0.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        footerItems.forEach { metric ->
                            Text(
                                text = metric,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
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
                val badge = buildList {
                    item.score?.let { add("${it}分") }
                    item.grade?.takeIf { it.isNotBlank() }?.let { add(it) }
                }.joinToString(" ")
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
                item.durationMin?.let { add("用时 ${formatDurationMin(it)}") }
                if (powertrain != PowertrainType.ICE) {
                    item.avgElecKwh100km?.let { add("电耗 ${formatOneDecimal(it)} kWh") }
                }
                if (powertrain != PowertrainType.BEV) {
                    item.avgFuelL100km?.let { add("油耗 ${formatOneDecimal(it)} L") }
                }
            }
            if (stats.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    stats.take(3).forEach { stat ->
                        Text(
                            text = stat,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (item.highlights.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    item.highlights.forEach { line ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(scheme.onSurfaceVariant.copy(alpha = 0.6f)),
                            )
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface,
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

private data class HeroFooterStat(
    val label: String,
    val number: String,
    val unit: String,
)

private fun buildHeroFooterStats(
    trip: TripRecordItem,
    powertrain: PowertrainType,
): List<HeroFooterStat> = buildList {
    trip.avgSpeedKmh?.let { add(HeroFooterStat("平均车速", formatOneDecimal(it), "km/h")) }
    when (powertrain) {
        PowertrainType.ICE -> {
            trip.maxSpeedKmh?.let { add(HeroFooterStat("最高车速", "${it.roundToInt()}", "km/h")) }
            val fuelStat = trip.avgFuelL100km?.takeIf { it > 0.0 }?.let {
                HeroFooterStat("百公里油耗", formatOneDecimal(it), "L")
            } ?: trip.fuelUsedL?.takeIf { it > 0.0 }?.let {
                HeroFooterStat("本次耗油", formatOneDecimal(it), "L")
            }
            if (fuelStat != null && size < 3) add(fuelStat)
        }
        PowertrainType.BEV -> {
            trip.maxSpeedKmh?.let { add(HeroFooterStat("最高车速", "${it.roundToInt()}", "km/h")) }
            val elecStat = trip.avgElecKwh100km?.takeIf { it > 0.0 }?.let {
                HeroFooterStat("百公里电耗", formatOneDecimal(it), "kWh")
            } ?: trip.energyUsedKwh?.takeIf { it > 0.0 }?.let {
                HeroFooterStat("本次耗电", formatOneDecimal(it), "kWh")
            }
            if (elecStat != null && size < 3) add(elecStat)
        }
        PowertrainType.PHEV -> {
            val elecStat = trip.avgElecKwh100km?.takeIf { it > 0.0 }?.let {
                HeroFooterStat("百公里电耗", formatOneDecimal(it), "kWh")
            }
            val fuelStat = trip.avgFuelL100km?.let {
                val label = if (it == 0.0) "燃油消耗" else "百公里油耗"
                HeroFooterStat(label, formatOneDecimal(it), "L")
            } ?: trip.fuelUsedL?.takeIf { it > 0.0 }?.let {
                HeroFooterStat("本次耗油", formatOneDecimal(it), "L")
            }
            if (elecStat != null && fuelStat != null) {
                add(elecStat)
                add(fuelStat)
            } else {
                trip.maxSpeedKmh?.let { add(HeroFooterStat("最高车速", "${it.roundToInt()}", "km/h")) }
                if (elecStat != null && size < 3) add(elecStat)
                if (fuelStat != null && size < 3) add(fuelStat)
            }
        }
    }
    if (size < 3) {
        trip.score?.let { add(HeroFooterStat("驾驶评分", "$it", "分")) }
    }
}.take(3)

private fun formatShortMonthDay(dateKey: String): String {
    if (dateKey.length >= 10 && dateKey[4] == '-' && dateKey[7] == '-') {
        val m = dateKey.substring(5, 7).toIntOrNull()
        val d = dateKey.substring(8, 10).toIntOrNull()
        if (m != null && d != null) return "${m}月${d}日"
    }
    return dateKey
}

private fun buildTripClockRange(trip: TripRecordItem): String {
    val startClock = extractClockLabel(trip.startTimeText)
    val endClock = extractClockLabel(trip.endTimeText)
    return when {
        startClock.isNotBlank() && endClock.isNotBlank() -> "$startClock - $endClock"
        startClock.isNotBlank() -> startClock
        else -> ""
    }
}

private fun buildTripDateClockRange(trip: TripRecordItem): String {
    val datePart = formatShortMonthDay(trip.dateKey)
    val clockPart = buildTripClockRange(trip)
    return listOf(datePart, clockPart).filter { it.isNotBlank() }.joinToString(" ")
}

private fun extractClockLabel(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val idx = trimmed.lastIndexOf(' ')
    return if (idx in 0 until trimmed.lastIndex) trimmed.substring(idx + 1) else trimmed
}

private fun formatOneDecimal(v: Double): String = String.format(Locale.US, "%.1f", v)

private fun formatDurationMin(min: Int?): String = when {
    min == null -> "--"
    min >= 60 && min % 60 == 0 -> "${min / 60}小时"
    min >= 60 -> "${min / 60}小时${min % 60}分"
    else -> "${min}分钟"
}
