package com.example.ruichekong.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ruichekong.data.HomeMapStyle
import com.example.ruichekong.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

private val ParkingMarkerAccent = Color(0xFF4C8DFF)

internal enum class RuiMiniMapThemeVariant {
    Dark,
    PureBlack,
    Light,
}

/**
 * 首页右上角停车地图快照配置常量。
 */
internal object RuiMiniMapSpec {
    const val Zoom: Int = 16
    const val OutputWidthPx: Int = 880
    const val OutputHeightPx: Int = 660
    const val TileDrawPx: Float = 494f

    /**
     * 停车标点在右上角大画幅地图层中的锚点位置（适配扩大 30% 后的右上画幅）：
     * - 水平 76%：落在右上开阔清晰路网区，彻底避开左侧车型标题
     * - 垂直 40%：与左侧车型标题齐平，低于状态栏图标且高于车身轮廓
     */
    const val MarkerFractionX: Float = 0.76f
    const val MarkerFractionY: Float = 0.40f

    /** 设置页预览底图尺寸（与首页同为 4:3）。 */
    const val PreviewWidthPx: Int = 360
    const val PreviewHeightPx: Int = 270
}

internal data class MiniMapTilePlacement(
    val tx: Int,
    val ty: Int,
    val leftPx: Float,
    val topPx: Float,
    val sizePx: Float,
)

/**
 * 纯 Kotlin Web Mercator（Slippy Map）投影与瓦片拼接视口计算（便于单元测试验证）。
 */
internal object RuiMiniMapMath {

    fun latLonToFractionalTile(lat: Double, lon: Double, zoom: Int): Pair<Double, Double> {
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val n = 2.0.pow(zoom.toDouble())
        val fx = (lon + 180.0) / 360.0 * n
        val latRad = Math.toRadians(clampedLat)
        val fy = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
        return fx to fy
    }

    fun computeTilePlan(
        lat: Double,
        lon: Double,
        zoom: Int = RuiMiniMapSpec.Zoom,
        outWidthPx: Int = RuiMiniMapSpec.OutputWidthPx,
        outHeightPx: Int = RuiMiniMapSpec.OutputHeightPx,
        tileDrawPx: Float = RuiMiniMapSpec.TileDrawPx,
        markerFractionX: Float = RuiMiniMapSpec.MarkerFractionX,
        markerFractionY: Float = RuiMiniMapSpec.MarkerFractionY,
    ): List<MiniMapTilePlacement> {
        val (fx, fy) = latLonToFractionalTile(lat, lon, zoom)
        val worldX = fx * tileDrawPx
        val worldY = fy * tileDrawPx
        val viewLeft = worldX - outWidthPx * markerFractionX
        val viewTop = worldY - outHeightPx * markerFractionY

        val maxTileIndex = (1 shl zoom) - 1
        val minTx = floor(viewLeft / tileDrawPx).toInt()
        val maxTx = floor((viewLeft + outWidthPx) / tileDrawPx).toInt()
        val minTy = floor(viewTop / tileDrawPx).toInt().coerceIn(0, maxTileIndex)
        val maxTy = floor((viewTop + outHeightPx) / tileDrawPx).toInt().coerceIn(0, maxTileIndex)

        val tileCount = 1 shl zoom
        return buildList {
            for (ty in minTy..maxTy) {
                for (rawTx in minTx..maxTx) {
                    val wrappedTx = ((rawTx % tileCount) + tileCount) % tileCount
                    add(
                        MiniMapTilePlacement(
                            tx = wrappedTx,
                            ty = ty,
                            leftPx = (rawTx * tileDrawPx - viewLeft).toFloat(),
                            topPx = (ty * tileDrawPx - viewTop).toFloat(),
                            sizePx = tileDrawPx,
                        ),
                    )
                }
            }
        }
    }

    fun buildCacheKey(lat: Double, lon: Double, zoom: Int = RuiMiniMapSpec.Zoom): String {
        // 按约 ~35 米网格聚合内存缓存键（仅存内存，绝不落盘持久化坐标）
        val qLat = (lat * 3000.0).roundToInt()
        val qLon = (lon * 3000.0).roundToInt()
        return "$zoom:$qLat:$qLon"
    }
}

