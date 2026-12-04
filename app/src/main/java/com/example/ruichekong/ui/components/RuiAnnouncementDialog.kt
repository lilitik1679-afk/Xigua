package com.example.ruichekong.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.ruichekong.data.RuiAnnouncement
import com.example.ruichekong.data.RuiAnnouncementSection
import com.example.ruichekong.data.RuiAnnouncements
import com.example.ruichekong.ui.components.expressive.RuiShowroomDivider
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics

/**
 * 首次启动强制免责门禁弹窗：
 * - 不可点外侧关闭、返回键亦不可绕过（点击不同意或按返回均直接退出应用）；
 * - 点击「同意并进入应用」后写入持久化版本号，后续启动不再重复弹出。
 */
@Composable
fun RuiMandatoryDisclaimerGate(
    announcement: RuiAnnouncement,
    onAgree: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true, onBack = onDecline)

    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val blockInteraction = remember { MutableInteractionSource() }
    val scrollState = rememberScrollState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(30f)
            .background(Color.Black.copy(alpha = if (isDark) 0.78f else 0.56f))
            .clickable(
                interactionSource = blockInteraction,
                indication = null,
                onClick = {},
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(28.dp))
                .background(scheme.surfaceContainerLow)
                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.50f), RoundedCornerShape(28.dp)),
        ) {
            // 顶部标题栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(scheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RuiIcons.Shield,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = announcement.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (announcement.subtitle.isNotBlank()) {
                        Text(
                            text = announcement.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            RuiShowroomDivider(horizontalPadding = 0.dp)

            // 正文滚动区：结构化分节卡片排版
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnnouncementSectionsList(sections = announcement.sections)
            }

            RuiShowroomDivider(horizontalPadding = 0.dp)

            // 底部固定确认栏
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = {
                        RuiHaptics.confirm(view)
                        onAgree()
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(
                        text = announcement.primaryActionText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                announcement.secondaryActionText?.let { declineText ->
                    TextButton(
                        onClick = {
                            RuiHaptics.click(view)
                            onDecline()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp),
                    ) {
                        Text(
                            text = declineText,
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 通用系统公告弹窗（用于后续已启用的版本更新/维护公告，点击「我知道了」后记录已读不再重复弹出）。
 */
@Composable
fun RuiNoticeAnnouncementDialog(
    announcement: RuiAnnouncement,
    onDismiss: () -> Unit,
) {
    val scrollState = rememberScrollState()
    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = announcement.title,
        message = announcement.subtitle.ifBlank { null },
        confirmText = announcement.primaryActionText,
        onConfirm = onDismiss,
        dismissText = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnnouncementSectionsList(sections = announcement.sections)
        }
    }
}

/**
 * 「我的 → 免责声明与公告」只读查阅弹窗：
 * - 上方展示当前生效的系统公告（未发布新公告时显示预留占位状态）；
 * - 下方完整呈现免责声明与安全提示条款，随时可复查。
 */
@Composable
fun RuiAnnouncementCenterDialog(
    onDismiss: () -> Unit,
    extraNotices: List<RuiAnnouncement> = emptyList(),
) {
    val scheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()
    val notices = remember(extraNotices) { RuiAnnouncements.activeNotices(extraNotices) }

    RuiLiquidDialog(
        onDismissRequest = onDismiss,
        title = "免责声明与公告",
        message = null,
        confirmText = "关闭",
        onConfirm = onDismiss,
        dismissText = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 系统公告状态区（可扩展占位位）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = RuiIcons.Bell,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "系统公告",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (notices.isEmpty()) {
                    Text(
                        text = "当前暂无新的系统公告。后续版本适配说明与重要通知将在此展示。",
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    notices.forEach { notice ->
                        Text(
                            text = notice.title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurface,
                        )
                        notice.sections.forEach { sec ->
                            sec.paragraphs.forEach { para ->
                                Text(
                                    text = para,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = RuiAnnouncements.Disclaimer.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp),
            )

            AnnouncementSectionsList(sections = RuiAnnouncements.Disclaimer.sections)
        }
    }
}

@Composable
private fun AnnouncementSectionsList(
    sections: List<RuiAnnouncementSection>,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current

    sections.forEach { section ->
        val cardBg = if (section.highlighted) {
            scheme.errorContainer.copy(alpha = if (isDark) 0.34f else 0.52f)
        } else {
            scheme.surfaceContainer
        }
        val cardBorderColor = if (section.highlighted) {
            scheme.error.copy(alpha = if (isDark) 0.36f else 0.28f)
        } else {
            Color.Transparent
        }
        val indexBg = if (section.highlighted) {
            scheme.error.copy(alpha = if (isDark) 0.24f else 0.14f)
        } else {
            scheme.surfaceContainerHigh
        }
        val indexTextColor = if (section.highlighted) scheme.error else scheme.onSurfaceVariant
        val headingColor = if (section.highlighted) scheme.error else scheme.onSurface

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardBg)
                .then(
                    if (section.highlighted) {
                        Modifier.border(0.75.dp, cardBorderColor, RoundedCornerShape(16.dp))
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(indexBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = section.indexLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = indexTextColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Text(
                    text = section.heading,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = headingColor,
                )
            }

            section.paragraphs.forEachIndexed { idx, para ->
                val isLeadWarning = section.highlighted && idx == 0
                Text(
                    text = para,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 20.5.sp,
                        fontWeight = if (isLeadWarning) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (isLeadWarning) {
                        scheme.onSurface
                    } else {
                        scheme.onSurface.copy(alpha = 0.84f)
                    },
                )
            }
        }
    }
}
