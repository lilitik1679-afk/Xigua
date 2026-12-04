package com.example.ruichekong.data

import androidx.compose.runtime.Immutable
import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.PlatformKind
import com.chery.sdk.VehicleState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val TRIP_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val TRIP_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val TRIP_SHORT_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val TRIP_CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val TRIP_PARSE_FORMATS: List<DateTimeFormatter> = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd H:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy/MM/dd H:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd H:mm"),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
    DateTimeFormatter.ofPattern("yyyyMMddHHmmss"),
)

enum class TripTab(val label: String) {
    Records("行程记录"),
    Daily("按日回看"),
    Analysis("驾驶分析"),
}

/** 仅驻留内存用于绘制轨迹折线，严禁持久化或写入日志。 */
@Immutable
data class TripTrackPoint(
    val lat: Double,
    val lon: Double,
)

@Immutable
data class TripRecordItem(
    val id: String,
    val rawRecordId: String = "",
    val startEpochMs: Long = 0L,
    val startTimeText: String = "",
    val endTimeText: String = "",
    val dateKey: String = "",
    val distanceKm: Double? = null,
    val durationMin: Int? = null,
    val avgSpeedKmh: Double? = null,
    val maxSpeedKmh: Double? = null,
    val avgElecKwh100km: Double? = null,
    val avgFuelL100km: Double? = null,
    val energyUsedKwh: Double? = null,
    val fuelUsedL: Double? = null,
    val score: Int? = null,
    val rapidAccelCount: Int? = null,
    val rapidDecelCount: Int? = null,
    val sharpTurnCount: Int? = null,
    val startLabel: String = "",
    val endLabel: String = "",
    val startFullAddress: String = "",
    val endFullAddress: String = "",
    val odometerAtEndKm: Double? = null,
    val startPoint: TripTrackPoint? = null,
    val endPoint: TripTrackPoint? = null,
    val trackPoints: List<TripTrackPoint> = emptyList(),
    val canDelete: Boolean = false,
) {
    /** 供详情地图使用的路线点集：优先完整轨迹，其次起终点坐标。 */
    val effectiveMapPoints: List<TripTrackPoint>
        get() = when {
            trackPoints.size >= 2 -> trackPoints
            startPoint != null && endPoint != null -> listOf(startPoint, endPoint)
            startPoint != null -> listOf(startPoint)
            endPoint != null -> listOf(endPoint)
            else -> emptyList()
        }

    /** 插混/新能源车本程油耗为 0（纯电零油耗通勤）。 */
    val isZeroFuelTrip: Boolean
        get() = (fuelUsedL != null && fuelUsedL == 0.0) || (avgFuelL100km != null && avgFuelL100km == 0.0)
}

@Immutable
data class TripCalendarDay(
    val dateKey: String,
    val dayOfMonth: Int,
    val weekdayLabel: String,
    val isToday: Boolean,
    val isFuture: Boolean,
    val hasTrips: Boolean,
)

@Immutable
data class TripAnalysisItem(
    val id: String,
    val periodLabel: String,
    val score: Int? = null,
    val grade: String? = null,
    val distanceKm: Double? = null,
    val durationMin: Int? = null,
    val avgElecKwh100km: Double? = null,
    val avgFuelL100km: Double? = null,
    val highlights: List<String> = emptyList(),
)

/** 来自实时车况（rt/data）的分段里程与能耗占比，无需额外云端请求即可展示。 */
@Immutable
data class EnergySegmentBreakdown(
    val odometerKm: Double? = null,
    val afterChargeKm: Double? = null,
    val afterChargeAvgSpeedKmh: Double? = null,
    val afterOilKm: Double? = null,
    val afterOilAvgSpeedKmh: Double? = null,
    val avgElecKwh100km: Double? = null,
    val avgFuelL100km: Double? = null,
    val travelRatePct: Double? = null,
    val thermalRatePct: Double? = null,
    val lowVoltageRatePct: Double? = null,
    val otherRatePct: Double? = null,
) {
    val hasAnyMetrics: Boolean
        get() = odometerKm != null || afterChargeKm != null || afterOilKm != null ||
            avgElecKwh100km != null || avgFuelL100km != null

    val hasEnergyRates: Boolean
        get() = listOfNotNull(travelRatePct, thermalRatePct, lowVoltageRatePct, otherRatePct).any { it > 0.0 }
}

@Immutable
data class TripPeriodSummary(
    val tripCount: Int = 0,
    val totalDistanceKm: Double = 0.0,
    val totalDurationMin: Int = 0,
    val avgDistanceKm: Double? = null,
    val avgElecKwh100km: Double? = null,
    val avgFuelL100km: Double? = null,
)

@Immutable
data class TripFootprintState(
    val platform: PlatformKind = PlatformKind.NTSP_V3,
    val isSupported: Boolean = true,
    val isDemo: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingDaily: Boolean = false,
    val isLoadingMoreRecords: Boolean = false,
    val isLoadingMoreAnalysis: Boolean = false,
    val isTogglingSwitch: Boolean = false,
    val deletingTripId: String? = null,
    val recordSwitchOn: Boolean? = null,
    val recordSwitchSupported: Boolean = true,
    val selectedDay: String = currentChinaDateKey(),
    val activeTripDates: Set<String> = emptySet(),
    val indexedTripDates: List<String> = emptyList(),
    val loadedIndexedDates: Set<String> = emptySet(),
    val cloudTotalDistanceKm: Double? = null,
    val lastTrip: TripRecordItem? = null,
    val lastTripTrack: List<TripTrackPoint> = emptyList(),
    val records: List<TripRecordItem> = emptyList(),
    val recordsPage: Int = 1,
    val recordsHasNext: Boolean = false,
    val dailyRecords: List<TripRecordItem> = emptyList(),
    val analysisItems: List<TripAnalysisItem> = emptyList(),
    val analysisPage: Int = 1,
    val analysisHasNext: Boolean = false,
    val lastLoadedAtMs: Long = 0L,
    val globalError: String? = null,
    val sectionErrors: Map<String, String> = emptyMap(),
    val actionFeedback: String? = null,
    val sanitizedSchemaReport: String = "",
)

fun currentChinaDateKey(nowMs: Long = System.currentTimeMillis()): String =
    Instant.ofEpochMilli(nowMs).atZone(TRIP_ZONE).toLocalDate().format(TRIP_DATE_FMT)

fun shiftChinaDateKey(dateKey: String, deltaDays: Long, maxDateKey: String = currentChinaDateKey()): String {
    val base = runCatching { LocalDate.parse(dateKey, TRIP_DATE_FMT) }.getOrElse {
        LocalDate.now(TRIP_ZONE)
    }
    val maxDate = runCatching { LocalDate.parse(maxDateKey, TRIP_DATE_FMT) }.getOrElse {
        LocalDate.now(TRIP_ZONE)
    }
    val shifted = base.plusDays(deltaDays)
    val clamped = if (shifted.isAfter(maxDate)) maxDate else shifted
    return clamped.format(TRIP_DATE_FMT)
}

fun formatChinaDateLabel(dateKey: String, todayKey: String = currentChinaDateKey()): String {
    if (dateKey == todayKey) return "$dateKey · 今天"
    val yesterdayKey = shiftChinaDateKey(todayKey, -1L, maxDateKey = todayKey)
    if (dateKey == yesterdayKey) return "$dateKey · 昨天"
    return dateKey
}

