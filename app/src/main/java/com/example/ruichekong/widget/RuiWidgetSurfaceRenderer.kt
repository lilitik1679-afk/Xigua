package com.example.ruichekong.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.ruichekong.data.WidgetSurfaceStyle
import com.example.ruichekong.data.WidgetTextTone
import kotlin.math.roundToInt

/**
 * 桌面小组件外观材质与可读性纯数学核（无 Android 依赖，支持 JVM 单元测试）：
 * - 负责材质切换默认透明度、深浅/强制文字色判定、液态玻璃与低透明下的文字/按键对比度自适应。
 */
internal object RuiWidgetVisualMath {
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
}

internal enum class WidgetSurfaceShapeBucket(
    val widthPx: Int,
    val heightPx: Int,
    val cornerRadiusPx: Float,
) {
    Dashboard(widthPx = 320, heightPx = 160, cornerRadiusPx = 24f),
    Strip(widthPx = 320, heightPx = 62, cornerRadiusPx = 22f),
    Compact(widthPx = 180, heightPx = 180, cornerRadiusPx = 27f),
}

private data class WidgetSurfaceCacheKey(
    val bucket: WidgetSurfaceShapeBucket,
    val style: WidgetSurfaceStyle,
    val opacityPercent: Int,
    val night: Boolean,
    val oled: Boolean,
    val dynamicBaseArgb: Int,
)

private data class WidgetGlassTileCacheKey(
    val darkInk: Boolean,
    val opacityPercent: Int,
    val style: WidgetSurfaceStyle,
)

/**
 * 桌面小组件程序化高精表面渲染器（RemoteViews 安全、LRU 缓存、<2ms 绘制、单图 ≤204KB 严控 Binder 预算）：
 * - 支持展厅实底自定义透明度、多层折射高光液态玻璃（LiquidGlass）与纯透浮空（PureTransparent）；
 * - 液态玻璃采用斜向晶透渐变 + 顶部曲面高光 + 右下微弱折射回光 + 双层镜面细棱边，零阴影、零花哨彩虹。
 */
internal object RuiWidgetSurfaceRenderer {
    private val cardCache = object : LruCache<WidgetSurfaceCacheKey, Bitmap>(16) {}
    private val tileCache = object : LruCache<WidgetGlassTileCacheKey, Bitmap>(12) {}

