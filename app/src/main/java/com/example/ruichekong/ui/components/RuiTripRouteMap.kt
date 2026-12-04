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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.ruichekong.data.HomeMapStyle
import com.example.ruichekong.data.TripTrackPoint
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
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val RouteStartColor = Color(0xFF22C55E)
private val RouteEndColor = Color(0xFF3B82F6)
private val RouteLineDarkStart = Color(0xFF34D399)
private val RouteLineDarkEnd = Color(0xFF60A5FA)
private val RouteLineLightStart = Color(0xFF16A34A)
private val RouteLineLightEnd = Color(0xFF2563EB)

/**
 * 行程地图视口与投影计划（纯 Kotlin，便于单元测试验证投影精度与缩放边界）。
 */
internal data class TripMapViewport(
    val zoom: Int,
    val tileDrawPx: Float,
    val viewLeftPx: Double,
    val viewTopPx: Double,
    val widthPx: Int,
    val heightPx: Int,
    val placements: List<MiniMapTilePlacement>,
)

internal object RuiTripMapMath {
    const val DefaultWidthPx: Int = 960
    const val DefaultHeightPx: Int = 620
    const val DefaultTileDrawPx: Float = 384f
    const val MinZoom: Int = 4
    const val MaxZoom: Int = 17
    const val SinglePointZoom: Int = 15

    /**
     * 过滤 GPS 偶发飞点（与中位点偏离超过 8 度以上的异常点），避免单个异常点把整段行程缩放拉爆。
     */
    fun filterTrackOutliers(points: List<TripTrackPoint>): List<TripTrackPoint> {
        if (points.size < 4) return points
        val sortedLat = points.map { it.lat }.sorted()
        val sortedLon = points.map { it.lon }.sorted()
        val medLat = sortedLat[sortedLat.size / 2]
        val medLon = sortedLon[sortedLon.size / 2]
        val kept = points.filter { abs(it.lat - medLat) <= 8.0 && abs(it.lon - medLon) <= 8.0 }
        return if (kept.size >= 2) kept else points
    }

    /**
     * 按轨迹包络自动计算最优整数缩放级与瓦片拼接计划，确保无论市内短途还是数百公里跨城长途都完整落在视口安全区内。
     */
    fun computeTrackViewport(
        points: List<TripTrackPoint>,
        widthPx: Int = DefaultWidthPx,
        heightPx: Int = DefaultHeightPx,
        tileDrawPx: Float = DefaultTileDrawPx,
        sidePaddingFraction: Float = 0.14f,
        topPaddingFraction: Float = 0.22f,
        bottomPaddingFraction: Float = 0.18f,
    ): TripMapViewport {
        require(points.isNotEmpty()) { "points must not be empty" }
        val clean = filterTrackOutliers(points)
        val minLat = clean.minOf { it.lat }
        val maxLat = clean.maxOf { it.lat }
        val minLon = clean.minOf { it.lon }
        val maxLon = clean.maxOf { it.lon }

        val availW = (widthPx * (1f - sidePaddingFraction * 2f)).coerceAtLeast(120f)
        val availH = (heightPx * (1f - topPaddingFraction - bottomPaddingFraction)).coerceAtLeast(100f)

        val chosenZoom = if (clean.size == 1 || (abs(maxLat - minLat) < 0.0002 && abs(maxLon - minLon) < 0.0002)) {
            SinglePointZoom
        } else {
            var best = MinZoom
            for (z in MaxZoom downTo MinZoom) {
                val (fxMin, fyMin) = RuiMiniMapMath.latLonToFractionalTile(maxLat, minLon, z)
                val (fxMax, fyMax) = RuiMiniMapMath.latLonToFractionalTile(minLat, maxLon, z)
                val spanW = abs(fxMax - fxMin) * tileDrawPx
                val spanH = abs(fyMax - fyMin) * tileDrawPx
                if (spanW <= availW && spanH <= availH) {
                    best = z
                    break
                }
            }
            best
        }

        val (fxMin, fyMin) = RuiMiniMapMath.latLonToFractionalTile(maxLat, minLon, chosenZoom)
        val (fxMax, fyMax) = RuiMiniMapMath.latLonToFractionalTile(minLat, maxLon, chosenZoom)
        val centerWorldX = ((fxMin + fxMax) * 0.5) * tileDrawPx
        val centerWorldY = ((fyMin + fyMax) * 0.5) * tileDrawPx

        val targetScreenCenterX = widthPx * 0.5
        val targetScreenCenterY = heightPx * (topPaddingFraction + (1f - topPaddingFraction - bottomPaddingFraction) * 0.5)
        val viewLeft = centerWorldX - targetScreenCenterX
        val viewTop = centerWorldY - targetScreenCenterY

        val placements = buildTilePlacements(
            zoom = chosenZoom,
            viewLeft = viewLeft,
            viewTop = viewTop,
            widthPx = widthPx,
            heightPx = heightPx,
            tileDrawPx = tileDrawPx,
        )
        return TripMapViewport(
            zoom = chosenZoom,
            tileDrawPx = tileDrawPx,
            viewLeftPx = viewLeft,
            viewTopPx = viewTop,
            widthPx = widthPx,
            heightPx = heightPx,
            placements = placements,
        )
    }

