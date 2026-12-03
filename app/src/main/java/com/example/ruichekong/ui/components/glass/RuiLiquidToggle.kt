package com.example.ruichekong.ui.components.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics
import com.example.ruichekong.ui.theme.RuiMotion
import com.example.ruichekong.ui.theme.RuiSize
import com.example.ruichekong.ui.theme.RuiStroke
import kotlinx.coroutines.flow.collectLatest

/**
 * 全局统一胶囊开关（原生 Compose 零着色器实现，保持原尺寸、滑动手感与弹簧形变）：
 * - 全程单棵组件树无离屏切换，点击与列表滚动零卡顿
 * - 消费自身点击手势，避免与父级整行点击互相抵消
 */
@Composable
fun RuiLiquidToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val view = LocalView.current
    val dragWidth = with(density) { RuiGlassSpec.Toggle.DragWidth.toPx() }
    val thumbPaddingPx = with(density) { RuiGlassSpec.Toggle.ThumbPadding.toPx() }
    val animationScope = rememberCoroutineScope()

    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val trackOnColor = scheme.primary
    val trackOffColor = if (isDark) {
        scheme.surfaceContainerHighest
    } else {
        scheme.surfaceContainerHighest.copy(alpha = 0.85f)
    }
    val thumbColor = if (isDark) {
        lerp(Color.White, scheme.onPrimary, 0.2f)
    } else {
        Color.White
    }
    val thumbBorderColor = scheme.outlineVariant.copy(alpha = if (isDark) 0.22f else 0.36f)

    val latestChecked by rememberUpdatedState(checked)
    val latestOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestIsLtr by rememberUpdatedState(isLtr)
    val latestDragWidth by rememberUpdatedState(dragWidth)

    var didDrag by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }

    val dampedDragAnimation = remember(animationScope) {
        RuiDampedDragAnimation(
            animationScope = animationScope,
            initialValue = fraction,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = RuiGlassSpec.Toggle.PressedScale,
        )
    }
    val toggleGesture = Modifier.pointerInput(dampedDragAnimation) {
        with(dampedDragAnimation) {
            ruiInspectDragGestures(
                consumeTap = true,
                onDragStart = { press() },
                onDragEnd = {
                    if (latestEnabled) {
                        val next = if (didDrag) fraction >= 0.5f else !latestChecked
                        fraction = if (next) 1f else 0f
                        if (next != latestChecked) {
                            RuiHaptics.toggle(view, next)
                            latestOnCheckedChange(next)
                        }
                    }
                    didDrag = false
                    release()
                },
                onDragCancel = {
                    fraction = if (latestChecked) 1f else 0f
                    didDrag = false
                    release()
                },
            ) { _, dragAmount ->
                if (latestEnabled && dragAmount.x != 0f) {
                    didDrag = true
                    val delta = dragAmount.x / latestDragWidth.coerceAtLeast(1f)
                    fraction = (fraction + if (latestIsLtr) delta else -delta).fastCoerceIn(0f, 1f)
                }
            }
        }
    }

    LaunchedEffect(dampedDragAnimation) {
        snapshotFlow { fraction }
            .collectLatest { value ->
                dampedDragAnimation.updateValue(value)
            }
    }

    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        if (target != fraction || dampedDragAnimation.targetValue != target) {
            fraction = target
            dampedDragAnimation.slideToValue(target)
        }
    }

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else RuiMotion.DisabledAlpha)
            .defaultMinSize(minWidth = RuiGlassSpec.Toggle.TrackWidth, minHeight = RuiSize.TouchTargetMin)
            .semantics {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .then(if (enabled) toggleGesture else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .drawBehind {
                    drawRect(lerp(trackOffColor, trackOnColor, dampedDragAnimation.value))
                }
                .size(RuiGlassSpec.Toggle.TrackWidth, RuiGlassSpec.Toggle.TrackHeight),
        )

        Box(
            modifier = Modifier
                .graphicsLayer {
                    val v = dampedDragAnimation.value
                    translationX = if (isLtr) {
                        lerp(thumbPaddingPx, thumbPaddingPx + dragWidth, v)
                    } else {
                        lerp(-thumbPaddingPx, -(thumbPaddingPx + dragWidth), v)
                    }
                    val p = dampedDragAnimation.pressProgress
                    if (p > 0.001f) {
                        scaleX = lerp(1f, RuiGlassSpec.Toggle.PressedScale, p)
                        scaleY = lerp(1f, 1.04f, p)
                    }
                }
                .clip(CircleShape)
                .background(thumbColor)
                .border(
                    width = RuiStroke.Hairline,
                    color = thumbBorderColor,
                    shape = CircleShape,
                )
                .size(RuiGlassSpec.Toggle.ThumbWidth, RuiGlassSpec.Toggle.ThumbHeight),
        )
    }
}
