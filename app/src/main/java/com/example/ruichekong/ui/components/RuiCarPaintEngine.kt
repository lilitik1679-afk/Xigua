package com.example.ruichekong.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.example.ruichekong.RuiXingApp
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CarPaintStyle
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 每款奇瑞官方车型原图在车身漆面蒙版内的亮度分布分位点（p08 / p50 / p92），
 * 用于将深黑、钛灰、珠白与彩色原图统一归一化至棚拍漫反射/镜面高光区间。
 */
internal data class CarLuminanceStats(
    val p08: Float,
    val p50: Float,
    val p92: Float,
)

internal data class PaintCurveStop(
    val t: Float,
    val r: Int,
    val g: Int,
    val b: Int,
)

/**
 * 纯 Kotlin 棚拍车漆光学映射数学核（无 Android 依赖，支持 JVM 单元测试直测）：
 * - 基于风云 A9L 官方 6 色棚拍真值标定的 7 节点非线性车漆曲线（暗部环境反射 → 中间漆面本色 → 清漆高光衰减）；
 * - 针对每款车型原图自适应中位伽马，避免亮色原图改黑发灰或深色原图改白发闷；
 * - 预烘焙 256 阶亮度查表（LUT），像素主循环零浮点与零对象分配。
 */
internal object RuiCarPaintMath {
    private val statsByModel: Map<CarModelPreset, CarLuminanceStats> = mapOf(
        CarModelPreset.FulwinA9L to CarLuminanceStats(0f, 2f, 91f),
        CarModelPreset.FulwinA9 to CarLuminanceStats(14f, 27f, 154f),
        CarModelPreset.FulwinT11 to CarLuminanceStats(4f, 18f, 75f),
        CarModelPreset.FulwinT9L to CarLuminanceStats(3f, 29f, 133f),
        CarModelPreset.FulwinT9LongRange to CarLuminanceStats(11f, 40f, 150f),
        CarModelPreset.FulwinT9 to CarLuminanceStats(11f, 40f, 151f),
        CarModelPreset.FulwinT7 to CarLuminanceStats(13f, 52f, 137f),
        CarModelPreset.Tiggo9 to CarLuminanceStats(9f, 23f, 100f),
        CarModelPreset.Tiggo9X to CarLuminanceStats(1f, 18f, 71f),
        CarModelPreset.Tiggo8Tiger to CarLuminanceStats(5f, 15f, 31f),
        CarModelPreset.Tiggo8Leopard to CarLuminanceStats(6f, 23f, 53f),
        CarModelPreset.Tiggo8Plus to CarLuminanceStats(1f, 31f, 122f),
        CarModelPreset.Tiggo8Pro to CarLuminanceStats(2f, 27f, 94f),
        CarModelPreset.Tiggo8Zhuoyue to CarLuminanceStats(57f, 109f, 187f),
        CarModelPreset.Tiggo7L to CarLuminanceStats(0f, 30f, 142f),
        CarModelPreset.Tiggo7 to CarLuminanceStats(0f, 5f, 68f),
        CarModelPreset.Tiggo7Plus to CarLuminanceStats(0f, 20f, 135f),
        CarModelPreset.Tiggo7Gaoneng to CarLuminanceStats(0f, 14f, 146f),
        CarModelPreset.Tiggo5x to CarLuminanceStats(64f, 117f, 195f),
        CarModelPreset.Tiggo5Yundong to CarLuminanceStats(54f, 91f, 161f),
        CarModelPreset.Tiggo5xZhuoyue to CarLuminanceStats(48f, 92f, 176f),
        CarModelPreset.Arrizo8Pro to CarLuminanceStats(10f, 33f, 128f),
        CarModelPreset.Arrizo8 to CarLuminanceStats(6f, 30f, 80f),
        CarModelPreset.Arrizo7 to CarLuminanceStats(13f, 26f, 98f),
        CarModelPreset.Arrizo5 to CarLuminanceStats(7f, 33f, 94f),
        CarModelPreset.XingjiyuanES to CarLuminanceStats(10f, 28f, 114f),
        CarModelPreset.XingjiyuanET to CarLuminanceStats(14f, 34f, 152f),
        CarModelPreset.ExeedEt5 to CarLuminanceStats(23f, 42f, 145f),
        CarModelPreset.ExeedLanyueCdm to CarLuminanceStats(7f, 22f, 131f),
        CarModelPreset.ExeedYaoguangCdm to CarLuminanceStats(5f, 29f, 113f),
        CarModelPreset.ExeedYaoguang to CarLuminanceStats(21f, 52f, 144f),
        CarModelPreset.ExeedLingyun to CarLuminanceStats(8f, 30f, 99f),
        CarModelPreset.JetourTraveler to CarLuminanceStats(72f, 130f, 201f),
        CarModelPreset.JetourTravelerCdm to CarLuminanceStats(45f, 124f, 190f),
        CarModelPreset.JetourShanhaiT1 to CarLuminanceStats(125f, 189f, 246f),
        CarModelPreset.JetourShanhaiL7Plus to CarLuminanceStats(24f, 51f, 113f),
        CarModelPreset.JetourFreedom to CarLuminanceStats(93f, 157f, 222f),
        CarModelPreset.JetourX70Plus to CarLuminanceStats(47f, 104f, 170f),
        CarModelPreset.JetourX70L to CarLuminanceStats(77f, 137f, 191f),
        CarModelPreset.JetourX90 to CarLuminanceStats(19f, 56f, 132f),
        CarModelPreset.JetourDasheng to CarLuminanceStats(0f, 49f, 164f),
        CarModelPreset.Qq3 to CarLuminanceStats(121f, 184f, 226f),
        CarModelPreset.QqXiaoMaYi to CarLuminanceStats(43f, 76f, 142f),
        CarModelPreset.QqDuoMi to CarLuminanceStats(134f, 179f, 249f),
        CarModelPreset.QqBingQiLin to CarLuminanceStats(132f, 191f, 219f),
    )

