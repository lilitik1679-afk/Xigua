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
import androidx.compose.ui.graphics.Color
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
import com.example.ruichekong.data.WidgetSurfaceStyle
import com.example.ruichekong.data.WidgetTextTone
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

private data class WidgetVisualPalette(
    val surfaceStyle: WidgetSurfaceStyle,
    val opacityPercent: Int,
    val darkInk: Boolean,
    val oled: Boolean,
    val onSurface: ColorProvider,
    val onSurfaceVariant: ColorProvider,
    val tertiary: ColorProvider,
    val error: ColorProvider,
    val activeTileBg: ColorProvider,
    val activeTileFg: ColorProvider,
    val barFill: Color,
    val barTrack: Color,
    val barCharging: Color,
)

@Composable
private fun resolveWidgetVisualPalette(
    surfaceStyle: WidgetSurfaceStyle,
    opacityPercent: Int,
    textTone: WidgetTextTone,
    night: Boolean,
    oled: Boolean,
): WidgetVisualPalette {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val safeOpacity = RuiWidgetVisualMath.clampOpacityPercent(opacityPercent)
    val darkInk = RuiWidgetVisualMath.useDarkInkText(textTone, night)
    val usesCustomSurface = RuiWidgetVisualMath.usesCustomSurfaceBitmap(surfaceStyle, safeOpacity)
    val useThemeNative = textTone == WidgetTextTone.Auto && !usesCustomSurface

    if (useThemeNative) {
        val baseInk = colors.onSurface.getColor(context)
        val chargingColor = colors.tertiary.getColor(context)
        return WidgetVisualPalette(
            surfaceStyle = surfaceStyle,
            opacityPercent = safeOpacity,
            darkInk = darkInk,
            oled = oled,
            onSurface = colors.onSurface,
            onSurfaceVariant = colors.onSurfaceVariant,
            tertiary = colors.tertiary,
            error = colors.error,
            activeTileBg = colors.primary,
            activeTileFg = colors.onPrimary,
            barFill = baseInk.copy(alpha = 0.86f),
            barTrack = baseInk.copy(alpha = if (darkInk) 0.13f else 0.18f),
            barCharging = chargingColor,
        )
    }

    val secAlpha = RuiWidgetVisualMath.secondaryTextAlpha(surfaceStyle, safeOpacity)
    val primaryInk = if (darkInk) Color(0xFF12151A) else Color(0xFFF6F8FC)
    val secondaryInk = if (darkInk) Color(0xFF282F39).copy(alpha = secAlpha) else Color(0xFFE2E8F2).copy(alpha = secAlpha)
    val greenInk = if (darkInk) Color(0xFF15803D) else Color(0xFF4ADE80)
    val alertInk = if (darkInk) Color(0xFFDC2626) else Color(0xFFFF6B6B)
    val glassLike = surfaceStyle != WidgetSurfaceStyle.Showroom
    val activeBg = when {
        glassLike && darkInk -> ColorProvider(Color(0xFF15181F))
        glassLike -> ColorProvider(Color(0xFFF3F6FA))
        else -> colors.primary
    }
    val activeFg = when {
        glassLike && darkInk -> ColorProvider(Color(0xFFFFFFFF))
        glassLike -> ColorProvider(Color(0xFF12151A))
        else -> colors.onPrimary
    }

    return WidgetVisualPalette(
        surfaceStyle = surfaceStyle,
        opacityPercent = safeOpacity,
        darkInk = darkInk,
        oled = oled,
        onSurface = ColorProvider(primaryInk),
        onSurfaceVariant = ColorProvider(secondaryInk),
        tertiary = ColorProvider(greenInk),
        error = ColorProvider(alertInk),
        activeTileBg = activeBg,
        activeTileFg = activeFg,
        barFill = primaryInk.copy(alpha = 0.86f),
        barTrack = primaryInk.copy(alpha = if (darkInk) 0.16f else 0.22f),
        barCharging = greenInk,
    )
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
        val surfaceStyle = state.settings.widgetSurfaceStyle
        val opacityPercent = RuiWidgetVisualMath.clampOpacityPercent(state.settings.widgetOpacityPercent)
        val palette = resolveWidgetVisualPalette(
            surfaceStyle = surfaceStyle,
            opacityPercent = opacityPercent,
            textTone = state.settings.widgetTextTone,
            night = night,
            oled = oled,
        )
        val cardCornerDp = if (strip) 24f else 26f
        val base = GlanceModifier.fillMaxSize().appWidgetBackground()
        val usesCustomSurface = RuiWidgetVisualMath.usesCustomSurfaceBitmap(surfaceStyle, opacityPercent)
        val root = when {
            usesCustomSurface -> {
                val dynamicBase = if (dynamic) GlanceTheme.colors.widgetBackground.getColor(context) else null
                val surfaceBitmap = RuiWidgetSurfaceRenderer.renderCardSurface(
                    widthDp = size.width.value,
                    heightDp = size.height.value,
                    cornerDp = cardCornerDp,
                    style = surfaceStyle,
                    opacityPercent = opacityPercent,
                    night = night,
                    oled = oled,
                    dynamicBaseColor = dynamicBase,
                )
                base.background(ImageProvider(surfaceBitmap), contentScale = ContentScale.FillBounds)
            }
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
                ImageProvider(R.drawable.rui_widget_dynamic_bg),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.widgetBackground),
            )
            else -> base.background(ImageProvider(R.drawable.rui_widget_showroom_bg))
        }.cornerRadius(cardCornerDp.dp)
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
            size.width < 220.dp && size.height < 96.dp -> {
                val hasEnergy = hasWidgetEnergyValues(snapshot)
                Column(
                    card.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Range(snapshot, 17, palette)
                    if (hasEnergy && notice.isEmpty()) {
                        Spacer(GlanceModifier.height(2.dp))
                        MiniEnergyStrip(snapshot, palette)
                    }
                    Spacer(GlanceModifier.height(1.dp))
                    Label(notice.ifEmpty { snapshot.shortStatus }, 10, color = palette.onSurfaceVariant)
                }
            }
            size.height < 96.dp -> Strip(
                snapshot = snapshot,
                slots = slots.take(resolveStripSlotLimit(size.width.value, largeText)),
                card = card,
                notice = notice,
                interactive = interactive,
                palette = palette,
                busySlotId = busySlotId,
            )
            size.width < 220.dp -> Compact(snapshot, card, notice, largeText, palette)
            else -> Dashboard(
                snapshot = snapshot,
                slots = slots.take(4),
                card = card,
                notice = notice,
                interactive = interactive,
                palette = palette,
                busySlotId = busySlotId,
                fontScale = context.resources.configuration.fontScale,
            )
        }
    }
    if (dynamic) GlanceTheme(content = content) else GlanceTheme(colors = widgetColors, content = content)
}

