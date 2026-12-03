package com.example.ruichekong.ui.components.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ruichekong.data.EnergyChartPoint
import com.example.ruichekong.ui.components.glass.RuiLiquidToggle
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.LocalReducedMotion
import com.example.ruichekong.ui.theme.RuiExpressiveShapes
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.ui.theme.RuiSpacing
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 统一清脆按压回弹缩放动效（基于零重组开销 ModifierNodeElement，纯图形层动画，彻底取代 Modifier.composed）。
 */
fun Modifier.ruiPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
): Modifier = this then RuiPressScaleElement(
    interactionSource = interactionSource,
    pressedScale = pressedScale,
    enabled = enabled,
)

private data class RuiPressScaleElement(
    val interactionSource: InteractionSource,
    val pressedScale: Float,
    val enabled: Boolean,
) : ModifierNodeElement<RuiPressScaleNode>() {
    override fun create(): RuiPressScaleNode = RuiPressScaleNode(
        interactionSource = interactionSource,
        pressedScale = pressedScale,
        enabled = enabled,
    )

    override fun update(node: RuiPressScaleNode) {
        node.updateParams(interactionSource, pressedScale, enabled)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ruiPressScale"
        properties["pressedScale"] = pressedScale
        properties["enabled"] = enabled
    }
}

private class RuiPressScaleNode(
    private var interactionSource: InteractionSource,
    private var pressedScale: Float,
    private var enabled: Boolean,
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {

    private val scaleAnim = Animatable(1f)
    // 按下瞬敏无过冲、抬手清脆微弹性回弹，模拟精密物理按键行程
    private val pressDownSpec = spring<Float>(dampingRatio = 0.92f, stiffness = 1200f)
    private val releaseSpec = spring<Float>(dampingRatio = 0.64f, stiffness = 580f)
    private var collectJob: Job? = null
    private var animJob: Job? = null
    private var activePressCount = 0

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animJob?.cancel()
        animJob = null
        activePressCount = 0
    }

    fun updateParams(
        newSource: InteractionSource,
        newPressedScale: Float,
        newEnabled: Boolean,
    ) {
        val sourceChanged = interactionSource !== newSource
        interactionSource = newSource
        pressedScale = newPressedScale
        enabled = newEnabled
        if (sourceChanged && isAttached) {
            startCollecting()
        }
        if (!enabled && isAttached) {
            activePressCount = 0
            animateScale(1f)
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        activePressCount = 0
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> activePressCount += 1
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        activePressCount = (activePressCount - 1).coerceAtLeast(0)
                    }
                }
                val reducedMotion = currentValueOf(LocalReducedMotion)
                val target = if (enabled && activePressCount > 0 && !reducedMotion) pressedScale else 1f
                animateScale(target)
            }
        }
    }

    private fun animateScale(target: Float) {
        animJob?.cancel()
        val spec = if (target < 1f) pressDownSpec else releaseSpec
        animJob = coroutineScope.launch {
            scaleAnim.animateTo(target, spec)
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                if (s != 1f) {
                    scaleX = s
                    scaleY = s
                }
            }
        }
    }
}

@Composable
internal fun RuiPageTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineLarge.copy(
            fontSize = 31.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (-0.4).sp,
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
}