    private val curvesByPaint: Map<CarPaintStyle, List<PaintCurveStop>> = mapOf(
        CarPaintStyle.ObsidianBlack to listOf(
            PaintCurveStop(0.00f, 5, 5, 7),
            PaintCurveStop(0.12f, 14, 15, 17),
            PaintCurveStop(0.28f, 30, 31, 34),
            PaintCurveStop(0.48f, 56, 58, 62),
            PaintCurveStop(0.70f, 96, 98, 104),
            PaintCurveStop(0.88f, 148, 150, 156),
            PaintCurveStop(1.00f, 224, 226, 230),
        ),
        CarPaintStyle.BasaltGrey to listOf(
            PaintCurveStop(0.00f, 52, 55, 63),
            PaintCurveStop(0.12f, 86, 89, 99),
            PaintCurveStop(0.28f, 122, 125, 136),
            PaintCurveStop(0.48f, 162, 165, 176),
            PaintCurveStop(0.70f, 206, 208, 217),
            PaintCurveStop(0.88f, 238, 239, 244),
            PaintCurveStop(1.00f, 253, 253, 255),
        ),
        CarPaintStyle.StarSilver to listOf(
            PaintCurveStop(0.00f, 104, 108, 118),
            PaintCurveStop(0.12f, 146, 150, 160),
            PaintCurveStop(0.28f, 184, 188, 197),
            PaintCurveStop(0.48f, 214, 217, 224),
            PaintCurveStop(0.70f, 236, 238, 242),
            PaintCurveStop(0.88f, 248, 249, 251),
            PaintCurveStop(1.00f, 255, 255, 255),
        ),
        CarPaintStyle.PearlWhite to listOf(
            PaintCurveStop(0.00f, 154, 156, 161),
            PaintCurveStop(0.12f, 192, 194, 198),
            PaintCurveStop(0.28f, 222, 223, 226),
            PaintCurveStop(0.48f, 240, 241, 243),
            PaintCurveStop(0.70f, 249, 250, 251),
            PaintCurveStop(0.88f, 254, 254, 255),
            PaintCurveStop(1.00f, 255, 255, 255),
        ),
        CarPaintStyle.AuroraGreen to listOf(
            PaintCurveStop(0.00f, 5, 28, 28),
            PaintCurveStop(0.12f, 22, 56, 58),
            PaintCurveStop(0.28f, 42, 78, 81),
            PaintCurveStop(0.48f, 68, 106, 110),
            PaintCurveStop(0.70f, 102, 138, 144),
            PaintCurveStop(0.88f, 144, 174, 180),
            PaintCurveStop(1.00f, 218, 234, 236),
        ),
        CarPaintStyle.SapphireBlue to listOf(
            PaintCurveStop(0.00f, 10, 24, 56),
            PaintCurveStop(0.12f, 26, 50, 94),
            PaintCurveStop(0.28f, 46, 76, 126),
            PaintCurveStop(0.48f, 76, 110, 162),
            PaintCurveStop(0.70f, 118, 148, 194),
            PaintCurveStop(0.88f, 166, 188, 220),
            PaintCurveStop(1.00f, 228, 238, 248),
        ),
        CarPaintStyle.CherryRed to listOf(
            PaintCurveStop(0.00f, 56, 5, 12),
            PaintCurveStop(0.12f, 88, 20, 30),
            PaintCurveStop(0.28f, 118, 36, 46),
            PaintCurveStop(0.48f, 148, 62, 68),
            PaintCurveStop(0.70f, 182, 98, 100),
            PaintCurveStop(0.88f, 214, 146, 148),
            PaintCurveStop(1.00f, 246, 216, 216),
        ),
        CarPaintStyle.CouturePurple to listOf(
            PaintCurveStop(0.00f, 34, 22, 48),
            PaintCurveStop(0.12f, 58, 40, 74),
            PaintCurveStop(0.28f, 80, 58, 98),
            PaintCurveStop(0.48f, 108, 84, 126),
            PaintCurveStop(0.70f, 142, 116, 158),
            PaintCurveStop(0.88f, 176, 154, 190),
            PaintCurveStop(1.00f, 230, 216, 238),
        ),
    )