/** C2 连续五次平滑插值（Ken Perlin smootherstep），彻底消除分段线性渐变产生的硬折线与马赫带。 */
private fun smootherstep(edge0: Float, edge1: Float, x: Float): Float {
    val span = edge1 - edge0
    if (span <= 0f) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / span).coerceIn(0f, 1f)
    return t * t * t * (t * (6f * t - 15f) + 10f)
}

/** 左侧宽幅五次平滑水平羽化透明度（扩大 30% 后仍确保左侧车名区域零干扰且过渡丝滑）。 */
internal fun horizontalFeatherAlpha(u: Float, satellite: Boolean): Float {
    val x = u.coerceIn(0f, 1f)
    return if (satellite) {
        smootherstep(0.18f, 0.79f, x)
    } else {
        smootherstep(0.14f, 0.76f, x)
    }
}

/** 上下五次平滑垂直羽化透明度（顶部柔和融入状态栏，底部 50% 高度丝滑消隐于车身之上）。 */
internal fun verticalFeatherAlpha(v: Float): Float {
    val y = v.coerceIn(0f, 1f)
    return when {
        y < 0.22f -> 0.14f + 0.86f * smootherstep(0.00f, 0.22f, y)
        y <= 0.48f -> 1.00f
        else -> 1.00f - smootherstep(0.48f, 0.98f, y)
    }
}

/**
 * 2D 复合羽化透明度：在水平 × 垂直五次羽化基础上叠加左下象限椭圆径向柔角衰减，
 * 消除直角方形边界感，同时保持右上角停车标点视域 100% 清晰锐利。
 */
internal fun cornerFeatherAlpha(u: Float, v: Float, satellite: Boolean): Float {
    val base = horizontalFeatherAlpha(u, satellite) * verticalFeatherAlpha(v)
    if (base <= 0.001f) return 0f
    val dx = ((0.88f - u) / 0.84f).coerceAtLeast(0f)
    val dy = ((v - 0.30f) / 0.72f).coerceAtLeast(0f)
    if (dx <= 0f || dy <= 0f) return base
    val dist = sqrt(dx * dx + dy * dy)
    val radialSoft = 1f - smootherstep(0.62f, 1.08f, dist)
    return base * radialSoft
}

private fun precomputeHorizontalAlphas(width: Int, satellite: Boolean): FloatArray {
    val denom = (width - 1).coerceAtLeast(1).toFloat()
    return FloatArray(width) { x -> horizontalFeatherAlpha(x / denom, satellite) }
}

private fun precomputeVerticalAlphas(height: Int): FloatArray {
    val denom = (height - 1).coerceAtLeast(1).toFloat()
    return FloatArray(height) { y -> verticalFeatherAlpha(y / denom) }
}

/**
 * 轻量级路网/卫星瓦片异步拼图、着色、羽化预烘焙与内存缓存：
 * - 按车辆 GCJ-02 坐标并行拉取高德瓦片（默认路网 style=7 / 卫星实景 style=6）
 * - 左/底羽化透明度在后台像素处理时一次烘焙进 ARGB_8888 位图，绘制阶段零离屏图层与零 DstIn 合成
 * - 坐标与拼图仅存内存，绝不落盘持久化或写日志
 */
object RuiMiniMapTileCache {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val rawRoadCache = ConcurrentHashMap<String, Bitmap>()
    private val rawSatelliteCache = ConcurrentHashMap<String, Bitmap>()
    private val styledCache = ConcurrentHashMap<String, ImageBitmap>()
    private val previewCache = ConcurrentHashMap<String, ImageBitmap>()

    internal fun buildTileUrls(tx: Int, ty: Int, zoom: Int, satellite: Boolean): List<String> {
        val hostIdx = ((tx + ty) and 3) + 1
        return if (satellite) {
            listOf(
                "https://webst0$hostIdx.is.autonavi.com/appmaptile?style=6&x=$tx&y=$ty&z=$zoom",
                "https://wprd0$hostIdx.is.autonavi.com/appmaptile?lang=zh_cn&size=1&style=6&x=$tx&y=$ty&z=$zoom",
            )
        } else {
            // 实测验证 HTTP 200：wprd01..04 + style=7 + scl=2 返回 512×512 无杂乱商铺 POI 的纯净建筑路网
            listOf(
                "https://wprd0$hostIdx.is.autonavi.com/appmaptile?lang=zh_cn&size=1&style=7&scl=2&x=$tx&y=$ty&z=$zoom",
                "https://webrd0$hostIdx.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=7&x=$tx&y=$ty&z=$zoom",
            )
        }
    }

