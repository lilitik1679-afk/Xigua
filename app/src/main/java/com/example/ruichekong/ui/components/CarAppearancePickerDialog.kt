package com.example.ruichekong.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CarModelSeries
import com.example.ruichekong.data.CarPaintStyle
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.expressive.ruiTactileBorderBrush
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics

fun formatCarAppearanceTrailing(
    model: CarModelPreset,
    paint: CarPaintStyle,
): String = if (model.supportsCustomPaint) "${model.label} · ${paint.label}" else model.label

/**
 * 奇瑞官网全系 28 款车型外观选择器（首页车辆设置与「我的」页共用）：
 * - 按风云 / 瑞虎 / 艾瑞泽 / QQ 四大序列分页，双列缩略图直观挑选
 * - 选中风云 A9L 时自动展开 6 款官方车身漆色圆点
 * - 支持一键恢复按当前实车名/内部代号自动匹配
 */
@Composable
fun CarAppearancePickerDialog(
    selectedModel: CarModelPreset,
    autoMatchedModel: CarModelPreset,
    isManuallyOverridden: Boolean,
    selectedPaint: CarPaintStyle,
    onSelectModel: (CarModelPreset) -> Unit,
    onResetToAuto: () -> Unit,
    onSelectPaint: (CarPaintStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current

    var activeSeries by remember(selectedModel) { mutableStateOf(selectedModel.series) }
    val seriesLabels = remember { CarModelSeries.entries.map { it.label } }
    val modelsInSeries = remember(activeSeries) {
        CarModelPreset.entries.filter { it.series == activeSeries }
    }

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "车型外观",
        message = "同步用于首页展厅与桌面小组件，均取自奇瑞官网前 3/4 棚拍图。",
        confirmText = "完成",
        onConfirm = onDismiss,
        dismissText = if (isManuallyOverridden) "恢复自动" else null,
        onDismissAction = if (isManuallyOverridden) {
            {
                RuiHaptics.tick(view)
                onResetToAuto()
            }
        } else {
            null
        },
    ) {
        // 1. 当前选中车型展厅实时预览
        val previewRes = selectedModel.widgetDrawableRes(selectedPaint)
        val previewBitmap by rememberCachedCarBitmap(previewRes)
        val previewShape = RoundedCornerShape(18.dp)
        val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
        val floorColor = scheme.onSurface

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(previewShape)
                .background(if (isDark) scheme.surfaceContainer else scheme.surfaceContainerLow)
                .border(0.75.dp, borderBrush, previewShape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatCarAppearanceTrailing(selectedModel, selectedPaint),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (isManuallyOverridden) "手动指定" else "自动匹配 · ${autoMatchedModel.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2.35f)
                    .drawBehind {
                        val floorY = size.height * 0.84f
                        drawLine(
                            brush = Brush.horizontalGradient(
                                0.0f to Color.Transparent,
                                0.2f to floorColor.copy(alpha = if (isDark) 0.10f else 0.12f),
                                0.8f to floorColor.copy(alpha = if (isDark) 0.10f else 0.12f),
                                1.0f to Color.Transparent,
                            ),
                            start = Offset(0f, floorY),
                            end = Offset(size.width, floorY),
                            strokeWidth = 0.75.dp.toPx(),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                previewBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = "${selectedModel.label} 实车预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .aspectRatio(2f),
                    )
                }
            }
        }

        // 2. 风云 A9L 专属官方 6 色漆面切换条
        AnimatedVisibility(visible = selectedModel.supportsCustomPaint) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "风云 A9L 车漆 · ${selectedPaint.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CarPaintStyle.entries.forEach { paint ->
                        val isCurrent = paint == selectedPaint
                        val interaction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .ruiPressScale(interaction, pressedScale = 0.90f)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = paint.label
                                    selected = isCurrent
                                }
                                .clickable(
                                    interactionSource = interaction,
                                    indication = ripple(bounded = false, radius = 24.dp),
                                    role = Role.RadioButton,
                                    onClick = {
                                        RuiHaptics.tick(view)
                                        onSelectPaint(paint)
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isCurrent) 30.dp else 26.dp)
                                    .then(
                                        if (isCurrent) {
                                            Modifier
                                                .border(2.dp, scheme.primary, CircleShape)
                                                .padding(3.dp)
                                        } else {
                                            Modifier.border(
                                                0.75.dp,
                                                scheme.outlineVariant.copy(alpha = 0.65f),
                                                CircleShape,
                                            )
                                        },
                                    )
                                    .clip(CircleShape)
                                    .background(Color(paint.swatchArgb)),
                            )
                        }
                    }
                }
            }
        }

        // 3. 四大官方车系分段筛选
        Spacer(modifier = Modifier.height(2.dp))
        RuiConnectedSelectorRow(
            options = seriesLabels,
            selectedIndex = CarModelSeries.entries.indexOf(activeSeries).coerceAtLeast(0),
            onSelect = { idx ->
                RuiHaptics.tick(view)
                activeSeries = CarModelSeries.entries[idx]
            },
        )

        // 4. 双列官方车型棚拍缩略图网格
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            modelsInSeries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { preset ->
                        CarModelGridTile(
                            preset = preset,
                            paint = selectedPaint,
                            isSelected = preset == selectedModel,
                            onClick = {
                                RuiHaptics.tick(view)
                                onSelectModel(preset)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CarModelGridTile(
    preset: CarModelPreset,
    paint: CarPaintStyle,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val thumbBitmap by rememberCachedCarBitmap(preset.widgetDrawableRes(paint))
    val tileShape = RoundedCornerShape(16.dp)

    val containerColor = when {
        isSelected -> scheme.secondaryContainer
        isDark -> scheme.surfaceContainer
        else -> scheme.surfaceContainerLow
    }
    val borderColor = if (isSelected) {
        scheme.primary
    } else {
        scheme.outlineVariant.copy(alpha = if (isDark) 0.28f else 0.42f)
    }

    Column(
        modifier = modifier
            .ruiPressScale(interaction, pressedScale = 0.96f)
            .clip(tileShape)
            .background(containerColor)
            .border(if (isSelected) 1.5.dp else 0.75.dp, borderColor, tileShape)
            .semantics { selected = isSelected }
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2.1f),
            contentAlignment = Alignment.Center,
        ) {
            thumbBitmap?.let { bmp ->
                Image(
                    bitmap = bmp,
                    contentDescription = preset.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Text(
            text = preset.label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (isSelected) scheme.onSecondaryContainer else scheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
