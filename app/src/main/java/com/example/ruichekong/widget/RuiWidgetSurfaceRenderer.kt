package com.example.ruichekong.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.ruichekong.data.WidgetSurfaceStyle
import com.example.ruichekong.data.WidgetTextTone
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 桌面小组件外观材质、高精无糊尺寸与可读性纯数学核（无 Android 依赖，支持 JVM 单元测试）：
 * - 负责材质切换默认透明度、深浅/强制文字色判定、液态玻璃与低透明下的文字/按键对比度自适应；
 * - 按桌面真实宽高比量化计算卡片位图像素尺寸与精准圆角半径，配合硬件 cornerRadius 彻底消除边缘发糊与拉伸锯齿。
 */
internal object RuiWidgetVisualMath {
    private const val MAX_CARD_PIXELS = 78_000f
    private const val MAX_CARD_SIDE_PX = 448

    fun clampOpacityPercent(percent: Int): Int = percent.coerceIn(0, 100)

    fun opacityFraction(percent: Int): Float = clampOpacityPercent(percent) / 100f

    fun usesCustomSurfaceBitmap(style: WidgetSurfaceStyle, opacityPercent: Int): Boolean =
        style != WidgetSurfaceStyle.Showroom || clampOpacityPercent(opacityPercent) < 100

    /** 按用户选择的材质推荐默认不透明度，切换材质时立即可见理想质感（后续仍可自由拖动 0%~100%）。 */
    fun recommendedOpacityForStyle(target: WidgetSurfaceStyle, currentOpacity: Int): Int {
        val cur = clampOpacityPercent(currentOpacity)
        return when (target) {
            WidgetSurfaceStyle.Showroom -> if (cur < 60) 100 else cur
            WidgetSurfaceStyle.LiquidGlass -> if (cur > 85 || cur == 0) 58 else cur
            WidgetSurfaceStyle.PureTransparent -> if (cur > 40) 20 else cur
        }
    }

    /** 解析小组件当前应采用深墨文字（true）还是纯白文字（false）。 */
    fun useDarkInkText(tone: WidgetTextTone, night: Boolean): Boolean = when (tone) {
        WidgetTextTone.Auto -> !night
        WidgetTextTone.Light -> false
        WidgetTextTone.Dark -> true
    }

    /** 低透明/玻璃材质下自动提升次级文案对比度，避免在复杂桌面壁纸上发灰看不清。 */
    fun secondaryTextAlpha(style: WidgetSurfaceStyle, opacityPercent: Int): Float {
        val op = clampOpacityPercent(opacityPercent)
        return when {
            op <= 35 || style == WidgetSurfaceStyle.PureTransparent -> 0.88f
            op <= 70 || style == WidgetSurfaceStyle.LiquidGlass -> 0.82f
            else -> 0.72f
        }
    }

    /** 计算小组件快捷控车按钮底板透明度，确保 0% 全透明壁纸下按键轮廓依然清晰可点。 */
    fun tileSurfaceAlpha(style: WidgetSurfaceStyle, opacityPercent: Int, darkInk: Boolean): Float {
        val op = opacityFraction(opacityPercent)
        return when (style) {
            WidgetSurfaceStyle.LiquidGlass -> if (darkInk) {
                (0.38f + op * 0.34f).coerceIn(0.34f, 0.74f)
            } else {
                (0.16f + op * 0.24f).coerceIn(0.16f, 0.42f)
            }
            WidgetSurfaceStyle.PureTransparent -> if (darkInk) {
                (0.30f + op * 0.32f).coerceIn(0.28f, 0.64f)
            } else {
                (0.18f + op * 0.26f).coerceIn(0.18f, 0.46f)
            }
            WidgetSurfaceStyle.Showroom -> (0.28f + op * 0.68f).coerceIn(0.28f, 0.96f)
        }
    }