    fun renderCardSurface(
        bucket: WidgetSurfaceShapeBucket,
        style: WidgetSurfaceStyle,
        opacityPercent: Int,
        night: Boolean,
        oled: Boolean,
        dynamicBaseColor: Color? = null,
    ): Bitmap {
        val safeOpacity = RuiWidgetVisualMath.clampOpacityPercent(opacityPercent)
        val dynArgb = dynamicBaseColor?.toArgb() ?: 0
        val key = WidgetSurfaceCacheKey(bucket, style, safeOpacity, night, oled, dynArgb)
        synchronized(cardCache) {
            cardCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        }

        val w = bucket.widthPx
        val h = bucket.heightPx
        val r = bucket.cornerRadiusPx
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

    /** 液态玻璃 / 半透模式下共用的微型玻璃按键瓷砖（92×92px ≈ 33KB，单份缓存多键复用）。 */
    fun renderGlassTile(
        style: WidgetSurfaceStyle,
        opacityPercent: Int,
        darkInk: Boolean,
    ): Bitmap {
        val safeOpacity = RuiWidgetVisualMath.clampOpacityPercent(opacityPercent)
        val key = WidgetGlassTileCacheKey(darkInk, safeOpacity, style)
        synchronized(tileCache) {
            tileCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        }

        val size = 92
        val r = 24f
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0.75f, 0.75f, size - 0.75f, size - 0.75f)
        val fillAlpha = RuiWidgetVisualMath.tileSurfaceAlpha(style, safeOpacity, darkInk)

        val clipPath = Path().apply { addRoundRect(rect, r, r, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (darkInk) {
            fillPaint.shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(
                    withAlpha(0xFFFFFF, (fillAlpha * 1.08f).coerceAtMost(0.86f)),
                    withAlpha(0xE8EEF6, (fillAlpha * 0.88f).coerceAtMost(0.76f)),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        } else {
            fillPaint.shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(
                    withAlpha(0xFFFFFF, (fillAlpha * 0.92f).coerceAtMost(0.36f)),
                    withAlpha(0xB8C7DC, (fillAlpha * 0.56f).coerceAtMost(0.24f)),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, r, r, fillPaint)
        canvas.restore()

        // 晶透玻璃按键外棱高光
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 1.4f
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(
                    withAlpha(0xFFFFFF, if (darkInk) 0.85f else 0.44f),
                    withAlpha(0xFFFFFF, if (darkInk) 0.24f else 0.10f),
                    withAlpha(0xFFFFFF, if (darkInk) 0.52f else 0.24f),
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, r, r, strokePaint)

        synchronized(tileCache) {
            tileCache.put(key, bmp)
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
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        val borderRgb = if (night) 0x2E343D else 0xD8DDE5
        val borderRect = RectF(0.75f, 0.75f, rect.width() - 0.75f, rect.height() - 0.75f)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 1.25f
            color = withAlpha(borderRgb, (op * 0.92f).coerceIn(0.14f, 0.92f))
        }
        canvas.drawRoundRect(borderRect, radius - 0.5f, radius - 0.5f, borderPaint)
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
        val clipPath = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)

        // 1. 主玻璃晶透体（受用户透明度驱动；若开启壁纸取色则柔和融入 18% 壁纸基色）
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
        canvas.drawRoundRect(rect, radius, radius, basePaint)

        // 2. 顶部曲面镜面高光带（模拟液态玻璃曲面受光）
        val sheenStrength = (0.35f + op * 0.65f).coerceIn(0.35f, 1.0f)
        val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                rect.width() * 0.24f,
                -rect.height() * 0.18f,
                rect.width() * 0.82f,
                intArrayOf(
                    withAlpha(0xFFFFFF, (if (night) 0.23f else 0.58f) * sheenStrength),
                    withAlpha(0xE8F1FF, (if (night) 0.08f else 0.22f) * sheenStrength),
                    0x00FFFFFF,
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, topSheenPaint)

        // 3. 右下角微弱内折射回光（厚玻璃质感层次，绝非五彩霓虹）
        val bouncePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                rect.width() * 0.86f,
                rect.height() * 1.12f,
                rect.width() * 0.56f,
                intArrayOf(
                    withAlpha(0xD8E8FF, (if (night) 0.12f else 0.26f) * sheenStrength),
                    0x00D8E8FF,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, bouncePaint)
        canvas.restore()

        // 4. 外层液态玻璃斜向镜面折射棱边（左上晶亮 → 中段柔和 → 右下微回光）
        val outerRect = RectF(0.9f, 0.9f, rect.width() - 0.9f, rect.height() - 0.9f)
        val outerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 1.65f
            shader = LinearGradient(
                0f, 0f, rect.width(), rect.height(),
                intArrayOf(
                    withAlpha(0xFFFFFF, if (night) 0.62f else 0.94f),
                    withAlpha(0xD9E6F7, if (night) 0.18f else 0.36f),
                    withAlpha(0xC8D8EC, if (night) 0.12f else 0.26f),
                    withAlpha(0xFFFFFF, if (night) 0.36f else 0.64f),
                ),
                floatArrayOf(0f, 0.36f, 0.70f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(outerRect, radius - 0.7f, radius - 0.7f, outerStroke)

        // 5. 内层微棱高光环（形成立体玻璃倒角光感）
        val innerRect = RectF(2.3f, 2.3f, rect.width() - 2.3f, rect.height() - 2.3f)
        val innerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 0.9f
            shader = LinearGradient(
                0f, 0f, 0f, rect.height(),
                intArrayOf(
                    withAlpha(0xFFFFFF, if (night) 0.18f else 0.44f),
                    0x00FFFFFF,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(innerRect, (radius - 2.0f).coerceAtLeast(4f), (radius - 2.0f).coerceAtLeast(4f), innerStroke)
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
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        if (op >= 0.08f) {
            val rimRect = RectF(0.75f, 0.75f, rect.width() - 0.75f, rect.height() - 0.75f)
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 1.0f
                color = withAlpha(if (night) 0xFFFFFF else 0x1A202C, (0.08f + op * 0.14f).coerceAtMost(0.24f))
            }
            canvas.drawRoundRect(rimRect, radius - 0.5f, radius - 0.5f, rimPaint)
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
