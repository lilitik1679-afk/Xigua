package com.example.ruichekong.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.ruichekong.MainActivity
import com.example.ruichekong.R
import com.example.ruichekong.RuiXingApp
import com.example.ruichekong.data.CachedWidgetSnapshot
import com.example.ruichekong.data.ColorPaletteMode
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.QuickControlSlot
import com.example.ruichekong.data.WidgetContentState
import com.example.ruichekong.data.effectiveWidgetSlots
import com.example.ruichekong.data.resolveDashboardMetrics
import com.example.ruichekong.data.resolveStripSlotLimit
import com.example.ruichekong.data.resolveWidgetActiveThermalTag
import com.example.ruichekong.data.summarizeDoorsState
import com.example.ruichekong.data.summarizeWindowsState
import com.example.ruichekong.ui.components.RuiCarBitmapCache
import com.example.ruichekong.ui.components.widgetDrawableRes
import com.example.ruichekong.ui.theme.RuiDarkColorScheme
import com.example.ruichekong.ui.theme.RuiLightColorScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val widgetColors = ColorProviders(light = RuiLightColorScheme, dark = RuiDarkColorScheme)
private val updateTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val updateDate = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.ROOT)

class RuiCarWidget : GlanceAppWidget() {
    // 统一采用 SizeMode.Exact：按桌面实际报告的精确宽高仅合成 1 套 RemoteViews，
    // 相比 10 断点 Responsive 降低 5–10 倍组合与 Binder IPC 耗时，显著消除点击响应延迟。
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId): Unit = coroutineScope {
        // 复用全局单例 PreferencesStore（含 0ms 内存态点击覆盖层），避免冷启动重复解码。
        val content = RuiXingApp.from(context).preferencesStore.widgetContent.stateIn(this)
        val defaultSize = runCatching {
            val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
            val density = context.resources.displayMetrics.density
            AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId)?.let {
                DpSize((it.minWidth / density).dp, (it.minHeight / density).dp)
            }
        }.getOrNull()
        provideContent {
            val state by content.collectAsState()
            val notice = currentWidgetNotice(state.snapshot)
            // 首次绑定若桌面尚未上报尺寸，回退使用所选规格默认边界。
            if (defaultSize != null && !LocalAppWidgetOptions.current.hasWidgetBounds()) {
                CompositionLocalProvider(LocalSize provides defaultSize) { WidgetCard(state, notice) }
            } else {
                WidgetCard(state, notice)
            }
        }
    }
}

private fun Bundle.hasWidgetBounds(): Boolean {
    val portrait = getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) > 0 && getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) > 0
    val landscape = getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) > 0 && getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) > 0
    return portrait || landscape
}

@Composable
internal fun currentWidgetNotice(snapshot: CachedWidgetSnapshot): String {
    var notice by remember(snapshot.statusNotice, snapshot.noticeExpiresAtMs) {
        mutableStateOf(if (System.currentTimeMillis() < snapshot.noticeExpiresAtMs) snapshot.statusNotice else "")
    }
    LaunchedEffect(snapshot.statusNotice, snapshot.noticeExpiresAtMs) {
        if (notice.isNotEmpty()) {
            delay((snapshot.noticeExpiresAtMs - System.currentTimeMillis()).coerceAtLeast(0L))
            notice = ""
        }
    }
    return notice
}

