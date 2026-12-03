package com.example.ruichekong.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 瑞行 Material 3 Expressive 品牌色板（纯净黑灰石墨 × 克制电驱充电绿）。
 * - 深色模式（默认）：纯粹无偏色黑灰石墨体系（#101113 画布 / #17191C 卡片 / #ECEEF1 亮灰激活面），零廉价发蓝感，
 *   翠绿（#2AD865）严格限定于实际充电进度与在线充电提示。
 * - 浅色模式：建筑展厅清透银白画布 + 纯中性灰阶梯 + 深炭主色，保证深浅双主题均无硬编码失真。
 * - 支持 Android 12+ Material You 壁纸动态色及纯黑 OLED 深色模式。
 */
object RuiBrandPalette {
    val SeedTitaniumBlue = Color(0xFF3E424A)
    val SeedChargingTeal = Color(0xFF2AD865)
}

val RuiLightColorScheme = lightColorScheme(
    primary = Color(0xFF15171A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2E5EB),
    onPrimaryContainer = Color(0xFF131518),
    secondary = Color(0xFF5A5F69),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE7E9EE),
    onSecondaryContainer = Color(0xFF1C1E23),
    tertiary = Color(0xFF1A9E4A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD5F5DF),
    onTertiaryContainer = Color(0xFF073116),
    error = Color(0xFFC62828),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF3F4F6),
    onBackground = Color(0xFF131518),
    surface = Color(0xFFF3F4F6),
    onSurface = Color(0xFF131518),
    surfaceVariant = Color(0xFFE2E4E9),
    onSurfaceVariant = Color(0xFF5C616B),
    outline = Color(0xFF7C818B),
    outlineVariant = Color(0xFFD9DCE2),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF1E2024),
    inverseOnSurface = Color(0xFFF2F3F5),
    inversePrimary = Color(0xFFDCDFE5),
    surfaceDim = Color(0xFFDADCE1),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFECEEF1),
    surfaceContainerHigh = Color(0xFFE4E6EB),
    surfaceContainerHighest = Color(0xFFD7DAE0),
)

val RuiDarkColorScheme = darkColorScheme(
    primary = Color(0xFFECEEF1),
    onPrimary = Color(0xFF141619),
    primaryContainer = Color(0xFF2B2E34),
    onPrimaryContainer = Color(0xFFF2F3F5),
    secondary = Color(0xFF9EA3AD),
    onSecondary = Color(0xFF191B1F),
    secondaryContainer = Color(0xFF23252A),
    onSecondaryContainer = Color(0xFFE5E7EC),
    tertiary = Color(0xFF2AD865),
    onTertiary = Color(0xFF062912),
    tertiaryContainer = Color(0xFF103A20),
    onTertiaryContainer = Color(0xFFA8F5C2),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF4A0608),
    errorContainer = Color(0xFF4A181A),
    onErrorContainer = Color(0xFFFFD6D6),
    background = Color(0xFF101113),
    onBackground = Color(0xFFF2F3F5),
    surface = Color(0xFF101113),
    onSurface = Color(0xFFF2F3F5),
    surfaceVariant = Color(0xFF2A2D33),
    onSurfaceVariant = Color(0xFF8C909A),
    outline = Color(0xFF5D616B),
    outlineVariant = Color(0xFF282B31),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFECEEF1),
    inverseOnSurface = Color(0xFF15171A),
    inversePrimary = Color(0xFF25282E),
    surfaceDim = Color(0xFF0B0C0E),
    surfaceBright = Color(0xFF2D3036),
    surfaceContainerLowest = Color(0xFF0C0D0F),
    surfaceContainerLow = Color(0xFF17191C),
    surfaceContainer = Color(0xFF1C1E22),
    surfaceContainerHigh = Color(0xFF24272C),
    surfaceContainerHighest = Color(0xFF2E3138),
)
