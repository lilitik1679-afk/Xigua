package com.example.ruichekong.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.LifecycleOwner

internal fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

/**
 * 优先弹出系统原生的「忽略电池优化 / 允许后台运行」授权弹窗；
 * 设备不支持直弹时依次回退到系统电池优化列表与应用详情页。
 */
internal fun requestIgnoreBatteryOptimizations(context: Context, alreadyIgnoring: Boolean) {
    val packageUri = Uri.parse("package:${context.packageName}")
    val candidates = buildList {
        if (!alreadyIgnoring) add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri))
        add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
    }
    for (intent in candidates) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            Log.w("RuiPerm", "设备不支持该电池设置入口")
        } catch (_: SecurityException) {
            Log.w("RuiPerm", "系统拒绝打开该电池设置入口")
        }
    }
}

internal tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}