    /** 将经纬度精确投影到 `[0..1, 0..1]` 归一化画布坐标，与底图位图严格 1:1 零畸变对齐。 */
    fun projectNormalized(lat: Double, lon: Double, viewport: TripMapViewport): Pair<Float, Float> {
        val (fx, fy) = RuiMiniMapMath.latLonToFractionalTile(lat, lon, viewport.zoom)
        val px = fx * viewport.tileDrawPx - viewport.viewLeftPx
        val py = fy * viewport.tileDrawPx - viewport.viewTopPx
        return (px / viewport.widthPx).toFloat() to (py / viewport.heightPx).toFloat()
    }

    fun buildViewportCacheKey(
        viewport: TripMapViewport,
        style: HomeMapStyle,
        variant: RuiMiniMapThemeVariant,
    ): String {
        val qLeft = (viewport.viewLeftPx / 8.0).roundToInt()
        val qTop = (viewport.viewTopPx / 8.0).roundToInt()
        return "${viewport.zoom}:${viewport.widthPx}x${viewport.heightPx}:$qLeft:$qTop:${style.name}:${variant.name}"
    }

    private fun buildTilePlacements(
        zoom: Int,
        viewLeft: Double,
        viewTop: Double,
        widthPx: Int,
        heightPx: Int,
        tileDrawPx: Float,
    ): List<MiniMapTilePlacement> {
        val maxTileIndex = (1 shl zoom) - 1
        val minTx = floor(viewLeft / tileDrawPx).toInt()
        val maxTx = floor((viewLeft + widthPx) / tileDrawPx).toInt()
        val minTy = floor(viewTop / tileDrawPx).toInt().coerceIn(0, maxTileIndex)
        val maxTy = floor((viewTop + heightPx) / tileDrawPx).toInt().coerceIn(0, maxTileIndex)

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
}

/**
 * 全画幅行程地图瓦片拉取、车机风格着染与纯内存缓存：
 * - 复用高德纯净建筑路网（style=7&scl=2）与卫星实景（style=6）瓦片源
 * - 全画幅不透明渲染（不做首页右上角挖空羽化），深色/纯黑 OLED/浅色全自动适配
 * - 所有瓦片与拼图仅驻留内存，绝不落盘持久化或输出坐标日志
 */
internal object RuiTripMapTileCache {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    private val rawTileCache = ConcurrentHashMap<String, Bitmap>()
    private val snapshotCache = ConcurrentHashMap<String, ImageBitmap>()

    fun peekSnapshot(
        viewport: TripMapViewport,
        style: HomeMapStyle,
        variant: RuiMiniMapThemeVariant,
    ): ImageBitmap? = snapshotCache[RuiTripMapMath.buildViewportCacheKey(viewport, style, variant)]

