package com.example.ruichekong.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.example.ruichekong.R
import com.example.ruichekong.data.CarModelPreset
import com.example.ruichekong.data.CarPaintStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

@DrawableRes
fun CarPaintStyle.heroDrawableRes(): Int = when (this) {
    CarPaintStyle.ObsidianBlack -> R.drawable.car_a9l_obsidian_black
    CarPaintStyle.BasaltGrey -> R.drawable.car_a9l_basalt_grey
    CarPaintStyle.StarSilver -> R.drawable.car_a9l_star_silver
    CarPaintStyle.PearlWhite -> R.drawable.car_a9l_obsidian_black
    CarPaintStyle.AuroraGreen -> R.drawable.car_a9l_aurora_green
    CarPaintStyle.SapphireBlue -> R.drawable.car_a9l_obsidian_black
    CarPaintStyle.CherryRed -> R.drawable.car_a9l_cherry_red
    CarPaintStyle.CouturePurple -> R.drawable.car_a9l_couture_purple
}

@DrawableRes
fun CarPaintStyle.widgetDrawableRes(): Int = when (this) {
    CarPaintStyle.ObsidianBlack -> R.drawable.car_a9l_obsidian_black_widget
    CarPaintStyle.BasaltGrey -> R.drawable.car_a9l_basalt_grey_widget
    CarPaintStyle.StarSilver -> R.drawable.car_a9l_star_silver_widget
    CarPaintStyle.PearlWhite -> R.drawable.car_a9l_obsidian_black_widget
    CarPaintStyle.AuroraGreen -> R.drawable.car_a9l_aurora_green_widget
    CarPaintStyle.SapphireBlue -> R.drawable.car_a9l_obsidian_black_widget
    CarPaintStyle.CherryRed -> R.drawable.car_a9l_cherry_red_widget
    CarPaintStyle.CouturePurple -> R.drawable.car_a9l_couture_purple_widget
}

@DrawableRes
fun CarModelPreset.heroDrawableRes(paint: CarPaintStyle = CarPaintStyle.ObsidianBlack): Int = when (this) {
    CarModelPreset.FulwinA9L -> paint.heroDrawableRes()
    CarModelPreset.FulwinA9 -> R.drawable.car_fulwin_a9
    CarModelPreset.FulwinT11 -> R.drawable.car_fulwin_t11
    CarModelPreset.FulwinT9L -> R.drawable.car_fulwin_t9l
    CarModelPreset.FulwinT9LongRange -> R.drawable.car_fulwin_t9_longrange
    CarModelPreset.FulwinT9 -> R.drawable.car_fulwin_t9
    CarModelPreset.FulwinT7 -> R.drawable.car_fulwin_t7
    CarModelPreset.Tiggo9 -> R.drawable.car_tiggo9
    CarModelPreset.Tiggo9X -> R.drawable.car_tiggo9x
    CarModelPreset.Tiggo8Tiger -> R.drawable.car_tiggo8_tiger
    CarModelPreset.Tiggo8Leopard -> R.drawable.car_tiggo8_leopard
    CarModelPreset.Tiggo8Plus -> R.drawable.car_tiggo8_plus
    CarModelPreset.Tiggo8Pro -> R.drawable.car_tiggo8_pro
    CarModelPreset.Tiggo8Zhuoyue -> R.drawable.car_tiggo8_zhuoyue
    CarModelPreset.Tiggo7L -> R.drawable.car_tiggo7l
    CarModelPreset.Tiggo7 -> R.drawable.car_tiggo7
    CarModelPreset.Tiggo7Plus -> R.drawable.car_tiggo7_plus
    CarModelPreset.Tiggo7Gaoneng -> R.drawable.car_tiggo7_gaoneng
    CarModelPreset.Tiggo5x -> R.drawable.car_tiggo5x
    CarModelPreset.Tiggo5Yundong -> R.drawable.car_tiggo5_yundong
    CarModelPreset.Tiggo5xZhuoyue -> R.drawable.car_tiggo5x_zhuoyue
    CarModelPreset.Arrizo8Pro -> R.drawable.car_arrizo8_pro
    CarModelPreset.Arrizo8 -> R.drawable.car_arrizo8
    CarModelPreset.Arrizo7 -> R.drawable.car_arrizo7
    CarModelPreset.Arrizo5 -> R.drawable.car_arrizo5
    CarModelPreset.XingjiyuanES -> R.drawable.car_xingjiyuan_es
    CarModelPreset.XingjiyuanET -> R.drawable.car_xingjiyuan_et
    CarModelPreset.ExeedEt5 -> R.drawable.car_exeed_et5
    CarModelPreset.ExeedLanyueCdm -> R.drawable.car_exeed_lanyue_cdm
    CarModelPreset.ExeedYaoguangCdm -> R.drawable.car_exeed_yaoguang_cdm
    CarModelPreset.ExeedYaoguang -> R.drawable.car_exeed_yaoguang
    CarModelPreset.ExeedLingyun -> R.drawable.car_exeed_lingyun
    CarModelPreset.JetourTraveler -> R.drawable.car_jetour_traveler
    CarModelPreset.JetourTravelerCdm -> R.drawable.car_jetour_traveler_cdm
    CarModelPreset.JetourShanhaiT1 -> R.drawable.car_jetour_shanhai_t1
    CarModelPreset.JetourShanhaiL7Plus -> R.drawable.car_jetour_shanhai_l7_plus
    CarModelPreset.JetourFreedom -> R.drawable.car_jetour_freedom
    CarModelPreset.JetourX70Plus -> R.drawable.car_jetour_x70_plus
    CarModelPreset.JetourX70L -> R.drawable.car_jetour_x70l
    CarModelPreset.JetourX90 -> R.drawable.car_jetour_x90
    CarModelPreset.JetourDasheng -> R.drawable.car_jetour_dasheng
    CarModelPreset.Qq3 -> R.drawable.car_qq3
    CarModelPreset.QqXiaoMaYi -> R.drawable.car_qq_xiaomayi
    CarModelPreset.QqDuoMi -> R.drawable.car_qq_duomi
    CarModelPreset.QqBingQiLin -> R.drawable.car_qq_bingqilin
}