/** M3 Expressive 分组标题。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RuiSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * M3 Expressive 原生分段开关行（SegmentedListItem + 瑞行 Liquid Glass 开关）。
 * 开关本身已消费点击手势，点行内文字区或点开关本体均单次精准切换，绝不互相抵消。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RuiSegmentedToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    summary: String? = null,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = {
            if (enabled) {
                RuiHaptics.toggle(view, !checked)
                onCheckedChange(!checked)
            }
        },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        shapes = RuiExpressiveShapes.segmentedItemShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = scheme.surfaceContainer,
        ),
        leadingContent = leadingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.38f),
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        supportingContent = summary?.let { text ->
            {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = {
            RuiLiquidToggle(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
        content = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/**
 * M3 Expressive 原生分段选择/跳转行（支持清晰单行右值与按压圆角形变）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RuiSegmentedActionRow(
    title: String,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    summary: String? = null,
    leadingIcon: ImageVector? = null,
    leadingTint: Color? = null,
    trailingText: String? = null,
    trailingColor: Color? = null,
    showChevron: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val containerColor = if (selected) scheme.primaryContainer else scheme.surfaceContainer
    val titleColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface
    val subColor = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant

    SegmentedListItem(
        onClick = {
            if (enabled && onClick != null) {
                RuiHaptics.click(view)
                onClick()
            }
        },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled && onClick != null,
        shapes = RuiExpressiveShapes.segmentedItemShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = containerColor,
            disabledContainerColor = containerColor,
            disabledContentColor = titleColor,
            disabledSupportingContentColor = subColor,
            disabledLeadingContentColor = leadingTint ?: subColor,
            disabledTrailingContentColor = trailingColor ?: subColor,
        ),
        leadingContent = leadingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = leadingTint ?: if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        supportingContent = summary?.let { text ->
            {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = if (!trailingText.isNullOrBlank() || showChevron) {
            {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!trailingText.isNullOrBlank()) {
                        Text(
                            text = trailingText,
                            style = MaterialTheme.typography.labelLarge,
                            color = trailingColor ?: if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (showChevron) {
                        Icon(
                            imageVector = RuiIcons.ChevronRight,
                            contentDescription = null,
                            tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        } else {
            null
        },
        content = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/**
 * M3 Expressive 连接式单选按钮组（Connected Button Group，紧凑左右留白保证中文绝不折行）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RuiConnectedSelectorRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { idx, label ->
            val shapes = when {
                options.size == 1 -> ToggleButtonDefaults.shapesFor(ButtonDefaults.MinHeight)
                idx == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                idx == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(
                checked = selectedIndex == idx,
                onCheckedChange = { checked ->
                    if (checked && selectedIndex != idx) {
                        RuiHaptics.click(view)
                        onSelect(idx)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .semantics { role = Role.RadioButton },
                shapes = shapes,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = ToggleButtonDefaults.colors(
                    containerColor = scheme.surfaceContainerHigh,
                    contentColor = scheme.onSurfaceVariant,
                    checkedContainerColor = scheme.primary,
                    checkedContentColor = scheme.onPrimary,
                ),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * M3 Expressive 极简无阴影折线图（纯 Compose Canvas，自动跟随深浅主题与动态色）。
 */
