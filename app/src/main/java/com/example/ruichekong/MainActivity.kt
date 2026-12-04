package com.example.ruichekong

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.example.ruichekong.data.ColorPaletteMode
import com.example.ruichekong.data.ThemeMode
import com.example.ruichekong.ui.RuiAppShell
import com.example.ruichekong.ui.theme.RuiTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow

private data class RuiThemeConfig(
    val themeMode: ThemeMode = ThemeMode.Dark,
    val colorPaletteMode: ColorPaletteMode = ColorPaletteMode.BrandTitanium,
    val pureBlackDark: Boolean = false,
)

class MainActivity : ComponentActivity() {
    private val widgetOpens = Channel<Unit>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT,
            ),
        )
        val app = RuiXingApp.from(this)
        val repository = app.vehicleRepository
        app.diagnosticLogger.info(
            "LIFE",
            "MainActivity onCreate action=${intent?.action ?: "NONE"} restored=${savedInstanceState != null}",
        )
        setContent {
            // 仅监听主题三项配置，避免车况/控车进度高频刷新导致根部 RuiTheme 与全树重组
            val themeConfigFlow = remember(repository) {
                repository.uiState
                    .map { s ->
                        RuiThemeConfig(
                            themeMode = s.settings.themeMode,
                            colorPaletteMode = s.settings.colorPaletteMode,
                            pureBlackDark = s.settings.pureBlackDark,
                        )
                    }
                    .distinctUntilChanged()
            }
            val themeConfig by themeConfigFlow.collectAsState(initial = RuiThemeConfig())

            RuiTheme(
                themeMode = themeConfig.themeMode,
                colorPaletteMode = themeConfig.colorPaletteMode,
                pureBlackDark = themeConfig.pureBlackDark,
            ) {
                RuiAppShell(
                    repository = repository,
                    widgetOpens = remember { widgetOpens.receiveAsFlow() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // 只有用户真正打开界面才预热连接与大图，并回前台静默刷新与启动前台保鲜；桌面小组件的后台唤醒不走这里。
        val app = RuiXingApp.from(this)
        app.warmUpForForeground()
        app.vehicleRepository.onAppForeground()
    }

    override fun onStop() {
        super.onStop()
        // 退到后台立即停止前台静默保鲜轮询，避免后台空转耗电与无效云端请求。
        RuiXingApp.from(this).vehicleRepository.onAppBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        runCatching {
            RuiXingApp.from(this).diagnosticLogger.info("LIFE", "MainActivity onNewIntent action=${intent.action ?: "NONE"}")
        }
        if (intent.action == OPEN_CONTROL) {
            widgetOpens.trySend(Unit)
        }
    }

    companion object {
        private const val OPEN_CONTROL = "com.example.ruichekong.OPEN_CONTROL"

        internal fun openControlIntent(context: Context) = Intent(context, MainActivity::class.java)
            .setAction(OPEN_CONTROL)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

@Preview(showBackground = true)
@Composable
private fun RuiAppShellPreview() {
    RuiTheme {
        RuiAppShell()
    }
}
