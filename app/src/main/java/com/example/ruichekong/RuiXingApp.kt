package com.example.ruichekong

import android.app.Application
import android.content.Context
import com.chery.sdk.CheryConfig
import com.chery.sdk.CherySdk
import com.chery.sdk.storage.AndroidKeystoreSessionStore
import com.chery.sdk.transport.FastOkHttpTransport
import com.example.ruichekong.data.DemoVehicleFactory
import com.example.ruichekong.data.RuiDiagnosticHttpTransport
import com.example.ruichekong.data.RuiDiagnosticLogger
import com.example.ruichekong.data.RuiPreferencesStore
import com.example.ruichekong.data.VehicleRepository
import com.example.ruichekong.data.resolveCarModelPreset
import com.example.ruichekong.ui.components.RuiCarBitmapCache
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
        preferencesStore = RuiPreferencesStore(this)
        diagnosticLogger = RuiDiagnosticLogger.create(this)
        installCrashRecorder(diagnosticLogger)
        // 沿用 SDK v1.6.0 移动端抗弱网默认配置（15s 建连 / 20s 读 / 15s 写 / 尊重系统代理 / 双栈 DNS / 读断连 HTTP/1.1 自愈），
        // 并将读超时微调至 22s 兼顾奇瑞二代老网关；通过 RuiDiagnosticHttpTransport 透明包裹底层传输以抓取全链路脱敏接口日志
        val sdkConfig = CheryConfig(
            readTimeoutMs = 22_000L,
            autoAdaptControlToCapabilities = true,
            enforceCapabilityCheck = false,
        )
        cherySdk = CherySdk(
            config = sdkConfig,
            sessionStore = AndroidKeystoreSessionStore(applicationContext),
            transport = RuiDiagnosticHttpTransport(
                delegate = FastOkHttpTransport(sdkConfig),
                logger = diagnosticLogger,
            ),
        )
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
    private val networkWarmedUp = AtomicBoolean(false)

    /** 桌面小组件点击控车时按需异步预热 TLS 连接池（不解码主页大图，零主线程阻塞）。 */
    fun warmUpControlConnectionAsync() {
        if (!networkWarmedUp.compareAndSet(false, true)) return
        appScope.launch {
            runCatching { cherySdk.warmup() }
        }
    }

    /**
     * 仅在用户真正打开界面时预热奇瑞 TLS 连接池与实车图缓存。
     * 桌面小组件在后台唤醒进程时不走这里，避免无谓的大图解码和连接预热。
     */
    fun warmUpForForeground() {
        warmUpControlConnectionAsync()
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
                RuiCarBitmapCache.preload(this@RuiXingApp, model, settings.carPaint, isWidget = false)
                RuiCarBitmapCache.preload(this@RuiXingApp, model, settings.carPaint, isWidget = true)
            }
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