    private fun styledKey(lat: Double, lon: Double, style: HomeMapStyle, variant: RuiMiniMapThemeVariant) =
        "${RuiMiniMapMath.buildCacheKey(lat, lon)}:${style.name}:${variant.name}"

    internal fun peek(
        lat: Double,
        lon: Double,
        style: HomeMapStyle,
        variant: RuiMiniMapThemeVariant,
    ): ImageBitmap? = styledCache[styledKey(lat, lon, style, variant)]

    internal suspend fun loadSnapshot(
        lat: Double,
        lon: Double,
        style: HomeMapStyle,
        variant: RuiMiniMapThemeVariant,
        allowProceduralFallback: Boolean,
    ): ImageBitmap? {
        val key = styledKey(lat, lon, style, variant)
        styledCache[key]?.let { return it }

        return withContext(Dispatchers.IO) {
            styledCache[key]?.let { return@withContext it }

            val baseKey = RuiMiniMapMath.buildCacheKey(lat, lon)
            val isSatellite = style == HomeMapStyle.Satellite
            val rawCache = if (isSatellite) rawSatelliteCache else rawRoadCache
            val rawBitmap = rawCache[baseKey] ?: run {
                val placements = RuiMiniMapMath.computeTilePlan(lat = lat, lon = lon)
                val fetchedTiles = coroutineScope {
                    placements.map { placement ->
                        async {
                            placement to fetchSingleTile(placement.tx, placement.ty, RuiMiniMapSpec.Zoom, isSatellite)
                        }
                    }.awaitAll()
                }

                val validTiles = fetchedTiles.filter { it.second != null }
                val stitched = if (validTiles.isNotEmpty()) {
                    stitchTiles(
                        validTiles,
                        if (isSatellite) android.graphics.Color.rgb(30, 36, 32) else android.graphics.Color.rgb(245, 245, 240),
                    )
                } else if (allowProceduralFallback) {
                    if (isSatellite) renderDemoFallbackSatellite() else renderDemoFallbackRoadNetwork()
                } else {
                    null
                }
                if (stitched != null) {
                    if (rawCache.size >= 4) rawCache.clear()
                    rawCache[baseKey] = stitched
                }
                stitched
            } ?: return@withContext null

            val styledBmp = applyMapStyle(rawBitmap, style, variant)
            styledBmp.prepareToDraw()
            if (styledCache.size >= 12) styledCache.clear()
            val img = styledBmp.asImageBitmap()
            styledCache[key] = img
            img
        }
    }

    internal fun peekPreview(style: HomeMapStyle, variant: RuiMiniMapThemeVariant): ImageBitmap? =
        previewCache["preview:${style.name}:${variant.name}"]

    /** 设置页预览：使用内置示意底图，与首页走同一套着色与羽化烘焙，离线即时呈现。 */
    internal suspend fun loadPreview(style: HomeMapStyle, variant: RuiMiniMapThemeVariant): ImageBitmap {
        val key = "preview:${style.name}:${variant.name}"
        previewCache[key]?.let { return it }
        return withContext(Dispatchers.Default) {
            val w = RuiMiniMapSpec.PreviewWidthPx
            val h = RuiMiniMapSpec.PreviewHeightPx
            val base = if (style == HomeMapStyle.Satellite) {
                renderDemoFallbackSatellite(w, h)
            } else {
                renderDemoFallbackRoadNetwork(w, h)
            }
            val styledBmp = applyMapStyle(base, style, variant)
            styledBmp.prepareToDraw()
            val img = styledBmp.asImageBitmap()
            if (previewCache.size >= 8) previewCache.clear()
            previewCache[key] = img
            img
        }
    }