/** 桌面和应用内预览共用布局。预览的点击由设置页处理。 */
@Composable
internal fun WidgetCard(
    state: WidgetContentState,
    notice: String = "",
    interactive: Boolean = true,
    busySlotId: String = if (notice.isNotEmpty()) state.snapshot.busySlotId else "",
) {
    val dynamic = state.settings.colorPaletteMode == ColorPaletteMode.DynamicWallpaper && Build.VERSION.SDK_INT >= 31
    val strip = LocalSize.current.height < 96.dp
    val content: @Composable () -> Unit = {
        val size = LocalSize.current
        val snapshot = state.snapshot
        val context = LocalContext.current
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val oled = state.settings.pureBlackDark && night
        val base = GlanceModifier.fillMaxSize().appWidgetBackground()
        // 4×1 长条保持原有卡片底；其余规格使用展厅底（浅色银白 / 深色石墨 / 纯黑 / 壁纸动态色）。
        val root = when {
            strip -> base.background(
                ImageProvider(R.drawable.rui_widget_card_bg),
                colorFilter = when {
                    oled -> ColorFilter.tint(ColorProvider(R.color.widget_oled_surface))
                    dynamic -> ColorFilter.tint(GlanceTheme.colors.widgetBackground)
                    else -> null
                },
            )
            oled -> base.background(ImageProvider(R.drawable.rui_widget_oled_bg))
            dynamic -> base.background(
                ImageProvider(R.drawable.rui_widget_tile_bg),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.widgetBackground),
            )
            else -> base.background(ImageProvider(R.drawable.rui_widget_showroom_bg))
        }.cornerRadius(if (strip) 22.dp else 24.dp)
        val card = if (interactive) {
            root.clickable(actionStartActivity(MainActivity.openControlIntent(context)), R.drawable.rui_widget_press)
        } else root
        val slots = if (snapshot.supportControl && snapshot.vehicleKey.isNotBlank()) {
            effectiveWidgetSlots(state.settings.widgetSlots, snapshot.supportedSlots)
        } else {
            emptyList()
        }
        val largeText = context.resources.configuration.fontScale >= 1.3f
        when {
            size.width < 220.dp && size.height < 96.dp -> Column(card.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Range(snapshot, 18)
                Label(notice.ifEmpty { snapshot.shortStatus }, 11)
            }
            size.height < 96.dp -> Strip(
                snapshot = snapshot,
                slots = slots.take(resolveStripSlotLimit(size.width.value, largeText)),
                card = card,
                notice = notice,
                interactive = interactive,
                oled = oled,
                busySlotId = busySlotId,
            )
            size.width < 220.dp -> Compact(snapshot, card, notice, largeText)
            else -> Dashboard(
                snapshot = snapshot,
                slots = slots.take(4),
                card = card,
                notice = notice,
                interactive = interactive,
                oled = oled,
                busySlotId = busySlotId,
                fontScale = context.resources.configuration.fontScale,
            )
        }
    }
    if (dynamic) GlanceTheme(content = content) else GlanceTheme(colors = widgetColors, content = content)
}

// ---------------------------------------------------------------------------------------------
// 4×1 快捷条（保留原卡片质感，最多 3 键与 4×2 统一高亮，双行清晰呈现续航/车图与车辆状态）
// ---------------------------------------------------------------------------------------------

