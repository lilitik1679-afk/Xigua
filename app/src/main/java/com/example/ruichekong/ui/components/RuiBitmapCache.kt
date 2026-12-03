package com.example.ruichekong.ui.components

import android.content.Context
import android.graphics.BitmapFactory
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
    CarPaintStyle.AuroraGreen -> R.drawable.car_a9l_aurora_green
    CarPaintStyle.CherryRed -> R.drawable.car_a9l_cherry_red
    CarPaintStyle.CouturePurple -> R.drawable.car_a9l_couture_purple
}

@DrawableRes
fun CarPaintStyle.widgetDrawableRes(): Int = when (this) {
    CarPaintStyle.ObsidianBlack -> R.drawable.car_a9l_obsidian_black_widget
    CarPaintStyle.BasaltGrey -> R.drawable.car_a9l_basalt_grey_widget
    CarPaintStyle.StarSilver -> R.drawable.car_a9l_star_silver_widget
    CarPaintStyle.AuroraGreen -> R.drawable.car_a9l_aurora_green_widget
    CarPaintStyle.CherryRed -> R.drawable.car_a9l_cherry_red_widget
    CarPaintStyle.CouturePurple -> R.drawable.car_a9l_couture_purple_widget
}

@DrawableRes
fun CarModelPreset.heroDrawableRes(paint: CarPaintStyle = CarPaintStyle.ObsidianBlack): Int = when (this) {
    CarModelPreset.FulwinA9L -> paint.heroDrawableRes()
    CarModelPreset.FulwinA9 -> R.drawable.car_fulwin_a9
    CarModelPreset.FulwinT11 -> R.drawable.car_fulwin_t11
    CarModelPreset.FulwinT9L -> R.drawable.car_fulwin_t9l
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
    CarModelPreset.Qq3 -> R.drawable.car_qq3_widget
    CarModelPreset.QqXiaoMaYi -> R.drawable.car_qq_xiaomayi_widget
    CarModelPreset.QqDuoMi -> R.drawable.car_qq_duomi_widget
    CarModelPreset.QqBingQiLin -> R.drawable.car_qq_bingqilin_widget
}

/**
 * 实车大图、小组件车图与车型预览缩略图内存级有界 LRU 异步解码缓存：
 * - 上限 20 MB（可同时容纳主展厅高清图 + 全套 22 款小尺寸缩略图，杜绝切换多车型导致内存堆积）
 * - 命中即 0ms 返回，首次在 Dispatchers.Default 异步解码
 */
object RuiCarBitmapCache {
    private val cache = object : LruCache<Int, ImageBitmap>(20 * 1024) {
        override fun sizeOf(key: Int, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }
    private val decodeLocks = ConcurrentHashMap<Int, Mutex>()

    fun peek(@DrawableRes resId: Int): ImageBitmap? = cache.get(resId)

    suspend fun preload(context: Context, @DrawableRes resId: Int): ImageBitmap? {
        cache.get(resId)?.let { return it }
        val appContext = context.applicationContext
        return decodeLocks.computeIfAbsent(resId) { Mutex() }.withLock {
            cache.get(resId) ?: withContext(Dispatchers.Default) {
                val options = BitmapFactory.Options().apply { inScaled = false }
                BitmapFactory.decodeResource(appContext.resources, resId, options)?.let { bitmap ->
                    bitmap.prepareToDraw()
                    bitmap.asImageBitmap().also { cache.put(resId, it) }
                }
            }
        }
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
