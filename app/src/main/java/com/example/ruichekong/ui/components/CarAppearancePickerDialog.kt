package com.example.ruichekong.ui.components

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
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.ImageBitmap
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
 * - 全系 28 款车型均支持 8 色棚拍车漆实时切换（两行四列色卡，保留原车轮毂/格栅/车灯/阴影）
 * - 按风云 / 瑞虎 / 艾瑞泽 / QQ 四大序列分页，双列缩略图直观挑选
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
    val paintRows = remember { CarPaintStyle.entries.chunked(4) }

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "车型外观",
        message = "同步用于首页展厅与桌面小组件，全系 28 款车型支持 8 色车身换漆。",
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
        // 1. 当前选中车型 + 漆色展厅实时预览（保留上一帧避免切色瞬间闪白）
        val previewBitmap by rememberCachedCarBitmap(selectedModel, selectedPaint, isWidget = true)
        var lastReadyPreview by remember { mutableStateOf<ImageBitmap?>(null) }
        SideEffect {
            if (previewBitmap != null) {
                lastReadyPreview = previewBitmap
            }
        }
        val activePreview = previewBitmap ?: lastReadyPreview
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
                activePreview?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = "${selectedModel.label} ${selectedPaint.label} 实车预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .aspectRatio(2f),
                    )
                }
            }
        }

        // 2. 全系 8 色棚拍车漆切换（2 行 × 4 列，热区均 ≥ 48dp）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "车身漆色 · ${selectedPaint.label}",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            paintRows.forEach { rowPaints ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowPaints.forEach { paint ->
                        val isCurrent = paint == selectedPaint
                        val interaction = remember(paint) { MutableInteractionSource() }
                        val itemShape = RoundedCornerShape(14.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                                .ruiPressScale(interaction, pressedScale = 0.92f)
                                .clip(itemShape)
                                .background(
                                    if (isCurrent) {
                                        scheme.secondaryContainer.copy(alpha = if (isDark) 0.55f else 0.72f)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                .semantics {
                                    contentDescription = paint.label
                                    selected = isCurrent
                                }
                                .clickable(
                                    interactionSource = interaction,
                                    indication = ripple(),
                                    role = Role.RadioButton,
                                    onClick = {
                                        RuiHaptics.tick(view)
                                        onSelectPaint(paint)
                                    },
                                )
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isCurrent) 28.dp else 26.dp)
                                    .then(
                                        if (isCurrent) {
                                            Modifier
                                                .border(2.dp, scheme.primary, CircleShape)
                                                .padding(3.dp)
                                        } else {
                                            Modifier.border(
                                                1.dp,
                                                scheme.outline.copy(alpha = if (isDark) 0.45f else 0.35f),
                                                CircleShape,
                                            )
                                        },
                                    )
                                    .clip(CircleShape)
                                    .background(Color(paint.swatchArgb)),
                            )
                            Text(
                                text = paint.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (isCurrent) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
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

        // 4. 双列官方车型棚拍缩略图网格（网格保持原厂标准图直出，浏览切换零等待）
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
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val thumbBitmap by rememberCachedCarBitmap(preset.widgetDrawableRes(CarPaintStyle.ObsidianBlack))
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
