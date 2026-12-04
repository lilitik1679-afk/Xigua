package com.example.ruichekong.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CarModelSeries
import com.example.ruichekong.data.CarPaintStyle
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
 * 奇瑞集团全系 45 款官方实车外观选择器（首页车辆设置与「我的」页共用）：
 * - 草稿态预览：点选漆色或车型时仅即时刷新上方展厅预览，不提前写入设置或触发小组件刷新；
 * - 明确确认/取消：底部固定「取消」与「确认应用 / 完成」双键，点取消/返回/遮罩均安全放弃草稿，点确认一次原子保存车型与漆色；
 * - 顶部预览区展示当前精准识别出的实车年款与型号，手动指定时可直接点「恢复自动」回退至匹配车型；
 * - 车型列表限高独立滚动，确保预览、8 色色卡、6 大序列筛选与底部确认栏一屏常驻可见。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CarAppearancePickerDialog(
    selectedModel: CarModelPreset,
    autoMatchedModel: CarModelPreset,
    autoMatchedLabel: String,
    selectedPaint: CarPaintStyle,
    onConfirm: (CarModelPreset, CarPaintStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current

    var draftModel by remember { mutableStateOf(selectedModel) }
    var draftPaint by remember { mutableStateOf(selectedPaint) }
    var activeSeries by remember { mutableStateOf(selectedModel.series) }

    val hasChanges = draftModel != selectedModel || draftPaint != selectedPaint
    val isDraftManual = draftModel != autoMatchedModel

    val modelsInSeries = remember(activeSeries) {
        CarModelPreset.entries.filter { it.series == activeSeries }
    }
    val paintRows = remember { CarPaintStyle.entries.chunked(4) }
    val seriesScrollState = rememberScrollState()
    val gridScrollState = rememberScrollState()

    LaunchedEffect(activeSeries) {
        gridScrollState.scrollTo(0)
    }

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "车型外观",
        message = "全系 ${CarModelPreset.entries.size} 款官方实车图均支持 8 色换漆，确认后同步首页与桌面小组件。",
        confirmText = if (hasChanges) "确认应用" else "完成",
        onConfirm = {
            if (hasChanges) {
                RuiHaptics.confirm(view)
                onConfirm(draftModel, draftPaint)
            } else {
                RuiHaptics.click(view)
            }
            onDismiss()
        },
        dismissText = "取消",
        onDismissAction = {
            RuiHaptics.click(view)
            onDismiss()
        },
    ) {
        // 1. 草稿态实时预览（保留上一帧避免切色或切车瞬间闪白）
        val previewBitmap by rememberCachedCarBitmap(draftModel, draftPaint, isWidget = true)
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
        val resetInteraction = remember { MutableInteractionSource() }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(previewShape)
                .background(if (isDark) scheme.surfaceContainer else scheme.surfaceContainerLow)
                .border(0.75.dp, borderBrush, previewShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = formatCarAppearanceTrailing(draftModel, draftPaint),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (autoMatchedLabel.isNotBlank()) {
                            "识别车型：$autoMatchedLabel"
                        } else {
                            "自动匹配：${autoMatchedModel.label}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isDraftManual) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
                            .ruiPressScale(resetInteraction, pressedScale = 0.94f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(
                                interactionSource = resetInteraction,
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    RuiHaptics.tick(view)
                                    draftModel = autoMatchedModel
                                    activeSeries = autoMatchedModel.series
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(scheme.secondaryContainer)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "恢复自动",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = scheme.onSecondaryContainer,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else {
                    Text(
                        text = "自动匹配",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2.4f)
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
                        contentDescription = "${draftModel.label} ${draftPaint.label} 实车预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .aspectRatio(2f),
                    )
                }
            }
        }

        // 2. 全系 8 色棚拍车漆切换（2 行 × 4 列，热区均 ≥ 48dp，草稿态即时预览）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "车身漆色 · ${draftPaint.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                if (hasChanges) {
                    Text(
                        text = "未保存预览",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            paintRows.forEach { rowPaints ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowPaints.forEach { paint ->
                        val isCurrent = paint == draftPaint
                        val interaction = remember(paint) { MutableInteractionSource() }
                        val itemShape = RoundedCornerShape(14.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 54.dp)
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
                                    indication = null,
                                    role = Role.RadioButton,
                                    onClick = {
                                        RuiHaptics.tick(view)
                                        draftPaint = paint
                                    },
                                )
                                .padding(vertical = 5.dp, horizontal = 2.dp),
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

        // 3. 六大官方车系横向连接式筛选（支持横向滑动，单行绝不折行或截断）
        Spacer(modifier = Modifier.height(2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(seriesScrollState),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            val allSeries = CarModelSeries.entries
            allSeries.forEachIndexed { idx, series ->
                val shapes = when {
                    allSeries.size == 1 -> ToggleButtonDefaults.shapesFor(ButtonDefaults.MinHeight)
                    idx == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    idx == allSeries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ToggleButton(
                    checked = activeSeries == series,
                    onCheckedChange = { checked ->
                        if (checked && activeSeries != series) {
                            RuiHaptics.tick(view)
                            activeSeries = series
                        }
                    },
                    modifier = Modifier
                        .height(40.dp)
                        .semantics { role = Role.RadioButton },
                    shapes = shapes,
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                    colors = ToggleButtonDefaults.colors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurfaceVariant,
                        checkedContainerColor = scheme.primary,
                        checkedContentColor = scheme.onPrimary,
                    ),
                ) {
                    Text(
                        text = series.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // 4. 双列官方车型棚拍缩略图独立滚动区（限高 196dp，底部「取消 / 确认应用」始终可见）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 196.dp)
                .verticalScroll(gridScrollState),
        ) {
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
                                isSelected = preset == draftModel,
                                onClick = {
                                    RuiHaptics.tick(view)
                                    draftModel = preset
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
                indication = null,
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