    private fun fetchSingleTile(tx: Int, ty: Int, zoom: Int, satellite: Boolean): Bitmap? {
        for (url in buildTileUrls(tx, ty, zoom, satellite)) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android)")
                .build()
            val bmp = runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }
        return null
    }

    private fun stitchTiles(tiles: List<Pair<MiniMapTilePlacement, Bitmap?>>, backgroundColor: Int): Bitmap {
        val out = Bitmap.createBitmap(
            RuiMiniMapSpec.OutputWidthPx,
            RuiMiniMapSpec.OutputHeightPx,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = AndroidCanvas(out)
        canvas.drawColor(backgroundColor)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for ((placement, bmp) in tiles) {
            if (bmp == null) continue
            val dst = RectF(
                placement.leftPx,
                placement.topPx,
                placement.leftPx + placement.sizePx,
                placement.topPx + placement.sizePx,
            )
            canvas.drawBitmap(bmp, null, dst, paint)
            bmp.recycle()
        }
        return out
    }

    private fun applyMapStyle(source: Bitmap, style: HomeMapStyle, variant: RuiMiniMapThemeVariant): Bitmap =
        if (style == HomeMapStyle.Satellite) applySatelliteTone(source, variant) else applyAutomotiveRoadStyle(source, variant)

    /** 卫星影像按主题轻度降饱和并压暗，同时直接烘焙左/底羽化 Alpha。 */
    private fun applySatelliteTone(source: Bitmap, variant: RuiMiniMapThemeVariant): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val xAlpha = precomputeHorizontalAlphas(w, satellite = true)
        val yAlpha = precomputeVerticalAlphas(h)
        val brightness: Float
        val desat: Float
        when (variant) {
            RuiMiniMapThemeVariant.Light -> { brightness = 1.0f; desat = 0.10f }
            RuiMiniMapThemeVariant.Dark -> { brightness = 0.82f; desat = 0.16f }
            RuiMiniMapThemeVariant.PureBlack -> { brightness = 0.72f; desat = 0.22f }
        }
        val satKeep = 1f - desat
        val invW = 1f / (w - 1).coerceAtLeast(1).toFloat()
        val invH = 1f / (h - 1).coerceAtLeast(1).toFloat()
        for (y in 0 until h) {
            val ya = yAlpha[y] * 255f
            val rowOffset = y * w
            if (ya <= 0.5f) {
                for (x in 0 until w) pixels[rowOffset + x] = 0
                continue
            }
            val dy = ((y * invH - 0.30f) / 0.72f).coerceAtLeast(0f)
            val dySq = dy * dy
            for (x in 0 until w) {
                var alphaF = xAlpha[x] * ya
                if (alphaF > 0.5f && dy > 0f) {
                    val dx = ((0.88f - x * invW) / 0.84f).coerceAtLeast(0f)
                    if (dx > 0f) {
                        alphaF *= 1f - smootherstep(0.62f, 1.08f, sqrt(dx * dx + dySq))
                    }
                }
                val a = alphaF.roundToInt().coerceIn(0, 255)
                val idx = rowOffset + x
                if (a == 0) {
                    pixels[idx] = 0
                    continue
                }
                val c = pixels[idx]
                val r = ((c ushr 16) and 0xFF).toFloat()
                val g = ((c ushr 8) and 0xFF).toFloat()
                val b = (c and 0xFF).toFloat()
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val nr = (lum + (r - lum) * satKeep) * brightness
                val ng = (lum + (g - lum) * satKeep) * brightness
                val nb = (lum + (b - lum) * satKeep) * brightness
                pixels[idx] = (a shl 24) or
                    (nr.roundToInt().coerceIn(0, 255) shl 16) or
                    (ng.roundToInt().coerceIn(0, 255) shl 8) or
                    nb.roundToInt().coerceIn(0, 255)
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    /**
     * 默认「展厅冷灰蓝」连续平滑像素级车机路网重着色，并同步烘焙左/底羽化 Alpha（绘制阶段零离屏合成）：
     * - 暗夜 / 纯黑 OLED：深黑曜石街区 + 清晰冷灰蓝次干道 + 柔和钴蓝主干道 + 暗午夜水系
     * - 浅色模式：纯净银灰建筑街区 + 锐利亮白与冷灰描边路网
     */
    private fun applyAutomotiveRoadStyle(
        source: Bitmap,
        variant: RuiMiniMapThemeVariant,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val xAlpha = precomputeHorizontalAlphas(w, satellite = false)
        val yAlpha = precomputeVerticalAlphas(h)

        val isLight = variant == RuiMiniMapThemeVariant.Light
        val isPureBlack = variant == RuiMiniMapThemeVariant.PureBlack

        val baseR = when (variant) {
            RuiMiniMapThemeVariant.PureBlack -> 6f
            RuiMiniMapThemeVariant.Dark -> 16f
            RuiMiniMapThemeVariant.Light -> 230f
        }
        val baseG = when (variant) {
            RuiMiniMapThemeVariant.PureBlack -> 8f
            RuiMiniMapThemeVariant.Dark -> 19f
            RuiMiniMapThemeVariant.Light -> 234f
        }
        val baseB = when (variant) {
            RuiMiniMapThemeVariant.PureBlack -> 12f
            RuiMiniMapThemeVariant.Dark -> 25f
            RuiMiniMapThemeVariant.Light -> 240f
        }
        val bldR = if (isPureBlack) 12f else 23f
        val bldG = if (isPureBlack) 15f else 27f
        val bldB = if (isPureBlack) 21f else 35f

        val invW = 1f / (w - 1).coerceAtLeast(1).toFloat()
        val invH = 1f / (h - 1).coerceAtLeast(1).toFloat()
        for (y in 0 until h) {
            val ya = yAlpha[y] * 255f
            val rowOffset = y * w
            if (ya <= 0.5f) {
                for (x in 0 until w) pixels[rowOffset + x] = 0
                continue
            }
            val dy = ((y * invH - 0.30f) / 0.72f).coerceAtLeast(0f)
            val dySq = dy * dy
            for (x in 0 until w) {
                var alphaF = xAlpha[x] * ya
                if (alphaF > 0.5f && dy > 0f) {
                    val dx = ((0.88f - x * invW) / 0.84f).coerceAtLeast(0f)
                    if (dx > 0f) {
                        alphaF *= 1f - smootherstep(0.62f, 1.08f, sqrt(dx * dx + dySq))
                    }
                }
                val a = alphaF.roundToInt().coerceIn(0, 255)
                val idx = rowOffset + x
                if (a == 0) {
                    pixels[idx] = 0
                    continue
                }
                val c = pixels[idx]
                val r = ((c ushr 16) and 0xFF).toFloat()
                val g = ((c ushr 8) and 0xFF).toFloat()
                val b = (c and 0xFF).toFloat()

                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val spread = maxC - minC

                val warmDiff = r - b
                val blueDiff = b - r
                val greenDiff = g - max(r, b)

                val neutralW = 1f - smoothstep(8f, 22f, spread)
                val whiteRoadW = smoothstep(246.5f, 254.0f, lum) * neutralW
                val arteryW = smoothstep(14f, 44f, warmDiff) * smoothstep(188f, 225f, r)
                val casingLow = smoothstep(145f, 196f, lum)
                val casingHigh = 1f - smoothstep(220f, 236f, lum)
                val casingW = casingLow * casingHigh * neutralW
                val blockLow = smoothstep(225f, 233f, lum)
                val blockHigh = 1f - smoothstep(238f, 243f, lum)
                val buildingW = blockLow * blockHigh * neutralW
                val waterW = smoothstep(14f, 36f, blueDiff) * smoothstep(155f, 200f, b)
                val parkW = smoothstep(6f, 22f, greenDiff) * (1f - arteryW)

                var outR = baseR
                var outG = baseG
                var outB = baseB

                if (!isLight) {
                    outR = blendChannel(outR, bldR, buildingW * 0.85f)
                    outG = blendChannel(outG, bldG, buildingW * 0.85f)
                    outB = blendChannel(outB, bldB, buildingW * 0.85f)

                    outR = blendChannel(outR, 14f, waterW * 0.90f)
                    outG = blendChannel(outG, 28f, waterW * 0.90f)
                    outB = blendChannel(outB, 48f, waterW * 0.90f)

                    outR = blendChannel(outR, 16f, parkW * 0.65f)
                    outG = blendChannel(outG, 26f, parkW * 0.65f)
                    outB = blendChannel(outB, 24f, parkW * 0.65f)

                    outR = blendChannel(outR, 76f, casingW * 0.92f)
                    outG = blendChannel(outG, 92f, casingW * 0.92f)
                    outB = blendChannel(outB, 118f, casingW * 0.92f)

                    outR = blendChannel(outR, 112f, whiteRoadW)
                    outG = blendChannel(outG, 132f, whiteRoadW)
                    outB = blendChannel(outB, 164f, whiteRoadW)

                    outR = blendChannel(outR, 126f, arteryW)
                    outG = blendChannel(outG, 164f, arteryW)
                    outB = blendChannel(outB, 220f, arteryW)
                } else {
                    outR = blendChannel(outR, 206f, buildingW * 0.92f)
                    outG = blendChannel(outG, 212f, buildingW * 0.92f)
                    outB = blendChannel(outB, 222f, buildingW * 0.92f)

                    outR = blendChannel(outR, 176f, waterW * 0.90f)
                    outG = blendChannel(outG, 206f, waterW * 0.90f)
                    outB = blendChannel(outB, 238f, waterW * 0.90f)

                    outR = blendChannel(outR, 200f, parkW * 0.68f)
                    outG = blendChannel(outG, 222f, parkW * 0.68f)
                    outB = blendChannel(outB, 206f, parkW * 0.68f)

                    outR = blendChannel(outR, 128f, casingW * 0.95f)
                    outG = blendChannel(outG, 140f, casingW * 0.95f)
                    outB = blendChannel(outB, 160f, casingW * 0.95f)

                    outR = blendChannel(outR, 255f, whiteRoadW)
                    outG = blendChannel(outG, 255f, whiteRoadW)
                    outB = blendChannel(outB, 255f, whiteRoadW)

                    outR = blendChannel(outR, 88f, arteryW * 0.94f)
                    outG = blendChannel(outG, 126f, arteryW * 0.94f)
                    outB = blendChannel(outB, 184f, arteryW * 0.94f)
                }

                if (lum < 120f && abs(r - g) < 16f && abs(g - b) < 16f) {
                    val inkW = 1f - smoothstep(60f, 120f, lum)
                    outR = blendChannel(outR, baseR, inkW * 0.72f)
                    outG = blendChannel(outG, baseG, inkW * 0.72f)
                    outB = blendChannel(outB, baseB, inkW * 0.72f)
                }

                pixels[idx] = (a shl 24) or
                    (outR.roundToInt().coerceIn(0, 255) shl 16) or
                    (outG.roundToInt().coerceIn(0, 255) shl 8) or
                    outB.roundToInt().coerceIn(0, 255)
            }
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun blendChannel(base: Float, target: Float, weight: Float): Float {
        val w = weight.coerceIn(0f, 1f)
        return base + (target - base) * w
    }

    /** 离线演示 / 设置页预览用的街区路网（严格按高德日间色彩约定绘制）。 */
    private fun renderDemoFallbackRoadNetwork(
        widthPx: Int = RuiMiniMapSpec.OutputWidthPx,
        heightPx: Int = RuiMiniMapSpec.OutputHeightPx,
    ): Bitmap {
        val w = widthPx.toFloat()
        val h = heightPx.toFloat()
        val k = w / 560f
        val out = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        canvas.drawColor(android.graphics.Color.rgb(245, 245, 240))

        val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(234, 234, 229)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(w * 0.14f, h * 0.10f, w * 0.44f, h * 0.40f), 14f * k, 14f * k, blockPaint)
        canvas.drawRoundRect(RectF(w * 0.54f, h * 0.08f, w * 0.90f, h * 0.40f), 16f * k, 16f * k, blockPaint)
        canvas.drawRoundRect(RectF(w * 0.54f, h * 0.52f, w * 0.92f, h * 0.86f), 16f * k, 16f * k, blockPaint)

        val casingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(206, 210, 218)
            strokeWidth = 14f * k
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val localRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(255, 255, 255)
            strokeWidth = 9.5f * k
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val arteryCasing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(202, 206, 214)
            strokeWidth = 22f * k
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val arteryRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(254, 216, 124)
            strokeWidth = 16f * k
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }

        val minorLines = listOf(
            floatArrayOf(w * 0.72f, 0f, w * 0.68f, h),
            floatArrayOf(w * 0.12f, h * 0.22f, w * 0.98f, h * 0.23f),
            floatArrayOf(w * 0.22f, h * 0.72f, w * 0.98f, h * 0.70f),
            floatArrayOf(w * 0.48f, h * 0.45f, w * 0.96f, h * 0.86f),
        )
        for (l in minorLines) {
            canvas.drawLine(l[0], l[1], l[2], l[3], casingPaint)
            canvas.drawLine(l[0], l[1], l[2], l[3], localRoad)
        }
        val majorLines = listOf(
            floatArrayOf(w * 0.08f, h * 0.45f, w * 0.98f, h * 0.45f),
            floatArrayOf(w * 0.48f, 0f, w * 0.51f, h),
        )
        for (l in majorLines) {
            canvas.drawLine(l[0], l[1], l[2], l[3], arteryCasing)
            canvas.drawLine(l[0], l[1], l[2], l[3], arteryRoad)
        }
        return out
    }

    /** 离线演示 / 设置页预览用的航拍示意图：固定种子，每次绘制结果一致。 */
    private fun renderDemoFallbackSatellite(
        widthPx: Int = RuiMiniMapSpec.OutputWidthPx,
        heightPx: Int = RuiMiniMapSpec.OutputHeightPx,
    ): Bitmap {
        val w = widthPx.toFloat()
        val h = heightPx.toFloat()
        val k = w / 560f
        val out = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        canvas.drawColor(android.graphics.Color.rgb(46, 58, 44))
        var seed = 20240611L
        fun next(): Float {
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            return (seed % 10000L) / 10000f
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        repeat(120) {
            val x = next() * w
            val y = next() * h
            val bw = (14f + next() * 42f) * k
            val bh = (10f + next() * 30f) * k
            val v = 64 + (next() * 70f).toInt()
            paint.color = if (next() > 0.5f) {
                android.graphics.Color.rgb(v, v + 10, v - 8)
            } else {
                android.graphics.Color.rgb(v + 40, v + 36, v + 28)
            }
            canvas.drawRect(x, y, x + bw, y + bh, paint)
        }
        repeat(80) {
            paint.color = android.graphics.Color.rgb(34 + (next() * 26f).toInt(), 70 + (next() * 36f).toInt(), 36)
            canvas.drawCircle(next() * w, next() * h, (4f + next() * 8f) * k, paint)
        }
        val road = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = android.graphics.Color.argb(150, 190, 188, 182)
            strokeWidth = 10f * k
        }
        canvas.drawLine(w * 0.08f, h * 0.45f, w * 0.98f, h * 0.45f, road)
        canvas.drawLine(w * 0.48f, 0f, w * 0.51f, h, road)
        road.strokeWidth = 6f * k
        canvas.drawLine(w * 0.72f, 0f, w * 0.68f, h, road)
        canvas.drawLine(w * 0.12f, h * 0.22f, w * 0.98f, h * 0.23f, road)
        canvas.drawLine(w * 0.22f, h * 0.72f, w * 0.98f, h * 0.70f, road)
        return out
    }
}

@Composable
private fun rememberMiniMapVariant(): RuiMiniMapThemeVariant {
    val surfaceLum = MaterialTheme.colorScheme.surface.luminance()
    val isDark = surfaceLum < 0.5f
    val isPureBlack = isDark && surfaceLum < 0.002f
    return when {
        isPureBlack -> RuiMiniMapThemeVariant.PureBlack
        isDark -> RuiMiniMapThemeVariant.Dark
        else -> RuiMiniMapThemeVariant.Light
    }
}

@Composable
internal fun rememberHeroMiniMapSnapshot(
    lat: Double?,
    lon: Double?,
    style: HomeMapStyle,
    variant: RuiMiniMapThemeVariant,
    allowProceduralFallback: Boolean,
): State<ImageBitmap?> {
    val state = remember(lat, lon, style, variant) {
        mutableStateOf(
            if (lat != null && lon != null) RuiMiniMapTileCache.peek(lat, lon, style, variant) else null,
        )
    }
    LaunchedEffect(lat, lon, style, variant, allowProceduralFallback) {
        if (lat == null || lon == null) {
            state.value = null
            return@LaunchedEffect
        }
        val cached = RuiMiniMapTileCache.peek(lat, lon, style, variant)
        if (cached != null) {
            state.value = cached
            return@LaunchedEffect
        }
        state.value = RuiMiniMapTileCache.loadSnapshot(
            lat = lat,
            lon = lon,
            style = style,
            variant = variant,
            allowProceduralFallback = allowProceduralFallback,
        )
    }
    return state
}

/** 羽化透明度已预烘焙至位图 Alpha 通道，单次普通 Image 绘制，零离屏缓冲。 */
@Composable
private fun MiniMapFeatheredImage(
    bitmap: ImageBitmap,
    modifier: Modifier = Modifier,
) {
    Image(
        bitmap = bitmap,
        contentDescription = "车辆停车位置路网预览",
        contentScale = ContentScale.FillBounds,
        modifier = modifier,
    )
}

/** 清晰停车标点（零阴影 API）。 */
@Composable
private fun MiniMapParkingMarker(isDark: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val center = Offset(
            x = size.width * RuiMiniMapSpec.MarkerFractionX,
            y = size.height * RuiMiniMapSpec.MarkerFractionY,
        )
        val haloRadius = 12.dp.toPx()
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    ParkingMarkerAccent.copy(alpha = if (isDark) 0.44f else 0.36f),
                    Color.Transparent,
                ),
                center = center,
                radius = haloRadius,
            ),
            radius = haloRadius,
            center = center,
        )
        drawCircle(
            color = if (isDark) Color(0xFFF2F6FC) else Color.White,
            radius = 6.0.dp.toPx(),
            center = center,
        )
        drawCircle(
            color = ParkingMarkerAccent,
            radius = 4.1.dp.toPx(),
            center = center,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.92f),
            radius = 1.3.dp.toPx(),
            center = center,
        )
    }
}

