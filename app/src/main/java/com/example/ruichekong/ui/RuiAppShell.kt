package com.example.ruichekong.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.ruichekong.data.RuiAnnouncementKind
import com.example.ruichekong.data.RuiAnnouncements
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.RuiUserSettings
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.ui.components.RuiMandatoryDisclaimerGate
import com.example.ruichekong.ui.components.RuiNoticeAnnouncementDialog
import com.example.ruichekong.ui.components.findLifecycleOwner
import com.example.ruichekong.ui.components.glass.LocalRuiOverlayHost
import com.example.ruichekong.ui.components.glass.RuiBottomTabItem
import com.example.ruichekong.ui.components.glass.RuiGlassSpec
import com.example.ruichekong.ui.components.glass.RuiLiquidBottomTabs
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.components.glass.RuiOverlayHost
import com.example.ruichekong.ui.components.glass.RuiOverlayHostState
import com.example.ruichekong.ui.components.isIgnoringBatteryOptimizations
import com.example.ruichekong.ui.components.requestIgnoreBatteryOptimizations
import com.example.ruichekong.ui.navigation.RuiTab
import com.example.ruichekong.ui.screens.CabinComfortBottomSheet
import com.example.ruichekong.ui.screens.CabinComfortTab
import com.example.ruichekong.ui.screens.MineScreen
import com.example.ruichekong.ui.screens.NotificationCenterScreen
import com.example.ruichekong.ui.screens.TripFootprintScreen
import com.example.ruichekong.ui.screens.VehicleControlScreen
import com.example.ruichekong.ui.screens.WidgetCenterScreen
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.ui.theme.RuiRadius
import com.example.ruichekong.ui.theme.RuiSpacing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private enum class RuiSubPage {
    Notifications,
    TripFootprint,
}