// ---------------------------------------------------------------------------------------------
// 4×1 快捷条（最多 3 键，左续航状态、中间整车全高居中、右侧圆润控车键，支持展厅/液态玻璃/自定义透明材质）
// ---------------------------------------------------------------------------------------------

@Composable
private fun Strip(
    snapshot: CachedWidgetSnapshot,
    slots: List<QuickControlSlot>,
    card: GlanceModifier,
    notice: String,
    interactive: Boolean,
    palette: WidgetVisualPalette,
    busySlotId: String,
) {
    val width = LocalSize.current.width
    val wideStrip = width >= 320.dp
    val compactStatus = slots.size >= 3 && width < 360.dp
    val park = parkState(snapshot)
    val windows = summarizeWindowsState(snapshot.windowsState)
    val activeTag = resolveWidgetActiveThermalTag(snapshot)
    val statusText: String
    val statusColor: ColorProvider
    val statusWeight: FontWeight
    when {
        notice.isNotEmpty() -> { statusText = notice; statusColor = palette.onSurface; statusWeight = FontWeight.Medium }
        park.lockAlert -> { statusText = park.lock; statusColor = palette.error; statusWeight = FontWeight.Medium }
        park.windowAlert -> { statusText = park.window; statusColor = palette.error; statusWeight = FontWeight.Medium }
        windows.isVentOnly -> {
            statusText = if (compactStatus) "车窗通风" else "${park.lock} · ${park.window}"
            statusColor = palette.onSurface
            statusWeight = FontWeight.Medium
        }
        activeTag != null -> {
            statusText = if (compactStatus) activeTag.first else "${park.lock} · ${activeTag.first}"
            statusColor = if (activeTag.second) palette.tertiary else palette.onSurface
            statusWeight = FontWeight.Medium
        }
        else -> {
            statusText = if (compactStatus) park.lock else "${park.lock} · ${park.window}"
            statusColor = palette.onSurfaceVariant
            statusWeight = FontWeight.Normal
        }
    }
    val btnWidth = 42.dp
    val btnHeight = 42.dp
    val btnGap = if (wideStrip) 6.dp else 5.dp

    Row(
        card.padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalAlignment = Alignment.CenterVertically) {
            Range(snapshot, if (wideStrip) 22 else 20, palette)
            Spacer(GlanceModifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(dotColor(snapshot, park, palette))
                Spacer(GlanceModifier.width(5.dp))
                Label(text = statusText, size = 11, weight = statusWeight, color = statusColor)
            }
        }
        Box(
            GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .padding(
                    start = if (wideStrip) 8.dp else 6.dp,
                    end = if (slots.isNotEmpty()) (if (wideStrip) 8.dp else 6.dp) else 2.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
            contentAlignment = if (slots.isNotEmpty()) Alignment.Center else Alignment.CenterEnd,
        ) {
            Car(snapshot, GlanceModifier.fillMaxSize())
        }
        if (slots.isNotEmpty()) {
            slots.forEachIndexed { index, slot ->
                if (index > 0) Spacer(GlanceModifier.width(btnGap))
                DockButton(
                    snapshot = snapshot,
                    slot = slot,
                    modifier = GlanceModifier.width(btnWidth).height(btnHeight),
                    interactive = interactive,
                    palette = palette,
                    busy = busySlotId == slot.id,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 2×2 实车卡：留白、整车、续航与停车状态同基线、底部融合主 App 同源胶囊油/电量刻度条
// ---------------------------------------------------------------------------------------------

@Composable
private fun Compact(
    snapshot: CachedWidgetSnapshot,
    card: GlanceModifier,
    notice: String,
    largeText: Boolean,
    palette: WidgetVisualPalette,
) {
    val size = LocalSize.current
    val narrow = size.width < 145.dp || largeText
    val park = parkState(snapshot)
    val windows = summarizeWindowsState(snapshot.windowsState)
    val activeTag = resolveWidgetActiveThermalTag(snapshot)
    val hasEnergy = hasWidgetEnergyValues(snapshot)
    val statusText: String
    val statusColor: ColorProvider
    val statusWeight: FontWeight
    when {
        notice.isNotEmpty() -> { statusText = notice; statusColor = palette.onSurface; statusWeight = FontWeight.Medium }
        park.lockAlert -> { statusText = park.lock; statusColor = palette.error; statusWeight = FontWeight.Medium }
        park.windowAlert -> { statusText = park.window; statusColor = palette.error; statusWeight = FontWeight.Medium }
        windows.isVentOnly -> { statusText = "车窗通风"; statusColor = palette.onSurface; statusWeight = FontWeight.Medium }
        activeTag != null -> {
            statusText = activeTag.first
            statusColor = if (activeTag.second) palette.tertiary else palette.onSurface
            statusWeight = FontWeight.Medium
        }
        else -> {
            statusText = park.lock
            statusColor = palette.onSurfaceVariant
            statusWeight = FontWeight.Normal
        }
    }
    Column(
        card.padding(
            horizontal = if (narrow) 12.dp else 14.dp,
            vertical = if (narrow) 10.dp else 12.dp,
        ),
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(snapshot.vehicleName, 13, GlanceModifier.defaultWeight(), FontWeight.Medium, palette.onSurface)
            Spacer(GlanceModifier.width(6.dp))
            StatusDot(dotColor(snapshot, park, palette))
        }
        Box(
            GlanceModifier
                .fillMaxWidth()
                .defaultWeight()
                .padding(horizontal = 2.dp, vertical = if (narrow) 3.dp else 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Car(snapshot, GlanceModifier.fillMaxSize())
        }
        if (notice.isNotEmpty()) {
            Range(snapshot, if (narrow) 21 else 23, palette)
            Spacer(GlanceModifier.height(2.dp))
            Label(
                text = statusText,
                size = if (narrow) 10 else 11,
                weight = statusWeight,
                color = statusColor,
                maxLines = 2,
            )
        } else {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Range(snapshot, if (narrow) 20 else 23, palette)
                Spacer(GlanceModifier.defaultWeight())
                Label(
                    text = statusText,
                    size = if (narrow) 10 else 11,
                    modifier = GlanceModifier.padding(bottom = 2.dp),
                    weight = statusWeight,
                    color = statusColor,
                )
            }
            if (hasEnergy) {
                Spacer(GlanceModifier.height(if (narrow) 3.dp else 4.dp))
                CompactEnergyGaugeRow(snapshot, narrow, palette)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 4×2 主控卡：右上彻底留白、左车名/续航/展厅微仪表油电条/停车状态、右整车全高陈列、底栏圆润控车坞
// ---------------------------------------------------------------------------------------------

@Composable
private fun Dashboard(
    snapshot: CachedWidgetSnapshot,
    slots: List<QuickControlSlot>,
    card: GlanceModifier,
    notice: String,
    interactive: Boolean,
    palette: WidgetVisualPalette,
    busySlotId: String,
    fontScale: Float = 1f,
) {
    val size = LocalSize.current
    val m = resolveDashboardMetrics(size.width.value, size.height.value, fontScale)
    val park = parkState(snapshot)
    val hasEnergy = hasWidgetEnergyValues(snapshot)
    val compactGauge = size.width < 300.dp || fontScale >= 1.2f
    val tileCornerDp = (m.dockHeightDp / 2).coerceAtMost(20)
    val bottom = if (slots.isNotEmpty()) m.bottomWithDockDp.dp else m.bottomNoDockDp.dp
    Column(card.padding(start = m.insetDp.dp, end = m.insetDp.dp, top = m.topDp.dp, bottom = bottom)) {
        Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Column(verticalAlignment = Alignment.CenterVertically) {
                Label(
                    text = notice.ifEmpty { snapshot.vehicleName },
                    size = m.nameSp,
                    weight = FontWeight.Medium,
                    color = palette.onSurface,
                    maxLines = 1,
                )
                if (m.nameRangeGapDp > 0) Spacer(GlanceModifier.height(m.nameRangeGapDp.dp))
                Range(snapshot, m.rangeSp, palette)
                if (hasEnergy) {
                    if (m.rangeEnergyGapDp > 0) Spacer(GlanceModifier.height(m.rangeEnergyGapDp.dp))
                    DashboardEnergyGaugeRow(
                        snapshot = snapshot,
                        textSize = m.energySp,
                        compact = compactGauge,
                        palette = palette,
                    )
                }
                if (m.energyParkGapDp > 0) Spacer(GlanceModifier.height(m.energyParkGapDp.dp))
                ParkLine(snapshot, park, m.parkSp, palette)
            }
            Spacer(GlanceModifier.width(8.dp))
            Box(
                GlanceModifier.defaultWeight().fillMaxHeight().padding(start = 2.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Car(snapshot, GlanceModifier.fillMaxSize())
            }
        }
        if (slots.isNotEmpty()) {
            Spacer(GlanceModifier.height(m.dockGapDp.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                slots.forEachIndexed { index, slot ->
                    if (index > 0) Spacer(GlanceModifier.width(8.dp))
                    TactileDockButton(
                        snapshot = snapshot,
                        slot = slot,
                        modifier = GlanceModifier.defaultWeight().height(m.dockHeightDp.dp),
                        cornerDp = tileCornerDp,
                        interactive = interactive,
                        palette = palette,
                        showLabel = false,
                        busy = busySlotId == slot.id,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 展厅同源油量/电量微仪表构件（与主 App EnergyLevelBar 保持一致的胶囊刻度视觉语言）
// ---------------------------------------------------------------------------------------------

private fun hasWidgetEnergyValues(snapshot: CachedWidgetSnapshot): Boolean {
    val soc = snapshot.socPercent?.takeIf { it in 0..100 }
    val fuel = snapshot.fuelPercent?.takeIf { it in 0..100 }
    return when (snapshot.powertrain) {
        PowertrainType.ICE -> fuel != null
        PowertrainType.BEV -> soc != null
        PowertrainType.PHEV -> soc != null || fuel != null
    }
}

@Composable
private fun EnergyCapsuleBar(
    percent: Int,
    charging: Boolean,
    palette: WidgetVisualPalette,
    modifier: GlanceModifier,
    widthPx: Int = 128,
) {
    val barHeightPx = if (charging) 14 else 10
    val bitmap = RuiWidgetSurfaceRenderer.renderEnergyBar(
        percent = percent,
        fillColor = if (charging) palette.barCharging else palette.barFill,
        trackColor = palette.barTrack,
        charging = charging,
        widthPx = widthPx,
        heightPx = barHeightPx,
    )
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = null,
        modifier = modifier.height(if (charging) 5.5.dp else 4.dp),
        contentScale = ContentScale.FillBounds,
    )
}

@Composable
private fun DashboardEnergyGaugeRow(
    snapshot: CachedWidgetSnapshot,
    textSize: Int,
    compact: Boolean,
    palette: WidgetVisualPalette,
) {
    val soc = snapshot.socPercent?.takeIf { it in 0..100 }
    val fuel = snapshot.fuelPercent?.takeIf { it in 0..100 }
    val isCharging = snapshot.powertrain != PowertrainType.ICE && snapshot.isCharging
    val evTextColor = if (isCharging) palette.tertiary else palette.onSurfaceVariant

    when {
        snapshot.powertrain == PowertrainType.PHEV && soc != null && fuel != null -> {
            val barWidth = if (compact) 20.dp else 28.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("电 $soc%", textSize, weight = FontWeight.Medium, color = evTextColor)
                Spacer(GlanceModifier.width(4.dp))
                EnergyCapsuleBar(
                    percent = soc,
                    charging = isCharging,
                    palette = palette,
                    modifier = GlanceModifier.width(barWidth),
                    widthPx = 96,
                )
                Spacer(GlanceModifier.width(if (compact) 6.dp else 8.dp))
                Label("油 $fuel%", textSize, weight = FontWeight.Medium, color = palette.onSurfaceVariant)
                Spacer(GlanceModifier.width(4.dp))
                EnergyCapsuleBar(
                    percent = fuel,
                    charging = false,
                    palette = palette,
                    modifier = GlanceModifier.width(barWidth),
                    widthPx = 96,
                )
            }
        }
        snapshot.powertrain != PowertrainType.ICE && soc != null -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("电量 $soc%", textSize, weight = FontWeight.Medium, color = evTextColor)
                Spacer(GlanceModifier.width(6.dp))
                EnergyCapsuleBar(
                    percent = soc,
                    charging = isCharging,
                    palette = palette,
                    modifier = GlanceModifier.width(if (compact) 44.dp else 58.dp),
                    widthPx = 144,
                )
            }
        }
        fuel != null -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("油量 $fuel%", textSize, weight = FontWeight.Medium, color = palette.onSurfaceVariant)
                Spacer(GlanceModifier.width(6.dp))
                EnergyCapsuleBar(
                    percent = fuel,
                    charging = false,
                    palette = palette,
                    modifier = GlanceModifier.width(if (compact) 44.dp else 58.dp),
                    widthPx = 144,
                )
            }
        }
    }
}

@Composable
private fun CompactEnergyGaugeRow(
    snapshot: CachedWidgetSnapshot,
    narrow: Boolean,
    palette: WidgetVisualPalette,
) {
    val soc = snapshot.socPercent?.takeIf { it in 0..100 }
    val fuel = snapshot.fuelPercent?.takeIf { it in 0..100 }
    val isCharging = snapshot.powertrain != PowertrainType.ICE && snapshot.isCharging
    val evTextColor = if (isCharging) palette.tertiary else palette.onSurfaceVariant
    val fontSize = if (narrow) 10 else 10

    when {
        snapshot.powertrain == PowertrainType.PHEV && soc != null && fuel != null -> {
            if (narrow) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label("电 $soc%", fontSize, weight = FontWeight.Medium, color = evTextColor)
                    Spacer(GlanceModifier.width(4.dp))
                    EnergyCapsuleBar(soc, isCharging, palette, GlanceModifier.defaultWeight(), widthPx = 72)
                    Spacer(GlanceModifier.width(6.dp))
                    Label("油 $fuel%", fontSize, weight = FontWeight.Medium, color = palette.onSurfaceVariant)
                    Spacer(GlanceModifier.width(4.dp))
                    EnergyCapsuleBar(fuel, false, palette, GlanceModifier.defaultWeight(), widthPx = 72)
                }
            } else {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                        Label("电 $soc%", fontSize, weight = FontWeight.Medium, color = evTextColor)
                        Spacer(GlanceModifier.width(4.dp))
                        EnergyCapsuleBar(soc, isCharging, palette, GlanceModifier.defaultWeight(), widthPx = 88)
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    Row(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                        Label("油 $fuel%", fontSize, weight = FontWeight.Medium, color = palette.onSurfaceVariant)
                        Spacer(GlanceModifier.width(4.dp))
                        EnergyCapsuleBar(fuel, false, palette, GlanceModifier.defaultWeight(), widthPx = 88)
                    }
                }
            }
        }
        snapshot.powertrain != PowertrainType.ICE && soc != null -> {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EnergyCapsuleBar(soc, isCharging, palette, GlanceModifier.defaultWeight(), widthPx = 144)
                Spacer(GlanceModifier.width(7.dp))
                Label("电量 $soc%", fontSize, weight = FontWeight.Medium, color = evTextColor)
            }
        }
        fuel != null -> {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EnergyCapsuleBar(fuel, false, palette, GlanceModifier.defaultWeight(), widthPx = 144)
                Spacer(GlanceModifier.width(7.dp))
                Label("油量 $fuel%", fontSize, weight = FontWeight.Medium, color = palette.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MiniEnergyStrip(
    snapshot: CachedWidgetSnapshot,
    palette: WidgetVisualPalette,
) {
    val soc = snapshot.socPercent?.takeIf { it in 0..100 }
    val fuel = snapshot.fuelPercent?.takeIf { it in 0..100 }
    val isCharging = snapshot.powertrain != PowertrainType.ICE && snapshot.isCharging
    val evTextColor = if (isCharging) palette.tertiary else palette.onSurfaceVariant
    when {
        snapshot.powertrain == PowertrainType.PHEV && soc != null && fuel != null -> {
            Label("电 $soc% · 油 $fuel%", 10, weight = FontWeight.Medium, color = evTextColor)
        }
        snapshot.powertrain != PowertrainType.ICE && soc != null -> {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EnergyCapsuleBar(soc, isCharging, palette, GlanceModifier.defaultWeight(), widthPx = 96)
                Spacer(GlanceModifier.width(5.dp))
                Label("电 $soc%", 10, weight = FontWeight.Medium, color = evTextColor)
            }
        }
        fuel != null -> {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EnergyCapsuleBar(fuel, false, palette, GlanceModifier.defaultWeight(), widthPx = 96)
                Spacer(GlanceModifier.width(5.dp))
                Label("油 $fuel%", 10, weight = FontWeight.Medium, color = palette.onSurfaceVariant)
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
private fun dotColor(snapshot: CachedWidgetSnapshot, park: ParkState, palette: WidgetVisualPalette): ColorProvider =
    when {
        park.alert -> palette.error
        snapshot.powertrain != PowertrainType.ICE && snapshot.isCharging -> palette.tertiary
        else -> palette.onSurfaceVariant
    }

@Composable
private fun StatusDot(color: ColorProvider) {
    Spacer(
        GlanceModifier.size(5.5.dp)
            .background(ImageProvider(R.drawable.rui_widget_btn_circle), colorFilter = ColorFilter.tint(color)),
    )
}

@Composable
private fun ParkLine(
    snapshot: CachedWidgetSnapshot,
    park: ParkState,
    textSize: Int,
    palette: WidgetVisualPalette,
) {
    val windows = summarizeWindowsState(snapshot.windowsState)
    val activeTag = resolveWidgetActiveThermalTag(snapshot)
    val secondText: String
    val secondColor: ColorProvider
    val secondWeight: FontWeight
    when {
        park.windowAlert -> {
            secondText = park.window
            secondColor = palette.error
            secondWeight = FontWeight.Medium
        }
        windows.isVentOnly -> {
            secondText = park.window
            secondColor = palette.onSurface
            secondWeight = FontWeight.Medium
        }
        activeTag != null -> {
            secondText = activeTag.first
            secondColor = if (activeTag.second) palette.tertiary else palette.onSurface
            secondWeight = FontWeight.Medium
        }
        else -> {
            secondText = park.window
            secondColor = palette.onSurfaceVariant
            secondWeight = FontWeight.Normal
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(dotColor(snapshot, park, palette))
        Spacer(GlanceModifier.width(5.dp))
        Label(
            text = park.lock,
            size = textSize,
            weight = if (park.lockAlert) FontWeight.Medium else FontWeight.Normal,
            color = if (park.lockAlert) palette.error else palette.onSurfaceVariant,
        )
        Spacer(GlanceModifier.width(5.dp))
        Label(text = "·", size = textSize, color = palette.onSurfaceVariant)
        Spacer(GlanceModifier.width(5.dp))
        Label(text = secondText, size = textSize, weight = secondWeight, color = secondColor)
    }
}

@Composable
private fun GlanceModifier.idleTileBackground(
    palette: WidgetVisualPalette,
    shape: WidgetGlassTileShape,
    cornerDp: Int,
): GlanceModifier {
    val drawableRes = if (shape == WidgetGlassTileShape.Wide) R.drawable.rui_widget_tile_bg else R.drawable.rui_widget_strip_btn_bg
    val usesCustom = RuiWidgetVisualMath.usesCustomSurfaceBitmap(palette.surfaceStyle, palette.opacityPercent)
    if (!usesCustom) {
        val baseColor = if (palette.oled) ColorProvider(R.color.widget_oled_tile) else GlanceTheme.colors.secondaryContainer
        return background(ImageProvider(drawableRes), colorFilter = ColorFilter.tint(baseColor)).cornerRadius(cornerDp.dp)
    }
    if (palette.surfaceStyle == WidgetSurfaceStyle.LiquidGlass) {
        val glassTile = RuiWidgetSurfaceRenderer.renderGlassTile(
            shape = shape,
            style = palette.surfaceStyle,
            opacityPercent = palette.opacityPercent,
            darkInk = palette.darkInk,
        )
        return background(ImageProvider(glassTile), contentScale = ContentScale.FillBounds).cornerRadius(cornerDp.dp)
    }
    val alpha = RuiWidgetVisualMath.tileSurfaceAlpha(palette.surfaceStyle, palette.opacityPercent, palette.darkInk)
    val tint = if (palette.darkInk) Color(0xFFFFFFFF).copy(alpha = alpha) else Color(0xFF1F242D).copy(alpha = alpha)
    return background(ImageProvider(drawableRes), colorFilter = ColorFilter.tint(ColorProvider(tint))).cornerRadius(cornerDp.dp)
}

private fun GlanceModifier.activeTileBackground(
    color: ColorProvider,
    shape: WidgetGlassTileShape,
    cornerDp: Int,
): GlanceModifier {
    val drawableRes = if (shape == WidgetGlassTileShape.Wide) R.drawable.rui_widget_tile_bg else R.drawable.rui_widget_strip_btn_bg
    return background(ImageProvider(drawableRes), colorFilter = ColorFilter.tint(color)).cornerRadius(cornerDp.dp)
}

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
private fun Range(snapshot: CachedWidgetSnapshot, size: Int, palette: WidgetVisualPalette) {
    val km = snapshot.primaryRangeKm?.toString() ?: "—"
    Row(GlanceModifier.semantics { contentDescription = "${snapshot.rangeLabel} $km 公里" }, verticalAlignment = Alignment.Bottom) {
        Label(km, size, weight = FontWeight.Bold, color = palette.onSurface)
        Label(
            text = "km",
            size = if (size >= 25) 12 else 11,
            modifier = GlanceModifier.padding(start = 3.dp, bottom = (size / 10).dp),
            weight = FontWeight.Medium,
            color = palette.onSurfaceVariant,
        )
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

/** 4×1 长条控车键：圆润方圆角（18dp）+ 等比高清玻璃底板，与 4×2 统一激活态视觉。 */
@Composable
private fun DockButton(
    snapshot: CachedWidgetSnapshot,
    slot: QuickControlSlot,
    modifier: GlanceModifier,
    interactive: Boolean,
    palette: WidgetVisualPalette,
    busy: Boolean = false,
) {
    val command = WidgetCommand.forSlot(slot, snapshot)
    val active = isSlotActive(slot, snapshot)
    val label = if (busy) "正在${command.label}" else command.label
    val foreground = if (active) palette.activeTileFg else palette.onSurface
    val tile = (
        if (active) {
            modifier.activeTileBackground(palette.activeTileBg, WidgetGlassTileShape.Square, cornerDp = 18)
        } else {
            modifier.idleTileBackground(palette, WidgetGlassTileShape.Square, cornerDp = 18)
        }
        ).widgetCommand(command, snapshot, interactive)
    Box(tile.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (busy) {
            CircularProgressIndicator(GlanceModifier.size(18.dp), color = foreground)
        } else {
            Image(ImageProvider(slotIcon(slot, snapshot)), null, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(foreground))
        }
    }
}

/** 4×2 圆润瓷砖/玻璃控车键（20dp 柔圆角）：开启态高对比实心，静置态匹配卡片材质，执行中内联转圈。 */
@Composable
private fun TactileDockButton(
    snapshot: CachedWidgetSnapshot,
    slot: QuickControlSlot,
    modifier: GlanceModifier,
    cornerDp: Int = 20,
    interactive: Boolean,
    palette: WidgetVisualPalette,
    showLabel: Boolean,
    busy: Boolean = false,
) {
    val command = WidgetCommand.forSlot(slot, snapshot)
    val active = isSlotActive(slot, snapshot)
    val foreground = if (active) palette.activeTileFg else palette.onSurface
    val caption = if (active) palette.activeTileFg else palette.onSurfaceVariant
    val tile = (
        if (active) {
            modifier.activeTileBackground(palette.activeTileBg, WidgetGlassTileShape.Wide, cornerDp = cornerDp)
        } else {
            modifier.idleTileBackground(palette, WidgetGlassTileShape.Wide, cornerDp = cornerDp)
        }
        ).widgetCommand(command, snapshot, interactive)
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