    /**
     * 按小组件实际 `widthDp × heightDp` 精确锁定 1:1 纵横比（8dp 步进量化复用缓存），
     * 在单图 ≤ 315KB Binder 安全预算内输出最高清晰度像素规格与对应圆角半径，杜绝非等比拉伸发糊。
     */
    fun resolveSurfacePixelSize(
        widthDp: Float,
        heightDp: Float,
        cornerDp: Float,
    ): SurfacePixelSpec {
        val safeW = ((widthDp.coerceIn(72f, 520f) / 8f).roundToInt() * 8).coerceAtLeast(72).toFloat()
        val safeH = ((heightDp.coerceIn(48f, 360f) / 8f).roundToInt() * 8).coerceAtLeast(48).toFloat()
        val aspect = safeW / safeH
        var wPx = sqrt(MAX_CARD_PIXELS * aspect)
        var hPx = wPx / aspect
        if (wPx > MAX_CARD_SIDE_PX) {
            wPx = MAX_CARD_SIDE_PX.toFloat()
            hPx = wPx / aspect
        }
        if (hPx > MAX_CARD_SIDE_PX) {
            hPx = MAX_CARD_SIDE_PX.toFloat()
            wPx = hPx * aspect
        }
        val finalW = wPx.roundToInt().coerceAtLeast(96)
        val finalH = hPx.roundToInt().coerceAtLeast(64)
        val scale = finalW / safeW
        val radiusPx = (cornerDp * scale).coerceIn(4f, minOf(finalW, finalH) / 2f)
        return SurfacePixelSpec(widthPx = finalW, heightPx = finalH, cornerRadiusPx = radiusPx)
    }
}

internal data class SurfacePixelSpec(
    val widthPx: Int,
    val heightPx: Int,
    val cornerRadiusPx: Float,
)

internal enum class WidgetGlassTileShape(
    val widthPx: Int,
    val heightPx: Int,
    val cornerRadiusPx: Float,
) {
    /** 4×2 宽型圆润瓷砖按钮（匹配 ~76×44dp，圆角 20dp，零横向拉伸模糊）。 */
    Wide(widthPx = 152, heightPx = 88, cornerRadiusPx = 40f),

    /** 4×1 方形圆润按钮（匹配 42×42dp，圆角 18dp，等比高清锐利）。 */
    Square(widthPx = 112, heightPx = 112, cornerRadiusPx = 48f),
}

private data class WidgetSurfaceCacheKey(
    val widthPx: Int,
    val heightPx: Int,
    val radiusTenths: Int,
    val style: WidgetSurfaceStyle,
    val opacityPercent: Int,
    val night: Boolean,
    val oled: Boolean,
    val dynamicBaseArgb: Int,
)

private data class WidgetGlassTileCacheKey(
    val shape: WidgetGlassTileShape,
    val darkInk: Boolean,
    val opacityPercent: Int,
    val style: WidgetSurfaceStyle,
)

private data class WidgetEnergyBarCacheKey(
    val percent: Int,
    val widthPx: Int,
    val heightPx: Int,
    val fillArgb: Int,
    val trackArgb: Int,
    val glowArgb: Int,
)

/**
 * 桌面小组件高精无糊表面与展厅微仪表渲染器（RemoteViews 安全、LRU 缓存、<2ms 绘制、严控 Binder 预算）：
 * - 卡片与玻璃按钮统一采用「满幅底色 + 硬件 cornerRadius 锐利裁切 + 单层精确半径 1px 镜面细棱」，彻底消除双层描边放大发糊；
 * - 同步提供与主 App 展厅 `EnergyLevelBar` 风格一致的微型胶囊电量/油量条，零图标、零阴影、极简融合。
 */
internal object RuiWidgetSurfaceRenderer {
    private val cardCache = object : LruCache<WidgetSurfaceCacheKey, Bitmap>(16) {}
    private val tileCache = object : LruCache<WidgetGlassTileCacheKey, Bitmap>(16) {}
    private val barCache = object : LruCache<WidgetEnergyBarCacheKey, Bitmap>(32) {}