private data class StartupGateSnapshot(
    val initialized: Boolean = false,
    val acceptedDisclaimerVersion: Int = RuiAnnouncements.DISCLAIMER_VERSION,
    val dismissedAnnouncementIds: Set<String> = emptySet(),
    val startupPermissionPrompted: Boolean = true,
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun RuiAppShell(
    modifier: Modifier = Modifier,
    uiState: RuiUiState = RuiUiState(),
    repository: VehicleRepository? = null,
    widgetOpens: Flow<Unit>? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val overlayHostState = remember { RuiOverlayHostState() }
    var selectedTab by rememberSaveable { mutableStateOf(RuiTab.Control) }
    var activeSubPage by rememberSaveable { mutableStateOf<RuiSubPage?>(null) }
    var activeCabinSheetTab by rememberSaveable { mutableStateOf<CabinComfortTab?>(null) }
    var visitedTabs by remember { mutableStateOf(setOf(selectedTab)) }
    var ignoringBattery by remember(context) { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) ignoringBattery = isIgnoringBatteryOptimizations(context)
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }
    // 仅监听首次免责门禁、系统公告与启动保活引导所需的轻量状态，避免高频车况刷新带动根壳层重组
    val startupGateFlow = remember(repository) {
        repository?.uiState
            ?.map { s ->
                StartupGateSnapshot(
                    initialized = s.isInitialized,
                    acceptedDisclaimerVersion = s.settings.acceptedDisclaimerVersion,
                    dismissedAnnouncementIds = s.settings.dismissedAnnouncementIds,
                    startupPermissionPrompted = s.settings.startupPermissionPrompted,
                )
            }
            ?.distinctUntilChanged()
    }
    val startupGate by if (startupGateFlow != null) {
        startupGateFlow.collectAsState(initial = StartupGateSnapshot())
    } else {
        remember { mutableStateOf(StartupGateSnapshot()) }
    }
    val pendingAnnouncement = remember(startupGate) {
        if (!startupGate.initialized) {
            null
        } else {
            RuiAnnouncements.pendingStartupAnnouncement(
                settings = RuiUserSettings(
                    acceptedDisclaimerVersion = startupGate.acceptedDisclaimerVersion,
                    dismissedAnnouncementIds = startupGate.dismissedAnnouncementIds,
                ),
            )
        }
    }
    val showStartupPermissionDialog = repository != null &&
        startupGate.initialized &&
        pendingAnnouncement == null &&
        !startupGate.startupPermissionPrompted &&
        !ignoringBattery

    // 跨 Tab 保留列表滚动状态
    val controlListState = rememberLazyListState()
    val widgetsListState = rememberLazyListState()
    val mineListState = rememberLazyListState()
    var widgetResetSignal by remember { mutableIntStateOf(0) }
    val openControlTab: () -> Unit = {
        activeSubPage = null
        activeCabinSheetTab = null
        if (RuiTab.Control !in visitedTabs) visitedTabs = visitedTabs + RuiTab.Control
        selectedTab = RuiTab.Control
        widgetResetSignal += 1
    }
    val openCabinPage: (CabinComfortTab) -> Unit = { tab ->
        repository?.diagnosticLogger?.info("NAV", "openCabinSheet tab=${tab.name}")
        activeCabinSheetTab = tab
    }
    val openNotificationsPage: () -> Unit = {
        repository?.diagnosticLogger?.info("NAV", "openNotifications")
        activeSubPage = RuiSubPage.Notifications
    }
    val openTripFootprintPage: () -> Unit = {
        repository?.diagnosticLogger?.info("NAV", "openTripFootprint")
        activeSubPage = RuiSubPage.TripFootprint
    }
    LaunchedEffect(widgetOpens) {
        widgetOpens?.collect {
            repository?.diagnosticLogger?.info("NAV", "openControlFromWidget prevTab=${selectedTab.name}")
            openControlTab()
            if (controlListState.firstVisibleItemIndex > 0 || controlListState.firstVisibleItemScrollOffset > 0) {
                runCatching { controlListState.scrollToItem(0) }
            }
        }
    }

    val tabItems = remember {
        RuiTab.entries.map { tab ->
            RuiBottomTabItem(
                label = tab.label,
                icon = tab.icon,
                contentDescription = tab.label,
            )
        }
    }

    val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomClearance = navBottomInset + RuiSpacing.BottomNavClearance

    CompositionLocalProvider(
        LocalRuiOverlayHost provides overlayHostState,
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            // 主内容直出硬件渲染帧缓冲（零全屏离屏 RenderNode 录制，滚动与切页满帧流畅）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surfaceColor),
            ) {
                RuiKeepAliveTabHost(
                    selectedTab = selectedTab,
                    visitedTabs = visitedTabs,
                    repository = repository,
                    fallbackUiState = uiState,
                    bottomClearance = bottomClearance,
                    controlListState = controlListState,
                    widgetsListState = widgetsListState,
                    mineListState = mineListState,
                    widgetResetSignal = widgetResetSignal,
                    onOpenControl = openControlTab,
                    onOpenCabin = openCabinPage,
                    onOpenNotifications = openNotificationsPage,
                    onOpenTripFootprint = openTripFootprintPage,
                )
            }

            // 底部居中悬浮胶囊导航栏（子页面全屏展开时隐藏，避免遮挡底部操作栏）
            if (activeSubPage == null) {
                RuiLiquidBottomTabs(
                    items = tabItems,
                    selectedIndex = selectedTab.ordinal,
                    onSelect = { index ->
                        val tab = RuiTab.entries[index]
                        if (tab != selectedTab) {
                            repository?.diagnosticLogger?.info("NAV", "switchTab from=${selectedTab.name} to=${tab.name}")
                        }
                        if (tab !in visitedTabs) visitedTabs = visitedTabs + tab
                        selectedTab = tab
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = RuiSpacing.md)
                        .width(RuiGlassSpec.BottomTabs.BarWidth),
                )
            }

            // 二级全屏页面层（消息通知中心）
            activeSubPage?.let { subPage ->
                RuiSubPageHost(
                    subPage = subPage,
                    repository = repository,
                    fallbackUiState = uiState,
                    onBack = { activeSubPage = null },
                )
            }

            // 空调 | 座椅 底部可拖拽抽屉（不跳转新页面，下拉即关闭）
            activeCabinSheetTab?.let { initialCabinTab ->
                RuiCabinSheetHost(
                    initialTab = initialCabinTab,
                    repository = repository,
                    fallbackUiState = uiState,
                    onDismiss = { activeCabinSheetTab = null },
                )
            }

            // 同窗口顶层弹窗宿主
            RuiOverlayHost(state = overlayHostState)

            when (val activeAnnouncement = pendingAnnouncement) {
                null -> Unit
                else -> when (activeAnnouncement.kind) {
                    RuiAnnouncementKind.MandatoryDisclaimer -> {
                        RuiMandatoryDisclaimerGate(
                            announcement = activeAnnouncement,
                            onAgree = {
                                repository?.diagnosticLogger?.info("NOTICE", "disclaimer accepted v=${activeAnnouncement.version}")
                                repository?.updateSettings { cur ->
                                    cur.copy(acceptedDisclaimerVersion = activeAnnouncement.version)
                                }
                            },
                            onDecline = {
                                repository?.diagnosticLogger?.info("NOTICE", "disclaimer declined -> exit")
                                context.findActivity()?.finishAffinity()
                            },
                        )
                    }
                    RuiAnnouncementKind.Notice -> {
                        RuiNoticeAnnouncementDialog(
                            announcement = activeAnnouncement,
                            onDismiss = {
                                repository?.diagnosticLogger?.info("NOTICE", "notice dismissed id=${activeAnnouncement.id}")
                                repository?.updateSettings { cur ->
                                    cur.copy(dismissedAnnouncementIds = cur.dismissedAnnouncementIds + activeAnnouncement.id)
                                }
                            },
                        )
                    }
                }
            }

            if (showStartupPermissionDialog) {
                StartupPermissionPromptDialog(
                    onAllow = {
                        RuiHaptics.click(view)
                        repository.updateSettings { it.copy(startupPermissionPrompted = true) }
                        requestIgnoreBatteryOptimizations(context, alreadyIgnoring = false)
                    },
                    onDismiss = {
                        RuiHaptics.click(view)
                        repository.updateSettings { it.copy(startupPermissionPrompted = true) }
                    },
                )
            }
        }
    }
}

