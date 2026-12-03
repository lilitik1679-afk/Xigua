package com.example.ruichekong.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.example.ruichekong.R
import com.example.ruichekong.RuiXingApp

internal enum class WidgetFormat(
    val shortCode: String,
    val label: String,
    val receiver: Class<out RuiCarWidgetReceiver>,
    val nameRes: Int,
) {
    Dashboard("4x2", "4×2 主控", RuiCarWidgetReceiver::class.java, R.string.widget_dashboard_name),
    Strip("4x1", "4×1 快捷", RuiStripCarWidgetReceiver::class.java, R.string.widget_strip_name),
    Compact("2x2", "2×2 实车", RuiCompactCarWidgetReceiver::class.java, R.string.widget_compact_name),
}

open class RuiCarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RuiCarWidget()

    protected open val formatTag: String = "4x2"

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, javaClass))
            runCatching {
                RuiXingApp.from(context).diagnosticLogger.info("WIDGET", "packageReplaced type=$formatTag count=${ids.size}")
            }
            if (ids.isNotEmpty()) onUpdate(context, manager, ids)
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        runCatching {
            val bounds = appWidgetIds.take(4).joinToString(",") { id ->
                formatWidgetBounds(appWidgetManager.getAppWidgetOptions(id))
            }
            RuiXingApp.from(context).diagnosticLogger.info(
                "WIDGET",
                "onUpdate type=$formatTag count=${appWidgetIds.size} bounds=[$bounds]",
            )
        }
        // 桌面（含负一屏）每次重新加载组件都顺带自检后台同步链；数据仍新鲜时同步任务不会发起网络请求。
        RuiWidgetScheduler.onWidgetChanged(context, WidgetSyncSource.WidgetUpdate)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        runCatching {
            RuiXingApp.from(context).diagnosticLogger.info(
                "WIDGET",
                "optionsChanged type=$formatTag bounds=${formatWidgetBounds(newOptions)}",
            )
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        runCatching {
            RuiXingApp.from(context).diagnosticLogger.info("WIDGET", "onEnabled type=$formatTag")
        }
        RuiWidgetScheduler.onWidgetChanged(context, WidgetSyncSource.WidgetUpdate)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val hasAny = RuiCarWidgetUpdater.hasAnyActiveWidgets(context)
        runCatching {
            RuiXingApp.from(context).diagnosticLogger.info("WIDGET", "onDisabled type=$formatTag remainingAny=$hasAny")
        }
        if (!hasAny) RuiWidgetScheduler.cancelAll(context)
    }
}

class RuiStripCarWidgetReceiver : RuiCarWidgetReceiver() {
    override val formatTag: String = "4x1"
}

class RuiCompactCarWidgetReceiver : RuiCarWidgetReceiver() {
    override val formatTag: String = "2x2"
}

internal fun formatWidgetBounds(options: Bundle?): String {
    if (options == null) return "none"
    val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
    val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
    val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
    val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
    return "min=${minW}x${minH}dp/max=${maxW}x${maxH}dp"
}

internal fun resolveDefaultHomeLauncherPackage(context: Context): String = runCatching {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val pm = context.packageManager
    val resolved = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }
    resolved?.activityInfo?.packageName?.takeIf { it.isNotBlank() } ?: "unknown"
}.getOrDefault("unknown")
