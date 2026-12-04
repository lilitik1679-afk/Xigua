package com.example.ruichekong.widget

import android.content.Context
import android.content.res.Configuration
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import com.example.ruichekong.MainActivity
import com.example.ruichekong.RuiXingApp
import com.example.ruichekong.data.WidgetContentState
import com.example.ruichekong.ui.theme.RuiHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

private data class WidgetPreviewExactKey(
    val format: WidgetFormat,
    val widthDp: Int,
    val heightDp: Int,
    val dark: Boolean,
    val state: WidgetContentState,
    val notice: String?,
)

private data class WidgetPreviewSlotKey(
    val format: WidgetFormat,
    val widthDp: Int,
    val heightDp: Int,
    val dark: Boolean,
)

/**
 * 内存级小组件预览缓存：
 * - 切回「小组件」页、切换 4×2 / 4×1 / 2×2 尺寸或微调车况时，首帧直接复用缓存 RemoteViews，彻底消除「正在生成预览…」闪屏；
 * - 仅存内存，随进程生命周期释放。
 */
private object WidgetPreviewCache {
    private val exact = ConcurrentHashMap<WidgetPreviewExactKey, RemoteViews>()
    private val latestBySlot = ConcurrentHashMap<WidgetPreviewSlotKey, RemoteViews>()

    fun peekExact(key: WidgetPreviewExactKey): RemoteViews? = exact[key]

    fun peekFallback(slotKey: WidgetPreviewSlotKey): RemoteViews? = latestBySlot[slotKey]

    fun put(key: WidgetPreviewExactKey, slotKey: WidgetPreviewSlotKey, views: RemoteViews) {
        if (exact.size >= 18) exact.clear()
        if (latestBySlot.size >= 12) latestBySlot.clear()
        exact[key] = views
        latestBySlot[slotKey] = views
    }
}