@Composable
private fun StartupPermissionPromptDialog(
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "权限授权说明",
        message = "为保障桌面小组件定时更新车况与控车响应稳定，建议允许以下系统权限：",
        confirmText = "立即允许",
        onConfirm = onAllow,
        dismissText = "暂不开启",
        onDismissAction = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RuiRadius.md))
                .background(scheme.surfaceContainerLow)
                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StartupPermissionItem(
                title = "后台保活（忽略电池优化）",
                status = "建议允许",
                detail = "防止系统锁屏或清理后台后桌面小组件停止同步车况。",
                highlightStatus = true,
            )
            StartupPermissionItem(
                title = "网络访问与开机自恢复",
                status = "系统默认",
                detail = "用于连接奇瑞车控接口，以及手机重启后自动恢复同步计划。",
                highlightStatus = false,
            )
        }
        Text(
            text = "西瓜不申请手机定位、通讯录、相册或麦克风权限；首页停车地图仅读取车辆自身上报位置。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StartupPermissionItem(
    title: String,
    status: String,
    detail: String,
    highlightStatus: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlightStatus) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RuiSubPageHost(
    subPage: RuiSubPage,
    repository: VehicleRepository?,
    fallbackUiState: RuiUiState,
    onBack: () -> Unit,
) {
    val activeUiState by if (repository != null) {
        repository.uiState.collectAsState()
    } else {
        rememberUpdatedState(fallbackUiState)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(5f),
    ) {
        when (subPage) {
            RuiSubPage.Notifications -> NotificationCenterScreen(
                isDemoMode = activeUiState.isDemoMode,
                repository = repository,
                onBack = onBack,
            )
            RuiSubPage.TripFootprint -> TripFootprintScreen(
                uiState = activeUiState,
                repository = repository,
                onBack = onBack,
            )
        }
    }
}

