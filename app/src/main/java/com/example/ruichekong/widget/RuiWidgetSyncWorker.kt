package com.example.ruichekong.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.glance.appwidget.action.ActionCallback
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.chery.sdk.AuthExpiredException
import com.chery.sdk.CacheMode
import com.chery.sdk.RateLimitException
import com.example.ruichekong.RuiXingApp
import com.example.ruichekong.data.DemoVehicleFactory
import com.example.ruichekong.data.RuiUserSettings
import com.example.ruichekong.data.sanitizeVehicleState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** 触发一次小组件车况同步的来源。 */
internal enum class WidgetSyncSource { Periodic, Alarm, WidgetUpdate, Boot, Manual }

internal enum class WidgetSyncDecision { Proceed, SkipDisabled, SkipNoWidgets, SkipRateLimited, SkipFresh, SkipManualCooldown }

private const val MANUAL_COOLDOWN_MS = 15_000L
private const val AUTO_COLLISION_WINDOW_MS = 60_000L
private const val QUICK_FRESH_MS = 5 * 60_000L
private const val MIN_FRESH_MS = 10 * 60_000L
private const val CHARGING_FRESH_MS = 4 * 60_000L
private const val CHARGING_ALARM_INTERVAL_MINUTES = 5

/**
 * 同步闸门（纯函数，便于单元测试）：
 * - 云端限流冷却期内，手动与自动一律不请求，尊重上游 429；
 * - 手动刷新 15 秒内只受理一次；
 * - 自动通道要求已开启后台同步、桌面上确有小组件，并用 60 秒防撞与数据新鲜度避免重复请求；
 * - 充电中自动通道新鲜度阈值缩至 4 分钟，充完电立即回落至常规间隔。
 */
internal fun evaluateWidgetSyncDecision(
    source: WidgetSyncSource,
    autoSyncEnabled: Boolean,
    hasActiveWidgets: Boolean,
    intervalMinutes: Int,
    fetchedAtMs: Long,
    lastAttemptMs: Long,
    rateLimitUntilMs: Long,
    nowMs: Long,
    isCharging: Boolean = false,
): WidgetSyncDecision {
    if (nowMs < rateLimitUntilMs) return WidgetSyncDecision.SkipRateLimited
    if (source == WidgetSyncSource.Manual) {
        return if (nowMs - lastAttemptMs < MANUAL_COOLDOWN_MS) WidgetSyncDecision.SkipManualCooldown else WidgetSyncDecision.Proceed
    }
    if (!autoSyncEnabled) return WidgetSyncDecision.SkipDisabled
    if (!hasActiveWidgets) return WidgetSyncDecision.SkipNoWidgets
    if (nowMs - lastAttemptMs < AUTO_COLLISION_WINDOW_MS) return WidgetSyncDecision.SkipFresh
    val threshold = when {
        source == WidgetSyncSource.Boot || source == WidgetSyncSource.WidgetUpdate -> QUICK_FRESH_MS
        isCharging -> CHARGING_FRESH_MS
        else -> (intervalMinutes * 60_000L * 4 / 5).coerceAtLeast(MIN_FRESH_MS)
    }
    if (fetchedAtMs > 0 && nowMs - fetchedAtMs < threshold) return WidgetSyncDecision.SkipFresh
    return WidgetSyncDecision.Proceed
}

/**
 * 桌面小组件车况同步 Worker。
 * 由 WorkManager 周期任务、Doze 维护窗闹钟、开机恢复、桌面重新加载与 4×4 一键刷新共同触发，
 * 应用进程被清理后依然可以独立完成「读缓存 → 请求云端 → 落盘 → 刷新桌面」。
 */
class RuiWidgetSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val app = RuiXingApp.from(context)
        val sdk = app.cherySdk
        val store = app.preferencesStore
        val source = inputData.getString(RuiWidgetScheduler.KEY_SOURCE)
            ?.let { name -> WidgetSyncSource.entries.firstOrNull { it.name == name } }
            ?: WidgetSyncSource.Periodic
        val manual = source == WidgetSyncSource.Manual
        val settings = store.loadSettings()
        val hasWidgets = RuiCarWidgetUpdater.hasAnyActiveWidgets(context)
        val loggedIn = sdk.session.hasNtspSdk ||
            sdk.session.appAccessToken.isNotBlank() ||
            sdk.session.refreshToken.isNotBlank() ||
            sdk.session.hasZhiyun
        val snapshot = store.loadWidgetSnapshot()

        if (!loggedIn) {
            if (manual && hasWidgets) refreshDemoSnapshot(app, settings)
            else RuiWidgetScheduler.cancelBackground(context)
            return Result.success()
        }

        val snapshotCharging = !snapshot.isDemo && snapshot.powertrain != com.example.ruichekong.data.PowertrainType.ICE && snapshot.isCharging
        // 自检后台同步链（不重置已有周期计时），随后按闸门决定是否真正请求云端。
        RuiWidgetScheduler.syncSchedule(context, settings, isCharging = snapshotCharging)
        val meta = store.loadSyncMeta()
        val now = System.currentTimeMillis()
        val decision = evaluateWidgetSyncDecision(
            source = source,
            autoSyncEnabled = settings.widgetAutoSyncActive,
            hasActiveWidgets = hasWidgets,
            intervalMinutes = settings.widgetRefreshMinutes,
            fetchedAtMs = if (snapshot.isDemo) 0L else snapshot.fetchedAtMs,
            lastAttemptMs = meta.lastAttemptMs,
            rateLimitUntilMs = meta.rateLimitUntilMs,
            nowMs = now,
            isCharging = snapshotCharging,
        )
        when (decision) {
            WidgetSyncDecision.SkipDisabled, WidgetSyncDecision.SkipNoWidgets -> {
                app.diagnosticLogger.info("WIDGET_SYNC", "skip source=${source.name} decision=${decision.name} hasWidgets=$hasWidgets auto=${settings.widgetAutoSyncActive}")
                RuiWidgetScheduler.cancelBackground(context)
                return Result.success()
            }
            WidgetSyncDecision.SkipRateLimited -> {
                app.diagnosticLogger.warn("WIDGET_SYNC", "skip source=${source.name} decision=SkipRateLimited")
                if (manual) notify(app, snapshot.vehicleKey, snapshot.isDemo, "刷新过于频繁，请稍后再试", 6_000L)
                RuiWidgetScheduler.scheduleNextAlarm(context, settings.widgetRefreshMinutes, meta.rateLimitUntilMs)
                return Result.success()
            }
            WidgetSyncDecision.SkipManualCooldown -> {
                notify(app, snapshot.vehicleKey, snapshot.isDemo, "刚刚已刷新", 4_000L)
                return Result.success()
            }
            WidgetSyncDecision.SkipFresh -> return Result.success()
            WidgetSyncDecision.Proceed -> Unit
        }

        store.recordSyncAttempt(now)
        val startMs = SystemClock.elapsedRealtime()
        app.diagnosticLogger.info("WIDGET_SYNC", "start source=${source.name} hasWidgets=$hasWidgets")
        return try {
            var vehicle = store.loadSelectedVehicle()
                ?: sdk.getVehicles(false).firstOrNull()?.also { store.saveSelectedVehicle(it) }
                ?: return Result.success()
            if (vehicle.platform == com.chery.sdk.PlatformKind.LEGACY_TSP_V2 && !vehicle.supportControl) {
                runCatching { sdk.getVehicles(true) }.getOrNull()
                    ?.firstOrNull { it.vin == vehicle.vin }
                    ?.also { upgraded ->
                        vehicle = upgraded
                        store.saveSelectedVehicle(upgraded)
                    }
            }
            sdk.registerVehicle(vehicle)
            if (manual) notify(app, vehicle.vinKey, false, "正在刷新…", 20_000L)
            // 小组件不展示位置，后台拉取不请求定位，减少耗时与流量。
            val fresh = sdk.getState(vehicle.vin, CacheMode.LIVE, false)?.let(::sanitizeVehicleState)
            if (fresh != null) {
                store.clearRateLimit()
                store.saveLastVehicleState(vehicle, fresh, settings, isDemo = false)
                app.vehicleRepository.applyBackgroundState(vehicle, fresh)
                if (settings.widgetAutoSyncActive && hasWidgets) {
                    RuiWidgetScheduler.scheduleNextAlarm(
                        context = context,
                        intervalMinutes = settings.widgetRefreshMinutes,
                        isCharging = fresh.isCharging,
                    )
                }
                if (manual) notify(app, vehicle.vinKey, false, "车况已更新", 4_000L, refresh = false)
                RuiCarWidgetUpdater.requestUpdate(context)
                app.diagnosticLogger.info(
                    "WIDGET_SYNC",
                    "ok source=${source.name} vin=${vehicle.vinMasked} elapsedMs=${SystemClock.elapsedRealtime() - startMs} soc=${fresh.socPercent} fuel=${fresh.fuelPercent} chg=${fresh.isCharging} lock=${fresh.doorLocked}",
                )
            } else {
                app.diagnosticLogger.warn("WIDGET_SYNC", "emptyState source=${source.name} vin=${vehicle.vinMasked} elapsedMs=${SystemClock.elapsedRealtime() - startMs}")
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: RateLimitException) {
            // 严禁立即重试：持久化冷却截止时间，并把下一次唤醒顺延到冷却之后。
            val until = System.currentTimeMillis() + e.retryAfterMs.coerceAtLeast(60_000L)
            store.recordRateLimitUntil(until)
            Log.w("RuiWidgetSync", "云端限流，冷却至 $until")
            app.diagnosticLogger.warn("WIDGET", "后台同步触发限流 source=${source.name} retryAfterMs=${e.retryAfterMs}")
            if (manual) notify(app, snapshot.vehicleKey, snapshot.isDemo, "刷新过于频繁，请稍后再试", 6_000L)
            RuiWidgetScheduler.scheduleNextAlarm(context, settings.widgetRefreshMinutes, until)
            Result.success()
        } catch (e: AuthExpiredException) {
            app.diagnosticLogger.error("WIDGET", "后台同步鉴权异常 source=${source.name}", e)
            val msg = if (e.message?.contains("attachLegacyV2Capture") == true) {
                "二代平台凭证缺失，请打开西瓜重新用奇瑞账号登录"
            } else {
                "登录已过期，请打开西瓜重新登录"
            }
            notify(app, snapshot.vehicleKey, snapshot.isDemo, msg, 10 * 60_000L)
            Result.success()
        } catch (e: Exception) {
            Log.w("RuiWidgetSync", "后台车况同步失败（${e.javaClass.simpleName}）")
            app.diagnosticLogger.error("WIDGET", "后台同步失败 source=${source.name}", e)
            if (manual) {
                notify(app, snapshot.vehicleKey, snapshot.isDemo, "暂时无法刷新，请稍后再试", 6_000L)
                Result.success()
            } else if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    private suspend fun notify(
        app: RuiXingApp,
        vehicleKey: String,
        isDemo: Boolean,
        text: String,
        durationMs: Long,
        refresh: Boolean = true,
    ) {
        // 仅在没有控车回执占用时才写提示，避免覆盖「正在锁车…」之类的进度。
        val written = app.preferencesStore.setWidgetNotice(vehicleKey, isDemo, text, durationMs, onlyIfIdle = true)
        if (written && refresh) RuiCarWidgetUpdater.requestUpdate(applicationContext)
    }

    /** 未登录时手动刷新：只刷新演示快照的时间，演示车辆当前状态保持不变。 */
    private suspend fun refreshDemoSnapshot(app: RuiXingApp, settings: RuiUserSettings) {
        val ui = app.vehicleRepository.uiState.value
        val vehicle = ui.selectedVehicle?.takeIf { ui.isDemoMode } ?: DemoVehicleFactory.vehicleFor(settings.demoPowertrain)
        val state = (ui.vehicleState?.takeIf { ui.isDemoMode } ?: DemoVehicleFactory.stateFor(settings.demoPowertrain))
            .copy(fetchedAtMs = System.currentTimeMillis())
        app.preferencesStore.saveLastVehicleState(vehicle, state, settings, isDemo = true)
        app.preferencesStore.setWidgetNotice(vehicle.vinKey, true, "演示车况已更新", 4_000L, onlyIfIdle = true)
        RuiCarWidgetUpdater.requestUpdate(applicationContext)
    }
}

/** Doze 维护窗闹钟：先续下一次，再入队同步，进程被回收后链条依然不断。 */
class RuiWidgetAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        RuiXingApp.from(app).appScope.launch {
            try {
                val ruiApp = RuiXingApp.from(app)
                val settings = ruiApp.preferencesStore.loadSettings()
                val snap = ruiApp.preferencesStore.loadWidgetSnapshot()
                val charging = !snap.isDemo && snap.powertrain != com.example.ruichekong.data.PowertrainType.ICE && snap.isCharging
                RuiWidgetScheduler.syncSchedule(app, settings, isCharging = charging)
                RuiWidgetScheduler.triggerImmediateSync(app, WidgetSyncSource.Alarm, expedited = false)
            } finally {
                pending.finish()
            }
        }
    }
}

