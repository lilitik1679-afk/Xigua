package com.example.ruichekong.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/** 当前有效深浅色状态，供三类液态玻璃控件与自定义 Canvas 精确响应深浅模式。 */
val LocalDarkTheme = staticCompositionLocalOf { false }

/** 当前是否开启纯黑 OLED 深色主题。 */
val LocalPureBlackTheme = staticCompositionLocalOf { false }

/** 系统是否开启「移除动画 / 减弱动态效果」（ANIMATOR_DURATION_SCALE == 0f）。 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** 4dp 基准统一间距栅格（遵循 rui-m3-expressive Skill） */
object RuiSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp

    /** 底部悬浮 RuiLiquidBottomTabs 的内容避让高度（64dp 胶囊 + 16dp 底距 + 20dp 呼吸） */
    val BottomNavClearance = 100.dp
}

/** 圆角阶梯（对齐 M3 Expressive 扩展圆角尺度） */
object RuiRadius {
    val xs = 4.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val lgIncreased = 24.dp
    val xl = 28.dp
    val xlIncreased = 32.dp
    val dialog = 48.dp
}

/** 极细描边与分割线（仅用于低版本降级或图标线宽，常规容器靠 M3 色阶分层） */
object RuiStroke {
    val FallbackBorder = 0.75.dp
    val Hairline = 0.5.dp
}

/** 标准控件与触控热区尺寸 */
object RuiSize {
    val TouchTargetMin = 48.dp
    val BottomTabsHeight = 64.dp
    val BottomTabIndicatorHeight = 56.dp
    val IconSmall = 16.dp
    val IconMedium = 20.dp
    val IconTab = 22.dp
}

/** 统一动效常量与透明度 */
object RuiMotion {
    const val DurationShortMs = 180
    const val DurationMediumMs = 260
    const val DisabledAlpha = 0.38f
}

/**
 * M3 Expressive 分段列表形状助手（首项上大下小、中项小圆角、尾项上小下大，按压/选中弹性形变）。
 */
object RuiExpressiveShapes {
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    fun segmentedItemShapes(
        index: Int,
        count: Int,
        selectedShape: CornerBasedShape = MaterialTheme.shapes.extraLargeIncreased,
    ): ListItemShapes = ListItemDefaults.segmentedShapes(
        index,
        count,
        ListItemDefaults.shapes(
            shape = if (count == 1) MaterialTheme.shapes.largeIncreased else MaterialTheme.shapes.extraSmall,
            selectedShape = selectedShape,
            pressedShape = MaterialTheme.shapes.extraLargeIncreased,
            focusedShape = MaterialTheme.shapes.large,
            hoveredShape = MaterialTheme.shapes.extraLarge,
            draggedShape = MaterialTheme.shapes.extraLargeIncreased,
        ),
    )

    val topSegmentShape = RoundedCornerShape(
        topStart = RuiRadius.lgIncreased,
        topEnd = RuiRadius.lgIncreased,
        bottomStart = RuiRadius.xs,
        bottomEnd = RuiRadius.xs,
    )

    val middleSegmentShape = RoundedCornerShape(RuiRadius.xs)

    val bottomSegmentShape = RoundedCornerShape(
        topStart = RuiRadius.xs,
        topEnd = RuiRadius.xs,
        bottomStart = RuiRadius.lgIncreased,
        bottomEnd = RuiRadius.lgIncreased,
    )

    val singleSegmentShape = RoundedCornerShape(RuiRadius.lgIncreased)
}

/**
 * 统一触觉反馈语义语法（严格配对视觉反馈，遵循 Android API 分级能力）。
 */
object RuiHaptics {
    fun click(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            HapticFeedbackConstants.VIRTUAL_KEY
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(code)
    }

    fun longPress(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun tick(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    fun toggle(view: View, checked: Boolean) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (checked) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        view.performHapticFeedback(code)
    }

    fun confirm(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }

    fun reject(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }
}
