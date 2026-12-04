package com.example.ruichekong.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ruichekong.data.NotificationCategory
import com.example.ruichekong.data.NotificationCenterState
import com.example.ruichekong.data.RuiNotificationItem
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.ui.components.expressive.RuiConnectedSelectorRow
import com.example.ruichekong.ui.components.expressive.ruiPressScale
import com.example.ruichekong.ui.components.expressive.ruiTactileBorderBrush
import com.example.ruichekong.ui.components.expressive.ruiTactileSurfaceBrush
import com.example.ruichekong.ui.components.glass.RuiLiquidDialog
import com.example.ruichekong.ui.components.icons.RuiIcons
import com.example.ruichekong.ui.theme.LocalDarkTheme
import com.example.ruichekong.ui.theme.RuiHaptics

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NotificationCenterScreen(
    isDemoMode: Boolean,
    repository: VehicleRepository?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    val notifState by if (repository != null) {
        repository.notifications.collectAsState()
    } else {
        remember { mutableStateOf(NotificationCenterState()) }
    }

    var selectedCategory by rememberSaveable { mutableStateOf(NotificationCategory.VehicleAlert) }
    var inspectingItem by remember { mutableStateOf<RuiNotificationItem?>(null) }

    LaunchedEffect(repository) {
        repository?.refreshNotifications(force = false)
    }

    val categoryLabels = remember(notifState.tspUnreadCount, notifState.inboxUnreadCount) {
        listOf(
            if (notifState.tspUnreadCount > 0) "车辆告警 (${notifState.tspUnreadCount.coerceAtMost(99)})" else "车辆告警",
            if (notifState.inboxUnreadCount > 0) "官方消息 (${notifState.inboxUnreadCount.coerceAtMost(99)})" else "官方消息",
            "控车记录",
        )
    }
    val currentItems = notifState.itemsFor(selectedCategory)
    val pullRefreshState = rememberPullToRefreshState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.surface),
    ) {
        // 顶栏：返回 + 标题 + 刷新/全部已读
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val backInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .ruiPressScale(backInteraction, pressedScale = 0.92f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = backInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.click(view)
                            onBack()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RuiIcons.ArrowBack,
                    contentDescription = "返回",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }

            Text(
                text = "消息通知",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            )

            if (selectedCategory == NotificationCategory.Inbox && notifState.inboxUnreadCount > 0) {
                TextButton(
                    onClick = {
                        RuiHaptics.click(view)
                        repository?.markAllInboxRead()
                    },
                    modifier = Modifier.heightIn(min = 40.dp),
                ) {
                    Text(
                        text = "全部已读",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            val refreshInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .ruiPressScale(refreshInteraction, pressedScale = 0.92f, enabled = !notifState.isLoading)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = refreshInteraction,
                        indication = null,
                        enabled = !notifState.isLoading,
                        role = Role.Button,
                        onClick = {
                            RuiHaptics.click(view)
                            repository?.refreshNotifications(force = true)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (notifState.isLoading) {
                    LoadingIndicator(
                        modifier = Modifier.size(18.dp),
                        color = scheme.primary,
                    )
                } else {
                    Icon(
                        imageVector = RuiIcons.Refresh,
                        contentDescription = "刷新消息",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // 三分组切换条
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 6.dp),
        ) {
            RuiConnectedSelectorRow(
                options = categoryLabels,
                selectedIndex = selectedCategory.ordinal,
                onSelect = { idx ->
                    val next = NotificationCategory.entries[idx]
                    if (next != selectedCategory) {
                        RuiHaptics.tick(view)
                        selectedCategory = next
                    }
                },
            )
        }

        if (isDemoMode) {
            Text(
                text = "当前为演示模式示例消息，登录奇瑞账号后自动同步云端通知与控车记录。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        val err = notifState.errorFor(selectedCategory)
        if (!err.isNullOrBlank() && currentItems.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.errorContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        RuiHaptics.click(view)
                        repository?.refreshNotifications(force = true)
                    },
                ) {
                    Text(
                        text = "重试",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onErrorContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = notifState.isLoading,
            onRefresh = {
                RuiHaptics.tick(view)
                repository?.refreshNotifications(force = true)
            },
            state = pullRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullRefreshState,
                    isRefreshing = notifState.isLoading,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = scheme.surfaceContainerHigh,
                    color = scheme.primary,
                )
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (currentItems.isEmpty() && !notifState.isLoading) {
                if (!err.isNullOrBlank()) {
                    NotificationErrorState(
                        category = selectedCategory,
                        errorMessage = err,
                        onRetry = {
                            RuiHaptics.click(view)
                            repository?.refreshNotifications(force = true)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                    )
                } else {
                    NotificationEmptyState(
                        category = selectedCategory,
                        onRefresh = {
                            RuiHaptics.click(view)
                            repository?.refreshNotifications(force = true)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 18.dp,
                        end = 18.dp,
                        top = 6.dp,
                        bottom = 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items = currentItems,
                        key = { index, item -> "${item.category.name}_${item.id}_$index" },
                    ) { _, item ->
                        NotificationItemCard(
                            item = item,
                            onClick = {
                                RuiHaptics.click(view)
                                if (!item.isRead) {
                                    repository?.markNotificationRead(item)
                                }
                                inspectingItem = item
                            },
                        )
                    }
                    if (notifState.hasNextFor(selectedCategory)) {
                        item(key = "loadMore_${selectedCategory.name}") {
                            val loadingMore = notifState.loadingMoreCategory == selectedCategory
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        if (!loadingMore) {
                                            RuiHaptics.click(view)
                                            repository?.loadMoreNotifications(selectedCategory)
                                        }
                                    },
                                    enabled = !loadingMore && !notifState.isLoading,
                                    modifier = Modifier.heightIn(min = 44.dp),
                                    shapes = ButtonDefaults.shapes(),
                                    elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
                                ) {
                                    if (loadingMore) {
                                        LoadingIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = scheme.onSecondaryContainer,
                                        )
                                    } else {
                                        Text(
                                            text = "加载更多",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item(key = "navBottomSpacer") {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }
        }
    }

    inspectingItem?.let { detail ->
        RuiLiquidDialog(
            onDismissRequest = { inspectingItem = null },
            title = detail.title,
            message = buildString {
                append(detail.category.label)
                if (!detail.statusTag.isNullOrBlank()) {
                    append(" · ")
                    append(detail.statusTag)
                }
                if (detail.timeText.isNotBlank()) {
                    append(" · ")
                    append(detail.timeText)
                }
            },
            dismissText = "关闭",
            onDismissAction = { inspectingItem = null },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = detail.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun NotificationItemCard(
    item: RuiNotificationItem,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    val surfaceBrush = remember(scheme, isDark) { ruiTactileSurfaceBrush(scheme, isDark, elevated = true) }
    val borderBrush = remember(scheme, isDark) { ruiTactileBorderBrush(scheme, isDark) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .ruiPressScale(interaction, pressedScale = 0.98f)
            .clip(shape)
            .background(surfaceBrush)
            .border(0.75.dp, borderBrush, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!item.isRead) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(scheme.error),
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (item.isRead) FontWeight.Medium else FontWeight.SemiBold,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (item.timeText.isNotBlank()) {
                Text(
                    text = item.timeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (item.content.isNotBlank()) {
            val previewText = remember(item.content) {
                item.content.replace(Regex("\\n+"), " ").trim()
            }
            Text(
                text = previewText,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val tag = item.statusTag
        if (!tag.isNullOrBlank()) {
            val isFail = tag.contains("失败") || tag.contains("超时") || tag.contains("异常")
            val isSuccess = tag == "成功" || tag == "已执行"
            val chipBg = when {
                isFail -> scheme.errorContainer
                isSuccess -> scheme.tertiaryContainer
                else -> scheme.surfaceContainerHighest
            }
            val chipFg = when {
                isFail -> scheme.onErrorContainer
                isSuccess -> scheme.onTertiaryContainer
                else -> scheme.onSurfaceVariant
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(chipBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelSmall,
                    color = chipFg,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NotificationEmptyState(
    category: NotificationCategory,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = RuiIcons.Bell,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "暂无${category.label}",
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = when (category) {
                NotificationCategory.VehicleAlert -> "车辆告警、门窗异常与充电提醒会在此汇总"
                NotificationCategory.Inbox -> "奇瑞官方账号消息与系统通知会显示在这里"
                NotificationCategory.OperateLog -> "近期的远程控车操作与执行结果会记录于此"
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        FilledTonalButton(
            onClick = onRefresh,
            modifier = Modifier.heightIn(min = 44.dp),
            shapes = ButtonDefaults.shapes(),
            elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            Text("刷新查看", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NotificationErrorState(
    category: NotificationCategory,
    errorMessage: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(scheme.errorContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = RuiIcons.Bell,
                contentDescription = null,
                tint = scheme.onErrorContainer,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "${category.label}加载失败",
            style = MaterialTheme.typography.titleSmall,
            color = scheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        FilledTonalButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 44.dp),
            shapes = ButtonDefaults.shapes(),
            elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            Text("重新加载", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        }
    }
}