fun formatChinaMonthTitle(dateKey: String): String {
    val d = runCatching { LocalDate.parse(dateKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
    return "${d.year}年${d.monthValue}月"
}

/**
 * 构建包含 [anchorDateKey] 所在自然周（周一至周日）的 7 天日历条数据：
 * - 标记今天、未来不可选日期、以及有行程记录的活跃日期小圆点。
 */
fun buildTripWeekCalendar(
    anchorDateKey: String,
    todayKey: String = currentChinaDateKey(),
    activeTripDates: Set<String> = emptySet(),
): List<TripCalendarDay> {
    val anchor = runCatching { LocalDate.parse(anchorDateKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
    val today = runCatching { LocalDate.parse(todayKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
    val monday = anchor.minusDays((anchor.dayOfWeek.value - 1).toLong())
    val weekLabels = listOf("一", "二", "三", "四", "五", "六", "日")
    return List(7) { idx ->
        val day = monday.plusDays(idx.toLong())
        val key = day.format(TRIP_DATE_FMT)
        TripCalendarDay(
            dateKey = key,
            dayOfMonth = day.dayOfMonth,
            weekdayLabel = weekLabels[idx],
            isToday = key == todayKey,
            isFuture = day.isAfter(today),
            hasTrips = key in activeTripDates,
        )
    }
}

/**
 * 构建整月日历网格（周一至周日对齐，首尾空位以 null 填充），供月历快速跳转弹窗使用。
 */
fun buildTripMonthCalendar(
    monthAnchorDateKey: String,
    todayKey: String = currentChinaDateKey(),
    activeTripDates: Set<String> = emptySet(),
): List<TripCalendarDay?> {
    val anchor = runCatching { LocalDate.parse(monthAnchorDateKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
    val today = runCatching { LocalDate.parse(todayKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
    val firstOfMonth = anchor.withDayOfMonth(1)
    val leadingBlanks = (firstOfMonth.dayOfWeek.value - 1).coerceIn(0, 6)
    val lengthOfMonth = firstOfMonth.lengthOfMonth()
    val weekLabels = listOf("一", "二", "三", "四", "五", "六", "日")
    val out = ArrayList<TripCalendarDay?>(42)
    repeat(leadingBlanks) { out.add(null) }
    for (dom in 1..lengthOfMonth) {
        val day = firstOfMonth.withDayOfMonth(dom)
        val key = day.format(TRIP_DATE_FMT)
        out.add(
            TripCalendarDay(
                dateKey = key,
                dayOfMonth = dom,
                weekdayLabel = weekLabels[(day.dayOfWeek.value - 1).coerceIn(0, 6)],
                isToday = key == todayKey,
                isFuture = day.isAfter(today),
                hasTrips = key in activeTripDates,
            ),
        )
    }
    while (out.size % 7 != 0) {
        out.add(null)
    }
    return out
}

/** 按自然月偏移日期锚点（返回目标月 1 日 `yyyy-MM-01`，且不超过今日所在月份）。 */
fun shiftChinaMonthAnchor(
    dateKey: String,
    deltaMonths: Long,
    todayKey: String = currentChinaDateKey(),
): String {
    val base = runCatching { LocalDate.parse(dateKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
        .withDayOfMonth(1)
    val maxMonth = runCatching { LocalDate.parse(todayKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
        .withDayOfMonth(1)
    val shifted = base.plusMonths(deltaMonths)
    val clamped = if (shifted.isAfter(maxMonth)) maxMonth else shifted
    return clamped.format(TRIP_DATE_FMT)
}

/** 判断目标月份锚点是否还能继续翻到下一个月（不超过今日所在月份）。 */
fun canGoNextChinaMonth(
    monthAnchorDateKey: String,
    todayKey: String = currentChinaDateKey(),
): Boolean {
    val curMonth = runCatching { LocalDate.parse(monthAnchorDateKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
        .withDayOfMonth(1)
    val todayMonth = runCatching { LocalDate.parse(todayKey, TRIP_DATE_FMT) }.getOrElse { LocalDate.now(TRIP_ZONE) }
        .withDayOfMonth(1)
    return curMonth.isBefore(todayMonth)
}

/** 根据动力类型与车辆原始命名生成行程助手精准动力标签（燃油 / 纯电 / 插混 / 增程）。 */
fun resolveTripPowertrainLabel(
    powertrain: PowertrainType,
    rawVehicleName: String? = null,
): String = when (powertrain) {
    PowertrainType.ICE -> "燃油"
    PowertrainType.BEV -> "纯电"
    PowertrainType.PHEV -> {
        val raw = rawVehicleName.orEmpty()
        if (raw.contains("增程") || raw.contains("REEV", ignoreCase = true)) "增程" else "插混"
    }
}

/** 按实际动力类型与消耗能源生成准确的花费估算口径说明（油车绝不提电价，电车绝不提油价）。 */
fun describeTripCostBasis(
    trip: TripRecordItem,
    powertrain: PowertrainType,
): String = when (powertrain) {
    PowertrainType.ICE -> "按汽油 7.8 元/L 估算"
    PowertrainType.BEV -> "按家充 0.8 元/度估算"
    PowertrainType.PHEV -> {
        val hasElec = (trip.energyUsedKwh ?: 0.0) > 0.01 || ((trip.distanceKm ?: 0.0) > 0.0 && (trip.avgElecKwh100km ?: 0.0) > 0.01)
        val hasFuel = (trip.fuelUsedL ?: 0.0) > 0.01 || ((trip.distanceKm ?: 0.0) > 0.0 && (trip.avgFuelL100km ?: 0.0) > 0.01)
        when {
            hasElec && hasFuel -> "按电 0.8 元/度、油 7.8 元/L 估算"
            hasElec -> "按电 0.8 元/度估算"
            else -> "按油 7.8 元/L 估算"
        }
    }
}

/** 根据已耗电/油估算本程参考花费（电 0.8 元/度，油 7.8 元/L；无耗能数据时返回 null）。 */
fun estimateTripCostYuan(trip: TripRecordItem, powertrain: PowertrainType): Double? {
    val elecKwh = if (powertrain != PowertrainType.ICE) {
        trip.energyUsedKwh ?: if (trip.distanceKm != null && trip.avgElecKwh100km != null) {
            trip.distanceKm * trip.avgElecKwh100km / 100.0
        } else null
    } else null
    val fuelL = if (powertrain != PowertrainType.BEV) {
        trip.fuelUsedL ?: if (trip.distanceKm != null && trip.avgFuelL100km != null) {
            trip.distanceKm * trip.avgFuelL100km / 100.0
        } else null
    } else null
    if (elecKwh == null && fuelL == null) return null
    val cost = (elecKwh ?: 0.0) * 0.8 + (fuelL ?: 0.0) * 7.8
    return cost.takeIf { it > 0.01 && it < 5000.0 }
}

/** 按同程燃油基准粗略估算纯电行驶带来的碳减排（kg）。 */
fun estimateTripCo2SavedKg(trip: TripRecordItem, powertrain: PowertrainType): Double? {
    if (powertrain == PowertrainType.ICE) return null
    val elecKwh = trip.energyUsedKwh ?: if (trip.distanceKm != null && trip.avgElecKwh100km != null) {
        trip.distanceKm * trip.avgElecKwh100km / 100.0
    } else null
    if (elecKwh == null || elecKwh <= 0.1) return null
    // 约 1 kWh 电驱替代 ~0.35 L 汽油（净减排约 0.55 kg CO2）
    return (elecKwh * 0.55).takeIf { it in 0.1..500.0 }
}

/**
 * 解析三代 `/asd/v1/vehicle/drive/record/state` 开关状态。
 */
fun parseDriveRecordSwitchState(payload: Any?): Boolean? {
    if (payload == null) return null
    if (payload is Boolean) return payload
    if (payload is Number) return when (payload.toInt()) {
        1 -> true
        0 -> false
        else -> null
    }
    if (payload is String) return parseBooleanFlag(payload)

    val root = payload as? Map<*, *> ?: return null
    val candidates = buildList {
        add(root)
        listOf("data", "result", "body", "recordState", "state").forEach { key ->
            (root[key] as? Map<*, *>)?.let { add(it) }
        }
    }
    val keys = listOf(
        "switchState", "switchStatus", "driveRecordState", "recordSwitch", "recordState",
        "tripSwitch", "isOpen", "openFlag", "open", "enabled", "enable", "state", "status",
    )
    for (node in candidates) {
        for (k in keys) {
            val v = node[k] ?: continue
            val parsed = parseBooleanFlag(v)
            if (parsed != null) return parsed
        }
    }
    return null
}

/**
 * 从 `/asd/v1/vehicle/drive/record` 响应提取有行程记录的日期索引列表（如 `{dataList:[{date:"2026-12-04"}, ...]}`）。
 * 按日期降序去重返回标准 `yyyy-MM-dd` 列表。
 */
fun parseDriveRecordDates(payload: Any?): List<String> {
    if (payload == null) return emptyList()
    val rawList = extractListPayload(
        payload = payload,
        listKeys = listOf("dataList", "records", "list", "rows", "items", "dateList", "dayList"),
    ) ?: return emptyList()
    val dates = LinkedHashSet<String>()
    for (entry in rawList) {
        val rawDate = when (entry) {
            is String -> entry
            is Map<*, *> -> readString(entry, "date", "curDate", "day", "tripDate", "driveDate")
            else -> null
        } ?: continue
        normalizeDateKey(rawDate)?.let { dates += it }
    }
    return dates.sortedDescending()
}

/** 从 `/asd/v1/vehicle/drive/record/last` 读取累计里程 `distanceSum`（如有）。 */
fun parseLastDriveDistanceSum(payload: Any?): Double? {
    val map = unwrapSingleRecordMap(payload) ?: return null
    return readPositiveDouble(map, 0.1..999_999.0, "distanceSum", "totalDistance", "sumDistance")
}

private fun normalizeDateKey(raw: String): String? {
    val clean = raw.trim().replace('/', '-').replace('.', '-')
    return when {
        clean.length >= 10 && clean[4] == '-' && clean[7] == '-' -> clean.substring(0, 10)
        clean.length == 8 && clean.all(Char::isDigit) ->
            "${clean.substring(0, 4)}-${clean.substring(4, 6)}-${clean.substring(6, 8)}"
        else -> null
    }
}

/**
 * 精简冗长中文省市前缀用于卡片短显示（保留完整地址用于详情页）：
 * 如「安徽省芜湖市弋江区中山南路88号」→「弋江区 中山南路88号」。
 */
fun simplifyChinesePlaceDisplay(raw: String): String {
    var text = sanitizeTripAddressDisplay(raw)
    if (text.isEmpty()) return ""
    text = text.removePrefix("中国").trim()
    // 剥离省级/自治区前缀（仅当剩余部分仍有具体地名）
    val provStripped = text.replaceFirst(
        Regex("""^[\u4E00-\u9FFF]{2,7}(?:省|自治区|特别行政区)"""),
        "",
    ).trim()
    if (provStripped.length >= 4) text = provStripped
    // 剥离地级市前缀（仅当后面紧跟区/县/镇/街道/路名等）
    val cityStripped = text.replaceFirst(
        Regex("""^[\u4E00-\u9FFF]{2,6}市(?=[\u4E00-\u9FFF]{3,})"""),
        "",
    ).trim()
    if (cityStripped.length >= 4) text = cityStripped
    // 若以「XX区/县 + 具体路名」开头，中间插入单空格提升可读性（不使用生硬中点）
    val districtMatch = Regex("""^([\u4E00-\u9FFF]{2,5}[区县])([\u4E00-\u9FFF0-9].{2,})$""").matchEntire(text)
    if (districtMatch != null) {
        val dist = districtMatch.groupValues[1]
        val rest = districtMatch.groupValues[2].trimStart('·', ' ', '-')
        if (rest.isNotEmpty()) return "$dist $rest".take(30)
    }
    return text.replace(" · ", " ").take(30)
}

/**
 * 球面 Haversine 距离（km），用于行程里程交叉核验与起终点匹配。
 */
fun haversineKm(a: TripTrackPoint, b: TripTrackPoint): Double {
    val rad = PI / 180.0
    val dLat = (b.lat - a.lat) * rad
    val dLon = (b.lon - a.lon) * rad
    val lat1 = a.lat * rad
    val lat2 = b.lat * rad
    val h = sin(dLat / 2.0) * sin(dLat / 2.0) +
        cos(lat1) * cos(lat2) * sin(dLon / 2.0) * sin(dLon / 2.0)
    return 2.0 * 6371.0088 * atan2(sqrt(h.coerceIn(0.0, 1.0)), sqrt((1.0 - h).coerceIn(0.0, 1.0)))
}

/**
 * 沿轨迹连续点累加真实地理距离（km），自动剔除单跳 > 15 km 的 GPS 漂移飞点。
 */
fun computeTrackDistanceKm(points: List<TripTrackPoint>): Double? {
    if (points.size < 2) return null
    val clean = points.filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
    if (clean.size < 2) return null
    var sumKm = 0.0
    var prev = clean.first()
    for (i in 1 until clean.size) {
        val cur = clean[i]
        val seg = haversineKm(prev, cur)
        if (seg.isFinite() && seg <= 15.0) {
            sumKm += seg
            prev = cur
        }
    }
    return sumKm.takeIf { it.isFinite() && it >= 0.02 }
}

/** 按时间倒序排列行程列表（最新行程始终排在首位，兼容无 epoch 时的日期/时刻兜底）。 */
fun sortTripRecordsNewestFirst(trips: List<TripRecordItem>): List<TripRecordItem> =
    trips.sortedWith(
        compareByDescending<TripRecordItem> { it.startEpochMs }
            .thenByDescending { it.dateKey }
            .thenByDescending { it.startTimeText }
            .thenByDescending { it.rawRecordId },
    )

/**
 * 车速单位自动校准与物理一致性保护：
 * 1. 若云端 rawAvgSpeed × 3.6 紧密吻合实跑均速（distance / duration），则判定云端返回 m/s，同步换算均速与极速；
 * 2. 若云端 rawAvgSpeed 与实跑均速偏差极大（非 m/s 异常值），回退为真实物理均速 `distance / duration`；
 * 3. 若极速低于平均车速（违反物理规律，如均速 35 km/h 却报极速 6 km/h），直接丢弃异常极速，绝不展示失真数据。
 */
internal fun normalizeTripSpeeds(
    rawAvgSpeed: Double?,
    rawMaxSpeed: Double?,
    distanceKm: Double?,
    durationMin: Int?,
): Pair<Double?, Double?> {
    val derivedAvg = if (distanceKm != null && durationMin != null && distanceKm >= 0.3 && durationMin >= 2) {
        (distanceKm / (durationMin / 60.0)).takeIf { it in 1.0..200.0 }
    } else null

    var avg = rawAvgSpeed
    var max = rawMaxSpeed

    // 1. 核验是否属于 m/s 单位（仅在实跑均速充分明确时做 3.6 倍换算）
    if (avg != null && derivedAvg != null && derivedAvg >= 10.0) {
        val rawErr = abs(avg - derivedAvg) / derivedAvg
        val msErr = abs(avg * 3.6 - derivedAvg) / derivedAvg
        if (rawErr > 0.50 && msErr < 0.28) {
            avg *= 3.6
            if (max != null && max * 3.6 <= 260.0) {
                max *= 3.6
            }
        }
    }

    // 2. 若均速缺失或与「里程 ÷ 时长」严重背离，优先采用物理均速
    if (derivedAvg != null) {
        if (avg == null) {
            avg = derivedAvg
        } else if (distanceKm != null && distanceKm >= 0.8 && durationMin != null && durationMin >= 3) {
            val relDiff = abs(avg - derivedAvg) / derivedAvg
            if (relDiff > 0.65 && (avg < derivedAvg * 0.40 || avg > derivedAvg * 2.2)) {
                avg = derivedAvg
            }
        }
    }

    // 3. 物理边界拦截：极速不可能小于平均车速；且中长途正常行驶不可能最高仅 6~8 km/h
    if (max != null) {
        val refAvg = avg ?: derivedAvg
        val impossibleBelowAvg = refAvg != null && refAvg >= 8.0 && max < refAvg * 0.95
        val impossibleLowForRoadTrip = distanceKm != null && distanceKm >= 2.0 &&
            refAvg != null && refAvg >= 15.0 && max <= 10.0
        if (impossibleBelowAvg || impossibleLowForRoadTrip) {
            max = null
        }
    }

    return avg?.takeIf { it in 0.5..240.0 } to max?.takeIf { it in 0.5..300.0 }
}

/**
 * 从单次行程或分页行程载荷中提取列表（兼容三代 NTSP 与二代 DTSP 常见字段命名），并按最新时间倒序排列。
 */
fun parseTripRecords(
    payload: Any?,
    defaultCanDelete: Boolean = true,
    fallbackDateKey: String = "",
): List<TripRecordItem> {
    if (payload == null) return emptyList()
    val rawList = extractListPayload(
        payload = payload,
        listKeys = listOf(
            "records", "list", "rows", "items", "tripList", "driveRecordList",
            "travelList", "driveList", "dataList", "content", "tripRecords", "dayList",
        ),
    )
    val nodesWithDate: List<Pair<Map<*, *>, String>> = if (rawList != null) {
        flattenGroupedTripNodes(rawList, fallbackDateKey)
    } else {
        val single = unwrapSingleRecordMap(payload)
        if (single != null && looksLikeTripRecord(single)) listOf(single to fallbackDateKey) else emptyList()
    }

    val parsed = nodesWithDate.mapIndexedNotNull { idx, (map, groupDate) ->
        parseSingleTripRecord(
            map = map,
            index = idx,
            defaultCanDelete = defaultCanDelete,
            fallbackDateKey = groupDate.ifBlank { fallbackDateKey },
        )
    }
    return sortTripRecordsNewestFirst(parsed)
}

/** 兼容按日期分组嵌套列表：如 `[{date:"2026-12-03", recordList:[...]}]` 自动展平并透传日期。 */
private fun flattenGroupedTripNodes(
    rawList: List<*>,
    fallbackDateKey: String,
): List<Pair<Map<*, *>, String>> {
    val childListKeys = listOf(
        "recordList", "driveRecordList", "tripList", "travelList", "list", "records", "items", "trips",
    )
    val out = ArrayList<Pair<Map<*, *>, String>>()
    for (entry in rawList) {
        val map = entry as? Map<*, *> ?: continue
        val groupDate = readString(map, "date", "day", "tripDate", "driveDate", "statDate")
            ?.takeIf { it.length >= 8 }
            ?.let { raw ->
                val clean = raw.replace('/', '-').replace('.', '-')
                when {
                    clean.length >= 10 && clean[4] == '-' -> clean.substring(0, 10)
                    clean.length == 8 && clean.all(Char::isDigit) ->
                        "${clean.substring(0, 4)}-${clean.substring(4, 6)}-${clean.substring(6, 8)}"
                    else -> fallbackDateKey
                }
            }
            ?: fallbackDateKey
        val nested = childListKeys.firstNotNullOfOrNull { k -> map[k] as? List<*> }
        if (nested != null) {
            nested.forEach { child ->
                (child as? Map<*, *>)?.let { out += it to groupDate }
            }
        } else {
            out += map to groupDate
        }
    }
    return out
}

fun parseSingleTripRecord(
    payload: Any?,
    defaultCanDelete: Boolean = false,
    fallbackDateKey: String = "",
): TripRecordItem? {
    val map = unwrapSingleRecordMap(payload) ?: return null
    if (!looksLikeTripRecord(map)) return null
    return parseSingleTripRecord(map, index = 0, defaultCanDelete = defaultCanDelete, fallbackDateKey = fallbackDateKey)
}

private fun parseSingleTripRecord(
    map: Map<*, *>,
    index: Int,
    defaultCanDelete: Boolean,
    fallbackDateKey: String,
): TripRecordItem? {
    val rawId = readString(
        map,
        "recordId", "tripId", "driveRecordId", "travelId", "id", "travelNo", "tripNo",
    ).orEmpty()

    val rawCurDate = readString(map, "curDate", "date", "day", "tripDate", "driveDate")
        ?.let(::normalizeDateKey)
        .orEmpty()
    val rawStartStr = readString(
        map,
        "startTimeStr", "startTime", "beginTime", "driveStartTime", "tripStartTime", "startDate",
    ).orEmpty()
    val rawEndStr = readString(
        map,
        "endTimeStr", "endTime", "finishTime", "driveFinishTime", "driveEndTime", "tripEndTime", "endDate",
    ).orEmpty()

    val effectiveFallbackDate = rawCurDate.ifBlank { fallbackDateKey }
    val startEpoch = readEpochMs(
        map,
        "startTime", "beginTime", "driveStartTime", "tripStartTime", "startDate", "departureTime", "createTime",
    ) ?: combineDateAndClockEpoch(effectiveFallbackDate, rawStartStr)
    val rawEndEpoch = readEpochMs(
        map,
        "endTime", "finishTime", "driveFinishTime", "driveEndTime", "tripEndTime", "endDate", "arrivalTime",
    ) ?: combineDateAndClockEpoch(effectiveFallbackDate, rawEndStr)
    val endEpoch = if (startEpoch != null && rawEndEpoch != null && rawEndEpoch < startEpoch && (startEpoch - rawEndEpoch) > 12 * 3_600_000L) {
        rawEndEpoch + 86_400_000L
    } else {
        rawEndEpoch
    }

    val dateKey = when {
        rawCurDate.isNotEmpty() -> rawCurDate
        startEpoch != null -> Instant.ofEpochMilli(startEpoch).atZone(TRIP_ZONE).toLocalDate().format(TRIP_DATE_FMT)
        endEpoch != null -> Instant.ofEpochMilli(endEpoch).atZone(TRIP_ZONE).toLocalDate().format(TRIP_DATE_FMT)
        rawStartStr.length >= 10 && rawStartStr[4] == '-' -> rawStartStr.substring(0, 10)
        else -> fallbackDateKey
    }

    val startText = when {
        startEpoch != null -> Instant.ofEpochMilli(startEpoch).atZone(TRIP_ZONE).format(TRIP_SHORT_TIME_FMT)
        rawStartStr.isNotBlank() -> cleanDisplayTimeText(rawStartStr)
        else -> ""
    }
    val endText = when {
        endEpoch != null -> Instant.ofEpochMilli(endEpoch).atZone(TRIP_ZONE).format(TRIP_CLOCK_FMT)
        rawEndStr.isNotBlank() -> cleanDisplayTimeText(rawEndStr, clockOnly = true)
        else -> ""
    }

    val trackPoints = parseTripTrackPoints(map)
    val trackDistanceKm = computeTrackDistanceKm(trackPoints)
    val durationMin = readDurationMinutes(map, startEpoch, endEpoch)
    val rawAvgSpeed = readPositiveDouble(map, 0.1..260.0, "avgSpeed", "averageSpeed", "meanSpeed", "avgVelocity", "speedAvg")
    val (distanceKm, odometerAtEndKm) = readSmartDistanceAndOdometer(
        map = map,
        avgSpeedKmh = rawAvgSpeed,
        durationMin = durationMin,
        trackDistanceKm = trackDistanceKm,
        trackPointCount = trackPoints.size,
    )
    val rawMaxSpeed = readPositiveDouble(map, 0.1..300.0, "maxSpeed", "topSpeed", "peakSpeed", "speedMax")
    val (avgSpeed, maxSpeed) = normalizeTripSpeeds(
        rawAvgSpeed = rawAvgSpeed,
        rawMaxSpeed = rawMaxSpeed,
        distanceKm = distanceKm,
        durationMin = durationMin,
    )

    val avgElec = readPositiveDouble(
        map,
        0.0..99.0,
        "avgElec", "avgElecConsume", "avgPowerConsumption", "averagePowerConsumption",
        "elecConsume", "elecConsumption", "powerConsumption", "avgElectricity", "avgKwh",
        "hundredElecConsume", "powerConsumeAvg",
    )
    val avgFuel = readPositiveDouble(
        map,
        0.0..45.0,
        "avgFuel", "avgFuelConsume", "avgFuelConsumption", "averageFuelConsumption",
        "fuelConsume", "fuelConsumption", "oilConsume", "avgOil", "hundredFuelConsume",
        "fuelConsumeAvg",
    )
    val energyUsedKwh = readPositiveDouble(
        map,
        0.0..200.0,
        "totalElec", "elecUsed", "consumeElec", "powerUsed", "totalPowerConsumption",
        "costElec", "drivingElec", "energyConsume", "electricityConsume",
    )
    val fuelUsedL = readPositiveDouble(
        map,
        0.0..120.0,
        "totalFuel", "fuelUsed", "consumeFuel", "oilUsed", "totalFuelConsumption",
        "costFuel", "drivingFuel",
    )
    val score = readIntInRange(map, 1..100, "score", "driveScore", "drivingScore", "ecoScore", "totalScore")
    val rapidAccel = readIntInRange(map, 0..999, "rapidAccelCount", "harshAccelCount", "rapidAcceleration", "accelCount")
    val rapidDecel = readIntInRange(map, 0..999, "rapidDecelCount", "harshBrakeCount", "rapidDeceleration", "decelCount", "brakeCount")
    val sharpTurn = readIntInRange(map, 0..999, "sharpTurnCount", "harshTurnCount", "turnCount")

    val startFullAddress = readPlaceLabel(
        map = map,
        nestedKey = "startPoint",
        directKeys = arrayOf(
            "startPlace", "startAddress", "startAddr", "startLocation", "startLocationName", "startPoi", "startPoiName",
            "beginAddress", "beginAddr", "originAddress", "fromAddress", "departAddress", "startName",
        ),
        districtKeys = arrayOf("startDistrict", "startArea", "startCounty", "beginDistrict"),
        roadKeys = arrayOf("startRoad", "startStreet", "beginRoad"),
        cityKeys = arrayOf("startCity", "beginCity"),
    )
    val endFullAddress = readPlaceLabel(
        map = map,
        nestedKey = "endPoint",
        directKeys = arrayOf(
            "endPlace", "endAddress", "endAddr", "endLocation", "endLocationName", "endPoi", "endPoiName",
            "finishAddress", "finishAddr", "destAddress", "toAddress", "arrivalAddress", "endName",
        ),
        districtKeys = arrayOf("endDistrict", "endArea", "endCounty", "finishDistrict"),
        roadKeys = arrayOf("endRoad", "endStreet", "finishRoad"),
        cityKeys = arrayOf("endCity", "finishCity"),
    )
    val startLabel = simplifyChinesePlaceDisplay(startFullAddress)
    val endLabel = simplifyChinesePlaceDisplay(endFullAddress)

    val startPoint = readEndpointCoord(
        map = map,
        nestedKeys = arrayOf("startPoint", "beginPoint", "startLocation", "origin"),
        latKeys = arrayOf("startLat", "startLatitude", "beginLat", "beginLatitude", "startGcj02Lat", "originLat"),
        lonKeys = arrayOf("startLon", "startLng", "startLongitude", "beginLon", "beginLng", "startGcj02Lon", "originLon"),
    ) ?: trackPoints.firstOrNull()
    val endPoint = readEndpointCoord(
        map = map,
        nestedKeys = arrayOf("endPoint", "finishPoint", "endLocation", "destination"),
        latKeys = arrayOf("endLat", "endLatitude", "finishLat", "finishLatitude", "endGcj02Lat", "destLat"),
        lonKeys = arrayOf("endLon", "endLng", "endLongitude", "finishLon", "finishLng", "endGcj02Lon", "destLon"),
    ) ?: trackPoints.lastOrNull()

    val hasAnyContent = distanceKm != null ||
        durationMin != null ||
        avgSpeed != null ||
        maxSpeed != null ||
        avgElec != null ||
        avgFuel != null ||
        energyUsedKwh != null ||
        fuelUsedL != null ||
        score != null ||
        startText.isNotEmpty() ||
        startLabel.isNotEmpty() ||
        endLabel.isNotEmpty() ||
        startPoint != null ||
        endPoint != null ||
        trackPoints.isNotEmpty()
    if (!hasAnyContent) {
        return null
    }

    val stableId = rawId.ifEmpty {
        "trip_${dateKey.ifEmpty { "na" }}_${startEpoch ?: index}_${distanceKm?.roundToInt() ?: 0}"
    }
    return TripRecordItem(
        id = stableId,
        rawRecordId = rawId,
        startEpochMs = startEpoch ?: endEpoch ?: 0L,
        startTimeText = startText,
        endTimeText = endText,
        dateKey = dateKey,
        distanceKm = distanceKm,
        durationMin = durationMin,
        avgSpeedKmh = avgSpeed,
        maxSpeedKmh = maxSpeed,
        avgElecKwh100km = avgElec,
        avgFuelL100km = avgFuel,
        energyUsedKwh = energyUsedKwh,
        fuelUsedL = fuelUsedL,
        score = score,
        rapidAccelCount = rapidAccel,
        rapidDecelCount = rapidDecel,
        sharpTurnCount = sharpTurn,
        startLabel = startLabel,
        endLabel = endLabel,
        startFullAddress = startFullAddress,
        endFullAddress = endFullAddress,
        odometerAtEndKm = odometerAtEndKm,
        startPoint = startPoint,
        endPoint = endPoint,
        trackPoints = trackPoints,
        canDelete = defaultCanDelete && rawId.isNotEmpty(),
    )
}

/**
 * 解析轨迹点列表（兼容对象数组、二维坐标数组与分号/竖线坐标串；仅限内存渲染）。
 */
fun parseTripTrackPoints(payload: Any?, maxDepth: Int = 4): List<TripTrackPoint> {
    if (payload == null || maxDepth < 0) return emptyList()
    val direct = extractTrackPointsDirect(payload)
    if (direct.size >= 2) return direct

    val map = payload as? Map<*, *> ?: return emptyList()
    val preferredKeys = listOf(
        "trackList", "track", "tracks", "locusList", "locus", "pointList", "points",
        "coordList", "coordinates", "coords", "gpsList", "trajectory", "path",
        "polyline", "routePoints", "locationList", "gpsPoints", "data", "detail", "result",
    )
    for (k in preferredKeys) {
        val child = map[k] ?: continue
        val found = parseTripTrackPoints(child, maxDepth - 1)
        if (found.size >= 2) return found
    }
    return emptyList()
}

private fun extractTrackPointsDirect(node: Any?): List<TripTrackPoint> {
    when (node) {
        is String -> {
            if (!node.contains(',') && !node.contains(';')) return emptyList()
            val segments = node.split(';', '|', '\n')
            if (segments.size < 2) return emptyList()
            val pts = ArrayList<TripTrackPoint>(segments.size)
            for (seg in segments) {
                val parts = seg.trim().split(',')
                if (parts.size < 2) continue
                val a = parts[0].trim().toDoubleOrNull() ?: continue
                val b = parts[1].trim().toDoubleOrNull() ?: continue
                toNormalizedPoint(a, b, firstIsLonHint = true)?.let { pts += it }
            }
            return pts
        }
        is List<*> -> {
            if (node.size < 2) return emptyList()
            val pts = ArrayList<TripTrackPoint>(node.size)
            for (item in node) {
                when (item) {
                    is Map<*, *> -> {
                        val lat = readRawCoordinate(item, "lat", "latitude", "gcj02Lat", "wgs84Lat", "bdLat", "y")
                        val lon = readRawCoordinate(item, "lon", "lng", "longitude", "gcj02Lon", "wgs84Lon", "bdLon", "x")
                        if (lat != null && lon != null) {
                            toNormalizedPoint(lat, lon, firstIsLonHint = false)?.let { pts += it }
                        }
                    }
                    is List<*> -> {
                        if (item.size >= 2) {
                            val a = anyToDouble(item[0])
                            val b = anyToDouble(item[1])
                            if (a != null && b != null) {
                                toNormalizedPoint(a, b, firstIsLonHint = true)?.let { pts += it }
                            }
                        }
                    }
                    is String -> {
                        val parts = item.trim().split(',')
                        if (parts.size >= 2) {
                            val a = parts[0].trim().toDoubleOrNull()
                            val b = parts[1].trim().toDoubleOrNull()
                            if (a != null && b != null) {
                                toNormalizedPoint(a, b, firstIsLonHint = true)?.let { pts += it }
                            }
                        }
                    }
                }
            }
            return pts
        }
        else -> return emptyList()
    }
}

private fun toNormalizedPoint(first: Double, second: Double, firstIsLonHint: Boolean): TripTrackPoint? {
    val v1 = normalizeCoordDegree(first)
    val v2 = normalizeCoordDegree(second)
    if (!v1.isFinite() || !v2.isFinite()) return null
    if (abs(v1) < 0.01 && abs(v2) < 0.01) return null

    // 自动识别中国及常见地理经纬度范围，避免 [lon, lat] 与 [lat, lon] 顺序倒置
    val asLonLatValid = v2 in 3.0..55.0 && v1 in 70.0..140.0
    val asLatLonValid = v1 in 3.0..55.0 && v2 in 70.0..140.0
    val (lat, lon) = when {
        asLatLonValid && !asLonLatValid -> v1 to v2
        asLonLatValid && !asLatLonValid -> v2 to v1
        firstIsLonHint && v2 in -90.0..90.0 && v1 in -180.0..180.0 -> v2 to v1
        !firstIsLonHint && v1 in -90.0..90.0 && v2 in -180.0..180.0 -> v1 to v2
        else -> return null
    }
    return TripTrackPoint(lat = lat, lon = lon)
}

private fun normalizeCoordDegree(raw: Double): Double =
    if (abs(raw) > 1000.0) raw / 1_000_000.0 else raw

/**
 * 解析驾驶分析 / 能耗报告列表（`/asd/v1/vehicle/drive/analysis`）。
 */
fun parseTripAnalysisItems(payload: Any?): List<TripAnalysisItem> {
    if (payload == null) return emptyList()
    val rawList = extractListPayload(
        payload = payload,
        listKeys = listOf("records", "list", "rows", "items", "analysisList", "reportList", "dataList", "content"),
    )
    val nodes = if (rawList != null) {
        rawList.mapNotNull { it as? Map<*, *> }
    } else {
        val single = unwrapSingleRecordMap(payload)
        if (single != null && looksLikeAnalysisItem(single)) listOf(single) else emptyList()
    }

    return nodes.mapIndexedNotNull { idx, map ->
        val rawId = readString(map, "reportId", "analysisId", "tripId", "recordId", "id").orEmpty()
        val periodLabel = readString(
            map,
            "reportDate", "statDate", "period", "month", "week", "title", "date", "startTime", "createTime",
        )?.let { cleanDisplayTimeText(it) }.orEmpty().ifBlank { "驾驶报告 #${idx + 1}" }
        val score = readIntInRange(map, 1..100, "score", "driveScore", "drivingScore", "ecoScore", "totalScore")
        val grade = readString(map, "grade", "level", "rank", "driveLevel", "evaluation")
            ?.trim()?.takeIf { it.isNotEmpty() && it.length <= 16 }
        val distanceKm = readDistanceKm(map)
        val durationMin = readDurationMinutes(map, null, null)
        val avgElec = readPositiveDouble(
            map,
            0.5..99.0,
            "avgElec", "avgElecConsume", "avgPowerConsumption", "elecConsume", "powerConsumption",
        )
        val avgFuel = readPositiveDouble(
            map,
            0.5..45.0,
            "avgFuel", "avgFuelConsume", "avgFuelConsumption", "fuelConsume", "oilConsume",
        )
        val highlights = buildList {
            readIntInRange(map, 0..999, "rapidAccelCount", "harshAccelCount", "rapidAcceleration")?.let {
                add("急加速 $it 次")
            }
            readIntInRange(map, 0..999, "rapidDecelCount", "harshBrakeCount", "rapidDeceleration")?.let {
                add("急减速 $it 次")
            }
            readIntInRange(map, 0..999, "sharpTurnCount", "harshTurnCount")?.let {
                add("急转弯 $it 次")
            }
            readString(map, "advice", "summary", "comment", "tip", "suggestion")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(RuiLogSanitizer.sanitizeText(it).take(48)) }
        }
        if (score == null && grade == null && distanceKm == null && avgElec == null && avgFuel == null && highlights.isEmpty()) {
            return@mapIndexedNotNull null
        }
        TripAnalysisItem(
            id = rawId.ifEmpty { "analysis_${idx}_$periodLabel" },
            periodLabel = periodLabel,
            score = score,
            grade = grade,
            distanceKm = distanceKm,
            durationMin = durationMin,
            avgElecKwh100km = avgElec,
            avgFuelL100km = avgFuel,
            highlights = highlights,
        )
    }
}

/**
 * 直接从已有的实时车况 `VehicleState` 提取总里程、充后/油后里程、均速及能耗占比。
 */
fun extractEnergySegmentBreakdown(state: VehicleState?): EnergySegmentBreakdown {
    if (state == null) return EnergySegmentBreakdown()
    val raw = state.rawRedacted

    fun readRawNumber(range: ClosedFloatingPointRange<Double>, vararg keys: String): Double? {
        for (k in keys) {
            val v = anyToDouble(raw[k]) ?: continue
            if (v.isFinite() && v in range && v != 255.0 && v != 65535.0) return v
        }
        return null
    }

    val travelPct = readRawNumber(0.0..100.0, "afterEnergyTravelRate", "energyTravelRate", "driveEnergyRate")
    val thermalPct = readRawNumber(0.0..100.0, "afterEnergyThermalRate", "energyThermalRate", "acEnergyRate")
    val lowVoltPct = readRawNumber(0.0..100.0, "afterEnergyLowVoltageRate", "energyLowVoltageRate", "lowVoltEnergyRate")
    val otherPct = readRawNumber(0.0..100.0, "afterEnergyOtherRate", "energyOtherRate", "otherEnergyRate")

    return EnergySegmentBreakdown(
        odometerKm = state.odometerKm?.takeIf { it.isFinite() && it >= 0.0 },
        afterChargeKm = state.afterChargeKm?.takeIf { it.isFinite() && it >= 0.0 },
        afterChargeAvgSpeedKmh = readRawNumber(0.5..240.0, "afterChargingAverageSpeed", "afterChargeAvgSpeed"),
        afterOilKm = state.afterOilKm?.takeIf { it.isFinite() && it >= 0.0 },
        afterOilAvgSpeedKmh = readRawNumber(0.5..240.0, "afterAddOilAverageSpeed", "afterOilAvgSpeed"),
        avgElecKwh100km = state.avgElecKwh100km?.takeIf { it.isFinite() && it in 0.5..99.0 },
        avgFuelL100km = state.avgFuelL100km?.takeIf { it.isFinite() && it in 0.5..45.0 },
        travelRatePct = travelPct,
        thermalRatePct = thermalPct,
        lowVoltageRatePct = lowVoltPct,
        otherRatePct = otherPct,
    )
}

/** 本地计算已加载行程列表的总里程、次数、均距与加权平均能耗。 */
fun summarizeTripPeriod(trips: List<TripRecordItem>): TripPeriodSummary {
    if (trips.isEmpty()) return TripPeriodSummary()
    val totalDistance = trips.mapNotNull { it.distanceKm }.sum()
    val totalDuration = trips.mapNotNull { it.durationMin }.sum()
    val distTrips = trips.count { it.distanceKm != null }
    val avgDist = if (distTrips > 0) totalDistance / distTrips else null
    val elecVals = trips.mapNotNull { it.avgElecKwh100km }
    val fuelVals = trips.mapNotNull { it.avgFuelL100km }
    return TripPeriodSummary(
        tripCount = trips.size,
        totalDistanceKm = totalDistance,
        totalDurationMin = totalDuration,
        avgDistanceKm = avgDist,
        avgElecKwh100km = elecVals.takeIf { it.isNotEmpty() }?.average(),
        avgFuelL100km = fuelVals.takeIf { it.isNotEmpty() }?.average(),
    )
}

/** 合并「最近行程摘要」与「最近行程详情」返回字段，优先保留非空值并合并轨迹点。 */
fun mergeTripRecord(
    primary: TripRecordItem?,
    detail: TripRecordItem?,
    track: List<TripTrackPoint>,
): TripRecordItem? {
    if (primary == null && detail == null) return null
    if (primary == null) return detail?.copy(trackPoints = track.ifEmpty { detail.trackPoints })
    if (detail == null) return primary.copy(trackPoints = track.ifEmpty { primary.trackPoints })
    val mergedTrack = when {
        track.size >= 2 -> track
        detail.trackPoints.size >= 2 -> detail.trackPoints
        else -> primary.trackPoints
    }
    val mergedDistance = primary.distanceKm ?: detail.distanceKm
    val mergedDuration = primary.durationMin ?: detail.durationMin
    val (mergedAvgSpeed, mergedMaxSpeed) = normalizeTripSpeeds(
        rawAvgSpeed = primary.avgSpeedKmh ?: detail.avgSpeedKmh,
        rawMaxSpeed = primary.maxSpeedKmh ?: detail.maxSpeedKmh,
        distanceKm = mergedDistance,
        durationMin = mergedDuration,
    )
    return primary.copy(
        rawRecordId = primary.rawRecordId.ifEmpty { detail.rawRecordId },
        startEpochMs = if (primary.startEpochMs > 0L) primary.startEpochMs else detail.startEpochMs,
        startTimeText = primary.startTimeText.ifEmpty { detail.startTimeText },
        endTimeText = primary.endTimeText.ifEmpty { detail.endTimeText },
        dateKey = primary.dateKey.ifEmpty { detail.dateKey },
        distanceKm = mergedDistance,
        durationMin = mergedDuration,
        avgSpeedKmh = mergedAvgSpeed,
        maxSpeedKmh = mergedMaxSpeed,
        avgElecKwh100km = primary.avgElecKwh100km ?: detail.avgElecKwh100km,
        avgFuelL100km = primary.avgFuelL100km ?: detail.avgFuelL100km,
        energyUsedKwh = primary.energyUsedKwh ?: detail.energyUsedKwh,
        fuelUsedL = primary.fuelUsedL ?: detail.fuelUsedL,
        score = primary.score ?: detail.score,
        rapidAccelCount = primary.rapidAccelCount ?: detail.rapidAccelCount,
        rapidDecelCount = primary.rapidDecelCount ?: detail.rapidDecelCount,
        sharpTurnCount = primary.sharpTurnCount ?: detail.sharpTurnCount,
        startLabel = primary.startLabel.ifEmpty { detail.startLabel },
        endLabel = primary.endLabel.ifEmpty { detail.endLabel },
        startFullAddress = primary.startFullAddress.ifEmpty { detail.startFullAddress },
        endFullAddress = primary.endFullAddress.ifEmpty { detail.endFullAddress },
        odometerAtEndKm = primary.odometerAtEndKm ?: detail.odometerAtEndKm,
        startPoint = primary.startPoint ?: detail.startPoint ?: mergedTrack.firstOrNull(),
        endPoint = primary.endPoint ?: detail.endPoint ?: mergedTrack.lastOrNull(),
        trackPoints = mergedTrack,
        canDelete = primary.canDelete || detail.canDelete,
    )
}

/** 从分页响应判断是否存在下一页（兼容顶层或 data/page 包装中的 total/pages/hasNext）。 */
fun hasNextTripPage(
    payload: Any?,
    itemCount: Int,
    pageNum: Int,
    pageSize: Int,
): Boolean {
    if (itemCount <= 0 || pageSize <= 0) return false
    val maps = buildList {
        (payload as? Map<*, *>)?.let { root ->
            add(root)
            listOf("data", "result", "page", "pageInfo").forEach { key ->
                (root[key] as? Map<*, *>)?.let { add(it) }
            }
        }
    }
    for (m in maps) {
        val hasNextFlag = m["hasNext"] ?: m["hasMore"] ?: m["hasNextPage"]
        if (hasNextFlag is Boolean) return hasNextFlag
        val pages = anyToDouble(m["pages"] ?: m["totalPages"])?.roundToInt()
        if (pages != null && pages > 0) return pageNum < pages
        val total = anyToDouble(m["total"] ?: m["totalCount"] ?: m["count"])?.toLong()
        if (total != null && total >= 0L) return pageNum.toLong() * pageSize < total
    }
    return itemCount >= pageSize
}

/**
 * 生成严格脱敏的行程接口字段结构报告：
 * - 仅输出各接口成功/失败码、JSON 字段名与值类型、数组长度、轨迹点数量；
 * - 绝不输出任何明文 VIN、手机号、地址文案、时间戳明细或经纬度数值。
 */
fun buildSanitizedTripSchemaReport(
    vinMasked: String,
    platform: PlatformKind,
    selectedDay: String,
    sections: Map<String, Result<Any?>>,
    trackPointCount: Int,
): String {
    val sb = StringBuilder()
    sb.appendLine("=== 西瓜行程接口字段结构报告（已自动脱敏） ===")
    sb.appendLine("车辆: ${vinMasked.ifBlank { "未绑定" }} | 平台: ${platform.name} | 日期: $selectedDay")
    sb.appendLine("轨迹点数: $trackPointCount（仅统计数量，不含坐标）")
    sections.forEach { (name, result) ->
        if (result.isSuccess) {
            val payload = result.getOrNull()
            sb.appendLine("[$name] OK | ${describeSchemaNode(payload, depth = 0)}")
        } else {
            val err = result.exceptionOrNull()
            val errDesc = when (err) {
                is BusinessRejectedException ->
                    "BusinessRejected code=${err.code} msg=${RuiLogSanitizer.sanitizeText(err.serverMessage).take(40)}"
                null -> "unknown"
                else -> RuiLogSanitizer.describeThrowable(err)
            }
            sb.appendLine("[$name] ERR | $errDesc")
        }
    }
    // 附加脱敏纯数值核对行（仅输出里程/时长/车速/能耗等纯数字指标，绝不含地址、坐标或时间戳）
    val telemetryLines = buildSanitizedTelemetryCheckLines(sections)
    if (telemetryLines.isNotEmpty()) {
        sb.appendLine("数值核对(仅遥测数字，不含地址/坐标/车架号):")
        telemetryLines.forEach { sb.appendLine("  $it") }
    }
    return sb.toString().trimEnd()
}

private fun buildSanitizedTelemetryCheckLines(sections: Map<String, Result<Any?>>): List<String> = buildList {
    fun safeNumStr(map: Map<*, *>, key: String): String? {
        val raw = map[key] ?: return null
        val s = raw.toString().trim()
        if (s.isEmpty() || s.length > 20) return null
        // 仅允许纯数字、小数点、冒号与常见物理单位字符，杜绝泄漏任何文字/地址/ID
        if (!Regex("""^[0-9.\-:/\s%a-zA-Z小时分钟秒度升]+$""").matches(s)) return null
        return s
    }

    sections["last"]?.getOrNull()?.let { unwrapSingleRecordMap(it) }?.let { m ->
        val parts = listOfNotNull(
            safeNumStr(m, "distance")?.let { "dist=$it" },
            safeNumStr(m, "consumeTime")?.let { "consumeTime=$it" },
            safeNumStr(m, "distanceSum")?.let { "distSum=$it" },
            safeNumStr(m, "consumeTimeSum")?.let { "timeSum=$it" },
        )
        if (parts.isNotEmpty()) add("[last] ${parts.joinToString(" ")}")
    }
    sections["detail"]?.getOrNull()?.let { unwrapSingleRecordMap(it) }?.let { m ->
        val pts = parseTripTrackPoints(m)
        val tKm = computeTrackDistanceKm(pts)?.let { String.format(Locale.US, "%.2f", it) }
        val parts = listOfNotNull(
            safeNumStr(m, "distance")?.let { "dist=$it" },
            safeNumStr(m, "mileage")?.let { "mileage=$it" },
            tKm?.let { "trackKm=$it" },
            if (pts.isNotEmpty()) "pts=${pts.size}" else null,
        )
        if (parts.isNotEmpty()) add("[detail] ${parts.joinToString(" ")}")
    }
    sections["daily"]?.getOrNull()?.let { payload ->
        val rawList = extractListPayload(payload, listOf("dataList", "records", "list", "rows", "items"))
        val maps = rawList?.mapNotNull { it as? Map<*, *> }.orEmpty()
        maps.take(2).forEachIndexed { idx, m ->
            val pts = parseTripTrackPoints(m)
            val tKm = computeTrackDistanceKm(pts)?.let { String.format(Locale.US, "%.2f", it) }
            val parts = listOfNotNull(
                safeNumStr(m, "distance")?.let { "dist=$it" },
                safeNumStr(m, "mileage")?.let { "mileage=$it" },
                safeNumStr(m, "runningTime")?.let { "runTime=$it" },
                safeNumStr(m, "avgSpeed")?.let { "avgSpd=$it" },
                safeNumStr(m, "maxSpeed")?.let { "maxSpd=$it" },
                safeNumStr(m, "fuelConsumption")?.let { "fuel=$it" },
                tKm?.let { "trackKm=$it" },
                if (pts.isNotEmpty()) "pts=${pts.size}" else null,
            )
            if (parts.isNotEmpty()) add("[daily#$idx] ${parts.joinToString(" ")}")
        }
    }
}

private fun describeSchemaNode(node: Any?, depth: Int): String {
    if (node == null) return "null"
    if (depth >= 3) return node.javaClass.simpleName
    return when (node) {
        is Boolean -> "bool"
        is Number -> "num"
        is String -> "str(len=${node.length})"
        is List<*> -> {
            val sample = node.firstOrNull()?.let { describeSchemaNode(it, depth + 1) } ?: "empty"
            "list(size=${node.size}, item=$sample)"
        }
        is Map<*, *> -> {
            val entries = node.entries.take(24).joinToString(", ") { (k, v) ->
                val keyStr = k?.toString().orEmpty()
                val lower = keyStr.lowercase(Locale.ROOT)
                val vDesc = when {
                    lower.contains("track") || lower.contains("locus") || lower.contains("coord") ||
                        lower.contains("point") || lower.contains("polyline") -> {
                        val pts = parseTripTrackPoints(v, maxDepth = 1)
                        if (pts.isNotEmpty()) "track(pts=${pts.size})" else describeSchemaNode(v, depth + 1)
                    }
                    lower.contains("vin") || lower.contains("addr") || lower.contains("location") ||
                        lower.contains("lat") || lower.contains("lon") || lower.contains("lng") ||
                        lower.contains("phone") || lower.contains("user") -> "redacted_field"
                    else -> describeSchemaNode(v, depth + 1)
                }
                "$keyStr:$vDesc"
            }
            val suffix = if (node.size > 24) ", ...+${node.size - 24}" else ""
            "map(${node.size}){$entries$suffix}"
        }
        else -> node.javaClass.simpleName
    }
}

/** 演示模式下的行程足迹示例数据（覆盖插混/纯电/燃油三种动力）。 */
fun demoTripFootprintState(
    vehicleName: String,
    powertrain: PowertrainType,
    selectedDay: String = currentChinaDateKey(),
): TripFootprintState {
    val today = currentChinaDateKey()
    val yesterday = shiftChinaDateKey(today, -1L, maxDateKey = today)
    val twoDaysAgo = shiftChinaDateKey(today, -2L, maxDateKey = today)
    val showElec = powertrain != PowertrainType.ICE
    val showFuel = powertrain != PowertrainType.BEV

    // 沿芜湖滨江大道 -> 中山南路 -> 弋江北路方向的真实 GCJ-02 城市道路示例轨迹
    val sampleTrack = listOf(
        TripTrackPoint(31.3264, 118.3596),
        TripTrackPoint(31.3318, 118.3602),
        TripTrackPoint(31.3372, 118.3610),
        TripTrackPoint(31.3418, 118.3638),
        TripTrackPoint(31.3435, 118.3705),
        TripTrackPoint(31.3452, 118.3782),
        TripTrackPoint(31.3496, 118.3845),
        TripTrackPoint(31.3554, 118.3892),
        TripTrackPoint(31.3612, 118.3936),
        TripTrackPoint(31.3660, 118.3994),
    )

    val returnTrack = listOf(
        TripTrackPoint(31.3660, 118.3994),
        TripTrackPoint(31.3602, 118.3960),
        TripTrackPoint(31.3536, 118.3914),
        TripTrackPoint(31.3478, 118.3842),
        TripTrackPoint(31.3414, 118.3775),
        TripTrackPoint(31.3358, 118.3698),
        TripTrackPoint(31.3304, 118.3636),
        TripTrackPoint(31.3264, 118.3596),
    )
    val lakeTrack = listOf(
        TripTrackPoint(31.3340, 118.3680),
        TripTrackPoint(31.3408, 118.3820),
        TripTrackPoint(31.3490, 118.4010),
        TripTrackPoint(31.3610, 118.4220),
        TripTrackPoint(31.3755, 118.4415),
        TripTrackPoint(31.3910, 118.4590),
    )

    val allTrips = listOf(
        TripRecordItem(
            id = "demo_trip_1",
            rawRecordId = "demo_trip_1",
            startEpochMs = combineDateAndClockEpoch(today, "08:22") ?: 3L,
            startTimeText = "${today.substring(5)} 08:22",
            endTimeText = "08:54",
            dateKey = today,
            distanceKm = 18.4,
            durationMin = 32,
            avgSpeedKmh = 34.5,
            maxSpeedKmh = 76.0,
            avgElecKwh100km = if (showElec) 14.2 else null,
            avgFuelL100km = if (showFuel) (if (powertrain == PowertrainType.PHEV) 1.2 else 6.8) else null,
            energyUsedKwh = if (showElec) 2.6 else null,
            fuelUsedL = if (showFuel) (if (powertrain == PowertrainType.PHEV) 0.2 else 1.25) else null,
            score = 94,
            rapidAccelCount = 0,
            rapidDecelCount = 1,
            sharpTurnCount = 0,
            startLabel = "弋江区 滨江公园附近",
            endLabel = "镜湖区 科创园东区",
            startPoint = sampleTrack.first(),
            endPoint = sampleTrack.last(),
            trackPoints = sampleTrack,
            canDelete = true,
        ),
        TripRecordItem(
            id = "demo_trip_2",
            rawRecordId = "demo_trip_2",
            startEpochMs = combineDateAndClockEpoch(yesterday, "18:15") ?: 2L,
            startTimeText = "${yesterday.substring(5)} 18:15",
            endTimeText = "18:52",
            dateKey = yesterday,
            distanceKm = 21.7,
            durationMin = 37,
            avgSpeedKmh = 35.2,
            maxSpeedKmh = 82.0,
            avgElecKwh100km = if (showElec) 15.1 else null,
            avgFuelL100km = if (showFuel) (if (powertrain == PowertrainType.PHEV) 1.8 else 7.2) else null,
            energyUsedKwh = if (showElec) 3.3 else null,
            fuelUsedL = if (showFuel) (if (powertrain == PowertrainType.PHEV) 0.4 else 1.56) else null,
            score = 91,
            rapidAccelCount = 1,
            rapidDecelCount = 0,
            sharpTurnCount = 0,
            startLabel = "镜湖区 科创园东区",
            endLabel = "弋江区 滨江公园附近",
            startPoint = returnTrack.first(),
            endPoint = returnTrack.last(),
            trackPoints = returnTrack,
            canDelete = true,
        ),
        TripRecordItem(
            id = "demo_trip_3",
            rawRecordId = "demo_trip_3",
            startEpochMs = combineDateAndClockEpoch(twoDaysAgo, "10:05") ?: 1L,
            startTimeText = "${twoDaysAgo.substring(5)} 10:05",
            endTimeText = "11:18",
            dateKey = twoDaysAgo,
            distanceKm = 64.5,
            durationMin = 73,
            avgSpeedKmh = 53.0,
            maxSpeedKmh = 108.0,
            avgElecKwh100km = if (showElec) 16.4 else null,
            avgFuelL100km = if (showFuel) (if (powertrain == PowertrainType.PHEV) 3.9 else 6.4) else null,
            energyUsedKwh = if (showElec) 6.2 else null,
            fuelUsedL = if (showFuel) (if (powertrain == PowertrainType.PHEV) 2.5 else 4.1) else null,
            score = 89,
            rapidAccelCount = 2,
            rapidDecelCount = 1,
            sharpTurnCount = 1,
            startLabel = "鸠江区 市区主干道",
            endLabel = "芜湖东 环湖风景区",
            startPoint = lakeTrack.first(),
            endPoint = lakeTrack.last(),
            trackPoints = lakeTrack,
            canDelete = true,
        ),
    )

    val analysis = listOf(
        TripAnalysisItem(
            id = "demo_ana_1",
            periodLabel = "本周驾驶报告",
            score = 92,
            grade = "优秀",
            distanceKm = 104.6,
            durationMin = 142,
            avgElecKwh100km = if (showElec) 15.2 else null,
            avgFuelL100km = if (showFuel) (if (powertrain == PowertrainType.PHEV) 2.3 else 6.8) else null,
            highlights = listOf("急加速 1 次", "急减速 0 次", "平顺度优于 88% 同车型车主"),
        ),
        TripAnalysisItem(
            id = "demo_ana_2",
            periodLabel = "上周驾驶报告",
            score = 88,
            grade = "良好",
            distanceKm = 186.2,
            durationMin = 248,
            avgElecKwh100km = if (showElec) 15.9 else null,
            avgFuelL100km = if (showFuel) (if (powertrain == PowertrainType.PHEV) 2.9 else 7.1) else null,
            highlights = listOf("急加速 3 次", "急减速 1 次", "高速路段保持稳定车速"),
        ),
    )

    val activeDates = allTrips.map { it.dateKey }.filter { it.isNotBlank() }.toSet()
    val daily = allTrips.filter { it.dateKey == selectedDay }
    return TripFootprintState(
        platform = PlatformKind.NTSP_V3,
        isSupported = true,
        isDemo = true,
        isLoading = false,
        recordSwitchOn = true,
        recordSwitchSupported = true,
        selectedDay = selectedDay,
        activeTripDates = activeDates,
        lastTrip = allTrips.first(),
        lastTripTrack = sampleTrack,
        records = allTrips,
        recordsPage = 1,
        recordsHasNext = false,
        dailyRecords = daily,
        analysisItems = analysis,
        analysisPage = 1,
        analysisHasNext = false,
        lastLoadedAtMs = System.currentTimeMillis(),
        sanitizedSchemaReport = "=== 西瓜行程接口字段结构报告（演示模式） ===\n车辆: $vehicleName | 登录奇瑞账号后自动采集实车接口字段结构（严格脱敏）。",
    )
}

// ------------------------------------------------------------------
// 内部容错解析辅助
// ------------------------------------------------------------------

private fun parseBooleanFlag(value: Any?): Boolean? = when (value) {
    is Boolean -> value
    is Number -> when (value.toInt()) {
        1 -> true
        0 -> false
        else -> null
    }
    is String -> when (value.trim().lowercase(Locale.ROOT)) {
        "1", "true", "on", "open", "opened", "yes", "enabled" -> true
        "0", "false", "off", "close", "closed", "no", "disabled" -> false
        else -> null
    }
    else -> null
}

private fun extractListPayload(payload: Any?, listKeys: List<String>, depth: Int = 0): List<*>? {
    if (payload == null || depth > 3) return null
    if (payload is List<*>) return payload
    val map = payload as? Map<*, *> ?: return null
    for (k in listKeys) {
        val v = map[k] ?: continue
        if (v is List<*>) return v
    }
    for (wrapper in listOf("data", "result", "body", "page", "pageInfo")) {
        val sub = map[wrapper] ?: continue
        val nested = extractListPayload(sub, listKeys, depth + 1)
        if (nested != null) return nested
    }
    return null
}

private fun unwrapSingleRecordMap(payload: Any?, depth: Int = 0): Map<*, *>? {
    if (payload == null || depth > 3) return null
    if (payload is List<*>) return payload.firstOrNull() as? Map<*, *>
    val map = payload as? Map<*, *> ?: return null
    for (wrapper in listOf("data", "result", "body", "record", "lastRecord", "detail", "trip")) {
        val sub = map[wrapper]
        if (sub is Map<*, *> && sub.isNotEmpty()) {
            return unwrapSingleRecordMap(sub, depth + 1) ?: sub
        }
    }
    return map
}

private fun looksLikeTripRecord(map: Map<*, *>): Boolean {
    val keys = map.keys.map { it.toString().lowercase(Locale.ROOT) }.toSet()
    val markers = listOf(
        "mileage", "distance", "duration", "drivetime", "traveltime", "runningtime", "consumetime",
        "starttime", "endtime", "begintime", "track", "locus", "points", "tripid", "recordid",
        "avgelec", "avgfuel", "fuelconsumption", "avgspeed", "maxspeed",
        "startaddress", "endaddress", "startaddr", "endaddr", "startplace", "endplace",
        "totalelec", "totalfuel", "score",
    )
    return markers.any { m -> keys.any { it.contains(m) } }
}

private fun looksLikeAnalysisItem(map: Map<*, *>): Boolean {
    val keys = map.keys.map { it.toString().lowercase(Locale.ROOT) }.toSet()
    val markers = listOf("score", "grade", "mileage", "distance", "elec", "fuel", "accel", "brake", "report")
    return markers.any { m -> keys.any { it.contains(m) } }
}

private fun readString(map: Map<*, *>, vararg keys: String): String? {
    for (k in keys) {
        val raw = map[k] ?: continue
        val s = raw.toString().trim()
        if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) return s
    }
    return null
}

private fun anyToDouble(raw: Any?): Double? = when (raw) {
    is Number -> raw.toDouble()
    is String -> {
        val cleaned = raw.trim()
            .replace(Regex("""(?i)\s*(km/h|kwh/100km|l/100km|kwh|km|min|分钟|小时|度|升|l|%)\s*$"""), "")
            .trim()
        cleaned.toDoubleOrNull()
    }
    else -> null
}

private fun readPositiveDouble(map: Map<*, *>, range: ClosedFloatingPointRange<Double>, vararg keys: String): Double? {
    for (k in keys) {
        val n = anyToDouble(map[k]) ?: continue
        if (n.isFinite() && n in range && n != 255.0 && n != 65535.0) return n
    }
    return null
}

private fun readIntInRange(map: Map<*, *>, range: IntRange, vararg keys: String): Int? {
    for (k in keys) {
        val n = anyToDouble(map[k])?.roundToInt() ?: continue
        if (n in range && n != 255 && n != 65535) return n
    }
    return null
}

private fun readRawCoordinate(map: Map<*, *>, vararg keys: String): Double? {
    for (k in keys) {
        val n = anyToDouble(map[k]) ?: continue
        if (n.isFinite() && abs(n) > 0.01) return n
    }
    return null
}

/**
 * 智能区分单程里程 `distance` 与表显总里程 `mileage`（实测三代 A9L 的 `/day` 与 `/last/detail` 同时返回两者）：
 * - 优先使用 `avgSpeed * durationMin / 60` 与高密 GPS 轨迹测距（≥8 点）作为物理锚点，精准分流单程距离与表显总里程；
 * - 仅单个超大数值且与轨迹测距相差千倍时自动识别米制并折算公里；
 * - 严禁把表显大数 `mileage` 误除以 1000 当作米制单程距离。
 */
private fun readSmartDistanceAndOdometer(
    map: Map<*, *>,
    avgSpeedKmh: Double?,
    durationMin: Int?,
    trackDistanceKm: Double? = null,
    trackPointCount: Int = 0,
): Pair<Double?, Double?> {
    val unit = readString(map, "mileageUnit", "distanceUnit", "unit")?.lowercase(Locale.ROOT).orEmpty()
    val meterVal = readPositiveDouble(map, 10.0..5_000_000.0, "distanceM", "mileageM", "travelDistanceM")
    if (meterVal != null) {
        return (meterVal / 1000.0).takeIf { it in 0.01..5000.0 } to null
    }

    val rawDist = readPositiveDouble(map, 0.01..5_000_000.0, "distance", "drivMileage", "driveMileage", "tripMileage", "travelMileage", "runMileage", "kilometre", "km")
    val rawMileage = readPositiveDouble(map, 0.01..5_000_000.0, "mileage", "totalMileage", "totalDistance", "odometer")

    fun normalizeKm(v: Double?): Double? {
        if (v == null) return null
        return if (unit == "m" || unit == "meter" || unit == "meters") {
            (v / 1000.0).takeIf { it in 0.01..5000.0 }
        } else {
            v.takeIf { it in 0.01..5000.0 }
        }
    }

    val expectedKm = if (avgSpeedKmh != null && durationMin != null && durationMin > 0) {
        (avgSpeedKmh * durationMin / 60.0).takeIf { it in 0.05..2000.0 }
    } else null
    val denseTrackKm = trackDistanceKm?.takeIf { trackPointCount >= 8 && it in 0.1..2000.0 }
    val disambigAnchorKm = expectedKm ?: denseTrackKm

    if (rawDist != null && rawMileage != null && abs(rawDist - rawMileage) > 0.01) {
        if (disambigAnchorKm != null) {
            val candidates = buildList {
                normalizeKm(rawDist)?.let { add(it to rawMileage.takeIf { m -> m > it * 3.0 }) }
                if (rawDist > 100.0) {
                    val mToKm = rawDist / 1000.0
                    if (mToKm in 0.01..5000.0) add(mToKm to rawMileage.takeIf { m -> m > mToKm * 3.0 })
                }
                normalizeKm(rawMileage)?.let { add(it to null) }
            }
            val best = candidates.minByOrNull { (km, _) -> abs(km - disambigAnchorKm) }
            if (best != null) return best
        }

        // 无物理锚点交叉验证时：若 mileage 是 4 位以上大表显数而 distance 是小单程数，明确分离
        if (rawMileage >= 500.0 && rawDist < 500.0) {
            return normalizeKm(rawDist) to rawMileage
        }
        if (rawDist >= 500.0 && rawMileage < 500.0) {
            // 若 distance 很可能是米（如 12400 vs 12.4）
            if (abs(rawDist / 1000.0 - rawMileage) < 1.5) return rawMileage to null
            return normalizeKm(rawMileage) to rawDist
        }
        // 两者同量级时（如 detail 中 distance="12"、mileage="12.4"），优先带小数的更精确值或 distance
        val distHasFrac = abs(rawDist - rawDist.roundToInt()) > 0.001
        val mileHasFrac = abs(rawMileage - rawMileage.roundToInt()) > 0.001
        val chosen = if (!distHasFrac && mileHasFrac && abs(rawDist - rawMileage) < 1.5) rawMileage else rawDist
        return normalizeKm(chosen) to null
    }

    val only = rawDist ?: rawMileage ?: return null to null
    val meterCheckAnchor = disambigAnchorKm ?: trackDistanceKm?.takeIf { it in 0.3..2000.0 }
    if (unit.isEmpty() && meterCheckAnchor != null && only > 100.0) {
        val mToKm = only / 1000.0
        if (mToKm in 0.05..2000.0 &&
            abs(mToKm - meterCheckAnchor) / meterCheckAnchor < 0.35 &&
            abs(only - meterCheckAnchor) / meterCheckAnchor > 5.0
        ) {
            return mToKm to null
        }
    }
    return normalizeKm(only) to null
}

private fun readDistanceKm(map: Map<*, *>): Double? = readSmartDistanceAndOdometer(map, null, null, null, 0).first

private fun combineDateAndClockEpoch(dateKey: String, rawTime: String): Long? {
    val cleanDate = normalizeDateKey(dateKey) ?: return null
    val trimmed = rawTime.trim()
    if (trimmed.isEmpty()) return null
    val clockOnly = Regex("""^\d{1,2}:\d{2}(?::\d{2})?$""").matches(trimmed)
    if (!clockOnly) return null
    return parseFlexibleEpochMs("$cleanDate $trimmed")
}

private fun readDurationMinutes(map: Map<*, *>, startEpochMs: Long?, endEpochMs: Long?): Int? {
    if (startEpochMs != null && endEpochMs != null && endEpochMs > startEpochMs) {
        val diffMin = ((endEpochMs - startEpochMs) / 60_000.0).roundToInt()
        if (diffMin in 1..24 * 60) return diffMin
    }
    val secVal = readPositiveDouble(
        map,
        1.0..86400.0,
        "durationSec", "durationSeconds", "driveTimeSec", "travelTimeSec", "costSeconds",
    )
    if (secVal != null) return (secVal / 60.0).roundToInt().coerceAtLeast(1)

    val rawKeys = listOf(
        "runningTime", "consumeTime", "duration", "travelTime", "driveTime",
        "costTime", "drivingTime", "tripDuration", "totalTime", "useTime",
        "runTime", "timeCost", "durationMin",
    )
    for (k in rawKeys) {
        val raw = map[k] ?: continue
        if (raw is String) {
            val trimmed = raw.trim()
            val cnHm = Regex("""^(?:(\d{1,2})\s*小时\s*)?(?:(\d{1,3})\s*分(?:钟)?)?(?:(\d{1,2})\s*秒)?$""").matchEntire(trimmed)
            if (cnHm != null && (cnHm.groupValues[1].isNotEmpty() || cnHm.groupValues[2].isNotEmpty() || cnHm.groupValues[3].isNotEmpty())) {
                val h = cnHm.groupValues[1].toIntOrNull() ?: 0
                val m = cnHm.groupValues[2].toIntOrNull() ?: 0
                val s = cnHm.groupValues[3].toIntOrNull() ?: 0
                val totalMin = h * 60 + m + if (s >= 30 || (h == 0 && m == 0 && s > 0)) 1 else 0
                if (totalMin in 1..24 * 60) return totalMin
            }
            val hms = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""").matchEntire(trimmed)
            if (hms != null) {
                val p1 = hms.groupValues[1].toIntOrNull() ?: 0
                val p2 = hms.groupValues[2].toIntOrNull() ?: 0
                val p3 = hms.groupValues[3].toIntOrNull()
                val totalMin = if (p3 != null) p1 * 60 + p2 + if (p3 >= 30) 1 else 0 else p1 + if (p2 >= 30) 1 else 0
                if (totalMin in 1..24 * 60) return totalMin
            }
        }
        val n = anyToDouble(raw) ?: continue
        if (!n.isFinite() || n <= 0.0) continue
        // 若未注明单位且数值超过 600（10 小时），按秒折算分钟；其余按分钟处理
        val mins = if (n > 600.0 && n <= 86400.0) (n / 60.0).roundToInt() else n.roundToInt()
        if (mins in 1..24 * 60) return mins
    }
    return null
}

private fun readEpochMs(map: Map<*, *>, vararg keys: String): Long? {
    for (k in keys) {
        val raw = map[k] ?: continue
        val parsed = parseFlexibleEpochMs(raw)
        if (parsed != null) return parsed
    }
    return null
}

private fun parseFlexibleEpochMs(raw: Any?): Long? {
    when (raw) {
        is Number -> {
            val v = raw.toLong()
            return when {
                v in 1_000_000_000_000L..4_000_000_000_000L -> v
                v in 1_000_000_000L..4_000_000_000L -> v * 1000L
                else -> null
            }
        }
        is String -> {
            val s = raw.trim()
            if (s.isEmpty()) return null
            s.toLongOrNull()?.let { return parseFlexibleEpochMs(it) }
            val normalized = s.substringBefore('.').removeSuffix("Z")
            for (fmt in TRIP_PARSE_FORMATS) {
                val dt = runCatching { LocalDateTime.parse(normalized, fmt) }.getOrNull()
                if (dt != null) return dt.atZone(TRIP_ZONE).toInstant().toEpochMilli()
            }
        }
    }
    return null
}

private fun cleanDisplayTimeText(raw: String, clockOnly: Boolean = false): String {
    val trimmed = raw.trim().substringBefore('.').removeSuffix("Z").replace('T', ' ')
    val epoch = parseFlexibleEpochMs(trimmed)
    if (epoch != null) {
        val zdt = Instant.ofEpochMilli(epoch).atZone(TRIP_ZONE)
        return zdt.format(if (clockOnly) TRIP_CLOCK_FMT else TRIP_SHORT_TIME_FMT)
    }
    if (clockOnly && trimmed.length >= 16) {
        return trimmed.substring(11, 16)
    }
    return trimmed.take(19)
}

private fun sanitizeTripAddressDisplay(raw: String): String {
    val clean = raw.replace('\n', ' ').replace('\r', ' ').trim()
    if (clean.isEmpty()) return ""
    // 剔除纯坐标串或无效占位，保留人类可读中文/路名
    if (clean.matches(Regex("""^-?\d+(\.\d+)?\s*,\s*-?\d+(\.\d+)?$"""))) return ""
    return clean.take(40)
}

private fun readPlaceLabel(
    map: Map<*, *>,
    nestedKey: String,
    directKeys: Array<String>,
    districtKeys: Array<String>,
    roadKeys: Array<String>,
    cityKeys: Array<String>,
): String {
    val direct = readString(map, *directKeys)?.let(::sanitizeTripAddressDisplay).orEmpty()
    if (direct.isNotEmpty()) return direct
    val nested = map[nestedKey] as? Map<*, *>
    if (nested != null) {
        val nestedDirect = readString(nested, "address", "addr", "name", "poiName", "place", "location")
            ?.let(::sanitizeTripAddressDisplay).orEmpty()
        if (nestedDirect.isNotEmpty()) return nestedDirect
    }
    val district = readString(map, *districtKeys).orEmpty()
    val road = readString(map, *roadKeys).orEmpty()
    val city = readString(map, *cityKeys).orEmpty()
    val composed = formatCompactChineseAddressText(
        district = district,
        road = road,
        feature = "",
        fullLine = listOf(city, district, road).filter { it.isNotBlank() }.joinToString(""),
        city = city,
    )
    return sanitizeTripAddressDisplay(composed)
}

private fun readEndpointCoord(
    map: Map<*, *>,
    nestedKeys: Array<String>,
    latKeys: Array<String>,
    lonKeys: Array<String>,
): TripTrackPoint? {
    val directLat = readRawCoordinate(map, *latKeys)
    val directLon = readRawCoordinate(map, *lonKeys)
    if (directLat != null && directLon != null) {
        toNormalizedPoint(directLat, directLon, firstIsLonHint = false)?.let { return it }
    }
    for (nk in nestedKeys) {
        val sub = map[nk] as? Map<*, *> ?: continue
        val lat = readRawCoordinate(sub, "lat", "latitude", "gcj02Lat", "wgs84Lat", "y")
        val lon = readRawCoordinate(sub, "lon", "lng", "longitude", "gcj02Lon", "wgs84Lon", "x")
        if (lat != null && lon != null) {
            toNormalizedPoint(lat, lon, firstIsLonHint = false)?.let { return it }
        }
    }
    return null
}