    private val lutCache = ConcurrentHashMap<Pair<CarModelPreset, CarPaintStyle>, IntArray>()

    fun statsFor(model: CarModelPreset): CarLuminanceStats =
        statsByModel[model] ?: CarLuminanceStats(6f, 28f, 120f)

    fun evaluateCurveRgb(paint: CarPaintStyle, t: Float): Int {
        val stops = curvesByPaint.getValue(paint)
        if (t <= 0f) {
            val s = stops.first()
            return (s.r shl 16) or (s.g shl 8) or s.b
        }
        val last = stops.last()
        if (t >= 1f) {
            return (last.r shl 16) or (last.g shl 8) or last.b
        }
        for (i in 0 until stops.lastIndex) {
            val a = stops[i]
            val b = stops[i + 1]
            if (t >= a.t && t <= b.t) {
                val frac = (t - a.t) / (b.t - a.t)
                val r = (a.r + (b.r - a.r) * frac).roundToInt().coerceIn(0, 255)
                val g = (a.g + (b.g - a.g) * frac).roundToInt().coerceIn(0, 255)
                val bl = (a.b + (b.b - a.b) * frac).roundToInt().coerceIn(0, 255)
                return (r shl 16) or (g shl 8) or bl
            }
        }
        return (last.r shl 16) or (last.g shl 8) or last.b
    }

    fun luminanceLut(model: CarModelPreset, paint: CarPaintStyle): IntArray =
        lutCache.computeIfAbsent(model to paint) {
            buildLuminanceLut(statsFor(model), paint)
        }

