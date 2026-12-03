package com.example.ruichekong.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.example.ruichekong.R

internal enum class WidgetFormat(val label: String, val receiver: Class<out RuiCarWidgetReceiver>, val nameRes: Int) {
    Dashboard("4×2 主控", RuiCarWidgetReceiver::class.java, R.string.widget_dashboard_name),
    Strip("4×1 快捷", RuiStripCarWidgetReceiver::class.java, R.string.widget_strip_name),
    Compact("2×2 实车", RuiCompactCarWidgetReceiver::class.java, R.string.widget_compact_name),
}

open class RuiCarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RuiCarWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, javaClass))
            if (ids.isNotEmpty()) onUpdate(context, manager, ids)
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        // 桌面（含负一屏）每次重新加载组件都顺带自检后台同步链；数据仍新鲜时同步任务不会发起网络请求。
        RuiWidgetScheduler.onWidgetChanged(context, WidgetSyncSource.WidgetUpdate)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        RuiWidgetScheduler.onWidgetChanged(context, WidgetSyncSource.WidgetUpdate)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (!RuiCarWidgetUpdater.hasAnyActiveWidgets(context)) RuiWidgetScheduler.cancelAll(context)
    }
}

class RuiStripCarWidgetReceiver : RuiCarWidgetReceiver()
class RuiCompactCarWidgetReceiver : RuiCarWidgetReceiver()
