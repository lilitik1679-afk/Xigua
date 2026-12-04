package com.example.ruichekong.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.chery.sdk.CacheMode
import com.example.ruichekong.RuiXingApp
import com.example.ruichekong.data.QuickControlSlot
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.WidgetContentState
import com.example.ruichekong.data.WidgetSurfaceStyle
import com.example.ruichekong.data.WidgetTextTone
import com.example.ruichekong.data.effectiveWidgetSlots
import com.example.ruichekong.data.widgetSnapshotOf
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
import com.example.ruichekong.ui.components.findLifecycleOwner
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.components.isIgnoringBatteryOptimizations
import com.example.ruichekong.ui.components.requestIgnoreBatteryOptimizations
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.widget.RuiWidgetVisualMath
import com.example.ruichekong.widget.WidgetFormat
import com.example.ruichekong.widget.WidgetPreview
import com.example.ruichekong.widget.resolveDefaultHomeLauncherPackage
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 桌面小组件预览、液态玻璃/透明度个性化、快捷按钮和刷新设置。 */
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
    val surfaceStyleLabels = remember { WidgetSurfaceStyle.entries.map { it.label } }
    val textToneLabels = remember { WidgetTextTone.entries.map { it.label } }
    var selectedPreviewIdx by rememberSaveable { mutableIntStateOf(0) }
    val safePreviewIdx = selectedPreviewIdx.coerceIn(0, WidgetFormat.entries.lastIndex)
    val selectedFormat = WidgetFormat.entries[safePreviewIdx]
    var feedback by remember(uiState.isLoggedIn, uiState.accountRevision) { mutableStateOf<String?>(null) }

    // 拖动透明度滑条时用本地草稿实时预览，松手或点击快捷档位时落盘并刷新桌面小组件
    var draftOpacity by remember(uiState.settings.widgetOpacityPercent) {
        mutableIntStateOf(RuiWidgetVisualMath.clampOpacityPercent(uiState.settings.widgetOpacityPercent))
    }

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
    val basePreview = if (repository != null) {
        val stored by repository.preferencesStore.widgetContent.collectAsState(initialPreview)
        if (stored.snapshot.vehicleKey == initialPreview.snapshot.vehicleKey && stored.snapshot.isDemo == uiState.isDemoMode) stored else initialPreview
    } else initialPreview
    val preview = remember(basePreview, uiState.settings, draftOpacity) {
        basePreview.copy(
            settings = uiState.settings.copy(widgetOpacityPercent = draftOpacity),
        )
    }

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

    val showWallpaperBackdrop = RuiWidgetVisualMath.usesCustomSurfaceBitmap(
        style = uiState.settings.widgetSurfaceStyle,
        opacityPercent = draftOpacity,
    )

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
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 196.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        // 半透 / 液态玻璃材质下自动展示极简展厅壁纸衬底，让透明度与玻璃棱光实时可见
                        if (showWallpaperBackdrop) {
                            StudioWallpaperPreviewBackdrop(
                                dark = appDark,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WidgetPreview(
                                state = preview,
                                format = selectedFormat,
                                dark = appDark,
                                isActive = isTabActive,
                                onOpenControl = onOpenControl,
                            )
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
                                indication = null,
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
                                indication = null,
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

        // 外观与材质个性化卡片（展厅实底 / 液态玻璃 / 纯透浮空 + 自定义 0%~100% 透明度 + 文字颜色）
        item(key = "widgetAppearanceCard") {
            val activeStyle = uiState.settings.widgetSurfaceStyle
            val activeTone = uiState.settings.widgetTextTone
            val opacityPresets = remember { listOf(0 to "全透", 35 to "轻透", 60 to "玻璃", 100 to "实底") }

            Spacer(modifier = Modifier.height(12.dp))
            RuiShowroomCard(
                modifier = Modifier.padding(horizontal = 18.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "外观与材质",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = "${activeStyle.label} · ${draftOpacity}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    // 1. 材质风格切换
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            text = "卡片材质",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                        RuiConnectedSelectorRow(
                            options = surfaceStyleLabels,
                            selectedIndex = activeStyle.ordinal,
                            onSelect = { idx ->
                                val nextStyle = WidgetSurfaceStyle.entries[idx]
                                if (nextStyle != activeStyle) {
                                    RuiHaptics.tick(view)
                                    val recommendedOp = RuiWidgetVisualMath.recommendedOpacityForStyle(
                                        target = nextStyle,
                                        currentOpacity = draftOpacity,
                                    )
                                    draftOpacity = recommendedOp
                                    repository?.updateSettings { cur ->
                                        cur.copy(
                                            widgetSurfaceStyle = nextStyle,
                                            widgetOpacityPercent = recommendedOp,
                                        )
                                    }
                                }
                            },
                        )
                    }

                    // 2. 自定义背景不透明度（净色精密胶囊滑条 + 4 档快捷定位）
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "背景不透明度",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = when (draftOpacity) {
                                    0 -> "全透明 · 0%"
                                    100 -> "不透明 · 100%"
                                    else -> "$draftOpacity%"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = scheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        WidgetOpacityPillSlider(
                            opacityPercent = draftOpacity,
                            onPreviewChange = { next ->
                                if (next != draftOpacity) {
                                    RuiHaptics.tick(view)
                                    draftOpacity = next
                                }
                            },
                            onCommit = { committed ->
                                draftOpacity = committed
                                repository?.updateSettings { cur ->
                                    cur.copy(widgetOpacityPercent = committed)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            opacityPresets.forEach { (pct, tag) ->
                                val matched = draftOpacity == pct
                                val chipInteraction = remember(pct) { MutableInteractionSource() }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .ruiPressScale(chipInteraction, pressedScale = 0.94f)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (matched) scheme.primary else scheme.surfaceContainer)
                                        .clickable(
                                            interactionSource = chipInteraction,
                                            indication = null,
                                            role = Role.RadioButton,
                                            onClick = {
                                                RuiHaptics.tick(view)
                                                draftOpacity = pct
                                                repository?.updateSettings { cur ->
                                                    cur.copy(widgetOpacityPercent = pct)
                                                }
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "$tag $pct%",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (matched) FontWeight.SemiBold else FontWeight.Medium,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (matched) scheme.onPrimary else scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }

                    // 3. 文字颜色（解决壁纸明暗反差下透明/玻璃小组件看不清的问题）
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            text = "文字配色",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                        RuiConnectedSelectorRow(
                            options = textToneLabels,
                            selectedIndex = activeTone.ordinal,
                            onSelect = { idx ->
                                val nextTone = WidgetTextTone.entries[idx]
                                if (nextTone != activeTone) {
                                    RuiHaptics.tick(view)
                                    repository?.updateSettings { cur ->
                                        cur.copy(widgetTextTone = nextTone)
                                    }
                                }
                            },
                        )
                        if (showWallpaperBackdrop) {
                            Text(
                                text = "半透或液态玻璃下可手动固定纯白 / 深墨文字，适配深浅壁纸。",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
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
                            // 统一采用与上方自定义材质档位一致的每行 4 格均衡排布，多行自然换行不拥挤
                            val cols = if (maxWidth.value / LocalDensity.current.fontScale < 235f) 3 else 4
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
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
                                        // 末行不足 4 格时补空位，保证每个按钮与上方整行严格等宽对齐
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

/**
 * 极简石板/钛银模拟桌面壁纸衬底（纯冷灰与微光，零五彩霓虹），用于实时展现液态玻璃与半透明透视效果。
 */
@Composable
private fun StudioWallpaperPreviewBackdrop(
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val baseStops = if (dark) {
            listOf(Color(0xFF0E131B), Color(0xFF1A2230), Color(0xFF10151E))
        } else {
            listOf(Color(0xFFC5D0DE), Color(0xFFDCE3ED), Color(0xFFB7C3D4))
        }
        drawRect(
            brush = Brush.linearGradient(
                colors = baseStops,
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
        )
        // 柔和单色光斑，呈现玻璃折射透视层次
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    if (dark) Color(0xFF526685).copy(alpha = 0.45f) else Color(0xFFFFFFFF).copy(alpha = 0.72f),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.22f, size.height * 0.28f),
                radius = size.minDimension * 0.85f,
            ),
            radius = size.minDimension * 0.85f,
            center = Offset(size.width * 0.22f, size.height * 0.28f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    if (dark) Color(0xFF394B63).copy(alpha = 0.40f) else Color(0xFF7B8FA8).copy(alpha = 0.32f),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.82f, size.height * 0.78f),
                radius = size.minDimension * 0.90f,
            ),
            radius = size.minDimension * 0.90f,
            center = Offset(size.width * 0.82f, size.height * 0.78f),
        )
    }
}

/**
 * 与座舱空调同源的净色精密胶囊不透明度滑条（0% ~ 100%，5% 吸附棘轮手感，零阴影、零噪点）。
 */
@Composable
private fun WidgetOpacityPillSlider(
    opacityPercent: Int,
    onPreviewChange: (Int) -> Unit,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val latestPreview by rememberUpdatedState(onPreviewChange)
    val latestCommit by rememberUpdatedState(onCommit)

    var widthPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(RuiWidgetVisualMath.opacityFraction(opacityPercent)) }

    val committedFraction = RuiWidgetVisualMath.opacityFraction(opacityPercent)
    val displayFraction = if (isDragging) dragFraction else committedFraction
    val pillShape = RoundedCornerShape(15.dp)

    fun snapPercent(fraction: Float): Int =
        ((fraction.coerceIn(0f, 1f) * 20f).roundToInt() * 5).coerceIn(0, 100)

    val grooveColor = scheme.surfaceContainerHigh
    val fillColor = scheme.primary
    val handleColor = scheme.onPrimary.copy(alpha = if (isDragging) 0.96f else 0.78f)
    val borderColor = scheme.outlineVariant.copy(alpha = if (isDark) 0.34f else 0.52f)

    Box(
        modifier = modifier
            .height(44.dp)
            .onSizeChanged { widthPx = it.width }
            .semantics {
                contentDescription = "背景不透明度 $opacityPercent%，可左右拖动调节"
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        if (widthPx <= 0) return@detectTapGestures
                        val pct = snapPercent(offset.x / widthPx.toFloat())
                        latestPreview(pct)
                        latestCommit(pct)
                    },
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (widthPx <= 0) return@detectHorizontalDragGestures
                        val f = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        isDragging = true
                        dragFraction = f
                        latestPreview(snapPercent(f))
                    },
                    onDragEnd = {
                        isDragging = false
                        latestCommit(snapPercent(dragFraction))
                    },
                    onDragCancel = {
                        isDragging = false
                        latestCommit(snapPercent(dragFraction))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        if (widthPx <= 0) return@detectHorizontalDragGestures
                        val f = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        dragFraction = f
                        latestPreview(snapPercent(f))
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(pillShape)
                .background(grooveColor)
                .border(0.75.dp, borderColor, pillShape),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val h = size.height
                val minCapW = h
                val fillW = (minCapW + (size.width - minCapW) * displayFraction).coerceIn(minCapW, size.width)
                val r = CornerRadius(h / 2f, h / 2f)

                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset.Zero,
                    size = Size(fillW, h),
                    cornerRadius = r,
                )

                val gripW = 3.dp.toPx()
                val gripH = (if (isDragging) 14.dp else 11.dp).toPx()
                val gripCenterX = (fillW - 9.5.dp.toPx()).coerceAtLeast(h / 2f)
                drawRoundRect(
                    color = handleColor,
                    topLeft = Offset(gripCenterX - gripW / 2f, (h - gripH) / 2f),
                    size = Size(gripW, gripH),
                    cornerRadius = CornerRadius(gripW / 2f, gripW / 2f),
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
    val bgColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.surfaceContainer,
        animationSpec = tween(170),
        label = "widgetSlotBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        animationSpec = tween(170),
        label = "widgetSlotFg",
    )
    val tileShape = RoundedCornerShape(13.dp)

    Box(
        modifier = modifier
            .height(48.dp)
            .alpha(if (enabled || selected) 1f else 0.42f)
            .ruiPressScale(interaction, pressedScale = 0.94f, enabled = enabled)
            .clip(tileShape)
            .background(bgColor)
            .toggleable(
                value = selected,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.5.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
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
