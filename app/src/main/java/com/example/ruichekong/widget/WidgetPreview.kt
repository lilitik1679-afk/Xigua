package com.example.ruichekong.widget

import android.appwidget.AppWidgetHostView
import android.content.res.Configuration
import android.util.Log
import android.view.View
import android.widget.RemoteViews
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

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@Composable
internal fun WidgetPreview(
    state: WidgetContentState,
    format: WidgetFormat,
    dark: Boolean,
    onOpenControl: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val themed = remember(context, configuration, dark) {
        val config = Configuration(configuration)
        val nightMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        context.createConfigurationContext(config)
    }
    val composer = remember(themed) { GlanceRemoteViews() }
    val notice = currentWidgetNotice(state.snapshot)
    val shape = RoundedCornerShape(if (format == WidgetFormat.Strip) 22.dp else 24.dp)
    val bounds = when (format) {
        WidgetFormat.Strip -> Modifier.fillMaxWidth().height(64.dp)
        WidgetFormat.Compact -> Modifier.size(160.dp)
        WidgetFormat.Dashboard -> Modifier.fillMaxWidth().height(168.dp)
    }
    BoxWithConstraints(bounds.clip(shape), contentAlignment = Alignment.Center) {
        val size = DpSize(maxWidth, maxHeight)
        var remote by remember(themed, size) { mutableStateOf<RemoteViews?>(null) }
        var failed by remember(themed, size, state) { mutableStateOf(false) }
        LaunchedEffect(composer, size, state, notice) {
            try {
                remote = withContext(Dispatchers.Default) {
                    composer.compose(themed, size) { WidgetCard(state, notice, interactive = false) }.remoteViews
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("RuiWidget", "小组件预览生成失败", e)
                runCatching {
                    RuiXingApp.from(context).diagnosticLogger.error(
                        "WIDGET",
                        "inAppPreview failed format=${format.shortCode} size=${size.width.value.toInt()}x${size.height.value.toInt()}dp dark=$dark model=${state.snapshot.carModel.id} paint=${state.snapshot.carPaint.name}",
                        e,
                    )
                }
                failed = true
            }
        }
        val layout = remote
        if (failed || layout == null) {
            Text(if (failed) "预览暂不可用" else "正在生成预览…", style = MaterialTheme.typography.bodySmall)
        } else {
            AndroidView(
                factory = { AppWidgetHostView(themed).apply {
                    setPadding(0, 0, 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                } },
                modifier = Modifier.fillMaxSize(),
                update = { host ->
                    if (host.tag !== layout) {
                        host.updateAppWidget(layout)
                        host.tag = layout
                    }
                },
            )
        }
        Box(Modifier.fillMaxSize().semantics { contentDescription = "${state.snapshot.vehicleName}小组件预览" }
            .clickable(role = Role.Button, onClickLabel = "打开车控") {
                RuiHaptics.click(view)
                if (onOpenControl != null) {
                    onOpenControl()
                } else {
                    runCatching { context.startActivity(MainActivity.openControlIntent(context)) }
                }
            })
    }
}
