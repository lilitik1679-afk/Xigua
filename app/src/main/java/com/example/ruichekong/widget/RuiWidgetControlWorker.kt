package com.example.ruichekong.widget

import android.content.Context
import android.os.SystemClock
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.chery.sdk.ControlAction
import com.chery.sdk.ControlEventType
import com.example.ruichekong.RuiXingApp
import com.example.ruichekong.data.CachedWidgetSnapshot
import com.example.ruichekong.data.QuickControlSlot
import com.example.ruichekong.data.RuiPreferencesStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

internal enum class WidgetCommand(val label: String, val slot: QuickControlSlot, val action: ControlAction) {
    Lock("锁车", QuickControlSlot.LockToggle, ControlAction.Lock),
    Unlock("解锁", QuickControlSlot.LockToggle, ControlAction.Unlock),
    ClimateOn("开空调", QuickControlSlot.Climate, ControlAction.Climate(turnOn = true, temperatureC = 24.0, minutes = 15)),
    ClimateOff("关空调", QuickControlSlot.Climate, ControlAction.Climate(turnOn = false, temperatureC = 24.0, minutes = 15)),
    CloseWindows("关窗", QuickControlSlot.Windows, ControlAction.WindowClose),
    VentWindows("开窗透气", QuickControlSlot.WindowVent, ControlAction.WindowVent),
    OpenTailgate("开尾门", QuickControlSlot.Tailgate, ControlAction.TailgateOpen),
    CloseTailgate("关尾门", QuickControlSlot.Tailgate, ControlAction.TailgateClose),
    FindCar("寻车", QuickControlSlot.FindCar, ControlAction.FindCar()),
    EngineStart("远程启动", QuickControlSlot.EngineStart, ControlAction.EngineStart(minutes = 15)),
    EngineStop("远程熄火", QuickControlSlot.EngineStart, ControlAction.EngineStop),
    SentinelOn("开哨兵", QuickControlSlot.Sentinel, ControlAction.SentinelMode(turnOn = true)),
    SentinelOff("关哨兵", QuickControlSlot.Sentinel, ControlAction.SentinelMode(turnOn = false)),
    FrontDefrostOn("开前除霜", QuickControlSlot.FrontDefrost, ControlAction.FrontWindshield(turnOn = true, minutes = 15)),
    FrontDefrostOff("关前除霜", QuickControlSlot.FrontDefrost, ControlAction.FrontWindshield(turnOn = false, minutes = 15)),
    SteeringHeatOn("开方向盘加热", QuickControlSlot.SteeringHeat, ControlAction.SteeringWheelHeat(turnOn = true)),
    SteeringHeatOff("关方向盘加热", QuickControlSlot.SteeringHeat, ControlAction.SteeringWheelHeat(turnOn = false)),
    ChargeStart("开始充电", QuickControlSlot.ChargeToggle, ControlAction.ChargeStartStop(start = true)),
    ChargeStop("停止充电", QuickControlSlot.ChargeToggle, ControlAction.ChargeStartStop(start = false));

    companion object {
        /** 按槽位与当前车况决定点击后真正发送的指令（开关类槽位取反）。 */
        fun forSlot(slot: QuickControlSlot, snapshot: CachedWidgetSnapshot) = when (slot) {
            QuickControlSlot.LockToggle -> if (snapshot.doorLocked == true) Unlock else Lock
            QuickControlSlot.Climate -> if (snapshot.acOn == true) ClimateOff else ClimateOn
            QuickControlSlot.Windows -> CloseWindows
            QuickControlSlot.WindowVent -> VentWindows
            QuickControlSlot.Tailgate -> if (snapshot.doorsOpen["trunk"] == true) CloseTailgate else OpenTailgate
            QuickControlSlot.FindCar -> FindCar
            QuickControlSlot.EngineStart -> if (snapshot.engineRunning == true) EngineStop else EngineStart
            QuickControlSlot.Sentinel -> if (snapshot.sentinelMode == true) SentinelOff else SentinelOn
            QuickControlSlot.FrontDefrost -> if (snapshot.frontDefrostOn == true) FrontDefrostOff else FrontDefrostOn
            QuickControlSlot.SteeringHeat -> if (snapshot.steeringHeatOn == true) SteeringHeatOff else SteeringHeatOn
            QuickControlSlot.ChargeToggle -> if (snapshot.isCharging) ChargeStop else ChargeStart
        }
    }
}

private const val MAX_QUEUE_AGE_MS = 15_000L
private const val ACTION_LEASE_WAIT_MS = 7_500L
private const val SUCCESS_NOTICE_MS = 3_500L
private const val ERROR_NOTICE_MS = 5_000L