/**
 * 首页右上角大画幅渐隐停车地图层（羽化已预烘焙至位图，零离屏合成 + 顶层锐利停车标点）。
 */
@Composable
internal fun RuiHeroCornerMapOverlay(
    lat: Double?,
    lon: Double?,
    isDemoMode: Boolean,
    modifier: Modifier = Modifier,
    mapStyle: HomeMapStyle = HomeMapStyle.ShowroomSlate,
) {
    val reducedMotion = LocalReducedMotion.current
    val variant = rememberMiniMapVariant()
    val isDark = variant != RuiMiniMapThemeVariant.Light

    val mapBitmap by rememberHeroMiniMapSnapshot(
        lat = lat,
        lon = lon,
        style = mapStyle,
        variant = variant,
        allowProceduralFallback = isDemoMode,
    )
    val revealAlpha by animateFloatAsState(
        targetValue = if (mapBitmap != null) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 280),
        label = "cornerMapReveal",
    )
    val bmp = mapBitmap ?: return

    Box(modifier = modifier.alpha(revealAlpha)) {
        MiniMapFeatheredImage(bitmap = bmp, modifier = Modifier.fillMaxSize())
        MiniMapParkingMarker(isDark = isDark, modifier = Modifier.fillMaxSize())
    }
}

/**
 * 设置页地图样式预览条：在当前主题下同时展示车型标题与地图，直观判断标题可读性。
 */
@Composable
internal fun RuiMapStylePreviewBanner(
    mapStyle: HomeMapStyle,
    modelName: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val variant = rememberMiniMapVariant()
    val isDark = variant != RuiMiniMapThemeVariant.Light
    val bitmap = remember(mapStyle, variant) {
        mutableStateOf(RuiMiniMapTileCache.peekPreview(mapStyle, variant))
    }
    LaunchedEffect(mapStyle, variant) {
        if (bitmap.value == null) bitmap.value = RuiMiniMapTileCache.loadPreview(mapStyle, variant)
    }
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(shape)
            .background(scheme.surface)
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.36f), shape),
    ) {
        val bmp = bitmap.value
        if (bmp != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxHeight()
                    .aspectRatio(4f / 3f),
            ) {
                MiniMapFeatheredImage(bitmap = bmp, modifier = Modifier.fillMaxSize())
                MiniMapParkingMarker(isDark = isDark, modifier = Modifier.fillMaxSize())
            }
        }
        Column(modifier = Modifier.padding(start = 14.dp, top = 14.dp, end = 14.dp)) {
            Text(
                text = modelName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "已上锁 · 车内 23.5°C",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
