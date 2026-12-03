package com.example.ruichekong.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.chery.sdk.CacheMode
import com.example.ruichekong.RuiXingApp
import com.example.ruichekong.data.QuickControlSlot
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.WidgetContentState
import com.example.ruichekong.data.effectiveWidgetSlots
import com.example.ruichekong.data.widgetSnapshotOf
import com.example.ruichekong.ui.components.findLifecycleOwner
import com.example.ruichekong.ui.components.isIgnoringBatteryOptimizations
import com.example.ruichekong.ui.components.requestIgnoreBatteryOptimizations
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.RuiPageTitle
import com.example.ruichekong.ui.components.expressive.RuiShowroomCard
import com.example.ruichekong.ui.components.expressive.RuiShowroomChoiceRow
import com.example.ruichekong.ui.components.expressive.RuiShowroomDivider
import com.example.ruichekong.ui.components.expressive.RuiShowroomRow
import com.example.ruichekong.ui.components.expressive.RuiShowroomToggleRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.expressive.ruiTactileBorderBrush
import com.example.ruichekong.ui.components.expressive.ruiTactileSurfaceBrush
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.widget.WidgetFormat
import com.example.ruichekong.widget.WidgetPreview
import com.example.ruichekong.widget.resolveDefaultHomeLauncherPackage
import kotlinx.coroutines.delay