    fun buildLuminanceLut(stats: CarLuminanceStats, paint: CarPaintStyle): IntArray {
        val span = max(48.0, (stats.p92 - stats.p08).toDouble())
        val lo = max(0.0, stats.p08 - span * 0.06)
        val hi = min(255.0, stats.p92 + span * 0.30)
        val denom = max(52.0, hi - lo)
        val midNorm = ((stats.p50 - lo) / denom).coerceIn(0.12, 0.85)
        val gamma = (ln(0.36) / ln(midNorm)).coerceIn(0.65, 1.85)
        return IntArray(256) { lum ->
            val tLin = ((lum - lo) / denom).coerceIn(0.0, 1.0)
            val t = tLin.pow(gamma).toFloat()
            evaluateCurveRgb(paint, t)
        }
    }

    /**
     * 对 ARGB 像素缓冲区执行原地车身漆面换色：
     * - 尺寸与蒙版 1:1 一致时走直查快速路径；
     * - 高清展厅图（1200×600）对 480×240 蒙版走零分配定点双线性采样，边界顺滑抗锯齿且不占额外大内存。
     */
    fun recolorPixelsInPlace(
        pixels: IntArray,
        width: Int,
        height: Int,
        maskAlpha: ByteArray,
        maskWidth: Int,
        maskHeight: Int,
        lut: IntArray,
    ) {
        if (width <= 0 || height <= 0 || maskWidth <= 0 || maskHeight <= 0) return
        if (width == maskWidth && height == maskHeight && maskAlpha.size >= pixels.size) {
            for (i in pixels.indices) {
                val m = maskAlpha[i].toInt() and 0xFF
                if (m == 0) continue
                val argb = pixels[i]
                val a = argb ushr 24
                if (a == 0) continue
                pixels[i] = blendPixel(argb, a, m, lut)
            }
            return
        }

        // 预计算水平双线性索引与 8-bit 权重（仅 ~14 KB 临时数组，避免分配整张 1200×600 临时 Bitmap）
        val x0Arr = IntArray(width)
        val x1Arr = IntArray(width)
        val fxArr = IntArray(width)
        val scaleX = maskWidth.toDouble() / width.toDouble()
        val maxMx = maskWidth - 1
        for (x in 0 until width) {
            val gx = ((x + 0.5) * scaleX - 0.5).coerceIn(0.0, maxMx.toDouble())
            val ix = floor(gx).toInt()
            x0Arr[x] = ix
            x1Arr[x] = min(ix + 1, maxMx)
            fxArr[x] = ((gx - ix) * 256.0).roundToInt().coerceIn(0, 256)
        }

        val scaleY = maskHeight.toDouble() / height.toDouble()
        val maxMy = maskHeight - 1
        for (y in 0 until height) {
            val gy = ((y + 0.5) * scaleY - 0.5).coerceIn(0.0, maxMy.toDouble())
            val iy = floor(gy).toInt()
            val y0Off = iy * maskWidth
            val y1Off = min(iy + 1, maxMy) * maskWidth
            val fy = ((gy - iy) * 256.0).roundToInt().coerceIn(0, 256)
            val invFy = 256 - fy
            val rowOff = y * width
            for (x in 0 until width) {
                val x0 = x0Arr[x]
                val x1 = x1Arr[x]
                val fx = fxArr[x]
                val invFx = 256 - fx
                val m00 = maskAlpha[y0Off + x0].toInt() and 0xFF
                val m10 = maskAlpha[y0Off + x1].toInt() and 0xFF
                val m01 = maskAlpha[y1Off + x0].toInt() and 0xFF
                val m11 = maskAlpha[y1Off + x1].toInt() and 0xFF
                if ((m00 or m10 or m01 or m11) == 0) continue
                val top = m00 * invFx + m10 * fx
                val bot = m01 * invFx + m11 * fx
                val m = (top * invFy + bot * fy + 32768) ushr 16
                if (m <= 0) continue
                val idx = rowOff + x
                val argb = pixels[idx]
                val a = argb ushr 24
                if (a == 0) continue
                pixels[idx] = blendPixel(argb, a, m, lut)
            }
        }
    }