@DrawableRes
fun CarModelPreset.widgetDrawableRes(paint: CarPaintStyle = CarPaintStyle.ObsidianBlack): Int = when (this) {
    CarModelPreset.FulwinA9L -> paint.widgetDrawableRes()
    CarModelPreset.FulwinA9 -> R.drawable.car_fulwin_a9_widget
    CarModelPreset.FulwinT11 -> R.drawable.car_fulwin_t11_widget
    CarModelPreset.FulwinT9L -> R.drawable.car_fulwin_t9l_widget
    CarModelPreset.FulwinT9LongRange -> R.drawable.car_fulwin_t9_longrange_widget
    CarModelPreset.FulwinT9 -> R.drawable.car_fulwin_t9_widget
    CarModelPreset.FulwinT7 -> R.drawable.car_fulwin_t7_widget
    CarModelPreset.Tiggo9 -> R.drawable.car_tiggo9_widget
    CarModelPreset.Tiggo9X -> R.drawable.car_tiggo9x_widget
    CarModelPreset.Tiggo8Tiger -> R.drawable.car_tiggo8_tiger_widget
    CarModelPreset.Tiggo8Leopard -> R.drawable.car_tiggo8_leopard_widget
    CarModelPreset.Tiggo8Plus -> R.drawable.car_tiggo8_plus_widget
    CarModelPreset.Tiggo8Pro -> R.drawable.car_tiggo8_pro_widget
    CarModelPreset.Tiggo8Zhuoyue -> R.drawable.car_tiggo8_zhuoyue_widget
    CarModelPreset.Tiggo7L -> R.drawable.car_tiggo7l_widget
    CarModelPreset.Tiggo7 -> R.drawable.car_tiggo7_widget
    CarModelPreset.Tiggo7Plus -> R.drawable.car_tiggo7_plus_widget
    CarModelPreset.Tiggo7Gaoneng -> R.drawable.car_tiggo7_gaoneng_widget
    CarModelPreset.Tiggo5x -> R.drawable.car_tiggo5x_widget
    CarModelPreset.Tiggo5Yundong -> R.drawable.car_tiggo5_yundong_widget
    CarModelPreset.Tiggo5xZhuoyue -> R.drawable.car_tiggo5x_zhuoyue_widget
    CarModelPreset.Arrizo8Pro -> R.drawable.car_arrizo8_pro_widget
    CarModelPreset.Arrizo8 -> R.drawable.car_arrizo8_widget
    CarModelPreset.Arrizo7 -> R.drawable.car_arrizo7_widget
    CarModelPreset.Arrizo5 -> R.drawable.car_arrizo5_widget
    CarModelPreset.XingjiyuanES -> R.drawable.car_xingjiyuan_es_widget
    CarModelPreset.XingjiyuanET -> R.drawable.car_xingjiyuan_et_widget
    CarModelPreset.ExeedEt5 -> R.drawable.car_exeed_et5_widget
    CarModelPreset.ExeedLanyueCdm -> R.drawable.car_exeed_lanyue_cdm_widget
    CarModelPreset.ExeedYaoguangCdm -> R.drawable.car_exeed_yaoguang_cdm_widget
    CarModelPreset.ExeedYaoguang -> R.drawable.car_exeed_yaoguang_widget
    CarModelPreset.ExeedLingyun -> R.drawable.car_exeed_lingyun_widget
    CarModelPreset.JetourTraveler -> R.drawable.car_jetour_traveler_widget
    CarModelPreset.JetourTravelerCdm -> R.drawable.car_jetour_traveler_cdm_widget
    CarModelPreset.JetourShanhaiT1 -> R.drawable.car_jetour_shanhai_t1_widget
    CarModelPreset.JetourShanhaiL7Plus -> R.drawable.car_jetour_shanhai_l7_plus_widget
    CarModelPreset.JetourFreedom -> R.drawable.car_jetour_freedom_widget
    CarModelPreset.JetourX70Plus -> R.drawable.car_jetour_x70_plus_widget
    CarModelPreset.JetourX70L -> R.drawable.car_jetour_x70l_widget
    CarModelPreset.JetourX90 -> R.drawable.car_jetour_x90_widget
    CarModelPreset.JetourDasheng -> R.drawable.car_jetour_dasheng_widget
    CarModelPreset.Qq3 -> R.drawable.car_qq3_widget
    CarModelPreset.QqXiaoMaYi -> R.drawable.car_qq_xiaomayi_widget
    CarModelPreset.QqDuoMi -> R.drawable.car_qq_duomi_widget
    CarModelPreset.QqBingQiLin -> R.drawable.car_qq_bingqilin_widget
}

