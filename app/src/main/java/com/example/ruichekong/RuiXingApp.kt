package com.example.ruichekong

import android.app.Application
import android.content.Context
import com.chery.sdk.CheryConfig
import com.chery.sdk.CherySdk
import com.example.ruichekong.data.DemoVehicleFactory
import com.example.ruichekong.data.RuiDiagnosticLogger
import com.example.ruichekong.data.RuiPreferencesStore
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.resolveCarModelPreset
import com.example.ruichekong.ui.components.RuiCarBitmapCache
import com.example.ruichekong.ui.components.heroDrawableRes
import com.example.ruichekong.ui.components.widgetDrawableRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class RuiXingApp : Application() {

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var cherySdk: CherySdk
        private set

    lateinit var preferencesStore: RuiPreferencesStore
        private set

    lateinit var diagnosticLogger: RuiDiagnosticLogger
        private set

    lateinit var vehicleRepository: VehicleRepository
        private set

    override fun onCreate() {
        super.onCreate()
        // 放宽连接/读超时（10s/22s/12s），避免奇瑞二代网关或弱网场景在默认 5s/12s 被过早截断
        cherySdk = CherySdk.create(
            context = this,
            config = CheryConfig(
                connectTimeoutMs = 10_000L,
                readTimeoutMs = 22_000L,
                writeTimeoutMs = 12_000L,
            ),
        )
        preferencesStore = RuiPreferencesStore(this)
        diagnosticLogger = RuiDiagnosticLogger.create(this)
        installCrashRecorder(diagnosticLogger)
        vehicleRepository = VehicleRepository(
            context = this,
            cherySdk = cherySdk,
            preferencesStore = preferencesStore,
            appScope = appScope,
            diagnosticLogger = diagnosticLogger,
        )
        vehicleRepository.initialize(autoRefreshCloud = false)
    }

    private val warmedUp = AtomicBoolean(false)

    /**
     * 仅在用户真正打开界面时预热奇瑞 TLS 连接池与实车图缓存。
     * 桌面小组件在后台唤醒进程时不走这里，避免无谓的大图解码和连接预热。
     */
    fun warmUpForForeground() {
        if (!warmedUp.compareAndSet(false, true)) return
        appScope.launch {
            runCatching {
                val settings = preferencesStore.loadSettings()
                val vehicle = preferencesStore.loadSelectedVehicle()
                    ?: DemoVehicleFactory.vehicleFor(settings.demoPowertrain)
                val model = resolveCarModelPreset(
                    vehicle = vehicle,
                    customNames = settings.customVehicleNames,
                    modelOverrides = settings.carModelOverrides,
                )
                RuiCarBitmapCache.preload(this@RuiXingApp, model.heroDrawableRes(settings.carPaint))
                RuiCarBitmapCache.preload(this@RuiXingApp, model.widgetDrawableRes(settings.carPaint))
            }
        }
        appScope.launch {
            runCatching { cherySdk.warmup() }
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        appScope.cancel()
        cherySdk.close()
    }

    private fun installCrashRecorder(logger: RuiDiagnosticLogger) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { logger.recordCrash(thread.name, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        fun from(context: Context): RuiXingApp =
            context.applicationContext as RuiXingApp
    }
}