    private fun blendPixel(argb: Int, alpha: Int, mask: Int, lut: IntArray): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val lum = (77 * r + 150 * g + 29 * b + 128) ushr 8
        val target = lut[lum]
        val tr = (target ushr 16) and 0xFF
        val tg = (target ushr 8) and 0xFF
        val tb = target and 0xFF
        if (mask >= 255) {
            return (alpha shl 24) or (tr shl 16) or (tg shl 8) or tb
        }
        val invM = 255 - mask
        val nr = (r * invM + tr * mask + 127) / 255
        val ng = (g * invM + tg * mask + 127) / 255
        val nb = (b * invM + tb * mask + 127) / 255
        return (alpha shl 24) or (nr shl 16) or (ng shl 8) or nb
    }
}

/**
 * Android 端全系 45 款车型车身漆面蒙版加载与实时换漆引擎：
 * - 蒙版资产位于 `assets/car_masks/<model_id>.png`（480×240 8-bit 灰度图，全系 45 款合计约 210 KB）；
 * - 内存按字节数组缓存已解码蒙版（上限 2 MB ≈ 17 款车型），同车切换 8 色全程毫秒级完成。
 */
object RuiCarPaintEngine {
    private class MaskPlane(
        val width: Int,
        val height: Int,
        val alpha: ByteArray,
    )

    private val maskCache = object : LruCache<String, MaskPlane>(2 * 1024) {
        override fun sizeOf(key: String, value: MaskPlane): Int =
            (value.alpha.size / 1024).coerceAtLeast(1)
    }

    private fun loadMaskPlane(context: Context, model: CarModelPreset): MaskPlane? {
        maskCache.get(model.id)?.let { return it }
        val app = context.applicationContext
        val decoded = runCatching {
            app.assets.open("car_masks/${model.id}.png").use { stream ->
                val opts = BitmapFactory.Options().apply {
                    inScaled = false
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }.onFailure { err ->
            runCatching {
                RuiXingApp.from(app).diagnosticLogger.error("ART", "maskLoadFailed model=${model.id}", err)
            }
        }.getOrNull() ?: return null

        return try {
            val w = decoded.width
            val h = decoded.height
            val pixels = IntArray(w * h)
            decoded.getPixels(pixels, 0, w, 0, 0, w, h)
            val alpha = ByteArray(pixels.size) { i -> (pixels[i] and 0xFF).toByte() }
            MaskPlane(w, h, alpha).also { maskCache.put(model.id, it) }
        } finally {
            decoded.recycle()
        }
    }

    /**
     * 对已解码的官方棚拍原图应用目标车漆；若原图本身为原生匹配色或蒙版不可用，则安全返回原图。
     */
    fun recolorBitmap(
        context: Context,
        source: Bitmap,
        model: CarModelPreset,
        paint: CarPaintStyle,
    ): Bitmap {
        if (model.usesNativeDrawable(paint)) return source
        val mask = loadMaskPlane(context, model) ?: return source
        val mutable = if (source.isMutable && source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            val copied = source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
            source.recycle()
            copied
        }
        val w = mutable.width
        val h = mutable.height
        val pixels = IntArray(w * h)
        mutable.getPixels(pixels, 0, w, 0, 0, w, h)
        val lut = RuiCarPaintMath.luminanceLut(model, paint)
        RuiCarPaintMath.recolorPixelsInPlace(
            pixels = pixels,
            width = w,
            height = h,
            maskAlpha = mask.alpha,
            maskWidth = mask.width,
            maskHeight = mask.height,
            lut = lut,
        )
        mutable.setPixels(pixels, 0, w, 0, 0, w, h)
        return mutable
    }
}