/** 开机或应用升级后重建同步链，桌面小组件无需等用户打开应用。 */
class RuiWidgetBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        val pending = goAsync()
        RuiXingApp.from(app).appScope.launch {
            try {
                val settings = RuiXingApp.from(app).preferencesStore.loadSettings()
                RuiWidgetScheduler.syncSchedule(app, settings, forceUpdate = true)
                if (RuiCarWidgetUpdater.hasAnyActiveWidgets(app)) {
                    RuiWidgetScheduler.triggerImmediateSync(app, WidgetSyncSource.Boot, expedited = false)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

object RuiWidgetScheduler {
    private const val UNIQUE_PERIODIC = "rui_car_widget_periodic_sync"
    private const val UNIQUE_AUTO = "rui_car_widget_auto_sync"
    private const val UNIQUE_MANUAL = "rui_car_widget_manual_sync"
    private const val ALARM_REQUEST_CODE = 7301
    internal const val KEY_SOURCE = "sync_source"

    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** 兼容旧入口：登录或调整刷新间隔时重建周期任务。 */
    fun schedulePeriodicSync(context: Context, intervalMinutes: Int) {
        enqueuePeriodic(context.applicationContext, intervalMinutes, ExistingPeriodicWorkPolicy.UPDATE)
        scheduleNextAlarm(context.applicationContext, intervalMinutes)
    }

    fun cancelPeriodicSync(context: Context) = cancelAll(context)

    private fun enqueuePeriodic(context: Context, intervalMinutes: Int, policy: ExistingPeriodicWorkPolicy) {
        val request = PeriodicWorkRequestBuilder<RuiWidgetSyncWorker>(
            intervalMinutes.coerceAtLeast(15).toLong(),
            TimeUnit.MINUTES,
        )
            .setConstraints(connected)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_SOURCE to WidgetSyncSource.Periodic.name))
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(UNIQUE_PERIODIC, policy, request)
    }

    /**
     * 统一维护后台同步链：已登录、开启后台同步且桌面确有小组件时，保证周期任务与闹钟都在；否则全部撤掉。
     * 常规调用保留已有周期计时，只有用户改了间隔、开机恢复等才强制重建。
     */
    internal fun syncSchedule(
        context: Context,
        settings: RuiUserSettings,
        forceUpdate: Boolean = false,
        isCharging: Boolean = false,
    ) {
        val app = context.applicationContext
        val session = RuiXingApp.from(app).cherySdk.session
        val loggedIn = session.hasNtspSdk ||
            session.appAccessToken.isNotBlank() ||
            session.refreshToken.isNotBlank() ||
            session.hasZhiyun
        val active = loggedIn && settings.widgetAutoSyncActive && RuiCarWidgetUpdater.hasAnyActiveWidgets(app)
        if (!active) {
            cancelBackground(app)
            return
        }
        enqueuePeriodic(
            app, settings.widgetRefreshMinutes,
            if (forceUpdate) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
        )
        scheduleNextAlarm(app, settings.widgetRefreshMinutes, isCharging = isCharging)
    }

    /** 桌面新增或重新加载小组件：入队一次同步，由 Worker 自检调度链并按新鲜度决定是否请求网络。 */
    internal fun onWidgetChanged(context: Context, source: WidgetSyncSource) {
        triggerImmediateSync(context, source, expedited = false)
    }

    /** 立即入队一次同步。手动刷新为加急任务，自动来源需要网络。 */
    internal fun triggerImmediateSync(context: Context, source: WidgetSyncSource, expedited: Boolean) {
        val manual = source == WidgetSyncSource.Manual
        val builder = OneTimeWorkRequestBuilder<RuiWidgetSyncWorker>()
            .setInputData(workDataOf(KEY_SOURCE to source.name))
        if (!manual) builder.setConstraints(connected)
        if (expedited && Build.VERSION.SDK_INT >= 31) {
            builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            if (manual) UNIQUE_MANUAL else UNIQUE_AUTO,
            ExistingWorkPolicy.KEEP,
            builder.build(),
        )
    }

    /**
     * 预约下一次 Doze 维护窗唤醒（不需要精确闹钟权限）。
     * [notBeforeMs] 为绝对时间，用于把唤醒顺延到云端限流冷却之后。
     */
    internal fun scheduleNextAlarm(
        context: Context,
        intervalMinutes: Int,
        notBeforeMs: Long = 0L,
        isCharging: Boolean = false,
    ) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(AlarmManager::class.java) ?: return
        val effectiveMinutes = if (isCharging) {
            minOf(intervalMinutes.coerceAtLeast(15), CHARGING_ALARM_INTERVAL_MINUTES)
        } else {
            intervalMinutes.coerceAtLeast(15)
        }
        var delayMs = effectiveMinutes * 60_000L
        if (notBeforeMs > 0L) {
            delayMs = maxOf(delayMs, notBeforeMs - System.currentTimeMillis() + 5_000L)
        }
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                alarmIntent(app),
            )
        } catch (e: SecurityException) {
            Log.w("RuiWidgetSync", "系统拒绝预约唤醒，仅依赖周期任务")
        }
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        ALARM_REQUEST_CODE,
        Intent(context, RuiWidgetAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** 取消周期任务与闹钟（不动一次性任务，供同步 Worker 内部调用，避免自己取消自己）。 */
    internal fun cancelBackground(context: Context) {
        val app = context.applicationContext
        WorkManager.getInstance(app).cancelUniqueWork(UNIQUE_PERIODIC)
        app.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(app))
    }

    fun cancelAll(context: Context) {
        val app = context.applicationContext
        cancelBackground(app)
        WorkManager.getInstance(app).cancelUniqueWork(UNIQUE_AUTO)
        WorkManager.getInstance(app).cancelUniqueWork(UNIQUE_MANUAL)
    }
}
