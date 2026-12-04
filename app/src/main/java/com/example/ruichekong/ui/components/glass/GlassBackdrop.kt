package com.example.ruichekong.ui.components.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.ruichekong.ui.theme.RuiRadius
import com.example.ruichekong.ui.theme.RuiSize
import com.example.ruichekong.ui.theme.RuiSpacing

/**
 * 同窗口顶层浮层宿主状态，使弹窗与主屏共用同一窗口且零跨窗开销。
 */
class RuiOverlayHostState {
    internal val entries = mutableStateListOf<RuiOverlayEntry>()
}

internal class RuiOverlayEntry(
    initialContent: @Composable () -> Unit,
) {
    var content by mutableStateOf(initialContent)
}

val LocalRuiOverlayHost = staticCompositionLocalOf<RuiOverlayHostState?> { null }

@Composable
fun RuiOverlayHost(
    state: RuiOverlayHostState,
    modifier: Modifier = Modifier,
) {
    if (state.entries.isEmpty()) return
    // 高于所有二级全屏页（RuiSubPageHost zIndex=5f），确保二级页弹窗始终位于最顶层
    Box(modifier = modifier.fillMaxSize().zIndex(20f)) {
        state.entries.forEach { entry ->
            entry.content()
        }
    }
}

/**
 * 底部悬浮栏、开关与弹窗的统一几何参数表（保持原 UI 尺寸与比例不变）。
 */
object RuiGlassSpec {
    object BottomTabs {
        val BarWidth = 264.dp
        val BarHeight = RuiSize.BottomTabsHeight // 64.dp
        val IndicatorHeight = RuiSize.BottomTabIndicatorHeight // 56.dp
        val InnerPadding = RuiSpacing.xxs // 4.dp

        val BarPressExpandWidth = 10.dp
        val PanelMaxDragOffset = 4.dp
        const val IndicatorPressedScale = 1.06f
    }

    object Toggle {
        val TrackWidth = 64.dp
        val TrackHeight = 28.dp
        val ThumbWidth = 40.dp
        val ThumbHeight = 24.dp
        val ThumbPadding = 2.dp
        val DragWidth = 20.dp
        const val PressedScale = 1.08f
    }

    object Dialog {
        val CornerRadius = RuiRadius.xlIncreased // 32.dp 紧凑大圆角
    }
}