@Composable
private fun RuiCabinSheetHost(
    initialTab: CabinComfortTab,
    repository: VehicleRepository?,
    fallbackUiState: RuiUiState,
    onDismiss: () -> Unit,
) {
    val activeUiState by if (repository != null) {
        repository.uiState.collectAsState()
    } else {
        rememberUpdatedState(fallbackUiState)
    }

    CabinComfortBottomSheet(
        uiState = activeUiState,
        repository = repository,
        initialTab = initialTab,
        onDismiss = onDismiss,
    )
}

/** 标签页首次访问时创建，返回时沿用页面状态和滚动位置。 */
@Composable
private fun RuiKeepAliveTabHost(
    selectedTab: RuiTab,
    visitedTabs: Set<RuiTab>,
    repository: VehicleRepository?,
    fallbackUiState: RuiUiState,
    bottomClearance: Dp,
    controlListState: LazyListState,
    widgetsListState: LazyListState,
    mineListState: LazyListState,
    widgetResetSignal: Int,
    onOpenControl: () -> Unit,
    onOpenCabin: (CabinComfortTab) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenTripFootprint: () -> Unit,
) {
    val activeUiState = repository?.uiState?.collectAsState() ?: rememberUpdatedState(fallbackUiState)

    Box(modifier = Modifier.fillMaxSize()) {
        if (RuiTab.Control in visitedTabs) {
            KeepAliveTabSlot(
                active = selectedTab == RuiTab.Control,
                latestState = activeUiState,
            ) { state ->
                VehicleControlScreen(
                    uiState = state,
                    repository = repository,
                    bottomClearance = bottomClearance,
                    isTabActive = selectedTab == RuiTab.Control,
                    listState = controlListState,
                    resetSignal = widgetResetSignal,
                    onOpenCabin = onOpenCabin,
                )
            }
        }
        if (RuiTab.Widgets in visitedTabs) {
            KeepAliveTabSlot(
                active = selectedTab == RuiTab.Widgets,
                latestState = activeUiState,
            ) { state ->
                WidgetCenterScreen(
                    uiState = state,
                    repository = repository,
                    bottomClearance = bottomClearance,
                    listState = widgetsListState,
                    isTabActive = selectedTab == RuiTab.Widgets,
                    onOpenControl = onOpenControl,
                )
            }
        }
        if (RuiTab.Mine in visitedTabs) {
            KeepAliveTabSlot(
                active = selectedTab == RuiTab.Mine,
                latestState = activeUiState,
            ) { state ->
                MineScreen(
                    uiState = state,
                    repository = repository,
                    bottomClearance = bottomClearance,
                    listState = mineListState,
                    isTabActive = selectedTab == RuiTab.Mine,
                    onOpenNotifications = onOpenNotifications,
                    onOpenTripFootprint = onOpenTripFootprint,
                )
            }
        }
    }
}

@Composable
private fun KeepAliveTabSlot(
    active: Boolean,
    latestState: State<RuiUiState>,
    content: @Composable (RuiUiState) -> Unit,
) {
    // 只有当前页读取实时车况，切走时保留当时的快照。
    val pageState = remember(active, latestState) {
        if (active) latestState else mutableStateOf(latestState.value)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (active) 1f else 0f)
            .graphicsLayer {
                alpha = if (active) 1f else 0f
                translationX = if (active) 0f else 100_000f
            }
            .then(if (!active) Modifier.clearAndSetSemantics {} else Modifier),
    ) {
        content(pageState.value)
    }
}