    fun renderCardSurface(
        widthDp: Float,
        heightDp: Float,
        cornerDp: Float,
        style: WidgetSurfaceStyle,
        opacityPercent: Int,
        night: Boolean,
        oled: Boolean,
        dynamicBaseColor: Color? = null,
    ): Bitmap {
        val safeOpacity = RuiWidgetVisualMath.clampOpacityPercent(opacityPercent)
        val dynArgb = dynamicBaseColor?.toArgb() ?: 0
        val spec = RuiWidgetVisualMath.resolveSurfacePixelSize(widthDp, heightDp, cornerDp)
        val key = WidgetSurfaceCacheKey(
            widthPx = spec.widthPx,
            heightPx = spec.heightPx,
            radiusTenths = (spec.cornerRadiusPx * 10f).roundToInt(),
            style = style,
            opacityPercent = safeOpacity,
            night = night,
            oled = oled,
            dynamicBaseArgb = dynArgb,
        )
        synchronized(cardCache) {
            cardCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        }

        val w = spec.widthPx
        val h = spec.heightPx
        val r = spec.cornerRadiusPx
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val op = safeOpacity / 100f

        when (style) {
            WidgetSurfaceStyle.Showroom -> drawTranslucentShowroom(canvas, rect, r, op, night, oled, dynArgb)
            WidgetSurfaceStyle.LiquidGlass -> drawLiquidGlassCard(canvas, rect, r, op, night, oled, dynArgb)
            WidgetSurfaceStyle.PureTransparent -> drawPureTransparentCard(canvas, rect, r, op, night)
        }

        synchronized(cardCache) {
            cardCache.put(key, bmp)
        }
        return bmp
    }

    /**
     * 液态玻璃 / 半透模式按按钮真实比例渲染的高精玻璃按键底板（4×2 宽圆角 / 4×1 方圆角）：
     * 满幅渐变填充交由硬件 `.cornerRadius(...)` 精确裁切外缘，再叠加单道 1px 镜面棱线，彻底消除拉伸模糊。
     */
    fun renderGlassTile(
        shape: WidgetGlassTileShape,
        style: WidgetSurfaceStyle,
        opacityPercent: Int,
        darkInk: Boolean,
    ): Bitmap {
        val safeOpacity = RuiWidgetVisualMath.clampOpacityPercent(opacityPercent)
        val key = WidgetGlassTileCacheKey(shape, darkInk, safeOpacity, style)
        synchronized(tileCache) {
            tileCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        }

        val w = shape.widthPx
        val h = shape.heightPx
        val r = shape.cornerRadiusPx
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val fullRect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val fillAlpha = RuiWidgetVisualMath.tileSurfaceAlpha(style, safeOpacity, darkInk)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (darkInk) {
            fillPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    withAlpha(0xFFFFFF, (fillAlpha * 1.08f).coerceAtMost(0.86f)),
                    withAlpha(0xEDF1F7, (fillAlpha * 0.88f).coerceAtMost(0.76f)),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        } else {
            fillPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    withAlpha(0xFFFFFF, (fillAlpha * 0.90f).coerceAtMost(0.34f)),
                    withAlpha(0xC2CEDE, (fillAlpha * 0.54f).coerceAtMost(0.22f)),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        // 满幅填充 + Glance 硬件 cornerRadius 精确裁切，杜绝双层抗锯齿发糊
        canvas.drawRect(fullRect, fillPaint)

        // 单道锐利 1px 镜面棱线（精确贴合硬件圆角半径）
        val strokeInset = 0.6f
        val strokeRect = RectF(strokeInset, strokeInset, w - strokeInset, h - strokeInset)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 1.15f
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    withAlpha(0xFFFFFF, if (darkInk) 0.82f else 0.42f),
                    withAlpha(0xFFFFFF, if (darkInk) 0.22f else 0.10f),
                    withAlpha(0xFFFFFF, if (darkInk) 0.46f else 0.24f),
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(
            strokeRect,
            (r - strokeInset).coerceAtLeast(4f),
            (r - strokeInset).coerceAtLeast(4f),
            strokePaint,
        )

        synchronized(tileCache) {
            tileCache.put(key, bmp)
        }
        return bmp
    }

    /**
     * 与主 App 展厅 `EnergyLevelBar` 视觉同源的微型胶囊油量/电量刻度条（单图 ≈ 5–7KB，LRU 缓存）：
     * - 静置态采用石墨/纯白极简高对比填满；充电态自动切换主 App 翠绿微辉光。
     */
    fun renderEnergyBar(
        percent: Int,
        fillColor: Color,
        trackColor: Color,
        charging: Boolean = false,
        widthPx: Int = 144,
        heightPx: Int = 12,
    ): Bitmap {
        val safePct = percent.coerceIn(0, 100)
        val safeW = widthPx.coerceIn(48, 220)
        val safeH = heightPx.coerceIn(8, 20)
        val fillArgb = fillColor.toArgb()
        val trackArgb = trackColor.toArgb()
        val glowArgb = if (charging) withAlpha(fillArgb and 0x00FFFFFF, 0.34f) else 0
        val key = WidgetEnergyBarCacheKey(safePct, safeW, safeH, fillArgb, trackArgb, glowArgb)
        synchronized(barCache) {
            barCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        }

        val bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val barH = if (charging) safeH * 0.62f else safeH.toFloat()
        val top = (safeH - barH) / 2f
        val radius = barH / 2f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = trackArgb }
        canvas.drawRoundRect(RectF(0f, top, safeW.toFloat(), top + barH), radius, radius, trackPaint)

        if (safePct > 0) {
            val fillW = (safeW * (safePct / 100f)).coerceAtLeast(barH).coerceAtMost(safeW.toFloat())
            if (charging) {
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, safeH.toFloat(),
                        intArrayOf(0x00000000, glowArgb, 0x00000000),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(RectF(0f, 0f, fillW, safeH.toFloat()), safeH / 2f, safeH / 2f, glowPaint)
            }
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillArgb }
            canvas.drawRoundRect(RectF(0f, top, fillW, top + barH), radius, radius, fillPaint)
        }