private fun mountRemoteViewsPreview(
    container: FrameLayout,
    context: Context,
    layout: RemoteViews,
): Boolean = runCatching {
    val inflated = layout.apply(context, container)
    container.removeAllViews()
    container.addView(
        inflated,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
    true
}.onFailure { err ->
    Log.e("RuiWidget", "小组件预览视图挂载失败", err)
    runCatching {
        RuiXingApp.from(context).diagnosticLogger.error("WIDGET", "inAppPreview mount failed", err)
    }
}.getOrDefault(false)

private fun previewSizeFor(format: WidgetFormat, stageWidth: Dp): DpSize = when (format) {
    WidgetFormat.Strip -> DpSize(stageWidth, 64.dp)
    WidgetFormat.Compact -> DpSize(160.dp, 160.dp)
    WidgetFormat.Dashboard -> DpSize(stageWidth, 168.dp)
}

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@Composable
internal fun WidgetPreview(
    state: WidgetContentState,
    format: WidgetFormat,
    dark: Boolean,
    isActive: Boolean = true,
    onOpenControl: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val scheme = MaterialTheme.colorScheme
    val themed = remember(context, configuration, dark) {
        val config = Configuration(configuration)
        val nightMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        context.createConfigurationContext(config)
    }
    val composer = remember(themed) { GlanceRemoteViews() }
    val notice = currentWidgetNotice(state.snapshot)
    val shape = RoundedCornerShape(if (format == WidgetFormat.Strip) 22.dp else 24.dp)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val stageWidth = maxWidth
        val size = previewSizeFor(format, stageWidth)
        val widthInt = size.width.value.roundToInt()
        val heightInt = size.height.value.roundToInt()
        val exactKey = remember(format, widthInt, heightInt, dark, state, notice) {
            WidgetPreviewExactKey(format, widthInt, heightInt, dark, state, notice)
        }
        val slotKey = remember(format, widthInt, heightInt, dark) {
            WidgetPreviewSlotKey(format, widthInt, heightInt, dark)
        }

        // 首帧直接命中精确缓存或同尺寸最近一帧，杜绝切页/切尺寸时清零闪烁
        var remote by remember(slotKey) {
            mutableStateOf(
                WidgetPreviewCache.peekExact(exactKey) ?: WidgetPreviewCache.peekFallback(slotKey),
            )
        }
        var failed by remember(exactKey) { mutableStateOf(false) }

        LaunchedEffect(composer, exactKey, isActive) {
            if (!isActive) return@LaunchedEffect
            val cached = WidgetPreviewCache.peekExact(exactKey)
            if (cached != null) {
                remote = cached
                failed = false
            } else {
                try {
                    val built = withContext(Dispatchers.Default) {
                        composer.compose(themed, size) { WidgetCard(state, notice, interactive = false) }.remoteViews
                    }
                    WidgetPreviewCache.put(exactKey, slotKey, built)
                    remote = built
                    failed = false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("RuiWidget", "小组件预览生成失败", e)
                    runCatching {
                        RuiXingApp.from(context).diagnosticLogger.error(
                            "WIDGET",
                            "inAppPreview failed format=${format.shortCode} size=${widthInt}x${heightInt}dp dark=$dark model=${state.snapshot.carModel.id} paint=${state.snapshot.carPaint.name}",
                            e,
                        )
                    }
                    failed = true
                }
            }

            // 静默预热其余两个尺寸，点击切换 4×2 / 4×1 / 2×2 时实现 0ms 无闪直出
            for (sibling in WidgetFormat.entries) {
                if (sibling == format) continue
                val siblingSize = previewSizeFor(sibling, stageWidth)
                val sw = siblingSize.width.value.roundToInt()
                val sh = siblingSize.height.value.roundToInt()
                val siblingExact = WidgetPreviewExactKey(sibling, sw, sh, dark, state, notice)
                if (WidgetPreviewCache.peekExact(siblingExact) != null) continue
                val siblingSlot = WidgetPreviewSlotKey(sibling, sw, sh, dark)
                runCatching {
                    val siblingViews = withContext(Dispatchers.Default) {
                        composer.compose(themed, siblingSize) { WidgetCard(state, notice, interactive = false) }.remoteViews
                    }
                    WidgetPreviewCache.put(siblingExact, siblingSlot, siblingViews)
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                }
            }
        }

        val bounds = when (format) {
            WidgetFormat.Strip -> Modifier.fillMaxWidth().height(64.dp)
            WidgetFormat.Compact -> Modifier.size(160.dp)
            WidgetFormat.Dashboard -> Modifier.fillMaxWidth().height(168.dp)
        }
        Box(bounds.clip(shape), contentAlignment = Alignment.Center) {
            val layout = remote
            when {
                layout != null && !failed -> {
                    key(themed, format) {
                        AndroidView(
                            factory = {
                                // 使用原生 FrameLayout + RemoteViews.apply 挂载本包预览，彻底规避华为/EMUI Android 12
                                // AppWidgetHostView.getRemoteContext 读取空 AppWidgetProviderInfo.providerInfo 导致的 NPE 闪退
                                FrameLayout(themed).apply {
                                    setPadding(0, 0, 0, 0)
                                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                                    if (mountRemoteViewsPreview(this, themed, layout)) {
                                        tag = layout
                                    } else {
                                        post { failed = true }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                            update = { host ->
                                if (host.tag !== layout) {
                                    if (mountRemoteViewsPreview(host, themed, layout)) {
                                        host.tag = layout
                                    } else {
                                        host.post { failed = true }
                                    }
                                }
                            },
                        )
                    }
                }
                failed -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(scheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "预览暂不可用",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    // 仅首次冷启几十毫秒内展示静默同圆角占位底色，不闪现「正在生成预览…」提示字样
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(scheme.surfaceContainerHigh),
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = "${state.snapshot.vehicleName}小组件预览" }
                    .clickable(role = Role.Button, onClickLabel = "打开车控") {
                        RuiHaptics.click(view)
                        if (onOpenControl != null) {
                            onOpenControl()
                        } else {
                            runCatching { context.startActivity(MainActivity.openControlIntent(context)) }
                        }
                    },
            )
        }
    }
}