/** 桌面小组件预览、快捷按钮和刷新设置。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WidgetCenterScreen(
    uiState: RuiUiState,
    repository: VehicleRepository?,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    isTabActive: Boolean = true,
    onOpenControl: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val appDark = LocalDarkTheme.current

    val previewSizes = remember { WidgetFormat.entries.map { it.label } }
    var selectedPreviewIdx by rememberSaveable { mutableIntStateOf(0) }
    val safePreviewIdx = selectedPreviewIdx.coerceIn(0, WidgetFormat.entries.lastIndex)
    val selectedFormat = WidgetFormat.entries[safePreviewIdx]
    var feedback by remember(uiState.isLoggedIn, uiState.accountRevision) { mutableStateOf<String?>(null) }
    val initialPreview = remember(
        uiState.selectedVehicle,
        uiState.vehicleState,
        uiState.settings,
        uiState.isDemoMode,
        uiState.permissions,
        uiState.controlCapabilities,
    ) {
        WidgetContentState(
            widgetSnapshotOf(
                vehicle = uiState.selectedVehicle,
                state = uiState.vehicleState,
                settings = uiState.settings,
                isDemo = uiState.isDemoMode,
                permissions = uiState.permissions,
                capabilities = uiState.controlCapabilities,
            ),
            uiState.settings,
        )
    }
    val preview = if (repository != null && isTabActive) {
        val stored by repository.preferencesStore.widgetContent.collectAsState(initialPreview)
        if (stored.snapshot.vehicleKey == initialPreview.snapshot.vehicleKey && stored.snapshot.isDemo == uiState.isDemoMode) stored else initialPreview
    } else initialPreview

    val intervalMinutes = remember { listOf(15, 30, 60) }
    val intervalLabels = remember { intervalMinutes.map { "$it 分钟" } }

    // 回到本页（例如从系统电池设置返回）时重新读取保活权限状态
    var ignoringBattery by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) ignoringBattery = isIgnoringBatteryOptimizations(context)
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(3600L)
            feedback = null
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(scheme.surface),
        contentPadding = PaddingValues(bottom = bottomClearance),
    ) {
        item(key = "widgetHeader") {
            RuiPageTitle("小组件", Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp))
        }

        item(key = "widgetStage") {
            val stageBorder = remember(scheme, appDark) { ruiTactileBorderBrush(scheme, appDark) }
            val addInteraction = remember { MutableInteractionSource() }
            val syncInteraction = remember { MutableInteractionSource() }
            val secondaryBrush = remember(scheme, appDark) {
                ruiTactileSurfaceBrush(scheme, appDark, elevated = true)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RuiShowroomCard(elevated = true) {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 190.dp).padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isTabActive) {
                            WidgetPreview(preview, selectedFormat, appDark, onOpenControl = onOpenControl)
                        } else {
                            Spacer(Modifier.fillMaxWidth().height(168.dp))
                        }
                    }
                }

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val perRow = if (maxWidth.value / LocalDensity.current.fontScale < 300f) 2 else 3
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        previewSizes.chunked(perRow).forEachIndexed { row, formats ->
                            val first = row * perRow
                            RuiConnectedSelectorRow(formats, safePreviewIdx - first, { selectedPreviewIdx = first + it })
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .ruiPressScale(addInteraction, pressedScale = 0.96f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(scheme.primary)
                            .clickable(
                                interactionSource = addInteraction,
                                indication = ripple(),
                                role = Role.Button,
                                onClick = {
                                    RuiHaptics.click(view)
                                    feedback = requestWidgetPin(context, selectedFormat)
                                },
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            imageVector = RuiIcons.Pin,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = "添加到桌面",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.onPrimary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .alpha(if (uiState.isRefreshing) 0.72f else 1f)
                            .ruiPressScale(syncInteraction, pressedScale = 0.96f, enabled = !uiState.isRefreshing)
                            .clip(RoundedCornerShape(18.dp))
                            .background(secondaryBrush)
                            .border(0.75.dp, stageBorder, RoundedCornerShape(18.dp))
                            .clickable(
                                interactionSource = syncInteraction,
                                indication = ripple(),
                                enabled = !uiState.isRefreshing,
                                role = Role.Button,
                                onClick = {
                                    RuiHaptics.click(view)
                                    feedback = null
                                    repository?.refreshState(CacheMode.LIVE) { error ->
                                        feedback = error ?: "车况已更新"
                                    }
                                },
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                    ) {
                        if (isTabActive && uiState.isRefreshing) {
                            LoadingIndicator(
                                modifier = Modifier.size(18.dp),
                                color = scheme.onSurface,
                            )
                        } else {
                            Icon(
                                imageVector = RuiIcons.Refresh,
                                contentDescription = null,
                                tint = scheme.onSurface,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Text(
                            text = if (uiState.isRefreshing) "同步中…" else "立即同步",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = feedback != null,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(160)),
                ) {
                    Text(
                        text = feedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

            }
        }

        val supportedSlots = uiState.controlCapabilities.supportedSlots
        if (uiState.canRemoteControl && supportedSlots.isNotEmpty()) {
            item(key = "widgetSlotsCard") {
                val maxSelectable = minOf(4, supportedSlots.size)
                val activeSlots = effectiveWidgetSlots(uiState.settings.widgetSlots, supportedSlots, maxCount = maxSelectable)
                Spacer(modifier = Modifier.height(12.dp))
                RuiShowroomCard(
                    modifier = Modifier.padding(horizontal = 18.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "快捷控车按钮",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                                color = scheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = "已选 ${activeSlots.size} / $maxSelectable",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val cols = if (maxWidth.value / LocalDensity.current.fontScale < 300f) 4 else 5
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                supportedSlots.chunked(cols).forEach { rowSlots ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        rowSlots.forEach { slot ->
                                            val isSelected = slot in activeSlots
                                            val canChange = if (isSelected) activeSlots.size > 1 else activeSlots.size < maxSelectable
                                            WidgetSlotTile(
                                                icon = slotVector(slot),
                                                label = slotShortLabel(slot),
                                                selected = isSelected,
                                                enabled = canChange,
                                                onClick = {
                                                    RuiHaptics.toggle(view, !isSelected)
                                                    repository?.updateSettings { cur ->
                                                        val currentEffective = effectiveWidgetSlots(cur.widgetSlots, supportedSlots, maxCount = maxSelectable)
                                                        val next = if (!isSelected) {
                                                            (currentEffective + slot).distinct().take(maxSelectable)
                                                        } else {
                                                            currentEffective.filterNot { it == slot }.ifEmpty { listOf(slot) }
                                                        }
                                                        cur.copy(widgetSlots = next)
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        // 末行不足一整行时补空位，保证每个按钮与上一行等宽对齐
                                        repeat(cols - rowSlots.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "widgetSyncPolicyCard") {
            Spacer(modifier = Modifier.height(12.dp))
            RuiShowroomCard(
                modifier = Modifier.padding(horizontal = 18.dp),
            ) {
                RuiShowroomToggleRow(
                    title = "后台自动同步",
                    summary = "关闭西瓜后，桌面仍会定时更新车况",
                    checked = uiState.settings.widgetAutoSyncActive,
                    onCheckedChange = { enabled ->
                        repository?.updateSettings { it.copy(widgetAutoSyncActive = enabled) }
                    },
                )
                if (uiState.settings.widgetAutoSyncActive) {
                    RuiShowroomDivider()
                    RuiShowroomChoiceRow(
                        title = "刷新间隔",
                        options = intervalLabels,
                        selectedIndex = intervalMinutes.indexOf(uiState.settings.widgetRefreshMinutes),
                        onSelect = { index -> repository?.updateSettings { it.copy(widgetRefreshMinutes = intervalMinutes[index]) } },
                    )
                }
                RuiShowroomDivider()
                RuiShowroomRow(
                    title = "后台保活权限",
                    summary = "关闭省电限制，防止被系统清理后停止更新",
                    trailingText = if (ignoringBattery) "已开启" else "去设置",
                    showChevron = true,
                    onClick = { requestIgnoreBatteryOptimizations(context, ignoringBattery) },
                )
            }
        }
    }
}

private fun requestWidgetPin(context: Context, format: WidgetFormat): String {
    val manager = AppWidgetManager.getInstance(context)
    val provider = ComponentName(context, format.receiver)
    val launcher = resolveDefaultHomeLauncherPackage(context)
    val pinSupported = runCatching { manager.isRequestPinAppWidgetSupported }.getOrDefault(false)
    var failure: Throwable? = null
    val accepted = try {
        pinSupported && manager.requestPinAppWidget(provider, null, null)
    } catch (e: RuntimeException) {
        failure = e
        Log.w("RuiWidget", "桌面未能受理添加请求", e)
        false
    }
    runCatching {
        val logger = RuiXingApp.from(context).diagnosticLogger
        if (failure != null) {
            logger.error(
                "WIDGET",
                "pinRequest failed format=${format.shortCode} pinSupported=$pinSupported launcher=$launcher",
                failure,
            )
        } else {
            logger.info(
                "WIDGET",
                "pinRequest format=${format.shortCode} pinSupported=$pinSupported accepted=$accepted launcher=$launcher",
            )
        }
    }
    if (accepted) return "请在桌面确认添加"
    val name = context.getString(format.nameRes)
    return when (Build.MANUFACTURER.lowercase()) {
        "xiaomi", "redmi", "poco" -> "长按桌面，进入「添加小部件 → 搜索 → 安卓小部件」，选择「${name}」"
        "meizu" -> if (format == WidgetFormat.Compact) {
            "请长按桌面空白处，进入「桌面插件 / 小组件」添加「${name}」"
        } else {
            "请确保桌面当前页有整行 4 格空位，长按空白处进入「桌面插件 / 小组件」添加「${name}」"
        }
        else -> "请长按桌面空白处，选择「小组件 → ${name}」"
    }
}

@Composable
private fun WidgetSlotTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant
    val tileShape = RoundedCornerShape(17.dp)

    Box(
        modifier = modifier
            .height(66.dp)
            .alpha(if (enabled || selected) 1f else 0.42f)
            .ruiPressScale(interaction, pressedScale = 0.92f, enabled = enabled)
            .clip(tileShape)
            .background(if (selected) scheme.primary else scheme.surfaceContainer)
            .border(
                width = 0.75.dp,
                color = if (selected) Color.Transparent else scheme.outlineVariant.copy(alpha = 0.38f),
                shape = tileShape,
            )
            .toggleable(
                value = selected,
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(19.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun slotShortLabel(slot: QuickControlSlot): String = when (slot) {
    QuickControlSlot.LockToggle -> "锁车"
    QuickControlSlot.Climate -> "空调"
    QuickControlSlot.Windows -> "关窗"
    QuickControlSlot.WindowVent -> "透气"
    QuickControlSlot.Tailgate -> "尾门"
    QuickControlSlot.FindCar -> "寻车"
    QuickControlSlot.EngineStart -> "启动"
    QuickControlSlot.Sentinel -> "哨兵"
    QuickControlSlot.FrontDefrost -> "前除霜"
    QuickControlSlot.SteeringHeat -> "方向盘"
    QuickControlSlot.ChargeToggle -> "充电"
}

private fun slotVector(slot: QuickControlSlot): ImageVector = when (slot) {
    QuickControlSlot.LockToggle -> RuiIcons.Lock
    QuickControlSlot.Climate -> RuiIcons.Climate
    QuickControlSlot.Windows -> RuiIcons.Window
    QuickControlSlot.WindowVent -> RuiIcons.WindowVent
    QuickControlSlot.Tailgate -> RuiIcons.Tailgate
    QuickControlSlot.FindCar -> RuiIcons.FindCar
    QuickControlSlot.EngineStart -> RuiIcons.EngineStart
    QuickControlSlot.Sentinel -> RuiIcons.Shield
    QuickControlSlot.FrontDefrost -> RuiIcons.DefrostFront
    QuickControlSlot.SteeringHeat -> RuiIcons.SteeringWheel
    QuickControlSlot.ChargeToggle -> RuiIcons.Bolt
}
