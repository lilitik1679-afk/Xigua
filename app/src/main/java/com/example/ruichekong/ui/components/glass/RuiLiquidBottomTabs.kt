package com.example.ruichekong.ui.components.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.example.ruichekong.ui.components.expressive.ruiTactileBorderBrush
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.ui.theme.RuiSize
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Immutable
data class RuiBottomTabItem(
    val label: String,
    val icon: ImageVector,
    val contentDescription: String = label,
)

/**
 * 全局底部居中悬浮胶囊 Tab 栏（原生 Compose 零着色器实现，完全保留原尺寸、半透质感、滑动胶囊与按压回弹）：
 * - 零全屏离屏采样与零模糊/折射着色器，列表滚动与切页稳定满帧
 * - 轻点直接切换标签，长按或水平拖动可平滑滑动指示胶囊
 */
@Composable
fun RuiLiquidBottomTabs(
    items: List<RuiBottomTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    require(items.isNotEmpty()) { "RuiLiquidBottomTabs 至少需要 1 个 Tab" }
    val safeSelected = selectedIndex.coerceIn(0, items.lastIndex)
    val tabsCount = items.size
    val view = LocalView.current

    val isDark = LocalDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val barSurfaceColor = if (isDark) {
        scheme.surfaceContainerHigh.copy(alpha = 0.92f)
    } else {
        scheme.surfaceContainerLowest.copy(alpha = 0.94f)
    }
    val barBorderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
    val indicatorSurface = if (isDark) {
        scheme.onSurface.copy(alpha = 0.14f)
    } else {
        scheme.onSurface.copy(alpha = 0.09f)
    }
    val inactiveTint = scheme.onSurfaceVariant
    val activeTint = scheme.primary

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart,
    ) {
        val density = LocalDensity.current
        val innerPaddingPx = with(density) { RuiGlassSpec.BottomTabs.InnerPadding.toPx() }
        val tabWidth = ((constraints.maxWidth.toFloat() - innerPaddingPx * 2f) / tabsCount)
            .coerceAtLeast(1f)

        val offsetAnimation = remember { Animatable(0f) }
        val barWidth = constraints.maxWidth.coerceAtLeast(1)
        val panelOffset by remember(density, barWidth) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / barWidth).fastCoerceIn(-1f, 1f)
                with(density) {
                    RuiGlassSpec.BottomTabs.PanelMaxDragOffset.toPx() *
                        fraction.sign *
                        EaseOut.transform(abs(fraction))
                }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        val latestOnSelect by rememberUpdatedState(onSelect)
        val latestSelected by rememberUpdatedState(safeSelected)

        val dampedDragAnimation = remember(animationScope, tabsCount) {
            RuiDampedDragAnimation(
                animationScope = animationScope,
                initialValue = safeSelected.toFloat(),
                valueRange = 0f..(tabsCount - 1).coerceAtLeast(1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = RuiGlassSpec.BottomTabs.IndicatorPressedScale,
            )
        }

        LaunchedEffect(safeSelected) {
            if (dampedDragAnimation.targetValue.fastRoundToInt() != safeSelected) {
                dampedDragAnimation.slideToValue(safeSelected.toFloat())
            }
        }

        val dragModifier = Modifier.pointerInput(dampedDragAnimation, tabWidth, isLtr) {
            var dragIndex = 0f
            var dragOffset = 0f
            fun finishDrag(index: Int) {
                dampedDragAnimation.slideToValue(index.toFloat())
                dampedDragAnimation.release()
                animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
            }
            detectTabDragOrHold(
                onStart = { down ->
                    val x = if (isLtr) down.x else size.width - down.x
                    dragIndex = ((x - innerPaddingPx) / tabWidth).toInt().coerceIn(0, items.lastIndex).toFloat()
                    dragOffset = offsetAnimation.value
                    dampedDragAnimation.press()
                    dampedDragAnimation.updateValue(dragIndex)
                },
                onDrag = { dx ->
                    val delta = if (isLtr) dx / tabWidth else -dx / tabWidth
                    dragIndex = (dragIndex + delta).fastCoerceIn(0f, items.lastIndex.toFloat())
                    dampedDragAnimation.updateValue(dragIndex)
                    dragOffset += dx
                    val offset = dragOffset
                    animationScope.launch { offsetAnimation.snapTo(offset) }
                },
                onFinish = { completed ->
                    val index = if (completed) dragIndex.fastRoundToInt() else latestSelected
                    finishDrag(index)
                    if (index != latestSelected) {
                        RuiHaptics.click(view)
                        latestOnSelect(index)
                    }
                },
            )
        }

        Box(
            modifier = Modifier
                .then(dragModifier)
                .graphicsLayer {
                    translationX = panelOffset
                    val progress = dampedDragAnimation.pressProgress
                    if (progress > 0.001f) {
                        val scale = lerp(
                            1f,
                            1f + RuiGlassSpec.BottomTabs.BarPressExpandWidth.toPx() / size.width.coerceAtLeast(1f),
                            progress,
                        )
                        scaleX = scale
                        scaleY = scale
                    }
                }
                .height(RuiGlassSpec.BottomTabs.BarHeight)
                .fillMaxWidth()
                .clip(CircleShape)
                .background(barSurfaceColor)
                .border(0.75.dp, barBorderBrush, CircleShape)
                .padding(RuiGlassSpec.BottomTabs.InnerPadding),
            contentAlignment = Alignment.CenterStart,
        ) {
            // 滑动胶囊指示器（位于图标文字下方，避免遮暗选中项）
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        translationX = if (isLtr) {
                            dampedDragAnimation.value * tabWidth
                        } else {
                            (tabsCount - 1f - dampedDragAnimation.value) * tabWidth
                        }
                        val progress = dampedDragAnimation.pressProgress
                        if (progress > 0.001f) {
                            scaleX = dampedDragAnimation.scaleX
                            scaleY = dampedDragAnimation.scaleY
                        }
                    }
                    .clip(CircleShape)
                    .background(indicatorSurface)
                    .height(RuiGlassSpec.BottomTabs.IndicatorHeight)
                    .fillMaxWidth(1f / tabsCount),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == safeSelected
                    RuiLiquidTabCell(
                        item = item,
                        selected = isSelected,
                        tint = if (isSelected) activeTint else inactiveTint,
                        onClick = {
                            if (index != safeSelected) {
                                RuiHaptics.click(view)
                                onSelect(index)
                            }
                        },
                    )
                }
            }
        }
    }
}