/**
 * 桌面小组件一键控车回调：
 * - 点击瞬间先更新被点击的小组件显示内联转圈（< 60ms），跳过 WorkManager 1-5 秒调度冷启动延迟；
 * - 依托 ActionCallback 的 BroadcastReceiver 前台租约直接单发执行，云端 ACCEPTED 即同步翻转小组件状态；
 * - 严守物理车控单发不重试红线，执行结束后自动清理过期提示防止桌面缓存残留。
 */
class RuiWidgetControlAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = RuiXingApp.from(context)
        val store = app.preferencesStore
        val command = WidgetCommand.entries.find { it.name == parameters[CommandKey] }
        val key = parameters[VehicleKey]
        val demo = parameters[DemoKey] ?: false
        if (key.isNullOrEmpty() || command == null) {
            RuiCarWidgetUpdater.requestUpdatePriorityFast(context, priorityGlanceId = glanceId)
            return
        }
        val busyNotice = "正在${command.label}…"
        // 1. 0ms 内存态防重入占位，不等待 DataStore 磁盘 fsync，点击瞬间即进入忙碌反馈
        if (!store.tryBeginInMemoryWidgetTap(
                vehicleKey = key,
                isDemo = demo,
                notice = busyNotice,
                busySlotId = command.slot.id,
                durationMs = 60_000L,
            )
        ) {
            return
        }
        app.warmUpControlConnectionAsync()

        val requestId = UUID.randomUUID().toString()
        val tapElapsedMs = SystemClock.elapsedRealtime()
        // 2. 并行落盘 + 发起单发控车；主路径立即仅刷当前被点中的 1 块精确尺寸小组件（SizeMode.Exact）
        val job = app.appScope.launch {
            val tapState = store.beginWidgetControlTap(
                vehicleKey = key,
                isDemo = demo,
                notice = busyNotice,
                busySlotId = command.slot.id,
                requestId = requestId,
                durationMs = 60_000L,
            )
            if (tapState != RuiPreferencesStore.WidgetTapBeginResult.Accepted) {
                store.clearInMemoryWidgetOverlayIfMatching(key, demo, busyNotice, allowWhileBusy = true)
                if (tapState == RuiPreferencesStore.WidgetTapBeginResult.Mismatch) {
                    RuiCarWidgetUpdater.requestUpdatePriorityFast(app, priorityGlanceId = glanceId)
                }
                return@launch
            }
            executeWidgetControlSingleShot(
                app = app,
                key = key,
                command = command,
                demo = demo,
                requestId = requestId,
                tapElapsedMs = tapElapsedMs,
                priorityGlanceId = glanceId,
                alreadyClaimed = true,
            )
        }
        RuiCarWidgetUpdater.requestUpdatePriorityFast(context, priorityGlanceId = glanceId)
        app.diagnosticLogger.info("WIDGET_CTRL", "tap command=${command.name} slot=${command.slot.id} demo=$demo")

        // 在系统 10 秒广播上限内安全等待，既保活执行高优先级，又不阻塞超长唤醒
        withTimeoutOrNull(ACTION_LEASE_WAIT_MS) { job.join() }
    }
}

