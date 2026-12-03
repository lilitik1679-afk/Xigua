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
import androidx.glance.appwidget.updateAll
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
import com.example.ruichekong.data.RuiPreferencesStore
import com.example.ruichekong.data.WidgetContentState
import com.example.ruichekong.data.effectiveWidgetSlots
import com.example.ruichekong.data.resolveDashboardMetrics
import com.example.ruichekong.data.summarizeDoorsState
import com.example.ruichekong.data.summarizeWindowsState
import com.example.ruichekong.ui.components.RuiCarBitmapCache
import com.example.ruichekong.ui.components.widgetDrawableRes
import com.example.ruichekong.ui.theme.RuiDarkColorScheme
import com.example.ruichekong.ui.theme.RuiLightColorScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val widgetColors = ColorProviders(light = RuiLightColorScheme, dark = RuiDarkColorScheme)
private val updateTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val updateDate = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.ROOT)

class RuiCarWidget : GlanceAppWidget() {
    // 精简为 10 个真正存在布局差异的响应式尺寸断点，降低每次刷新 RemoteViews 合成与 IPC 耗时
    override val sizeMode = if (Build.VERSION.SDK_INT < 31) SizeMode.Exact else SizeMode.Responsive(
        setOf(
            DpSize(110.dp, 48.dp), DpSize(128.dp, 124.dp), DpSize(164.dp, 160.dp),
            DpSize(248.dp, 56.dp), DpSize(296.dp, 58.dp), DpSize(360.dp, 58.dp),
            DpSize(248.dp, 124.dp), DpSize(264.dp, 152.dp), DpSize(320.dp, 164.dp), DpSize(360.dp, 168.dp),
        ),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId): Unit = coroutineScope {
        // 一个桌面实例的各个尺寸共享一次快照解码，Glance 会话结束时一同取消。
        val content = RuiPreferencesStore(context).widgetContent.stateIn(this)
        val defaultSize = if (Build.VERSION.SDK_INT < 31) {
            val widgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
            val density = context.resources.displayMetrics.density
            AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId)?.let {
                DpSize((it.minWidth / density).dp, (it.minHeight / density).dp)
            }
        } else null
        provideContent {
            val state by content.collectAsState()
            val notice = currentWidgetNotice(state.snapshot)
            // 旧桌面首次绑定可能没有尺寸；此时使用所选入口的默认大小，直到桌面上报实际边界。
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
            size.height < 96.dp -> Strip(snapshot, slots.take(if (size.width < 292.dp || largeText) 2 else 3), card, notice, interactive, busySlotId)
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
// 4×1 快捷条（保持原设计）
// ---------------------------------------------------------------------------------------------

@Composable
private fun Strip(
    snapshot: CachedWidgetSnapshot,
    slots: List<QuickControlSlot>,
    card: GlanceModifier,
    notice: String,
    interactive: Boolean,
    busySlotId: String,
) {
    val width = LocalSize.current.width
    val wideStrip = width >= 336.dp
    val carWidth = if (wideStrip) 80.dp else 58.dp
    val carHeight = if (wideStrip) 42.dp else 38.dp
    Row(card.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Range(snapshot, if (wideStrip) 22 else 20)
            Label(
                text = notice.ifEmpty { snapshot.shortStatus },
                size = 11,
                color = if (notice.isNotEmpty()) GlanceTheme.colors.onSurface else GlanceTheme.colors.onSurfaceVariant,
            )
        }
        Spacer(GlanceModifier.width(4.dp))
        // 4×1 固定给实车图预留独立槽位，无论是否显示控车提示或长文本状态都绝不消失或被挤压为 0
        Box(GlanceModifier.width(carWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Car(snapshot, GlanceModifier.width(carWidth).height(carHeight))
        }
        if (slots.isNotEmpty()) {
            Spacer(GlanceModifier.width(2.dp))
            Spacer(GlanceModifier.width(1.dp).height(22.dp).background(GlanceTheme.colors.surfaceVariant))
        }
        slots.forEach { slot ->
            DockButton(snapshot, slot, GlanceModifier.size(48.dp), interactive, busy = busySlotId == slot.id)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 2×2 实车卡：留白、整车、一行停车状态
// ---------------------------------------------------------------------------------------------

@Composable
private fun Compact(snapshot: CachedWidgetSnapshot, card: GlanceModifier, notice: String, largeText: Boolean) {
    val colors = GlanceTheme.colors
    val size = LocalSize.current
    val narrow = size.width < 145.dp || largeText
    val park = parkState(snapshot)
    val windows = summarizeWindowsState(snapshot.windowsState)
    val statusText: String
    val statusColor: ColorProvider
    when {
        notice.isNotEmpty() -> { statusText = notice; statusColor = colors.onSurface }
        park.lockAlert -> { statusText = park.lock; statusColor = colors.error }
        park.windowAlert -> { statusText = park.window; statusColor = colors.error }
        windows.isVentOnly -> { statusText = "车窗通风中"; statusColor = colors.onSurfaceVariant }
        snapshot.powertrain != PowertrainType.ICE && snapshot.isCharging -> { statusText = "${park.lock} · 充电中"; statusColor = colors.tertiary }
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(dotColor(snapshot, park))
        Spacer(GlanceModifier.width(5.dp))
        Label(park.lock, textSize, color = if (park.lockAlert) colors.error else colors.onSurfaceVariant)
        Spacer(GlanceModifier.width(8.dp))
        Label(park.window, textSize, color = if (park.windowAlert) colors.error else colors.onSurfaceVariant)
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

/** 4×1 长条沿用的圆形图标键。 */
@Composable
private fun DockButton(
    snapshot: CachedWidgetSnapshot,
    slot: QuickControlSlot,
    modifier: GlanceModifier,
    interactive: Boolean,
    busy: Boolean = false,
) {
    val colors = GlanceTheme.colors
    val command = WidgetCommand.forSlot(slot, snapshot)
    val active = isSlotActive(slot, snapshot)
    val label = if (busy) "正在${command.label}" else command.label
    val foreground = if (active) colors.onPrimaryContainer else colors.onSurface
    val tile = modifier.widgetCommand(command, snapshot, interactive)
    Box(tile.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (active) Spacer(GlanceModifier.size(34.dp).background(ImageProvider(R.drawable.rui_widget_btn_circle), colorFilter = ColorFilter.tint(colors.primaryContainer)))
        if (busy) {
            CircularProgressIndicator(GlanceModifier.size(20.dp), color = foreground)
        } else {
            Image(ImageProvider(slotIcon(slot, snapshot)), null, GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(foreground))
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

    suspend fun requestUpdate(context: Context, priorityGlanceId: GlanceId? = null) {
        val app = context.applicationContext
        try {
            val widget = RuiCarWidget()
            if (priorityGlanceId != null) {
                widget.update(app, priorityGlanceId)
                val allIds = GlanceAppWidgetManager(app).getGlanceIds(RuiCarWidget::class.java)
                for (otherId in allIds) {
                    if (otherId != priorityGlanceId) widget.update(app, otherId)
                }
            } else {
                widget.updateAll(app)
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