private suspend fun PointerInputScope.detectTabDragOrHold(
    onStart: (Offset) -> Unit,
    onDrag: (Float) -> Unit,
    onFinish: (Boolean) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var pointer = down.id
        var overSlop = 0f
        val endedBeforeHold = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            awaitHorizontalTouchSlopOrCancellation(pointer) { change, delta ->
                pointer = change.id
                overSlop = delta
                change.consume()
            } == null
        }
        if (endedBeforeHold == true) return@awaitEachGesture

        var completed = false
        onStart(down.position)
        try {
            if (overSlop != 0f) onDrag(overSlop)
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == pointer } ?: break
                if (change.isConsumed) break
                val dx = change.positionChange().x
                if (dx != 0f) onDrag(dx)
                change.consume()
                if (!change.pressed) {
                    completed = true
                    break
                }
            }
        } finally {
            onFinish(completed)
        }
    }
}

@Composable
private fun RowScope.RuiLiquidTabCell(
    item: RuiBottomTabItem,
    selected: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(CircleShape)
            .semantics { this.selected = selected }
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .fillMaxHeight()
            .weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.contentDescription,
            tint = tint,
            modifier = Modifier.size(RuiSize.IconTab),
        )
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                lineHeight = 14.sp,
            ),
            color = tint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