private suspend fun executeWidgetControlSingleShot(
    app: RuiXingApp,
    key: String,
    command: WidgetCommand,
    demo: Boolean,
    requestId: String,
    tapElapsedMs: Long,
    priorityGlanceId: GlanceId? = null,
    alreadyClaimed: Boolean = false,
) {
    var reportedFinal = false
    suspend fun reportFinal(text: String, durationMs: Long) {
        if (reportedFinal) return
        reportedFinal = true
        // 先 0ms 写入内存态再刷桌面与异步落盘，避免 SUCCESS 后还要等磁盘 fsync 才停止转圈
        app.preferencesStore.setInMemoryWidgetOverlay(key, demo, text, durationMs, busy = false, busySlotId = "")
        app.appScope.launch {
            app.preferencesStore.setWidgetNotice(key, demo, text, durationMs, busy = false, busySlotId = "")
        }
        RuiCarWidgetUpdater.requestUpdatePriorityFast(app, priorityGlanceId = priorityGlanceId)
        // 主动按时清理提示并刷新桌面，避免 Glance 会话休眠后桌面长期残留旧提示
        app.appScope.launch {
            delay(durationMs + 150L)
            if (app.preferencesStore.clearWidgetNoticeIfMatching(key, demo, text)) {
                RuiCarWidgetUpdater.requestUpdate(app, priorityGlanceId = priorityGlanceId)
            }
        }
    }

    try {
        val repo = app.vehicleRepository
        val current = withTimeoutOrNull(MAX_QUEUE_AGE_MS) { repo.uiState.first { it.isInitialized } }
        val age = SystemClock.elapsedRealtime() - tapElapsedMs
        if (age !in 0..MAX_QUEUE_AGE_MS || current == null) {
            reportFinal("操作已过期", ERROR_NOTICE_MS)
            return
        }
        if (current.selectedVehicle?.vinKey != key || current.isDemoMode != demo || !current.canRemoteControl || (!demo && !current.isLoggedIn)) {
            reportFinal("车辆已变更，请打开车控", ERROR_NOTICE_MS)
            return
        }
        if (current.settings.confirmHighRiskActions && command in setOf(WidgetCommand.Unlock, WidgetCommand.OpenTailgate, WidgetCommand.EngineStart)) {
            reportFinal("请到车控页确认${command.label}", ERROR_NOTICE_MS)
            return
        }
        if (!alreadyClaimed && !app.preferencesStore.claimWidgetCommand(key, demo, requestId)) {
            reportFinal("操作中断，请核对车况", ERROR_NOTICE_MS)
            return
        }
        val successText = (if (demo) "演示 · " else "") + "${command.label}成功"
        val result = repo.runControl(
            action = command.action,
            actionLabel = command.label,
            snapshot = current,
            onControlConfirmed = {
                // 车端回执 SUCCESS 立即结束转圈，不再白等 6.6 秒 postControlSyncDelaysMs 二次回读
                reportFinal(successText, SUCCESS_NOTICE_MS)
            },
        )
        val (message, duration) = when {
            result == null -> "未发送，请查看车控" to ERROR_NOTICE_MS
            result.uncertain -> if (result.ticket?.canQueryReceipt == true) {
                "回执待确认，请打开车控" to 8_000L
            } else {
                "缺少流水号，请刷新车况" to 8_000L
            }
            result.phase == ControlEventType.STATE_SYNCED || result.phase == ControlEventType.SUCCESS ->
                successText to SUCCESS_NOTICE_MS
            repo.uiState.value.rateLimitRemainingSec > 0 -> "操作频繁，请稍后再试" to ERROR_NOTICE_MS
            else -> formatWidgetControlFailureNotice(command.label, result.message) to ERROR_NOTICE_MS
        }
        reportFinal(message, duration)
        app.diagnosticLogger.info(
            "WIDGET_CTRL",
            "done command=${command.name} phase=${result?.phase?.name ?: "null"} uncertain=${result?.uncertain == true} msg=$message elapsedMs=${SystemClock.elapsedRealtime() - tapElapsedMs}",
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        app.diagnosticLogger.error("WIDGET_CTRL", "failed command=${command.name} demo=$demo", e)
        reportFinal("${command.label}异常，请查看车控", ERROR_NOTICE_MS)
    }
}

/** 保留旧版 WorkManager 入口类以兼容升级前已入队的遗留任务，严禁重试物理控车。 */
class RuiWidgetControlWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = RuiXingApp.from(applicationContext)
        val key = inputData.getString("vehicle") ?: return Result.failure()
        val command = WidgetCommand.entries.find { it.name == inputData.getString("command") } ?: return Result.failure()
        val demo = inputData.getBoolean("demo", false)
        if (runAttemptCount > 0) {
            app.preferencesStore.setWidgetNotice(key, demo, "操作中断，请核对车况", ERROR_NOTICE_MS, busy = false)
            RuiCarWidgetUpdater.requestUpdate(applicationContext)
            return Result.failure()
        }
        executeWidgetControlSingleShot(
            app = app,
            key = key,
            command = command,
            demo = demo,
            requestId = id.toString(),
            tapElapsedMs = inputData.getLong("tap_elapsed_ms", SystemClock.elapsedRealtime()),
        )
        return Result.success()
    }
}

/**
 * 将车控失败详情压缩为适合桌面小组件单行展示的精准中文提示，避免吞掉二代协议/登录/锁车前置原因。
 */
internal fun formatWidgetControlFailureNotice(commandLabel: String, progressMessage: String?): String {
    val msg = progressMessage?.trim().orEmpty()
    return when {
        msg.contains("登录凭证已自动刷新") -> "凭证已刷新，请再点一次"
        msg.contains("登录已过期") || msg.contains("重新登录") -> "登录已过期，请打开西瓜"
        msg.contains("空调协议参数待适配") -> "二代空调协议待适配"
        msg.contains("远程启停协议参数待适配") -> "二代启停协议待适配"
        msg.contains("协议参数待适配") -> "二代${commandLabel}待适配"
        msg.contains("先锁车") -> "请先锁车后重试"
        msg.contains("暂不支持") -> "当前车型暂不支持"
        msg.contains("网络") -> "网络波动，请稍后重试"
        msg.any { it in '\u4E00'..'\u9FFF' } && msg.length <= 14 -> msg
        else -> "${commandLabel}失败"
    }
}
