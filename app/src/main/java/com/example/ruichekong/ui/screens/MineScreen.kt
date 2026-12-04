package com.example.ruichekong.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.CommandTicket
import com.chery.sdk.DeviceBindRequiredException
import com.chery.sdk.PlatformKind
import com.chery.sdk.RateLimitException
import com.chery.sdk.TransportException
import com.example.ruichekong.data.EagleEyeProbeReport
import com.example.ruichekong.data.EagleEyeVerdict
import com.example.ruichekong.data.HomeMapStyle
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.RangeStandard
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.ThemeMode
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.extractVehicleModelName
import com.example.ruichekong.data.resolveCarModelPreset
import com.example.ruichekong.data.resolveVehicleDisplayName
import com.example.ruichekong.ui.components.CarAppearancePickerDialog
import com.example.ruichekong.ui.components.RuiMapStylePreviewBanner
import com.example.ruichekong.ui.components.findLifecycleOwner
import com.example.ruichekong.ui.components.formatCarAppearanceTrailing
import com.example.ruichekong.ui.components.isIgnoringBatteryOptimizations
import com.example.ruichekong.ui.components.requestIgnoreBatteryOptimizations
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.RuiPageTitle
import com.example.ruichekong.ui.components.expressive.RuiSegmentedActionRow
import com.example.ruichekong.ui.components.expressive.RuiShowroomCard
import com.example.ruichekong.ui.components.expressive.RuiShowroomChoiceRow
import com.example.ruichekong.ui.components.expressive.RuiShowroomDivider
import com.example.ruichekong.ui.components.expressive.RuiShowroomRow
import com.example.ruichekong.ui.components.expressive.RuiShowroomToggleRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.components.glass.RuiLiquidToggle
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.ui.theme.RuiRadius
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 账号、车辆和个人偏好。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MineScreen(
    uiState: RuiUiState,
    repository: VehicleRepository?,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    isTabActive: Boolean = true,
    onOpenNotifications: () -> Unit = {},
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val settings = uiState.settings

    var showLoginDialog by remember { mutableStateOf(false) }
    var loginInitialMode by remember { mutableIntStateOf(0) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showRenameVehicleDialog by remember { mutableStateOf(false) }
    var showCarAppearanceDialog by remember { mutableStateOf(false) }
    var showMapStyleDialog by remember { mutableStateOf(false) }
    var showDiagnosticDialog by remember { mutableStateOf(false) }
    var showEagleEyeDialog by remember { mutableStateOf(false) }
    var ignoringBattery by remember(context) { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) ignoringBattery = isIgnoringBatteryOptimizations(context)
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }
    val logCount by if (repository != null) {
        repository.diagnosticLogger.entryCount.collectAsState()
    } else {
        remember { mutableIntStateOf(0) }
    }
    val unreadCountFlow = remember(repository) {
        repository?.notifications
            ?.map { it.unreadCount }
            ?.distinctUntilChanged()
    }
    val unreadNotificationCount by if (unreadCountFlow != null) {
        unreadCountFlow.collectAsState(initial = 0)
    } else {
        remember { mutableIntStateOf(0) }
    }
    val themeLabels = remember { ThemeMode.entries.map { it.label } }
    val powertrainLabels = remember { PowertrainType.entries.map { it.label } }
    val rangeStandardLabels = remember { RangeStandard.entries.map { it.label } }

    LaunchedEffect(repository, isTabActive, uiState.isLoggedIn, uiState.accountRevision) {
        if (isTabActive && uiState.isLoggedIn) {
            repository?.loadAccountProfile()
            repository?.refreshNotificationUnreadCount()
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(scheme.surface),
        contentPadding = PaddingValues(bottom = bottomClearance),
    ) {
        item(key = "mineHeader") {
            val bellInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RuiPageTitle("我的")
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .ruiPressScale(bellInteraction, pressedScale = 0.88f)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = bellInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.click(view)
                                onOpenNotifications()
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RuiIcons.Bell,
                        contentDescription = if (unreadNotificationCount > 0) {
                            "消息通知，$unreadNotificationCount 条未读"
                        } else {
                            "消息通知"
                        },
                        tint = scheme.onSurface,
                        modifier = Modifier.size(23.dp),
                    )
                    if (unreadNotificationCount > 0) {
                        val badgeText = if (unreadNotificationCount > 99) "99+" else unreadNotificationCount.toString()
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                                .heightIn(min = 16.dp)
                                .widthIn(min = 16.dp)
                                .clip(CircleShape)
                                .background(scheme.error)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = scheme.onError,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        item(key = "accountVehicleHub") {
            val authInteraction = remember { MutableInteractionSource() }
            val currentVehicle = uiState.selectedVehicle
            val displayModelName = remember(currentVehicle, settings.customVehicleNames) {
                resolveVehicleDisplayName(currentVehicle, settings.customVehicleNames)
            }

            RuiShowroomCard(
                modifier = Modifier.padding(horizontal = 18.dp),
                elevated = true,
            ) {
                // 账号行
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AccountAvatar(
                        url = uiState.accountProfile?.avatarUrl.takeIf { isTabActive && uiState.isLoggedIn },
                        accountRevision = uiState.accountRevision,
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (uiState.isLoggedIn) {
                                uiState.accountProfile?.displayName ?: uiState.accountPhoneMasked.ifBlank { "奇瑞车主" }
                            } else {
                                "奇瑞账号"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (uiState.isLoggedIn) {
                                val channelTag = when (currentVehicle?.platform) {
                                    PlatformKind.ZHIYUN_V0300 -> "智云老车（仅查车况）"
                                    PlatformKind.LEGACY_TSP_V2 -> "奇瑞二代平台"
                                    PlatformKind.NTSP_V3 -> "奇瑞新平台"
                                    PlatformKind.UNSUPPORTED, null -> null
                                }
                                if (channelTag != null) "${uiState.vehicles.size} 辆车 · $channelTag" else "${uiState.vehicles.size} 辆车"
                            } else {
                                "正在体验演示车辆"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 紧凑动作胶囊（≥ 48dp 触控高度）
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .ruiPressScale(authInteraction, pressedScale = 0.94f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(
                                interactionSource = authInteraction,
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    RuiHaptics.click(view)
                                    if (uiState.isLoggedIn) {
                                        showLogoutDialog = true
                                    } else {
                                        loginInitialMode = 0
                                        showLoginDialog = true
                                    }
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (uiState.isLoggedIn) scheme.surfaceContainerHigh else scheme.primary)
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (uiState.isLoggedIn) "退出" else "登录",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (uiState.isLoggedIn) scheme.onSurface else scheme.onPrimary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                if (currentVehicle != null) {
                    val currentCarModel = remember(currentVehicle, settings.customVehicleNames, settings.carModelOverrides) {
                        resolveCarModelPreset(
                            vehicle = currentVehicle,
                            customNames = settings.customVehicleNames,
                            modelOverrides = settings.carModelOverrides,
                        )
                    }
                    if (uiState.isLoggedIn && currentVehicle.platform == PlatformKind.ZHIYUN_V0300) {
                        RuiShowroomDivider()
                        RuiShowroomRow(
                            title = "改用奇瑞账号直连",
                            summary = "二代雄狮车型走奇瑞密码登录可开启远程控车",
                            trailingText = "去登录",
                            showChevron = true,
                            onClick = {
                                loginInitialMode = 0
                                showLoginDialog = true
                            },
                        )
                    }
                    RuiShowroomDivider()
                    RuiShowroomRow(
                        title = "车辆名称",
                        trailingText = displayModelName,
                        showChevron = true,
                        onClick = { showRenameVehicleDialog = true },
                    )
                    RuiShowroomDivider()
                    RuiShowroomRow(
                        title = "车型外观",
                        trailingText = formatCarAppearanceTrailing(currentCarModel, settings.carPaint),
                        showChevron = true,
                        onClick = { showCarAppearanceDialog = true },
                    )
                }

                if (uiState.isDemoMode) {
                    RuiShowroomDivider()
                    RuiShowroomChoiceRow(
                        title = "演示车辆",
                        options = powertrainLabels,
                        selectedIndex = settings.demoPowertrain.ordinal,
                        onSelect = { repository?.setDemoPowertrain(PowertrainType.entries[it]) },
                    )
                }
            }
        }

        item(key = "appearanceCard") {
            Spacer(modifier = Modifier.height(12.dp))
            RuiShowroomCard(
                modifier = Modifier.padding(horizontal = 18.dp),
            ) {
                RuiShowroomChoiceRow(
                    title = "外观",
                    options = themeLabels,
                    selectedIndex = settings.themeMode.ordinal,
                    onSelect = { idx -> repository?.updateSettings { it.copy(themeMode = ThemeMode.entries[idx]) } },
                )

                RuiShowroomDivider()

                RuiShowroomToggleRow(
                    title = "深色模式使用纯黑背景",
                    checked = settings.pureBlackDark,
                    onCheckedChange = { enabled ->
                        repository?.updateSettings { it.copy(pureBlackDark = enabled) }
                    },
                )
            }
        }

        item(key = "safetyPrivacyCard") {
            Spacer(modifier = Modifier.height(12.dp))
            RuiShowroomCard(
                modifier = Modifier.padding(horizontal = 18.dp),
            ) {
                if (uiState.powertrain != PowertrainType.ICE) {
                    RuiShowroomChoiceRow(
                        title = "续航口径",
                        options = rangeStandardLabels,
                        selectedIndex = settings.rangeStandard.ordinal,
                        onSelect = { idx ->
                            repository?.updateSettings { it.copy(rangeStandard = RangeStandard.entries[idx]) }
                        },
                    )
                    RuiShowroomDivider()
                }

                RuiShowroomToggleRow(
                    title = "控车前确认",
                    summary = "解锁、开尾门或降窗时询问",
                    checked = settings.confirmHighRiskActions,
                    onCheckedChange = { enabled ->
                        repository?.updateSettings { it.copy(confirmHighRiskActions = enabled) }
                    },
                )

                RuiShowroomDivider()

                RuiShowroomToggleRow(
                    title = "首页停车地图",
                    checked = settings.includeLocation,
                    onCheckedChange = { enabled ->
                        repository?.updateSettings { it.copy(includeLocation = enabled) }
                    },
                )

                if (settings.includeLocation) {
                    RuiShowroomDivider()

                    RuiShowroomRow(
                        title = "地图样式",
                        trailingText = settings.homeMapStyle.label,
                        showChevron = true,
                        onClick = { showMapStyleDialog = true },
                    )
                }

                RuiShowroomDivider()

                RuiShowroomRow(
                    title = "后台保活权限",
                    summary = "允许忽略电池优化，保障小组件定时同步",
                    trailingText = if (ignoringBattery) "已开启" else "去允许",
                    showChevron = true,
                    onClick = { requestIgnoreBatteryOptimizations(context, ignoringBattery) },
                )
            }
        }

        item(key = "diagnosticCard") {
            Spacer(modifier = Modifier.height(12.dp))
            RuiShowroomCard(
                modifier = Modifier.padding(horizontal = 18.dp),
            ) {
                RuiShowroomRow(
                    title = "上传与导出日志",
                    summary = "脱敏记录登录、车况与报错，发给开发者排查",
                    trailingText = if (logCount > 0) "${logCount} 条" else "查看",
                    showChevron = true,
                    onClick = { showDiagnosticDialog = true },
                )
                RuiShowroomDivider()
                RuiShowroomRow(
                    title = "千里眼探测测试",
                    summary = "先纯只读探测云端权限与房间协议，结果自动脱敏",
                    trailingText = "测试",
                    showChevron = true,
                    onClick = { showEagleEyeDialog = true },
                )
            }
        }
    }

    if (showMapStyleDialog) {
        RuiLiquidDialog(
            onDismissRequest = { showMapStyleDialog = false },
            title = "首页地图样式",
            message = "选择后立即生效，预览使用示意路网。",
            confirmText = "完成",
            onConfirm = { showMapStyleDialog = false },
            dismissText = null,
        ) {
            RuiMapStylePreviewBanner(
                mapStyle = settings.homeMapStyle,
                modelName = resolveVehicleDisplayName(uiState.selectedVehicle, settings.customVehicleNames),
            )
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                HomeMapStyle.entries.forEachIndexed { idx, style ->
                    val isCurrent = style == settings.homeMapStyle
                    RuiSegmentedActionRow(
                        title = style.label,
                        summary = style.description,
                        trailingText = if (isCurrent) "当前" else null,
                        selected = isCurrent,
                        index = idx,
                        count = HomeMapStyle.entries.size,
                        onClick = { repository?.updateSettings { it.copy(homeMapStyle = style) } },
                    )
                }
            }
        }
    }

    if (showLoginDialog && repository != null) {
        ExpressiveCheryLoginDialog(
            repository = repository,
            initialMode = loginInitialMode,
            onDismiss = { showLoginDialog = false },
            onLoggedIn = { showLoginDialog = false },
        )
    }

    if (showLogoutDialog) {
        RuiLiquidDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = "退出奇瑞账号",
            message = "退出后将显示演示车辆，并清除本机保存的账号和车况。",
            confirmText = "确认退出",
            onConfirm = {
                showLogoutDialog = false
                repository?.logout()
            },
            dismissText = "取消",
            onDismissAction = { showLogoutDialog = false },
        )
    }

    if (showCarAppearanceDialog && uiState.selectedVehicle != null) {
        val currentVehicle = uiState.selectedVehicle
        val vehicleKey = currentVehicle.vinKey
        val selectedModel = resolveCarModelPreset(
            vehicle = currentVehicle,
            customNames = settings.customVehicleNames,
            modelOverrides = settings.carModelOverrides,
        )
        val autoMatchedModel = resolveCarModelPreset(
            vehicle = currentVehicle,
            customNames = settings.customVehicleNames,
            modelOverrides = emptyMap(),
        )
        val isOverridden = settings.carModelOverrides.containsKey(vehicleKey)
        CarAppearancePickerDialog(
            selectedModel = selectedModel,
            autoMatchedModel = autoMatchedModel,
            isManuallyOverridden = isOverridden,
            selectedPaint = settings.carPaint,
            onSelectModel = { preset ->
                repository?.updateSettings { cur ->
                    val next = cur.carModelOverrides.toMutableMap()
                    if (preset == autoMatchedModel) {
                        next.remove(vehicleKey)
                    } else {
                        next[vehicleKey] = preset
                    }
                    cur.copy(carModelOverrides = next.toMap())
                }
            },
            onResetToAuto = {
                repository?.updateSettings { cur ->
                    cur.copy(carModelOverrides = cur.carModelOverrides - vehicleKey)
                }
            },
            onSelectPaint = { paint ->
                repository?.updateSettings { cur -> cur.copy(carPaint = paint) }
            },
            onDismiss = { showCarAppearanceDialog = false },
        )
    }

    if (showRenameVehicleDialog && uiState.selectedVehicle != null) {
        val currentVehicle = uiState.selectedVehicle
        val autoName = extractVehicleModelName(currentVehicle.vehicleName, fallback = "奇瑞车辆")
        var nameInput by remember(currentVehicle.vinKey) {
            mutableStateOf(
                resolveVehicleDisplayName(
                    vehicle = currentVehicle,
                    customNames = settings.customVehicleNames,
                    fallback = autoName,
                ),
            )
        }
        RuiLiquidDialog(
            onDismissRequest = { showRenameVehicleDialog = false },
            title = "车辆名称",
            message = "首页和桌面小组件都会使用这个名字。",
            confirmText = "保存",
            onConfirm = {
                val trimmed = nameInput.trim()
                repository?.updateSettings { cur ->
                    val nextMap = cur.customVehicleNames.toMutableMap()
                    if (trimmed.isEmpty() || trimmed == autoName) {
                        nextMap.remove(currentVehicle.vinKey)
                    } else {
                        nextMap[currentVehicle.vinKey] = trimmed
                    }
                    cur.copy(customVehicleNames = nextMap.toMap())
                }
                showRenameVehicleDialog = false
            },
            dismissText = "恢复默认",
            onDismissAction = {
                repository?.updateSettings { cur ->
                    cur.copy(customVehicleNames = cur.customVehicleNames - currentVehicle.vinKey)
                }
                showRenameVehicleDialog = false
            },
        ) {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { if (it.length <= 18) nameInput = it },
                label = { Text("车名") },
                placeholder = { Text(autoName) },
                singleLine = true,
                shape = RoundedCornerShape(RuiRadius.md),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showDiagnosticDialog && repository != null) {
        DiagnosticLogDialog(
            uiState = uiState,
            repository = repository,
            onDismiss = { showDiagnosticDialog = false },
        )
    }

    if (showEagleEyeDialog && repository != null) {
        EagleEyeTestDialog(
            uiState = uiState,
            repository = repository,
            onDismiss = { showEagleEyeDialog = false },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DiagnosticLogDialog(
    uiState: RuiUiState,
    repository: VehicleRepository,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val recentLines by repository.diagnosticLogger.recentLines.collectAsState()
    var exporting by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    val selectedVehicle = uiState.selectedVehicle
    val vehicleLabel = remember(selectedVehicle, uiState.settings.customVehicleNames) {
        if (selectedVehicle == null) {
            "未绑定车辆"
        } else {
            resolveVehicleDisplayName(selectedVehicle, uiState.settings.customVehicleNames)
        }
    }
    val previewText = remember(recentLines) {
        if (recentLines.isEmpty()) {
            "暂无事件记录；仍可发送或复制当前账号与车辆状态快照。"
        } else {
            recentLines.takeLast(8).joinToString("\n") { line ->
                if (line.length > 140) line.take(140) + "…" else line
            }
        }
    }

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "上传与导出日志",
        message = "已自动隐藏手机号、完整车架号、密码、令牌与定位，仅保留接口状态、车型平台与报错信息。",
        confirmText = "发送文件",
        confirmLoading = exporting,
        onConfirm = {
            if (exporting) return@RuiLiquidDialog
            RuiHaptics.click(view)
            scope.launch {
                exporting = true
                feedback = null
                feedbackIsError = false
                runCatching {
                    val file = repository.exportDiagnosticLogFile()
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "西瓜诊断日志")
                        putExtra(Intent.EXTRA_TEXT, "西瓜脱敏诊断日志，请查收附件。")
                        clipData = ClipData.newRawUri("西瓜诊断日志", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(shareIntent, "发送西瓜诊断日志").apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(chooser)
                }.onSuccess {
                    feedback = "已打开分享，可发给开发者排查"
                    feedbackIsError = false
                }.onFailure {
                    feedback = "未找到可分享应用，可点上方「复制日志」发送"
                    feedbackIsError = true
                }
                exporting = false
            }
        },
        dismissText = "关闭",
        onDismissAction = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RuiRadius.md))
                .background(scheme.surfaceContainerLow)
                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = if (uiState.isLoggedIn) {
                    "当前车辆：$vehicleLabel · 共 ${recentLines.size} 条记录"
                } else {
                    "演示模式 · 共 ${recentLines.size} 条记录"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (uiState.isLoggedIn && selectedVehicle != null) {
                Text(
                    text = "平台：${selectedVehicle.platform.name} · 控车：${if (uiState.canRemoteControl) "已开启" else "仅查看车况"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RuiRadius.md))
                .background(scheme.surfaceContainerLow)
                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "最近脱敏记录（发送或复制时包含完整内容）",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = previewText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = scheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = {
                    if (exporting) return@FilledTonalButton
                    RuiHaptics.click(view)
                    scope.launch {
                        exporting = true
                        feedback = null
                        feedbackIsError = false
                        runCatching {
                            val report = repository.buildDiagnosticReport()
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            checkNotNull(cm) { "clipboard unavailable" }
                            cm.setPrimaryClip(ClipData.newPlainText("西瓜诊断日志", report))
                        }.onSuccess {
                            feedback = "已复制完整日志，可直接粘贴发送"
                            feedbackIsError = false
                        }.onFailure {
                            feedback = "复制失败，请改用下方「发送文件」"
                            feedbackIsError = true
                        }
                        exporting = false
                    }
                },
                enabled = !exporting,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text(
                    text = "复制日志",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (recentLines.isNotEmpty()) {
                FilledTonalButton(
                    onClick = {
                        if (exporting) return@FilledTonalButton
                        RuiHaptics.click(view)
                        repository.clearDiagnosticLogs()
                        feedback = "历史日志已清空"
                        feedbackIsError = false
                    },
                    enabled = !exporting,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shapes = ButtonDefaults.shapes(),
                    elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) {
                    Text(
                        text = "清空记录",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (feedbackIsError) scheme.error else scheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EagleEyeTestDialog(
    uiState: RuiUiState,
    repository: VehicleRepository,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var probing by remember { mutableStateOf(false) }
    var controlling by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<EagleEyeProbeReport?>(null) }
    val ctrlLogs = remember { mutableStateListOf<String>() }
    var uncertainTicket by remember { mutableStateOf<CommandTicket?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    val selectedVehicle = uiState.selectedVehicle
    val vehicleLabel = remember(selectedVehicle, uiState.settings.customVehicleNames) {
        if (selectedVehicle == null) {
            "未绑定车辆"
        } else {
            resolveVehicleDisplayName(selectedVehicle, uiState.settings.customVehicleNames)
        }
    }
    val socPercent = uiState.vehicleState?.socPercent
    val busy = probing || controlling

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "千里眼探测测试",
        message = "先执行 3 项纯只读接口探测（0 副作用、不唤醒车机），确认云端支持后才开放推流测试。",
        confirmText = if (report == null) "开始只读探测" else "重新探测",
        confirmLoading = busy,
        onConfirm = {
            if (busy) return@RuiLiquidDialog
            RuiHaptics.click(view)
            scope.launch {
                probing = true
                feedback = null
                feedbackIsError = false
                uncertainTicket = null
                ctrlLogs.clear()
                report = repository.runEagleEyeReadOnlyProbe()
                probing = false
            }
        },
        dismissText = "关闭",
        onDismissAction = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RuiRadius.md))
                .background(scheme.surfaceContainerLow)
                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = if (uiState.isLoggedIn && !uiState.isDemoMode && selectedVehicle != null) {
                    "$vehicleLabel · ${selectedVehicle.vinMasked}"
                } else {
                    "当前为演示或未登录状态"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (uiState.isLoggedIn && !uiState.isDemoMode && selectedVehicle != null) {
                    val socText = socPercent?.let { "电量 ${it}%" } ?: "电量 未知"
                    "平台：${selectedVehicle.platform.name} · $socText"
                } else {
                    "请先登录真实奇瑞账号并选择车辆后再执行探测"
                },
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (probing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(RuiRadius.md))
                    .background(scheme.surfaceContainerLow)
                    .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LoadingIndicator(
                    modifier = Modifier.size(20.dp),
                    color = scheme.primary,
                )
                Text(
                    text = "正在执行只读身份核验与补参探测（不会唤醒车机）…",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        } else if (report == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(RuiRadius.md))
                    .background(scheme.surfaceContainerLow)
                    .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "第一步将执行纯只读上下文与补参探测（v2）：",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurface,
                )
                Text(
                    text = "0) 只读拉取 TSP 用户档案 / 绑车数据 / 哨兵与 RNC 状态\n" +
                        "1) 补齐 tuserId（Body 与 Header 对照）探测 room/apply\n" +
                        "2) 补齐 tuserId / TuserID 探测 sbx/box/detail\n" +
                        "3) getPermissions 权限树筛选\n" +
                        "报告自动隐藏真实 VIN、用户 ID 及流地址中的 token / sig / key。",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    ),
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        val currentReport = report
        if (currentReport != null && !probing) {
            val (verdictBg, verdictFg) = when (currentReport.verdict) {
                EagleEyeVerdict.Ready -> scheme.primaryContainer to scheme.onPrimaryContainer
                EagleEyeVerdict.MissingParams -> scheme.secondaryContainer to scheme.onSecondaryContainer
                EagleEyeVerdict.NotSupported,
                EagleEyeVerdict.NetworkOrOther,
                -> scheme.errorContainer to scheme.onErrorContainer
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(RuiRadius.md))
                    .background(verdictBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = currentReport.verdict.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = verdictFg,
                )
                Text(
                    text = currentReport.verdictDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = verdictFg.copy(alpha = 0.92f),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(RuiRadius.md))
                    .background(scheme.surfaceContainerLow)
                    .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "脱敏探测日志（可直接复制发送排查）",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = currentReport.reportText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = scheme.onSurfaceVariant,
                )
            }

            FilledTonalButton(
                onClick = {
                    RuiHaptics.click(view)
                    val fullText = buildString {
                        append(currentReport.reportText)
                        if (ctrlLogs.isNotEmpty()) {
                            appendLine()
                            appendLine()
                            appendLine("=== 第三步推流测试回执 ===")
                            ctrlLogs.forEach { appendLine(it) }
                        }
                    }.trimEnd()
                    runCatching {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        checkNotNull(cm) { "clipboard unavailable" }
                        cm.setPrimaryClip(ClipData.newPlainText("西瓜千里眼探测报告", fullText))
                    }.onSuccess {
                        feedback = "已复制脱敏报告，可直接粘贴发送"
                        feedbackIsError = false
                    }.onFailure {
                        feedback = "复制失败，请稍后重试"
                        feedbackIsError = true
                    }
                },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shapes = ButtonDefaults.shapes(),
                elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Text(
                    text = "复制脱敏报告",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (currentReport.verdict == EagleEyeVerdict.Ready && uiState.isLoggedIn && !uiState.isDemoMode) {
                val lowBatteryBlocked = socPercent != null && socPercent <= 25
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(RuiRadius.md))
                        .background(scheme.surfaceContainerLow)
                        .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "第三步 · 车端唤醒推流测试",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (lowBatteryBlocked) {
                            "当前电量 ${socPercent}%，需电量 > 25% 才允许测试唤醒推流。"
                        } else {
                            "请确认车辆停在安全位置、电量 > 25%、4G 信号正常；测完请立刻点击「立即关闭」。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lowBatteryBlocked) scheme.error else scheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (busy || lowBatteryBlocked) return@FilledTonalButton
                                RuiHaptics.click(view)
                                scope.launch {
                                    controlling = true
                                    uncertainTicket = null
                                    feedback = null
                                    feedbackIsError = false
                                    uncertainTicket = repository.runEagleEyeStreamControl(
                                        turnOn = true,
                                        roomId = currentReport.roomId,
                                    ) { line ->
                                        scope.launch { ctrlLogs.add(line) }
                                    }
                                    controlling = false
                                }
                            },
                            enabled = !busy && !lowBatteryBlocked,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shapes = ButtonDefaults.shapes(),
                            elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                        ) {
                            Text(
                                text = "开启推流",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                if (busy) return@FilledTonalButton
                                RuiHaptics.click(view)
                                scope.launch {
                                    controlling = true
                                    uncertainTicket = null
                                    feedback = null
                                    feedbackIsError = false
                                    uncertainTicket = repository.runEagleEyeStreamControl(
                                        turnOn = false,
                                        roomId = null,
                                    ) { line ->
                                        scope.launch { ctrlLogs.add(line) }
                                    }
                                    controlling = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shapes = ButtonDefaults.shapes(),
                            elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                        ) {
                            Text(
                                text = "立即关闭",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    val pendingTicket = uncertainTicket
                    if (pendingTicket != null) {
                        FilledTonalButton(
                            onClick = {
                                if (busy) return@FilledTonalButton
                                RuiHaptics.click(view)
                                scope.launch {
                                    controlling = true
                                    repository.pollEagleEyeReceipt(pendingTicket) { line ->
                                        scope.launch { ctrlLogs.add(line) }
                                    }
                                    controlling = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shapes = ButtonDefaults.shapes(),
                            elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                        ) {
                            Text(
                                text = "仅查回执（不重发控车）",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    if (ctrlLogs.isNotEmpty()) {
                        Text(
                            text = ctrlLogs.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (feedbackIsError) scheme.error else scheme.primary,
            )
        }
    }
}

@Composable
private fun AccountAvatar(url: String?, accountRevision: Long) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.size(52.dp).clip(CircleShape).background(scheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val painter = if (url == null) null else key(accountRevision, url) {
            val context = LocalContext.current
            val pixels = with(LocalDensity.current) { 52.dp.roundToPx() }
            val request = remember(context, url, pixels) {
                ImageRequest.Builder(context)
                    .data(url)
                    .size(pixels)
                    .memoryCacheKey("rui-account/$accountRevision/$url")
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
            }
            rememberAsyncImagePainter(request, contentScale = ContentScale.Crop)
        }
        if (painter?.state is AsyncImagePainter.State.Success) {
            Image(
                painter = painter,
                contentDescription = "账号头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = RuiIcons.Profile,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveCheryLoginDialog(
    repository: VehicleRepository,
    initialMode: Int = 0,
    onDismiss: () -> Unit,
    onLoggedIn: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val modes = remember { listOf("奇瑞密码", "奇瑞短信", "智云老车") }
    var selectedMode by remember(initialMode) { mutableIntStateOf(initialMode.coerceIn(0, 2)) }
    var zhiyunUsePassword by remember { mutableStateOf(false) }

    var account by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var bindCode by remember { mutableStateOf("") }
    var pendingBind by remember { mutableStateOf<Pair<String, String>?>(null) }
    var smsCooldown by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(true) }

    LaunchedEffect(smsCooldown) {
        if (smsCooldown > 0) {
            delay(1000L)
            smsCooldown -= 1
        }
    }

    val needsSms = selectedMode == 1 || (selectedMode == 2 && !zhiyunUsePassword)

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = if (pendingBind != null) "智云设备绑定确认" else "登录奇瑞账号",
        message = if (pendingBind != null) {
            "新设备首次登录智云需输入手机收到的设备绑定短信码。"
        } else {
            null
        },
        confirmText = if (loading) "处理中…" else if (pendingBind != null) "确认绑定" else "立即登录",
        onConfirm = {
            if (loading) return@RuiLiquidDialog
            val activeBind = pendingBind
            if (activeBind != null) {
                if (bindCode.isBlank()) {
                    feedbackIsError = true
                    feedback = "请输入手机收到的设备绑定验证码"
                    return@RuiLiquidDialog
                }
                scope.launch {
                    loading = true
                    feedback = null
                    val (loginName, method) = activeBind
                    val bindRes = repository.confirmZhiyunDeviceBind(loginName, bindCode, method)
                    bindRes.onFailure { err ->
                        loading = false
                        feedbackIsError = true
                        feedback = loginErrorMessage(err, "绑定验证码校验失败，请核对后重试")
                    }.onSuccess {
                        // 绑定一旦成功立即离开绑定步骤，避免继续拿已消耗的旧登录短信码循环报 0804
                        pendingBind = null
                        bindCode = ""
                        if (zhiyunUsePassword) {
                            val loginRes = repository.loginZhiyunPassword(account, secret)
                            loading = false
                            loginRes.onSuccess {
                                onLoggedIn()
                            }.onFailure { err ->
                                feedbackIsError = true
                                feedback = loginErrorMessage(err, "设备已绑定，请重新点击登录")
                            }
                        } else {
                            secret = ""
                            val resendRes = repository.sendZhiyunSms(account)
                            loading = false
                            resendRes.onSuccess {
                                smsCooldown = 60
                                feedbackIsError = false
                                feedback = "设备绑定成功，已自动发送新的登录验证码，请输入后点击「立即登录」"
                            }.onFailure {
                                feedbackIsError = false
                                feedback = "设备绑定成功，请点击「获取」重新获取登录验证码"
                            }
                        }
                    }
                }
                return@RuiLiquidDialog
            }

            if (account.isBlank() || secret.isBlank()) {
                feedbackIsError = true
                feedback = "请输入账号和${if (needsSms) "短信验证码" else "登录密码"}"
                return@RuiLiquidDialog
            }

            scope.launch {
                loading = true
                feedback = null
                val result = when (selectedMode) {
                    0 -> repository.loginNtspPassword(account, secret)
                    1 -> repository.loginNtspSms(account, secret)
                    else -> if (zhiyunUsePassword) {
                        repository.loginZhiyunPassword(account, secret)
                    } else {
                        repository.loginZhiyunSms(account, secret)
                    }
                }
                loading = false
                result.onSuccess {
                    val loadedVehicles = repository.uiState.value.vehicles
                    if (selectedMode in 0..1 &&
                        (loadedVehicles.isEmpty() || loadedVehicles.all { it.platform == PlatformKind.UNSUPPORTED })
                    ) {
                        // 仅在奇瑞新/二代平台未查到支持车型时，自动引导切换至备用「智云老车」通道
                        selectedMode = 2
                        secret = ""
                        smsCooldown = 0
                        feedbackIsError = false
                        feedback = "未查到奇瑞新/二代平台车辆，如属极老智云车型已切至「智云老车」，可点「获取」收验证码或密码登录"
                    } else {
                        onLoggedIn()
                    }
                }.onFailure { err ->
                    if (err is DeviceBindRequiredException) {
                        pendingBind = err.loginName to err.loginMethod
                        bindCode = ""
                        feedbackIsError = false
                        feedback = "已触发新设备安全验证，请输入新收到的设备绑定短信码"
                    } else {
                        feedbackIsError = true
                        feedback = loginErrorMessage(err, "登录失败，请检查账号和${if (needsSms) "验证码" else "密码"}")
                    }
                }
            }
        },
        dismissText = if (pendingBind != null) "返回" else "取消",
        onDismissAction = {
            if (pendingBind != null) {
                pendingBind = null
                bindCode = ""
                feedback = null
            } else {
                onDismiss()
            }
        },
    ) {
        if (pendingBind == null) {
            RuiConnectedSelectorRow(
                options = modes,
                selectedIndex = selectedMode,
                onSelect = { idx ->
                    selectedMode = idx
                    secret = ""
                    feedback = null
                },
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(RuiRadius.md))
                    .background(scheme.surfaceContainerLow)
                    .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(RuiRadius.md))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    text = when (selectedMode) {
                        0 -> "推荐登录：覆盖风云、星纪元、QQ 及绝大多数瑞虎/艾瑞泽新老车型，原生直连车况与远程控车。请输入奇瑞账号登录密码（非 6 位控车 PIN，未设过可在奇瑞官方 App 设置）。"
                        1 -> "奇瑞短信接口当前可能触发服务端滑块验证；若提示滑动验证失败，请切回「奇瑞密码」登录。"
                        else -> "备用通道：仅在奇瑞账号登录查不到车时用于极老智云车型（仅查车况，首次需短信绑定）。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            if (selectedMode == 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "使用智云密码登录",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface,
                        maxLines = 1,
                    )
                    RuiLiquidToggle(
                        checked = zhiyunUsePassword,
                        onCheckedChange = {
                            zhiyunUsePassword = it
                            secret = ""
                            feedback = null
                        },
                    )
                }
            }

            OutlinedTextField(
                value = account,
                onValueChange = { account = it },
                label = { Text(if (selectedMode == 2 && zhiyunUsePassword) "智云账号 / 手机号" else "手机号") },
                singleLine = true,
                shape = RoundedCornerShape(RuiRadius.md),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (selectedMode == 2 && zhiyunUsePassword) KeyboardType.Text else KeyboardType.Phone,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            if (needsSms) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { secret = it },
                        label = { Text("短信验证码") },
                        singleLine = true,
                        shape = RoundedCornerShape(RuiRadius.md),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = {
                            if (account.isBlank()) {
                                feedbackIsError = true
                                feedback = "请先输入手机号"
                                return@FilledTonalButton
                            }
                            scope.launch {
                                feedback = null
                                val sendRes = if (selectedMode == 1) {
                                    repository.sendNtspSms(account)
                                } else {
                                    repository.sendZhiyunSms(account)
                                }
                                sendRes.onSuccess {
                                    smsCooldown = 60
                                    feedbackIsError = false
                                    feedback = "验证码已发送"
                                }.onFailure { err ->
                                    if (selectedMode == 1 && isSliderCaptchaRejected(err)) {
                                        // 奇瑞云端短信接口触发强制滑块验证时，保留已填手机号并自动引导切至「奇瑞密码」
                                        selectedMode = 0
                                        secret = ""
                                        feedbackIsError = false
                                        feedback = "奇瑞短信当前需要滑块验证，已自动切至「奇瑞密码」，请输入奇瑞账号登录密码（非 6 位控车 PIN，未设过可先在官方 App 设置）"
                                    } else {
                                        feedbackIsError = true
                                        feedback = loginErrorMessage(err, "验证码发送失败，请核对手机号")
                                    }
                                }
                            }
                        },
                        enabled = smsCooldown == 0 && !loading,
                        modifier = Modifier.heightIn(min = 52.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        shapes = ButtonDefaults.shapes(),
                        elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                    ) {
                        Text(
                            text = if (smsCooldown > 0) "${smsCooldown}s" else "获取",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text("登录密码") },
                    singleLine = true,
                    shape = RoundedCornerShape(RuiRadius.md),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            OutlinedTextField(
                value = bindCode,
                onValueChange = { bindCode = it },
                label = { Text("设备绑定验证码") },
                singleLine = true,
                shape = RoundedCornerShape(RuiRadius.md),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (feedbackIsError) scheme.error else scheme.primary,
            )
        }
    }
}

private fun isSliderCaptchaRejected(error: Throwable): Boolean =
    error is BusinessRejectedException &&
        (error.serverMessage.contains("滑动") || error.serverMessage.contains("滑块"))

private fun loginErrorMessage(error: Throwable, fallback: String): String = when (error) {
    is RateLimitException -> "操作过于频繁，请稍后再试"
    is TransportException -> "暂时无法连接，请检查网络"
    is BusinessRejectedException -> {
        val msg = error.serverMessage.trim()
        when {
            msg.contains("滑动") || msg.contains("滑块") ->
                "奇瑞短信当前触发服务端滑块校验，请改用「奇瑞密码」登录（非 6 位控车 PIN）"
            msg.contains("用户名密码不匹配") || msg.contains("密码错误") ->
                "手机号或登录密码不匹配，请确认输入的是奇瑞账号登录密码（非 6 位控车 PIN），未设过可在官方奇瑞 App 设置"
            msg.isNotEmpty() -> msg
            else -> fallback
        }
    }
    else -> fallback
}
