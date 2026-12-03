package com.example.ruichekong.ui.components.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.util.fastFirstOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

internal suspend fun PointerInputScope.ruiInspectDragGestures(
    consumeTap: Boolean = false,
    onDragStart: (down: PointerInputChange) -> Unit = {},
    onDragEnd: (change: PointerInputChange) -> Unit = {},
    onDragCancel: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit,
) {
    awaitEachGesture {
        val initialDown = awaitFirstDown(false, PointerEventPass.Initial)
        val down = awaitFirstDown(false)
        if (consumeTap) {
            down.consume()
        }
        onDragStart(down)
        onDrag(initialDown, Offset.Zero)
        val upEvent = trackDrag(
            pointerId = initialDown.id,
            consume = consumeTap,
            onDrag = { onDrag(it, it.positionChange()) },
        )
        if (upEvent == null) {
            onDragCancel()
        } else {
            if (consumeTap) {
                upEvent.consume()
            }
            onDragEnd(upEvent)
        }
    }
}

private suspend inline fun AwaitPointerEventScope.trackDrag(
    pointerId: PointerId,
    consume: Boolean,
    onDrag: (PointerInputChange) -> Unit,
): PointerInputChange? {
    val isPointerUp = currentEvent.changes.fastFirstOrNull { it.id == pointerId }?.pressed != true
    if (isPointerUp) return null
    var pointer = pointerId
    while (true) {
        val change = awaitDragOrUp(pointer) ?: return null
        if (change.isConsumed) return null
        if (change.changedToUpIgnoreConsumed()) return change
        if (consume) change.consume()
        onDrag(change)
        pointer = change.id
    }
}

private suspend inline fun AwaitPointerEventScope.awaitDragOrUp(
    pointerId: PointerId,
): PointerInputChange? {
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.fastFirstOrNull { it.id == pointer } ?: return null
        if (change.changedToUpIgnoreConsumed()) {
            val otherDown = event.changes.fastFirstOrNull { it.pressed }
            if (otherDown == null) return change else pointer = otherDown.id
        } else if (change.previousPosition != change.position) {
            return change
        }
    }
}

/**
 * 物理阻尼拖拽动画器（消除每帧协程风暴与 MutatorMutex 排队卡死，确保快速点击零卡顿）。
 */
internal class RuiDampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
) {
    private val valueAnimationSpec = spring(0.85f, 800f, visibilityThreshold)
    private val velocityAnimationSpec = spring(0.6f, 350f, visibilityThreshold * 10f)
    private val pressProgressAnimationSpec = spring(1f, 900f, 0.001f)
    private val scaleXAnimationSpec = spring(0.65f, 320f, 0.001f)
    private val scaleYAnimationSpec = spring(0.75f, 320f, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)

    private val velocityTracker = VelocityTracker()
    private var pressJob: Job? = null
    private var valueJob: Job? = null
    private var velocityJob: Job? = null

    val value: Float get() = valueAnimation.value
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    fun press() {
        velocityTracker.resetTracking()
        pressJob?.cancel()
        pressJob = animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        pressJob?.cancel()
        pressJob = animationScope.launch {
            withFrameNanos {}
            if (value != targetValue) {
                val threshold = (valueRange.endInclusive - valueRange.start) * 0.05f
                snapshotFlow { valueAnimation.value }
                    .filter { abs(it - valueAnimation.targetValue) < threshold }
                    .first()
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
            launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
        }
    }

    fun updateValue(value: Float) {
        val clamped = value.coerceIn(valueRange)
        valueJob?.cancel()
        valueJob = animationScope.launch {
            valueAnimation.animateTo(clamped, valueAnimationSpec) {
                velocityTracker.addPosition(System.currentTimeMillis(), Offset(this.value, 0f))
            }
            val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1f)
            val targetVelocity = velocityTracker.calculateVelocity().x / span
            velocityJob?.cancel()
            velocityJob = animationScope.launch {
                velocityAnimation.animateTo(targetVelocity, velocityAnimationSpec)
            }
        }
    }

    fun slideToValue(value: Float) {
        val clamped = value.coerceIn(valueRange)
        valueJob?.cancel()
        valueJob = animationScope.launch {
            valueAnimation.animateTo(clamped, valueAnimationSpec)
        }
        if (velocity != 0f) {
            velocityJob?.cancel()
            velocityJob = animationScope.launch {
                velocityAnimation.animateTo(0f, velocityAnimationSpec)
            }
        }
    }

    fun animateToValue(value: Float) {
        val clamped = value.coerceIn(valueRange)
        press()
        valueJob?.cancel()
        valueJob = animationScope.launch {
            valueAnimation.animateTo(clamped, valueAnimationSpec)
        }
        velocityJob?.cancel()
        if (velocity != 0f) {
            velocityJob = animationScope.launch {
                velocityAnimation.animateTo(0f, velocityAnimationSpec)
            }
        }
        release()
    }
}
