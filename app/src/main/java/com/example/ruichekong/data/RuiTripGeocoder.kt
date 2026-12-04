package com.example.ruichekong.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * 纯内存行程起终点逆地理编码助手：
 * - 仅在云端未直接返回起终点地名但提供了起终点坐标（或轨迹首尾点）时按需解析为精简中文路名/片区；
 * - 结果仅驻留进程内存（按 ~150m 网格聚合缓存），绝不落盘、绝不写入诊断日志。
 */
internal object RuiTripGeocoder {

    private val memoryCache = ConcurrentHashMap<String, String>()

    private fun cacheKey(lat: Double, lon: Double): String {
        val qLat = (lat * 700.0).roundToInt()
        val qLon = (lon * 700.0).roundToInt()
        return "$qLat:$qLon"
    }

    fun peek(point: TripTrackPoint?): String? {
        if (point == null) return null
        return memoryCache[cacheKey(point.lat, point.lon)]?.takeIf { it.isNotBlank() }
    }

    suspend fun resolveShortPlace(context: Context, point: TripTrackPoint?): String? {
        if (point == null) return null
        val key = cacheKey(point.lat, point.lon)
        memoryCache[key]?.let { return it.takeIf { s -> s.isNotBlank() } }
        if (!Geocoder.isPresent()) return null

        val resolved = withContext(Dispatchers.IO) {
            withTimeoutOrNull(2_800L) {
                runCatching {
                    val geocoder = Geocoder(context.applicationContext, Locale.CHINA)
                    val addresses = fetchAddresses(geocoder, point.lat, point.lon)
                    addresses.firstOrNull()?.let(::formatCompactChineseAddress).orEmpty()
                }.getOrDefault("")
            }.orEmpty()
        }

        if (memoryCache.size >= 120) memoryCache.clear()
        if (resolved.isNotBlank()) {
            memoryCache[key] = resolved
            return resolved
        }
        return null
    }

    @Suppress("DEPRECATION")
    private suspend fun fetchAddresses(geocoder: Geocoder, lat: Double, lon: Double): List<Address> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                try {
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses)
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(emptyList())
                        }
                    })
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(emptyList())
                }
            }
        } else {
            runCatching { geocoder.getFromLocation(lat, lon, 1).orEmpty() }.getOrDefault(emptyList())
        }
    }

    /** 将系统返回的完整地址精简为易读的「区/县 · 路名或地标」，去掉国家/省市冗余前缀。 */
    internal fun formatCompactChineseAddress(address: Address): String {
        val district = address.subLocality?.trim().orEmpty()
        val road = address.thoroughfare?.trim().orEmpty()
        val feature = address.featureName?.trim().orEmpty()
            .takeIf { it.isNotBlank() && !it.all(Char::isDigit) && it != road && it != district }
            .orEmpty()
        val line = address.getAddressLine(0)?.trim().orEmpty()

        return formatCompactChineseAddressText(
            district = district,
            road = road,
            feature = feature,
            fullLine = line,
            city = address.locality?.trim().orEmpty(),
            province = address.adminArea?.trim().orEmpty(),
        )
    }
}

/** 纯 Kotlin 地址精简逻辑（便于 JVM 单测验证）。 */
internal fun formatCompactChineseAddressText(
    district: String,
    road: String,
    feature: String,
    fullLine: String,
    city: String = "",
    province: String = "",
): String {
    val cleanDistrict = district.trim()
    val cleanRoad = road.trim()
    val cleanFeature = feature.trim()

    val primarySpot = when {
        cleanFeature.length in 2..18 -> cleanFeature
        cleanRoad.isNotEmpty() -> cleanRoad
        else -> ""
    }
    if (cleanDistrict.isNotEmpty() && primarySpot.isNotEmpty()) {
        val joined = if (primarySpot.contains(cleanDistrict)) primarySpot else "$cleanDistrict · $primarySpot"
        return joined.take(26)
    }
    if (primarySpot.isNotEmpty()) return primarySpot.take(26)

    var trimmed = fullLine
        .removePrefix("中国")
        .trim()
    if (province.isNotBlank()) trimmed = trimmed.removePrefix(province).trim()
    if (city.isNotBlank()) trimmed = trimmed.removePrefix(city).trim()
    // 去掉末尾邮编
    trimmed = trimmed.replace(Regex("""\s*\d{6}$"""), "").trim()
    if (trimmed.isNotEmpty()) return trimmed.take(26)
    return cleanDistrict.take(26)
}
