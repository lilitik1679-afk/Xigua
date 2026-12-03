package com.example.ruichekong.ui.components.glass

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.ruichekong.ui.components.expressive.ruiTactileBorderBrush
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiSpacing

/**
 * 全局统一同窗口圆角弹窗（原生 Compose 零着色器表面 + 32dp 同心大圆角 + 原生 M3E 操作按钮，零阴影）。
 */
@Composable
fun RuiLiquidDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    confirmText: String = "确认",
    onConfirm: (() -> Unit)? = null,
    dismissText: String? = "取消",
    onDismissAction: (() -> Unit)? = onDismissRequest,
    confirmLoading: Boolean = false,
    dismissOnClickOutside: Boolean = true,
    visible: () -> Boolean = { true },
    bodyContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val overlayHost = LocalRuiOverlayHost.current

    val overlayContent: @Composable () -> Unit = {
        if (visible()) {
            RuiLiquidDialogSurface(
                onDismissRequest = onDismissRequest,
                title = title,
                modifier = modifier,
                message = message,
                confirmText = confirmText,
                onConfirm = onConfirm,
                dismissText = dismissText,
                onDismissAction = onDismissAction,
                confirmLoading = confirmLoading,
                dismissOnClickOutside = dismissOnClickOutside,
                bodyContent = bodyContent,
            )
        }
    }

    if (overlayHost != null) {
        val entry = remember { RuiOverlayEntry(overlayContent) }
        SideEffect {
            entry.content = overlayContent
        }
        DisposableEffect(overlayHost, entry) {
            overlayHost.entries.add(entry)
            onDispose { overlayHost.entries.remove(entry) }
        }
    } else {
        overlayContent()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RuiLiquidDialogSurface(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier,
    message: String?,
    confirmText: String,
    onConfirm: (() -> Unit)?,
    dismissText: String?,
    onDismissAction: (() -> Unit)?,
    confirmLoading: Boolean,
    dismissOnClickOutside: Boolean,
    bodyContent: (@Composable ColumnScope.() -> Unit)?,
) {
    val dialogShape = remember { RoundedCornerShape(RuiGlassSpec.Dialog.CornerRadius) }
    val isDark = LocalDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val surfaceColor = if (isDark) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest
    val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }
    val scrimColor = scheme.scrim.copy(alpha = if (isDark) 0.52f else 0.28f)

    BackHandler(enabled = !confirmLoading) {
        onDismissRequest()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scrimColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = dismissOnClickOutside && !confirmLoading,
                onClick = onDismissRequest,
            )
            .imePadding()
            .padding(horizontal = RuiSpacing.lg, vertical = RuiSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .widthIn(max = 392.dp)
                .clip(dialogShape)
                .background(surfaceColor)
                .border(0.75.dp, borderBrush, dialogShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .verticalScroll(rememberScrollState())
                .padding(RuiSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(RuiSpacing.md),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface,
            )

            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }

            if (bodyContent != null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(RuiSpacing.sm),
                    content = bodyContent,
                )
            }

            if (dismissText != null || onConfirm != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = RuiSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(RuiSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dismissText != null && onDismissAction != null) {
                        FilledTonalButton(
                            onClick = onDismissAction,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            enabled = !confirmLoading,
                            shapes = ButtonDefaults.shapes(),
                            elevation = ButtonDefaults.filledTonalButtonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                                focusedElevation = 0.dp,
                                hoveredElevation = 0.dp,
                            ),
                        ) {
                            Text(
                                text = dismissText,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (onConfirm != null) {
                        Button(
                            onClick = onConfirm,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            enabled = !confirmLoading,
                            shapes = ButtonDefaults.shapes(),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 0.dp,
                                pressedElevation = 0.dp,
                                focusedElevation = 0.dp,
                                hoveredElevation = 0.dp,
                            ),
                        ) {
                            if (confirmLoading) {
                                LoadingIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = scheme.onPrimary,
                                )
                            } else {
                                Text(
                                    text = confirmText,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