        synchronized(barCache) {
            barCache.put(key, bmp)
        }
        return bmp
    }

    private fun drawTranslucentShowroom(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        op: Float,
        night: Boolean,
        oled: Boolean,
        dynArgb: Int,
    ) {
        if (op <= 0.005f) return
        val topRgb = when {
            oled -> 0x000000
            dynArgb != 0 -> dynArgb and 0x00FFFFFF
            night -> 0x1A1D21
            else -> 0xFFFFFF
        }
        val bottomRgb = when {
            oled -> 0x000000
            dynArgb != 0 -> blendRgb(dynArgb and 0x00FFFFFF, if (night) 0x0C0E12 else 0xEAEEF4, 0.22f)
            night -> 0x111316
            else -> 0xF2F4F7
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, rect.height(),
                withAlpha(topRgb, op),
                withAlpha(bottomRgb, op),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, fillPaint)

        val borderRgb = if (night) 0x353C47 else 0xD2D8E2
        val inset = 0.55f
        val borderRect = RectF(inset, inset, rect.width() - inset, rect.height() - inset)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 1.0f
            color = withAlpha(borderRgb, (op * 0.88f).coerceIn(0.14f, 0.88f))
        }
        canvas.drawRoundRect(borderRect, (radius - inset).coerceAtLeast(4f), (radius - inset).coerceAtLeast(4f), borderPaint)
    }

    private fun drawLiquidGlassCard(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        op: Float,
        night: Boolean,
        oled: Boolean,
        dynArgb: Int,
    ) {
        // 1. 满幅玻璃晶透底色（外缘交给 Glance 硬件 cornerRadius 按原生屏 DPI 锐利裁切，彻底消除模糊毛边）
        val bodyAlphaTop = if (night) (0.10f + op * 0.76f) else (0.16f + op * 0.74f)
        val bodyAlphaBottom = if (night) (0.06f + op * 0.72f) else (0.10f + op * 0.70f)
        val rawTop = when {
            oled -> 0x141820
            night -> 0x262D39
            else -> 0xFFFFFF
        }
        val rawBottom = when {
            oled -> 0x050608
            night -> 0x11151C
            else -> 0xE6EDF6
        }
        val topRgb = if (dynArgb != 0) blendRgb(rawTop, dynArgb and 0x00FFFFFF, 0.18f) else rawTop
        val bottomRgb = if (dynArgb != 0) blendRgb(rawBottom, dynArgb and 0x00FFFFFF, 0.22f) else rawBottom

        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, rect.width(), rect.height(),
                intArrayOf(
                    withAlpha(topRgb, bodyAlphaTop.coerceIn(0f, 0.92f)),
                    withAlpha(blendRgb(topRgb, bottomRgb, 0.52f), ((bodyAlphaTop + bodyAlphaBottom) * 0.48f).coerceIn(0f, 0.88f)),
                    withAlpha(bottomRgb, bodyAlphaBottom.coerceIn(0f, 0.90f)),
                ),
                floatArrayOf(0f, 0.46f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, basePaint)

        // 2. 顶部曲面镜面高光带（细腻克制的受光渐变）
        val sheenStrength = (0.35f + op * 0.65f).coerceIn(0.35f, 1.0f)
        val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                rect.width() * 0.24f,
                -rect.height() * 0.18f,
                rect.width() * 0.82f,
                intArrayOf(
                    withAlpha(0xFFFFFF, (if (night) 0.20f else 0.52f) * sheenStrength),
                    withAlpha(0xE8F1FF, (if (night) 0.07f else 0.18f) * sheenStrength),
                    0x00FFFFFF,
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, topSheenPaint)

        // 3. 右下角微弱内折射回光（保留玻璃通透层感，绝无彩边与糊晕）
        val bouncePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                rect.width() * 0.86f,
                rect.height() * 1.12f,
                rect.width() * 0.54f,
                intArrayOf(
                    withAlpha(0xD8E8FF, (if (night) 0.10f else 0.22f) * sheenStrength),
                    0x00D8E8FF,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, bouncePaint)

        // 4. 单道锐利 1px 镜面棱边（移除原厚双描边导致的放大重影发糊）
        val inset = 0.6f
        val outerRect = RectF(inset, inset, rect.width() - inset, rect.height() - inset)
        val outerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 1.1f
            shader = LinearGradient(
                0f, 0f, rect.width(), rect.height(),
                intArrayOf(
                    withAlpha(0xFFFFFF, if (night) 0.58f else 0.90f),
                    withAlpha(0xD9E6F7, if (night) 0.16f else 0.34f),
                    withAlpha(0xC8D8EC, if (night) 0.10f else 0.22f),
                    withAlpha(0xFFFFFF, if (night) 0.34f else 0.58f),
                ),
                floatArrayOf(0f, 0.36f, 0.70f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(
            outerRect,
            (radius - inset).coerceAtLeast(4f),
            (radius - inset).coerceAtLeast(4f),
            outerStroke,
        )
    }

    private fun drawPureTransparentCard(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        op: Float,
        night: Boolean,
    ) {
        if (op <= 0.005f) return
        val veilRgb = if (night) 0x0B0E14 else 0xFFFFFF
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(veilRgb, (op * 0.72f).coerceIn(0f, 0.76f))
        }
        canvas.drawRect(rect, fillPaint)

        if (op >= 0.08f) {
            val inset = 0.55f
            val rimRect = RectF(inset, inset, rect.width() - inset, rect.height() - inset)
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 0.95f
                color = withAlpha(if (night) 0xFFFFFF else 0x1A202C, (0.08f + op * 0.14f).coerceAtMost(0.24f))
            }
            canvas.drawRoundRect(rimRect, (radius - inset).coerceAtLeast(4f), (radius - inset).coerceAtLeast(4f), rimPaint)
        }
    }

    private fun withAlpha(rgb24: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt()
        return (a shl 24) or (rgb24 and 0x00FFFFFF)
    }

    private fun blendRgb(rgbA: Int, rgbB: Int, ratioB: Float): Int {
        val t = ratioB.coerceIn(0f, 1f)
        val rA = (rgbA shr 16) and 0xFF
        val gA = (rgbA shr 8) and 0xFF
        val bA = rgbA and 0xFF
        val rB = (rgbB shr 16) and 0xFF
        val gB = (rgbB shr 8) and 0xFF
        val bB = rgbB and 0xFF
        val r = (rA + (rB - rA) * t).roundToInt().coerceIn(0, 255)
        val g = (gA + (gB - gA) * t).roundToInt().coerceIn(0, 255)
        val b = (bA + (bB - bA) * t).roundToInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }
}