    suspend fun loadSnapshot(
        viewport: TripMapViewport,
        style: HomeMapStyle,
        variant: RuiMiniMapThemeVariant,
    ): ImageBitmap? {
        val key = RuiTripMapMath.buildViewportCacheKey(viewport, style, variant)
        snapshotCache[key]?.let { return it }

        return withContext(Dispatchers.IO) {
            snapshotCache[key]?.let { return@withContext it }

            val isSatellite = style == HomeMapStyle.Satellite
            val fetched = coroutineScope {
                viewport.placements.map { placement ->
                    async {
                        placement to fetchOrCacheTile(placement.tx, placement.ty, viewport.zoom, isSatellite)
                    }
                }.awaitAll()
            }
            val valid = fetched.filter { it.second != null }
            if (valid.isEmpty()) return@withContext null

            val stitched = Bitmap.createBitmap(viewport.widthPx, viewport.heightPx, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(stitched)
            canvas.drawColor(
                if (isSatellite) android.graphics.Color.rgb(24, 30, 28) else android.graphics.Color.rgb(245, 245, 240),
            )
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for ((placement, bmp) in valid) {
                if (bmp == null || bmp.isRecycled) continue
                val dst = RectF(
                    placement.leftPx,
                    placement.topPx,
                    placement.leftPx + placement.sizePx,
                    placement.topPx + placement.sizePx,
                )
                canvas.drawBitmap(bmp, null, dst, paint)
            }

            val styled = if (isSatellite) {
                applyFullFrameSatelliteTone(stitched, variant)
            } else {
                applyFullFrameAutomotiveRoadStyle(stitched, variant)
            }
            stitched.recycle()
            styled.prepareToDraw()
            val img = styled.asImageBitmap()
            if (snapshotCache.size >= 10) snapshotCache.clear()
            snapshotCache[key] = img
            img
        }
    }

    private fun fetchOrCacheTile(tx: Int, ty: Int, zoom: Int, satellite: Boolean): Bitmap? {
        val tileKey = "${if (satellite) "s" else "r"}:$zoom:$tx:$ty"
        rawTileCache[tileKey]?.takeIf { !it.isRecycled }?.let { return it }

        for (url in RuiMiniMapTileCache.buildTileUrls(tx, ty, zoom, satellite)) {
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
            if (bmp != null) {
                if (rawTileCache.size >= 48) rawTileCache.clear()
                rawTileCache[tileKey] = bmp
                return bmp
            }
        }
        return null
    }

    private fun applyFullFrameSatelliteTone(source: Bitmap, variant: RuiMiniMapThemeVariant): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val (brightness, desat) = when (variant) {
            RuiMiniMapThemeVariant.Light -> 0.98f to 0.08f
            RuiMiniMapThemeVariant.Dark -> 0.80f to 0.16f
            RuiMiniMapThemeVariant.PureBlack -> 0.72f to 0.20f
        }
        val satKeep = 1f - desat
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = ((c ushr 16) and 0xFF).toFloat()
            val g = ((c ushr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val nr = ((lum + (r - lum) * satKeep) * brightness).roundToInt().coerceIn(0, 255)
            val ng = ((lum + (g - lum) * satKeep) * brightness).roundToInt().coerceIn(0, 255)
            val nb = ((lum + (b - lum) * satKeep) * brightness).roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    /**
     * 全画幅车机级冷静路网着染（无羽化裁切）：深色黑曜石街区 + 清晰冷灰蓝路网，浅色纯净银白街区，突出高亮导航轨迹。
     */
    private fun applyFullFrameAutomotiveRoadStyle(
        source: Bitmap,
        variant: RuiMiniMapThemeVariant,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val isLight = variant == RuiMiniMapThemeVariant.Light
        val isPureBlack = variant == RuiMiniMapThemeVariant.PureBlack

        val baseR = when (variant) {
            RuiMiniMapThemeVariant.PureBlack -> 10f
            RuiMiniMapThemeVariant.Dark -> 19f
            RuiMiniMapThemeVariant.Light -> 234f
        }
        val baseG = when (variant) {
            RuiMiniMapThemeVariant.PureBlack -> 12f
            RuiMiniMapThemeVariant.Dark -> 22f
            RuiMiniMapThemeVariant.Light -> 238f
        }
        val baseB = when (variant) {
            RuiMiniMapThemeVariant.PureBlack -> 17f
            RuiMiniMapThemeVariant.Dark -> 29f
            RuiMiniMapThemeVariant.Light -> 244f
        }
        val bldR = if (isPureBlack) 17f else 28f
        val bldG = if (isPureBlack) 20f else 33f
        val bldB = if (isPureBlack) 27f else 42f

        for (i in pixels.indices) {
            val c = pixels[i]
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
            val casingW = smoothstep(145f, 196f, lum) * (1f - smoothstep(220f, 236f, lum)) * neutralW
            val buildingW = smoothstep(225f, 233f, lum) * (1f - smoothstep(238f, 243f, lum)) * neutralW
            val waterW = smoothstep(14f, 36f, blueDiff) * smoothstep(155f, 200f, b)
            val parkW = smoothstep(6f, 22f, greenDiff) * (1f - arteryW)

            var outR = baseR
            var outG = baseG
            var outB = baseB

            if (!isLight) {
                outR = blend(outR, bldR, buildingW * 0.85f)
                outG = blend(outG, bldG, buildingW * 0.85f)
                outB = blend(outB, bldB, buildingW * 0.85f)

                outR = blend(outR, 14f, waterW * 0.92f)
                outG = blend(outG, 30f, waterW * 0.92f)
                outB = blend(outB, 54f, waterW * 0.92f)

                outR = blend(outR, 18f, parkW * 0.70f)
                outG = blend(outG, 32f, parkW * 0.70f)
                outB = blend(outB, 28f, parkW * 0.70f)

                outR = blend(outR, 64f, casingW * 0.88f)
                outG = blend(outG, 78f, casingW * 0.88f)
                outB = blend(outB, 100f, casingW * 0.88f)

                outR = blend(outR, 94f, whiteRoadW)
                outG = blend(outG, 110f, whiteRoadW)
                outB = blend(outB, 134f, whiteRoadW)

                outR = blend(outR, 118f, arteryW)
                outG = blend(outG, 144f, arteryW)
                outB = blend(outB, 186f, arteryW)
            } else {
                outR = blend(outR, 212f, buildingW * 0.90f)
                outG = blend(outG, 218f, buildingW * 0.90f)
                outB = blend(outB, 227f, buildingW * 0.90f)

                outR = blend(outR, 180f, waterW * 0.90f)
                outG = blend(outG, 210f, waterW * 0.90f)
                outB = blend(outB, 240f, waterW * 0.90f)

                outR = blend(outR, 204f, parkW * 0.70f)
                outG = blend(outG, 226f, parkW * 0.70f)
                outB = blend(outB, 210f, parkW * 0.70f)

                outR = blend(outR, 146f, casingW * 0.90f)
                outG = blend(outG, 158f, casingW * 0.90f)
                outB = blend(outB, 176f, casingW * 0.90f)

                outR = blend(outR, 255f, whiteRoadW)
                outG = blend(outG, 255f, whiteRoadW)
                outB = blend(outB, 255f, whiteRoadW)

                outR = blend(outR, 112f, arteryW * 0.88f)
                outG = blend(outG, 142f, arteryW * 0.88f)
                outB = blend(outB, 188f, arteryW * 0.88f)
            }

            if (lum < 120f && abs(r - g) < 16f && abs(g - b) < 16f) {
                val inkW = 1f - smoothstep(60f, 120f, lum)
                outR = blend(outR, baseR, inkW * 0.65f)
                outG = blend(outG, baseG, inkW * 0.65f)
                outB = blend(outB, baseB, inkW * 0.65f)
            }

            pixels[i] = (0xFF shl 24) or
                (outR.roundToInt().coerceIn(0, 255) shl 16) or
                (outG.roundToInt().coerceIn(0, 255) shl 8) or
                outB.roundToInt().coerceIn(0, 255)
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun blend(base: Float, target: Float, weight: Float): Float {
        val w = weight.coerceIn(0f, 1f)
        return base + (target - base) * w
    }
}

/**
 * 真实高德瓦片地图 + 精准投影轨迹路线叠加组件：
 * - 自动按起终点轨迹拟合视野并拉取高德路网/卫星瓦片，深浅/纯黑 OLED 自适应
 * - 瓦片与整幅地图均纯内存缓存，零闪屏、零坐标落盘、零投影畸变
 * - 当仅有单点坐标（如当前停车位）时，呈现当前停车位置实景地图标点
 */
@Composable
internal fun RuiTripRouteMapView(
    points: List<TripTrackPoint>,
    mapStyle: HomeMapStyle,
    modifier: Modifier = Modifier,
    bottomPaddingFraction: Float = 0.28f,
    aspectRatioValue: Float = RuiTripMapMath.DefaultWidthPx.toFloat() / RuiTripMapMath.DefaultHeightPx.toFloat(),
    overlayContent: @Composable BoxScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = LocalReducedMotion.current
    val surfaceLum = scheme.surface.luminance()
    val isDark = surfaceLum < 0.5f
    val variant = when {
        isDark && surfaceLum < 0.002f -> RuiMiniMapThemeVariant.PureBlack
        isDark -> RuiMiniMapThemeVariant.Dark
        else -> RuiMiniMapThemeVariant.Light
    }

    val sampledPoints = remember(points) {
        downsampleTrackPoints(RuiTripMapMath.filterTrackOutliers(points), maxPoints = 240)
    }
    val viewport = remember(sampledPoints, bottomPaddingFraction) {
        if (sampledPoints.isNotEmpty()) {
            RuiTripMapMath.computeTrackViewport(
                points = sampledPoints,
                bottomPaddingFraction = bottomPaddingFraction,
            )
        } else {
            null
        }
    }

    val mapBitmapState = remember(viewport, mapStyle, variant) {
        mutableStateOf(
            if (viewport != null) RuiTripMapTileCache.peekSnapshot(viewport, mapStyle, variant) else null,
        )
    }
    LaunchedEffect(viewport, mapStyle, variant) {
        if (viewport == null) {
            mapBitmapState.value = null
            return@LaunchedEffect
        }
        val cached = RuiTripMapTileCache.peekSnapshot(viewport, mapStyle, variant)
        if (cached != null) {
            mapBitmapState.value = cached
            return@LaunchedEffect
        }
        mapBitmapState.value = RuiTripMapTileCache.loadSnapshot(viewport, mapStyle, variant)
    }

    val mapBitmap = mapBitmapState.value
    val mapAlpha by animateFloatAsState(
        targetValue = if (mapBitmap != null) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 240),
        label = "tripMapFade",
    )

    val fallbackBg = when (variant) {
        RuiMiniMapThemeVariant.PureBlack -> Color(0xFF0A0C11)
        RuiMiniMapThemeVariant.Dark -> Color(0xFF13161D)
        RuiMiniMapThemeVariant.Light -> Color(0xFFEAEFF5)
    }
    val fallbackGrid = if (isDark) Color.White.copy(alpha = 0.05f) else Color(0xFF334155).copy(alpha = 0.08f)
    val casingColor = if (mapStyle == HomeMapStyle.Satellite || isDark) {
        Color(0xFF0B1220).copy(alpha = 0.78f)
    } else {
        Color.White.copy(alpha = 0.92f)
    }
    val lineStart = if (isDark || mapStyle == HomeMapStyle.Satellite) RouteLineDarkStart else RouteLineLightStart
    val lineEnd = if (isDark || mapStyle == HomeMapStyle.Satellite) RouteLineDarkEnd else RouteLineLightEnd

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatioValue)
            .clipToBounds()
            .background(fallbackBg),
    ) {
        // 加载期间或离线时的极简柔和底图（无空白闪烁）
        if (mapBitmap == null || mapAlpha < 0.99f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 0.75.dp.toPx()
                for (i in 1..4) {
                    val y = size.height * i / 5f
                    drawLine(fallbackGrid, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
                }
                for (i in 1..5) {
                    val x = size.width * i / 6f
                    drawLine(fallbackGrid, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
                }
            }
        }

        // 真实高德瓦片拼图（与轨迹共享严格同一纵横比，0px 错位）
        if (mapBitmap != null) {
            Image(
                bitmap = mapBitmap,
                contentDescription = "行程实景路线地图",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(mapAlpha),
            )
        }

        // 轨迹路线与起终点标点精准叠加层
        if (viewport != null && sampledPoints.isNotEmpty()) {
            val normalizedPoints = remember(sampledPoints, viewport) {
                sampledPoints.map { pt -> RuiTripMapMath.projectNormalized(pt.lat, pt.lon, viewport) }
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val offsets = normalizedPoints.map { (nx, ny) ->
                    Offset(nx * size.width, ny * size.height)
                }
                if (offsets.size >= 2) {
                    val routePath = Path().apply {
                        offsets.forEachIndexed { idx, p ->
                            if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                        }
                    }
                    // 柔和光晕 + 高对比描边 + 起止方向渐变路线
                    drawPath(
                        path = routePath,
                        color = lineEnd.copy(alpha = if (isDark || mapStyle == HomeMapStyle.Satellite) 0.28f else 0.18f),
                        style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawPath(
                        path = routePath,
                        color = casingColor,
                        style = Stroke(width = 5.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawPath(
                        path = routePath,
                        brush = Brush.linearGradient(
                            colors = listOf(lineStart, lineEnd),
                            start = offsets.first(),
                            end = offsets.last(),
                        ),
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )

                    val start = offsets.first()
                    val end = offsets.last()
                    // 起点：翡翠绿实心点 + 亮白外环
                    drawCircle(color = Color.Black.copy(alpha = 0.22f), radius = 8.dp.toPx(), center = start)
                    drawCircle(color = Color.White, radius = 6.5.dp.toPx(), center = start)
                    drawCircle(color = RouteStartColor, radius = 4.2.dp.toPx(), center = start)
                    // 终点：钴蓝定位光晕 + 亮白外环 + 实心蓝点
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(RouteEndColor.copy(alpha = 0.42f), Color.Transparent),
                            center = end,
                            radius = 15.dp.toPx(),
                        ),
                        radius = 15.dp.toPx(),
                        center = end,
                    )
                    drawCircle(color = Color.White, radius = 7.dp.toPx(), center = end)
                    drawCircle(color = RouteEndColor, radius = 4.6.dp.toPx(), center = end)
                } else {
                    // 单点模式（仅车辆当前位置）
                    val pt = offsets.first()
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(RouteEndColor.copy(alpha = 0.42f), Color.Transparent),
                            center = pt,
                            radius = 18.dp.toPx(),
                        ),
                        radius = 18.dp.toPx(),
                        center = pt,
                    )
                    drawCircle(color = Color.White, radius = 7.2.dp.toPx(), center = pt)
                    drawCircle(color = RouteEndColor, radius = 4.8.dp.toPx(), center = pt)
                }
            }
        }

        overlayContent()
    }
}

private fun downsampleTrackPoints(points: List<TripTrackPoint>, maxPoints: Int): List<TripTrackPoint> {
    if (points.size <= maxPoints || maxPoints < 2) return points
    val step = (points.size - 1).toDouble() / (maxPoints - 1)
    return List(maxPoints) { idx ->
        points[(idx * step).roundToInt().coerceIn(0, points.lastIndex)]
    }
}