@Composable
private fun Strip(
    snapshot: CachedWidgetSnapshot,
    slots: List<QuickControlSlot>,
    card: GlanceModifier,
    notice: String,
    interactive: Boolean,
    oled: Boolean,
    busySlotId: String,
) {
    val colors = GlanceTheme.colors
    val width = LocalSize.current.width
    val wideStrip = width >= 320.dp
    val park = parkState(snapshot)
    val windows = summarizeWindowsState(snapshot.windowsState)
    val activeTag = resolveWidgetActiveThermalTag(snapshot)
    val statusText: String
    val statusColor: ColorProvider
    when {
        notice.isNotEmpty() -> { statusText = notice; statusColor = colors.onSurface }
        park.lockAlert -> { statusText = park.lock; statusColor = colors.error }
        park.windowAlert -> { statusText = park.window; statusColor = colors.error }
        windows.isVentOnly -> { statusText = "${park.lock} · ${park.window}"; statusColor = colors.onSurface }
        activeTag != null -> {
            statusText = "${park.lock} · ${activeTag.first}"
            statusColor = if (activeTag.second) colors.tertiary else colors.onSurface
        }
        else -> { statusText = "${park.lock} · ${park.window}"; statusColor = colors.onSurfaceVariant }
    }
    val btnWidth = 42.dp
    val btnHeight = 42.dp
    val btnGap = if (wideStrip) 6.dp else 5.dp

    Row(
        card.padding(start = 13.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Range(snapshot, if (wideStrip) 21 else 19)
                Spacer(GlanceModifier.width(6.dp))
                Box(
                    GlanceModifier.defaultWeight().height(if (wideStrip) 32.dp else 28.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Car(snapshot, GlanceModifier.width(if (wideStrip) 60.dp else 50.dp).height(if (wideStrip) 32.dp else 28.dp))
                }
            }
            Spacer(GlanceModifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(dotColor(snapshot, park))
                Spacer(GlanceModifier.width(4.dp))
                Label(text = statusText, size = 11, color = statusColor)
            }
        }
        if (slots.isNotEmpty()) {
            Spacer(GlanceModifier.width(10.dp))
            slots.forEachIndexed { index, slot ->
                if (index > 0) Spacer(GlanceModifier.width(btnGap))
                DockButton(
                    snapshot = snapshot,
                    slot = slot,
                    modifier = GlanceModifier.width(btnWidth).height(btnHeight),
                    interactive = interactive,
                    oled = oled,
                    busy = busySlotId == slot.id,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 2×2 实车卡：留白、整车、一行停车与热舒适状态
// ---------------------------------------------------------------------------------------------

@Composable
private fun Compact(snapshot: CachedWidgetSnapshot, card: GlanceModifier, notice: String, largeText: Boolean) {
    val colors = GlanceTheme.colors
    val size = LocalSize.current
    val narrow = size.width < 145.dp || largeText
    val park = parkState(snapshot)
    val windows = summarizeWindowsState(snapshot.windowsState)
    val activeTag = resolveWidgetActiveThermalTag(snapshot)
    val statusText: String
    val statusColor: ColorProvider
    when {
        notice.isNotEmpty() -> { statusText = notice; statusColor = colors.onSurface }
        park.lockAlert -> { statusText = park.lock; statusColor = colors.error }
        park.windowAlert -> { statusText = park.window; statusColor = colors.error }
        windows.isVentOnly -> { statusText = "车窗通风中"; statusColor = colors.onSurface }
        activeTag != null -> {
            statusText = "${park.lock} · ${activeTag.first}"
            statusColor = if (activeTag.second) colors.tertiary else colors.onSurface
        }
        else -> { statusText = park.lock; statusColor = colors.onSurfaceVariant }
    }
    Column(card.padding(horizontal = if (narrow) 12.dp else 15.dp, vertical = if (narrow) 10.dp else 13.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(snapshot.vehicleName, 13, GlanceModifier.defaultWeight(), FontWeight.Medium, colors.onSurface)
            StatusDot(dotColor(snapshot, park))
        }
        Box(
            GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 2.dp, vertical = if (narrow) 4.dp else 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Car(snapshot, GlanceModifier.fillMaxSize())
        }
        Range(snapshot, if (narrow) 22 else 26)
        Spacer(GlanceModifier.height(2.dp))
        Label(statusText, 11, color = statusColor, maxLines = if (notice.isEmpty()) 1 else 2)
    }
}

// ---------------------------------------------------------------------------------------------
// 4×2 主控卡：车名与续航在左，整车在右，圆角瓷砖控车坞
// ---------------------------------------------------------------------------------------------

@Composable
private fun Dashboard(
    snapshot: CachedWidgetSnapshot,
    slots: List<QuickControlSlot>,
    card: GlanceModifier,
    notice: String,
    interactive: Boolean,
    oled: Boolean,
    busySlotId: String,
    fontScale: Float = 1f,
) {
    val colors = GlanceTheme.colors
    val size = LocalSize.current
    val m = resolveDashboardMetrics(size.width.value, size.height.value, fontScale)
    val park = parkState(snapshot)
    val bottom = if (slots.isNotEmpty()) m.bottomWithDockDp.dp else m.bottomNoDockDp.dp
    Column(card.padding(start = m.insetDp.dp, end = m.insetDp.dp, top = m.topDp.dp, bottom = bottom)) {
        Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Column(verticalAlignment = Alignment.CenterVertically) {
                if (notice.isNotEmpty()) {
                    Label(
                        notice,
                        m.nameSp,
                        weight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = if (m.rangeSp >= 29) 2 else 1,
                    )
                } else {
                    Label(snapshot.vehicleName, m.nameSp, weight = FontWeight.Medium, color = colors.onSurface)
                }
                if (m.nameRangeGapDp > 0) Spacer(GlanceModifier.height(m.nameRangeGapDp.dp))
                Range(snapshot, m.rangeSp)
                if (m.rangeParkGapDp > 0) Spacer(GlanceModifier.height(m.rangeParkGapDp.dp))
                ParkLine(snapshot, park, m.parkSp)
            }
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight().fillMaxHeight(), horizontalAlignment = Alignment.End) {
                if (m.showUpdatedAt) {
                    Label(snapshot.compactUpdatedAt, 11)
                }
                Box(
                    GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 2.dp, start = 4.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Car(snapshot, GlanceModifier.fillMaxSize())
                }
            }
        }
        if (slots.isNotEmpty()) {
            Spacer(GlanceModifier.height(m.dockGapDp.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                slots.forEachIndexed { index, slot ->
                    if (index > 0) Spacer(GlanceModifier.width(8.dp))
                    TactileDockButton(
                        snapshot, slot,
                        GlanceModifier.defaultWeight().height(m.dockHeightDp.dp),
                        interactive, oled, showLabel = false, busy = busySlotId == slot.id,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 共享构件
// ---------------------------------------------------------------------------------------------

private class ParkState(
    val lock: String,
    val lockAlert: Boolean,
    val window: String,
    val windowAlert: Boolean,
) {
    val alert get() = lockAlert || windowAlert
}

private fun parkState(snapshot: CachedWidgetSnapshot): ParkState {
    val doors = summarizeDoorsState(snapshot.doorsOpen)
    val windows = summarizeWindowsState(snapshot.windowsState)
    val lock = when {
        snapshot.doorLocked == false -> "车门未锁"
        doors.hasAnyOpen -> doors.label
        else -> snapshot.lockLabel
    }
    return ParkState(
        lock = lock,
        lockAlert = snapshot.doorLocked == false || doors.hasAnyOpen,
        window = windows.label,
        windowAlert = windows.openCount > 0,
    )
}

@Composable
private fun dotColor(snapshot: CachedWidgetSnapshot, park: ParkState): ColorProvider {
    val colors = GlanceTheme.colors
    return when {
        park.alert -> colors.error
        snapshot.powertrain != PowertrainType.ICE && snapshot.isCharging -> colors.tertiary
        else -> colors.onSurfaceVariant
    }
}

@Composable
private fun StatusDot(color: ColorProvider) {
    Spacer(
        GlanceModifier.size(6.dp)
            .background(ImageProvider(R.drawable.rui_widget_btn_circle), colorFilter = ColorFilter.tint(color)),
    )
}

@Composable
private fun ParkLine(snapshot: CachedWidgetSnapshot, park: ParkState, textSize: Int) {
    val colors = GlanceTheme.colors
    val windows = summarizeWindowsState(snapshot.windowsState)
    val activeTag = resolveWidgetActiveThermalTag(snapshot)
    val secondText: String
    val secondColor: ColorProvider
    when {
        park.windowAlert -> {
            secondText = park.window
            secondColor = colors.error
        }
        windows.isVentOnly -> {
            secondText = park.window
            secondColor = colors.onSurface
        }
        activeTag != null -> {
            secondText = activeTag.first
            secondColor = if (activeTag.second) colors.tertiary else colors.onSurface
        }
        else -> {
            secondText = park.window
            secondColor = colors.onSurfaceVariant
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(dotColor(snapshot, park))
        Spacer(GlanceModifier.width(5.dp))
        Label(park.lock, textSize, color = if (park.lockAlert) colors.error else colors.onSurfaceVariant)
        Spacer(GlanceModifier.width(7.dp))
        Label(secondText, textSize, color = secondColor)
    }
}

@Composable
private fun tileColor(oled: Boolean): ColorProvider =
    if (oled) ColorProvider(R.color.widget_oled_tile) else GlanceTheme.colors.secondaryContainer

private fun GlanceModifier.tileBackground(color: ColorProvider): GlanceModifier =
    background(ImageProvider(R.drawable.rui_widget_tile_bg), colorFilter = ColorFilter.tint(color))

@Composable
internal fun Label(
    text: String,
    size: Int,
    modifier: GlanceModifier = GlanceModifier,
    weight: FontWeight = FontWeight.Normal,
    color: ColorProvider = GlanceTheme.colors.onSurfaceVariant,
    maxLines: Int = 1,
) {
    Text(text, modifier, style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight), maxLines = maxLines)
}

@Composable
private fun Range(snapshot: CachedWidgetSnapshot, size: Int) {
    val km = snapshot.primaryRangeKm?.toString() ?: "—"
    Row(GlanceModifier.semantics { contentDescription = "${snapshot.rangeLabel} $km 公里" }, verticalAlignment = Alignment.Bottom) {
        Label(km, size, weight = FontWeight.Bold, color = GlanceTheme.colors.onSurface)
        Label("km", if (size >= 25) 12 else 11, GlanceModifier.padding(start = 3.dp, bottom = (size / 8).dp))
    }
}

@Composable
internal fun Car(snapshot: CachedWidgetSnapshot, modifier: GlanceModifier) {
    val context = LocalContext.current
    val provider = if (snapshot.carModel.usesNativeDrawable(snapshot.carPaint)) {
        ImageProvider(snapshot.carModel.widgetDrawableRes(snapshot.carPaint))
    } else {
        RuiCarBitmapCache.loadWidgetAndroidBitmapSync(context, snapshot.carModel, snapshot.carPaint)
            ?.let { ImageProvider(it) }
            ?: ImageProvider(snapshot.carModel.widgetDrawableRes(snapshot.carPaint))
    }
    Image(
        provider = provider,
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

private fun slotIcon(slot: QuickControlSlot, snapshot: CachedWidgetSnapshot): Int = when (slot) {
    QuickControlSlot.LockToggle -> if (snapshot.doorLocked == true) R.drawable.ic_widget_unlock else R.drawable.ic_widget_lock
    QuickControlSlot.Climate -> R.drawable.ic_widget_climate
    QuickControlSlot.Windows -> R.drawable.ic_widget_window
    QuickControlSlot.WindowVent -> R.drawable.ic_widget_window_vent
    QuickControlSlot.Tailgate -> R.drawable.ic_widget_tailgate
    QuickControlSlot.FindCar -> R.drawable.ic_widget_find_car
    QuickControlSlot.EngineStart -> R.drawable.ic_widget_engine
    QuickControlSlot.Sentinel -> R.drawable.ic_widget_sentinel
    QuickControlSlot.FrontDefrost -> R.drawable.ic_widget_defrost
    QuickControlSlot.SteeringHeat -> R.drawable.ic_widget_steering
    QuickControlSlot.ChargeToggle -> R.drawable.ic_widget_charge
}

private fun slotShortLabel(slot: QuickControlSlot, snapshot: CachedWidgetSnapshot): String = when (slot) {
    QuickControlSlot.LockToggle -> if (snapshot.doorLocked == true) "解锁" else "锁车"
    QuickControlSlot.Climate -> "空调"
    QuickControlSlot.Windows -> "关窗"
    QuickControlSlot.WindowVent -> "透气"
    QuickControlSlot.Tailgate -> if (snapshot.doorsOpen["trunk"] == true) "关尾门" else "尾门"
    QuickControlSlot.FindCar -> "寻车"
    QuickControlSlot.EngineStart -> if (snapshot.engineRunning == true) "熄火" else "启动"
    QuickControlSlot.Sentinel -> "哨兵"
    QuickControlSlot.FrontDefrost -> "前除霜"
    QuickControlSlot.SteeringHeat -> "方向盘"
    QuickControlSlot.ChargeToggle -> "充电"
}

private fun isSlotActive(slot: QuickControlSlot, snapshot: CachedWidgetSnapshot): Boolean =
    when (slot) {
        QuickControlSlot.LockToggle -> snapshot.doorLocked == false
        QuickControlSlot.Climate -> snapshot.acOn == true
        QuickControlSlot.WindowVent -> summarizeWindowsState(snapshot.windowsState).isVentOnly
        QuickControlSlot.Tailgate -> snapshot.doorsOpen["trunk"] == true
        QuickControlSlot.EngineStart -> snapshot.engineRunning == true
        QuickControlSlot.Sentinel -> snapshot.sentinelMode == true
        QuickControlSlot.FrontDefrost -> snapshot.frontDefrostOn == true
        QuickControlSlot.SteeringHeat -> snapshot.steeringHeatOn == true
        QuickControlSlot.ChargeToggle -> snapshot.isCharging
        QuickControlSlot.Windows, QuickControlSlot.FindCar -> false
    }

/** 4×1 长条控车键：与 4×2 统一激活态视觉（开启态主色实心高对比、静置为浅瓷砖、执行中内联转圈）。 */
@Composable
private fun DockButton(
    snapshot: CachedWidgetSnapshot,
    slot: QuickControlSlot,
    modifier: GlanceModifier,
    interactive: Boolean,
    oled: Boolean,
    busy: Boolean = false,
) {
    val colors = GlanceTheme.colors
    val command = WidgetCommand.forSlot(slot, snapshot)
    val active = isSlotActive(slot, snapshot)
    val label = if (busy) "正在${command.label}" else command.label
    val background = if (active) colors.primary else tileColor(oled)
    val foreground = if (active) colors.onPrimary else colors.onSurface
    val tile = modifier.tileBackground(background).widgetCommand(command, snapshot, interactive)
    Box(tile.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (busy) {
            CircularProgressIndicator(GlanceModifier.size(18.dp), color = foreground)
        } else {
            Image(ImageProvider(slotIcon(slot, snapshot)), null, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(foreground))
        }
    }
}

/** 4×2 使用的圆角瓷砖控车键：静置为浅瓷砖，开启态为主色实心，执行中内联转圈。 */
@Composable
private fun TactileDockButton(
    snapshot: CachedWidgetSnapshot,
    slot: QuickControlSlot,
    modifier: GlanceModifier,
    interactive: Boolean,
    oled: Boolean,
    showLabel: Boolean,
    busy: Boolean = false,
) {
    val colors = GlanceTheme.colors
    val command = WidgetCommand.forSlot(slot, snapshot)
    val active = isSlotActive(slot, snapshot)
    val background = if (active) colors.primary else tileColor(oled)
    val foreground = if (active) colors.onPrimary else colors.onSurface
    val caption = if (active) colors.onPrimary else colors.onSurfaceVariant
    val tile = modifier.tileBackground(background).widgetCommand(command, snapshot, interactive)
    Column(
        tile.semantics { contentDescription = if (busy) "正在${command.label}" else command.label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (busy) {
            CircularProgressIndicator(GlanceModifier.size(if (showLabel) 18.dp else 20.dp), color = foreground)
        } else {
            Image(
                ImageProvider(slotIcon(slot, snapshot)), null,
                GlanceModifier.size(if (showLabel) 18.dp else 22.dp),
                colorFilter = ColorFilter.tint(foreground),
            )
        }
        if (showLabel) {
            Spacer(GlanceModifier.height(2.dp))
            Label(slotShortLabel(slot, snapshot), 10, weight = FontWeight.Medium, color = caption)
        }
    }
}

internal fun GlanceModifier.widgetCommand(command: WidgetCommand, snapshot: CachedWidgetSnapshot, interactive: Boolean): GlanceModifier {
    if (!interactive) return this
    val params = actionParametersOf(CommandKey to command.name, VehicleKey to snapshot.vehicleKey, DemoKey to snapshot.isDemo)
    return clickable(actionRunCallback<RuiWidgetControlAction>(params), R.drawable.rui_widget_press)
}

internal val CommandKey = ActionParameters.Key<String>("command")
internal val VehicleKey = ActionParameters.Key<String>("vehicle_key")
internal val DemoKey = ActionParameters.Key<Boolean>("demo")

internal val CachedWidgetSnapshot.lockLabel get() = when (doorLocked) {
    true -> "已锁车"
    false -> "车门未锁"
    null -> "锁态未知"
}
internal val CachedWidgetSnapshot.rangeLabel get() = when (powertrain) {
    PowertrainType.PHEV -> "综合续航"
    PowertrainType.BEV -> "纯电续航"
    PowertrainType.ICE -> "燃油续航"
}
internal val CachedWidgetSnapshot.shortStatus: String get() {
    val windows = summarizeWindowsState(windowsState)
    return when {
        doorLocked == false -> lockLabel
        windows.openCount > 0 || windows.isVentOnly -> windows.label
        else -> lockLabel
    }
}
internal val CachedWidgetSnapshot.detail get() = if (powertrain != PowertrainType.ICE && isCharging) {
    val power = chargingPowerKw?.takeIf { it.isFinite() && it > 0 }?.let { String.format(Locale.ROOT, "充电 %.1f kW", it) } ?: "充电中"
    listOfNotNull(power, remainingChargeMin?.takeIf { it > 0 }?.let { "剩 $it 分钟" }).joinToString("　")
} else if (powertrain == PowertrainType.PHEV) {
    listOfNotNull(
        evRangeKm?.let { "纯电 $it km" },
        fuelRangeKm?.let { "燃油 $it km" } ?: fuelPercent?.let { "油量 $it%" },
    ).joinToString("　")
} else if (acOn == true) "空调已开" else ""

internal val CachedWidgetSnapshot.updatedAt: String get() {
    if (fetchedAtMs <= 0) return "未同步"
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochMilli(fetchedAtMs).atZone(zone)
    val format = if (time.toLocalDate() == java.time.LocalDate.now(zone)) updateTime else updateDate
    return if (isDemo) "演示 · ${time.format(format)}" else "${time.format(format)} 同步"
}

/** 顶栏右侧的短时间戳，不带「同步」字样，留给刷新图标。 */
internal val CachedWidgetSnapshot.compactUpdatedAt: String get() {
    if (fetchedAtMs <= 0) return "未同步"
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochMilli(fetchedAtMs).atZone(zone)
    val format = if (time.toLocalDate() == java.time.LocalDate.now(zone)) updateTime else updateDate
    return if (isDemo) "演示 ${time.format(updateTime)}" else time.format(format)
}

object RuiCarWidgetUpdater {
    internal val allReceiverClasses: List<Class<out RuiCarWidgetReceiver>> = listOf(
        RuiCarWidgetReceiver::class.java,
        RuiStripCarWidgetReceiver::class.java,
        RuiCompactCarWidgetReceiver::class.java,
    )

    /** 桌面（含负一屏）上是否至少放置了一个瑞行小组件。 */
    fun hasAnyActiveWidgets(context: Context): Boolean {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        return allReceiverClasses.any { manager.getAppWidgetIds(ComponentName(app, it)).isNotEmpty() }
    }

    /**
     * 极速优先刷新被点中的单块小组件（< 50ms 显示反馈），其余桌面组件异步并发更新，
     * 避免桌面上放置多块小组件时串行 RemoteViews IPC 造成点击卡顿感。
     */
    suspend fun requestUpdatePriorityFast(context: Context, priorityGlanceId: GlanceId?) {
        val app = context.applicationContext
        if (priorityGlanceId == null) {
            requestUpdate(app)
            return
        }
        try {
            val widget = RuiCarWidget()
            widget.update(app, priorityGlanceId)
            RuiXingApp.from(app).appScope.launch {
                runCatching {
                    val allIds = GlanceAppWidgetManager(app).getGlanceIds(RuiCarWidget::class.java)
                    val others = allIds.filter { it != priorityGlanceId }
                    if (others.isNotEmpty()) {
                        coroutineScope {
                            others.map { otherId ->
                                async { runCatching { widget.update(app, otherId) } }
                            }.awaitAll()
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RuiWidget", "桌面极速更新失败（${e.javaClass.simpleName}）")
        }
    }

    suspend fun requestUpdate(context: Context, priorityGlanceId: GlanceId? = null) {
        val app = context.applicationContext
        try {
            val widget = RuiCarWidget()
            val allIds = GlanceAppWidgetManager(app).getGlanceIds(RuiCarWidget::class.java)
            if (allIds.isEmpty()) return
            if (priorityGlanceId != null) {
                widget.update(app, priorityGlanceId)
                val others = allIds.filter { it != priorityGlanceId }
                if (others.isNotEmpty()) {
                    coroutineScope {
                        others.map { otherId ->
                            async { runCatching { widget.update(app, otherId) } }
                        }.awaitAll()
                    }
                }
            } else {
                coroutineScope {
                    allIds.map { id ->
                        async { runCatching { widget.update(app, id) } }
                    }.awaitAll()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RuiWidget", "桌面更新失败（${e.javaClass.simpleName}）")
            runCatching {
                RuiXingApp.from(app).diagnosticLogger.error(
                    "WIDGET",
                    "requestUpdate failed priority=${priorityGlanceId != null}",
                    e,
                )
            }
        }
    }
}
