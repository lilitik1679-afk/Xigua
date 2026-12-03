package com.example.ruichekong.ui.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ruichekong.ui.components.icons.RuiIcons

enum class RuiTab(
    val label: String,
    val icon: ImageVector,
) {
    Control(label = "车控", icon = RuiIcons.CarControl),
    Widgets(label = "小组件", icon = RuiIcons.WidgetGrid),
    Mine(label = "我的", icon = RuiIcons.Profile),
}