@Composable
fun RuiExpressiveSparkline(
    points: List<EnergyChartPoint>,
    unit: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    if (points.size < 2) return
    val minVal = points.minOf { it.value }
    val maxVal = points.maxOf { it.value }
    val span = (maxVal - minVal).takeIf { it > 0.01f } ?: 1f
    val scheme = MaterialTheme.colorScheme
    val gridColor = scheme.outlineVariant.copy(alpha = 0.55f)
    val dotHalo = scheme.surfaceContainer

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp),
        ) {
            val topPad = 10.dp.toPx()
            val bottomPad = 6.dp.toPx()
            val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val stepX = size.width / (points.size - 1).coerceAtLeast(1)

            val gridStroke = 0.6.dp.toPx()
            drawLine(
                color = gridColor,
                start = Offset(0f, topPad + usableH * 0.5f),
                end = Offset(size.width, topPad + usableH * 0.5f),
                strokeWidth = gridStroke,
            )
            drawLine(
                color = gridColor,
                start = Offset(0f, size.height - bottomPad),
                end = Offset(size.width, size.height - bottomPad),
                strokeWidth = gridStroke,
            )

            val coords = points.mapIndexed { idx, pt ->
                val x = idx * stepX
                val normalized = ((pt.value - minVal) / span).coerceIn(0f, 1f)
                val y = topPad + usableH * (1f - normalized)
                Offset(x, y)
            }

            val fillPath = Path().apply {
                moveTo(coords.first().x, size.height - bottomPad)
                coords.forEach { lineTo(it.x, it.y) }
                lineTo(coords.last().x, size.height - bottomPad)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.16f),
                        Color.Transparent,
                    ),
                    startY = topPad,
                    endY = size.height - bottomPad,
                ),
            )

            val linePath = Path().apply {
                coords.forEachIndexed { idx, pt ->
                    if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                }
            }
            drawPath(
                path = linePath,
                color = accentColor,
                style = Stroke(
                    width = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )

            val last = coords.last()
            drawCircle(color = dotHalo, radius = 5.dp.toPx(), center = last)
            drawCircle(color = accentColor, radius = 3.2.dp.toPx(), center = last)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            points.forEach { pt ->
                Text(
                    text = pt.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "最低 ${String.format(Locale.US, "%.1f", minVal)} $unit",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "峰值 ${String.format(Locale.US, "%.1f", maxVal)} $unit",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * 与车控首页完全统一的顶光阳极触感表面与微高光细边（零阴影 API，深浅与 OLED 自适应）。
 */
fun ruiTactileSurfaceBrush(
    scheme: ColorScheme,
    isDark: Boolean,
    elevated: Boolean = false,
): Brush {
    val base = if (elevated) scheme.surfaceContainer else scheme.surfaceContainerLow
    val top = if (isDark) {
        lerpColor(base, scheme.surfaceContainerHigh, if (elevated) 0.42f else 0.34f)
    } else {
        lerpColor(base, scheme.surfaceBright, 0.45f)
    }
    return Brush.verticalGradient(listOf(top, base))
}

fun ruiTactileBorderBrush(
    scheme: ColorScheme,
    isDark: Boolean,
): Brush = Brush.verticalGradient(
    colors = listOf(
        scheme.onSurface.copy(alpha = if (isDark) 0.13f else 0.08f),
        scheme.outlineVariant.copy(alpha = if (isDark) 0.30f else 0.56f),
    ),
)

/**
 * 统一展厅级圆角触感卡片容器（供「小组件」与「我的」页复刻首页同款黑灰展厅质感，零阴影）。
 */
@Composable
fun RuiShowroomCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    elevated: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val surfaceBrush = remember(scheme, isDark, elevated) {
        ruiTactileSurfaceBrush(scheme, isDark, elevated = elevated)
    }
    val borderBrush = remember(scheme, isDark) {
        ruiTactileBorderBrush(scheme, isDark)
    }
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surfaceBrush)
            .border(0.75.dp, borderBrush, shape),
        content = content,
    )
}

@Composable
internal fun RuiShowroomChoiceRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
        )
        RuiConnectedSelectorRow(options = options, selectedIndex = selectedIndex, onSelect = onSelect)
    }
}

/** 展厅卡片内部极轻发丝分隔线。 */
@Composable
fun RuiShowroomDivider(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .height(0.75.dp)
            .background(scheme.outlineVariant.copy(alpha = 0.36f)),
    )
}

/**
 * 展厅卡片内统一精简操作行（≥ 56dp 舒适触控热区 + 按压缩放 + 清晰单行右值）。
 */
@Composable
fun RuiShowroomRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    trailingText: String? = null,
    showChevron: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val clickable = onClick != null && enabled

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .alpha(if (enabled) 1f else 0.48f)
            .then(
                if (clickable) {
                    Modifier
                        .ruiPressScale(interaction, pressedScale = 0.985f)
                        .clickable(
                            interactionSource = interaction,
                            indication = ripple(),
                            role = Role.Button,
                            onClick = {
                                RuiHaptics.click(view)
                                onClick.invoke()
                            },
                        )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingText.isNullOrBlank() || showChevron) {
            Row(
                modifier = Modifier.weight(1.4f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            ) {
                if (!trailingText.isNullOrBlank()) {
                    Text(
                        text = trailingText,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (showChevron) {
                    Icon(
                        imageVector = RuiIcons.ChevronRight,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * 展厅卡片内统一开关行（内嵌 RuiLiquidToggle 液态玻璃开关，整行与开关点击均单次精准切换）。
 */
@Composable
fun RuiShowroomToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .alpha(if (enabled) 1f else 0.48f)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Switch,
                onClick = {
                    RuiHaptics.toggle(view, !checked)
                    onCheckedChange(!checked)
                },
            )
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        RuiLiquidToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}
