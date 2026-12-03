package com.example.ruichekong.ui.theme

import android.app.Activity
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.ruichekong.data.ColorPaletteMode
import com.example.ruichekong.data.ThemeMode
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.rememberDynamicColorScheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RuiTheme(
    themeMode: ThemeMode = ThemeMode.System,
    colorPaletteMode: ColorPaletteMode = ColorPaletteMode.BrandTitanium,
    pureBlackDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val effectivePureBlack = darkTheme && pureBlackDark

    val context = LocalContext.current
    val view = LocalView.current

    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    val useDynamicWallpaper = colorPaletteMode == ColorPaletteMode.DynamicWallpaper &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val baseScheme = remember(useDynamicWallpaper, darkTheme, context) {
        when {
            useDynamicWallpaper -> runCatching {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }.getOrElse {
                if (darkTheme) RuiDarkColorScheme else RuiLightColorScheme
            }
            darkTheme -> RuiDarkColorScheme
            else -> RuiLightColorScheme
        }
    }

    // 仅在真正开启纯黑深色模式时生成 AMOLED 色表，且直接传递静态引用避免 36 路全局颜色动画拖慢帧率
    val colorScheme = if (effectivePureBlack) {
        rememberDynamicColorScheme(
            seedColor = if (useDynamicWallpaper) baseScheme.primary else RuiBrandPalette.SeedTitaniumBlue,
            isDark = true,
            style = PaletteStyle.TonalSpot,
            specVersion = ColorSpec.SpecVersion.SPEC_2021,
            isAmoled = true,
        )
    } else {
        baseScheme
    }

    if (!view.isInEditMode) {
        LaunchedEffect(view, darkTheme) {
            val activity = view.context as? Activity ?: return@LaunchedEffect
            val controller = WindowCompat.getInsetsController(activity.window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val typography = RuiExpressiveTypography
    val motionScheme = remember(reducedMotion) {
        if (reducedMotion) MotionScheme.standard() else MotionScheme.expressive()
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalPureBlackTheme provides effectivePureBlack,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            typography = typography,
            motionScheme = motionScheme,
            content = content,
        )
    }
}