private data class CarBitmapKey(
    val model: CarModelPreset,
    val paint: CarPaintStyle,
    val isWidget: Boolean,
)

/**
 * 实车大图、全系 8 色实时换漆图、小组件共享位图与车型原厂缩略图的有界内存 LRU 缓存：
 * - Compose 主展厅与换漆缓存上限 20 MB，命中即 0ms 返回；
 * - 车型选择器原厂缩略图独立 12 MB 缓存，浏览 45 款车型不挤出主展厅高清图；
 * - 桌面小组件换漆位图独立 6 MB 缓存：Android 12+ 自动包装为 SharedMemory `asShared()` 防止多尺寸 Binder 超限，
 *   Android 8–11 单尺寸缩放至 320×160（~204 KB）安全远低于 1 MB Binder 上限。
 */
object RuiCarBitmapCache {
    private const val LEGACY_WIDGET_WIDTH = 320
    private const val LEGACY_WIDGET_HEIGHT = 160

    private val rawDrawableCache = object : LruCache<Int, ImageBitmap>(12 * 1024) {
        override fun sizeOf(key: Int, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }
    private val rawDecodeLocks = ConcurrentHashMap<Int, Mutex>()

    private val paintedCache = object : LruCache<CarBitmapKey, ImageBitmap>(20 * 1024) {
        override fun sizeOf(key: CarBitmapKey, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }
    private val paintedDecodeLocks = ConcurrentHashMap<CarBitmapKey, Mutex>()

    private val widgetAndroidCache = object : LruCache<Pair<CarModelPreset, CarPaintStyle>, Bitmap>(6 * 1024) {
        override fun sizeOf(key: Pair<CarModelPreset, CarPaintStyle>, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    private val widgetSyncLocks = ConcurrentHashMap<Pair<CarModelPreset, CarPaintStyle>, Any>()

    fun peek(@DrawableRes resId: Int): ImageBitmap? = rawDrawableCache.get(resId)

    fun peek(model: CarModelPreset, paint: CarPaintStyle, isWidget: Boolean = false): ImageBitmap? {
        if (model.usesNativeDrawable(paint)) {
            val resId = if (isWidget) model.widgetDrawableRes(paint) else model.heroDrawableRes(paint)
            return rawDrawableCache.get(resId)
        }
        return paintedCache.get(CarBitmapKey(model, paint, isWidget))
    }

    suspend fun preload(context: Context, @DrawableRes resId: Int): ImageBitmap? {
        rawDrawableCache.get(resId)?.let { return it }
        val appContext = context.applicationContext
        return rawDecodeLocks.computeIfAbsent(resId) { Mutex() }.withLock {
            rawDrawableCache.get(resId) ?: withContext(Dispatchers.Default) {
                val options = BitmapFactory.Options().apply { inScaled = false }
                BitmapFactory.decodeResource(appContext.resources, resId, options)?.let { bitmap ->
                    bitmap.prepareToDraw()
                    bitmap.asImageBitmap().also { rawDrawableCache.put(resId, it) }
                }
            }
        }
    }

    suspend fun preload(
        context: Context,
        model: CarModelPreset,
        paint: CarPaintStyle,
        isWidget: Boolean = false,
    ): ImageBitmap? {
        val resId = if (isWidget) model.widgetDrawableRes(paint) else model.heroDrawableRes(paint)
        if (model.usesNativeDrawable(paint)) {
            return preload(context, resId)
        }
        val key = CarBitmapKey(model, paint, isWidget)
        paintedCache.get(key)?.let { cached ->
            if (isWidget) {
                withContext(Dispatchers.Default) {
                    loadWidgetAndroidBitmapSync(context, model, paint)
                }
            }
            return cached
        }
        val appContext = context.applicationContext
        return paintedDecodeLocks.computeIfAbsent(key) { Mutex() }.withLock {
            paintedCache.get(key) ?: withContext(Dispatchers.Default) {
                val options = BitmapFactory.Options().apply {
                    inScaled = false
                    inMutable = true
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = BitmapFactory.decodeResource(appContext.resources, resId, options)
                    ?: return@withContext null
                val recolored = RuiCarPaintEngine.recolorBitmap(appContext, decoded, model, paint)
                recolored.prepareToDraw()
                if (isWidget) {
                    cacheWidgetBitmapFromRecolored(model, paint, recolored)
                }
                recolored.asImageBitmap().also { paintedCache.put(key, it) }
            }
        }
    }

    /**
     * 供 Jetpack Glance 小组件与预览同步读取已换漆的 Android `Bitmap`：
     * - 原厂直出色直接返回 null（调用方继续使用零拷贝 `ImageProvider(resId)`）；
     * - Android 12+ 使用 `Bitmap.asShared()` 走共享内存 FD，10 套响应式布局合集 IPC 仅增 <1 KB；
     * - Android 8–11 自动缩放到 320×160，避免旧版单布局 Binder 事务超限。
     */
    fun loadWidgetAndroidBitmapSync(
        context: Context,
        model: CarModelPreset,
        paint: CarPaintStyle,
    ): Bitmap? {
        if (model.usesNativeDrawable(paint)) return null
        val key = model to paint
        widgetAndroidCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        val lock = widgetSyncLocks.computeIfAbsent(key) { Any() }
        synchronized(lock) {
            widgetAndroidCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
            val appContext = context.applicationContext
            val resId = model.widgetDrawableRes(paint)
            val options = BitmapFactory.Options().apply {
                inScaled = false
                inMutable = true
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeResource(appContext.resources, resId, options) ?: return null
            val recolored = RuiCarPaintEngine.recolorBitmap(appContext, decoded, model, paint)
            val widgetBitmap = prepareWidgetIpcBitmap(recolored, recycleSourceOnCopy = true)
            widgetAndroidCache.put(key, widgetBitmap)
            return widgetBitmap
        }
    }

    private fun cacheWidgetBitmapFromRecolored(
        model: CarModelPreset,
        paint: CarPaintStyle,
        recolored: Bitmap,
    ) {
        val key = model to paint
        if (widgetAndroidCache.get(key)?.let { !it.isRecycled } == true) return
        val lock = widgetSyncLocks.computeIfAbsent(key) { Any() }
        synchronized(lock) {
            if (widgetAndroidCache.get(key)?.let { !it.isRecycled } == true) return
            val widgetBitmap = prepareWidgetIpcBitmap(recolored, recycleSourceOnCopy = false)
            widgetAndroidCache.put(key, widgetBitmap)
        }
    }

    private fun prepareWidgetIpcBitmap(source: Bitmap, recycleSourceOnCopy: Boolean): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val shared = source.asShared()
            if (recycleSourceOnCopy && shared !== source) {
                source.recycle()
            }
            return shared
        }
        if (source.width <= LEGACY_WIDGET_WIDTH && source.height <= LEGACY_WIDGET_HEIGHT) {
            return if (recycleSourceOnCopy) {
                source
            } else {
                source.copy(Bitmap.Config.ARGB_8888, false) ?: source
            }
        }
        val scaled = Bitmap.createScaledBitmap(source, LEGACY_WIDGET_WIDTH, LEGACY_WIDGET_HEIGHT, true)
        if (recycleSourceOnCopy && scaled !== source) {
            source.recycle()
        }
        return scaled
    }
}

@Composable
fun rememberCachedCarBitmap(@DrawableRes resId: Int): State<ImageBitmap?> {
    val context = LocalContext.current
    val bitmapState = remember(resId) { mutableStateOf(RuiCarBitmapCache.peek(resId)) }
    LaunchedEffect(context, resId) {
        if (bitmapState.value == null) {
            bitmapState.value = RuiCarBitmapCache.preload(context, resId)
        }
    }
    return bitmapState
}

@Composable
fun rememberCachedCarBitmap(
    model: CarModelPreset,
    paint: CarPaintStyle,
    isWidget: Boolean = false,
): State<ImageBitmap?> {
    val context = LocalContext.current
    val bitmapState = remember(model, paint, isWidget) {
        mutableStateOf(RuiCarBitmapCache.peek(model, paint, isWidget))
    }
    LaunchedEffect(context, model, paint, isWidget) {
        if (bitmapState.value == null) {
            bitmapState.value = RuiCarBitmapCache.preload(context, model, paint, isWidget)
        }
    }
    return bitmapState
}
