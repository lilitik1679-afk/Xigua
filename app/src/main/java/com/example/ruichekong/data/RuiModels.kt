package com.example.ruichekong.data

import androidx.compose.runtime.Immutable
import com.chery.sdk.CapabilitySource
import com.chery.sdk.CommandTicket
import com.chery.sdk.ControlAction
import com.chery.sdk.ControlEventType
import com.chery.sdk.PermissionNode
import com.chery.sdk.PlatformKind
import com.chery.sdk.SeatPosition as SdkSeatPosition
import com.chery.sdk.SeatThermalMode as SdkSeatThermalMode
import com.chery.sdk.TyreSnapshot
import com.chery.sdk.VehicleCapabilities
import com.chery.sdk.VehicleInfo
import com.chery.sdk.VehicleState
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import kotlin.math.roundToInt

private val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val TELEMETRY_TIME_FORMATTERS: List<DateTimeFormatter> = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
)

/**
 * 解析车况遥测上报时间（如 `2026-12-03 18:25:10`）为毫秒时间戳；演示文案或非法格式返回 null。
 */
internal fun parseVehicleTelemetryEpochMs(rawTime: String?): Long? {
    val trimmed = rawTime?.trim().orEmpty()
    if (trimmed.length < 16 || !trimmed[0].isDigit()) return null
    val normalized = trimmed.substringBefore('.').removeSuffix("Z")
    for (fmt in TELEMETRY_TIME_FORMATTERS) {
        val parsed = runCatching {
            LocalDateTime.parse(normalized, fmt).atZone(CHINA_ZONE).toInstant().toEpochMilli()
        }.getOrNull()
        if (parsed != null) return parsed
    }
    return null
}

internal data class WindowStateSummary(val openCount: Int, val ventCount: Int, val closedCount: Int) {
    val isAllClosed get() = closedCount == 4
    val isVentOnly get() = openCount == 0 && ventCount > 0
    val label get() = when {
        openCount > 0 -> "${openCount} 扇车窗未关"
        isVentOnly -> "车窗通风中"
        isAllClosed -> "车窗已关"
        else -> "车窗状态未知"
    }
}

internal fun summarizeWindowsState(windowsState: Map<String, String>): WindowStateSummary {
    val reports = listOf("fl", "fr", "rl", "rr").map { windowsState[it]?.trim()?.lowercase(Locale.ROOT) }
    return WindowStateSummary(reports.count { it == "open" }, reports.count { it == "vent" }, reports.count { it == "closed" })
}

internal data class DoorStateSummary(val openDoorsCount: Int, val trunkOpen: Boolean, val hoodOpen: Boolean) {
    val hasAnyOpen get() = openDoorsCount > 0 || trunkOpen || hoodOpen
    val label get() = when {
        trunkOpen -> "尾门未关"
        hoodOpen -> "前舱盖未关"
        openDoorsCount > 1 -> "$openDoorsCount 扇车门未关"
        openDoorsCount == 1 -> "车门未关"
        else -> "门盖已闭"
    }
}

internal fun summarizeDoorsState(doorsOpen: Map<String, Boolean>): DoorStateSummary =
    DoorStateSummary(
        openDoorsCount = listOf("fl", "fr", "rl", "rr").count { doorsOpen[it] == true },
        trunkOpen = doorsOpen["trunk"] == true,
        hoodOpen = doorsOpen["hood"] == true,
    )

/**
 * 将奇瑞 NTSP / 智云多口径胎压归一化为标准 bar：
 * - 支持显式识别服务端下发的 tyreUnit（kPa / psi / bar），如智云艾瑞泽 8 上报 tyreUnit="kPa"、lFrontTyre="251" → 2.51 bar；
 * - 未提供 tyreUnit 时自动区分 bar（0.5..5.5）、0.1 bar（10..55）与 kPa（55..550）；
 * - 无有效 bar 时回退读取 kpa / 100.0；
 * - 过滤熄火休眠 0.0、CAN 无效占位（255 满四轮或超范围值），防止误报「0.0 bar 偏低」或「251.0 bar」。
 */
internal fun effectiveTyreBar(
    tyre: TyreSnapshot?,
    allTyresAre255Sentinel: Boolean = false,
    rawTyreUnit: String? = null,
): Double? {
    if (tyre == null) return null
    val unit = rawTyreUnit?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val rawBar = tyre.bar?.takeIf { it.isFinite() }
    val fromBar = when {
        rawBar == null -> null
        unit.contains("psi") -> {
            if (rawBar in 7.0..80.0) rawBar * 0.0689476
            else if (rawBar in 0.5..5.5) rawBar
            else null
        }
        unit.contains("kpa") -> {
            when {
                rawBar in 50.0..550.0 -> {
                    if (allTyresAre255Sentinel && rawBar == 255.0 && tyre.kpa == null) null else rawBar / 100.0
                }
                rawBar in 0.5..5.5 -> rawBar
                else -> null
            }
        }
        rawBar in 0.5..5.5 -> rawBar
        rawBar in 10.0..55.0 -> rawBar / 10.0
        rawBar in 55.0..550.0 -> {
            if (allTyresAre255Sentinel && rawBar == 255.0 && tyre.kpa == null) null else rawBar / 100.0
        }
        else -> null
    }
    if (fromBar != null && fromBar in 0.5..5.5) return fromBar
    val rawKpa = tyre.kpa
    if (rawKpa != null) {
        if (allTyresAre255Sentinel && rawKpa == 255 && rawBar == null) return null
        val converted = when {
            rawKpa in 50..550 -> rawKpa / 100.0
            rawKpa in 10..55 -> rawKpa / 10.0
            else -> null
        }
        if (converted != null && converted in 0.5..5.5) return converted
    }
    return null
}

internal fun isAllTyres255Sentinel(tyres: Map<String, TyreSnapshot>): Boolean {
    if (tyres.isEmpty()) return false
    val vals = tyres.values.mapNotNull { it.bar ?: it.kpa?.toDouble() }
    return vals.isNotEmpty() && vals.all { it == 255.0 }
}

internal data class TyreSummary(val minBar: Double?, val maxBar: Double?, val alertLabel: String) {
    val hasAlert get() = alertLabel.isNotEmpty()
    val displayLabel: String
        get() {
            if (hasAlert) return alertLabel
            val lo = minBar
            val hi = maxBar
            if (lo == null || hi == null) return "—"
            val loText = String.format(Locale.ROOT, "%.1f", lo)
            val hiText = String.format(Locale.ROOT, "%.1f", hi)
            return if (loText == hiText) "$loText bar" else "$loText–$hiText"
        }
}

internal fun summarizeTyresState(tyres: Map<String, TyreSnapshot>): TyreSummary {
    val names = listOf("fl" to "左前", "fr" to "右前", "rl" to "左后", "rr" to "右后")
    val all255 = isAllTyres255Sentinel(tyres)
    val bars = mutableListOf<Double>()
    var alert = ""
    for ((key, name) in names) {
        val tyre = tyres[key] ?: continue
        val bar = effectiveTyreBar(tyre, all255)
        if (bar != null) bars += bar
        if (alert.isNotEmpty()) continue
        val code = tyre.alarm?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val flagged = code.isNotEmpty() && code !in setOf("0", "normal", "ok", "正常", "255", "65535")
        alert = when {
            bar != null && (bar < 2.0 || bar > 3.1) -> "$name ${String.format(Locale.ROOT, "%.1f", bar)}"
            flagged -> "${name}异常"
            else -> ""
        }
    }
    return TyreSummary(bars.minOrNull(), bars.maxOrNull(), alert)
}

private fun isHexOrNumericSentinel(raw: Any?): Boolean {
    if (raw == null) return false
    if (raw is Number) {
        val d = raw.toDouble()
        return d == 255.0 || d == 65535.0
    }
    val s = raw.toString().trim().lowercase(Locale.ROOT)
    return s == "0xff" || s == "0xffff" || s == "ff" || s == "ffff" || s == "255" || s == "65535"
}

private fun parseNormalizedTelemetryIntCode(raw: Any?): Int? {
    if (raw == null || raw is Boolean || isHexOrNumericSentinel(raw)) return null
    val num = when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.trim().toDoubleOrNull()
        else -> null
    } ?: return null
    if (!num.isFinite()) return null
    val asInt = num.toInt()
    return if (kotlin.math.abs(num - asInt.toDouble()) < 1e-6) asInt else null
}

/**
 * 判定二代车辆遥测是否明确上报「无电动尾门硬件」：
 * 如三厢艾瑞泽 8（M1E）在 cloudrivechery 上持续回报 `liftgateState="0xFF"`、`liftgateOperateState="0xFF"`，
 * 而配备电尾门的瑞虎 9 / 瑞虎 8 Plus 回报 `"0"` / `"2"`。
 */
internal fun isLegacyV2TailgateUnavailable(state: VehicleState?): Boolean {
    if (state == null || state.platform != PlatformKind.LEGACY_TSP_V2 || state.rawRedacted.isEmpty()) return false
    val present = listOfNotNull(
        state.rawRedacted["liftgateOperateState"],
        state.rawRedacted["liftgateState"],
    )
    return present.isNotEmpty() && present.all(::isHexOrNumericSentinel)
}

/**
 * 依据二代实车验证状态码解析天窗文案（1=关闭、2=开启、9/12=翘起，过滤 0xFF/255 哨兵）。
 */
internal fun parseLegacyV2SunroofLabel(rawRedacted: Map<String, Any?>): String? {
    val code = parseNormalizedTelemetryIntCode(rawRedacted["sunroofState"]) ?: return null
    return when (code) {
        1 -> "关闭"
        2 -> "开启"
        9, 12 -> "翘起"
        else -> if (code > 0) "开启" else null
    }
}

/**
 * 提取二代遥测左右分区设定温度（`lAreaTemp` / `rAreaTemp`，合法区间 14..35°C，排除 0xFF/255/65535 哨兵），
 * 用于在 SDK 未填充 `acTargetTempC` 时补全目标温度。
 */
internal fun parseLegacyV2AreaTempC(rawRedacted: Map<String, Any?>): Double? {
    for (key in listOf("lAreaTemp", "rAreaTemp")) {
        val raw = rawRedacted[key] ?: continue
        if (isHexOrNumericSentinel(raw)) continue
        val n = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.trim().toDoubleOrNull()
            else -> null
        } ?: continue
        if (n.isFinite() && n in 14.0..35.0) return n
    }
    return null
}

/**
 * 依据二代实车验证状态码解析空调开关（`airState`: 0=开启、1=关闭），仅作 SDK `acOn == null` 兜底。
 */
internal fun parseLegacyV2AirOn(rawRedacted: Map<String, Any?>): Boolean? =
    when (parseNormalizedTelemetryIntCode(rawRedacted["airState"])) {
        0 -> true
        1 -> false
        else -> null
    }

/**
 * 解析 JWT（支持 `NTSP` / `Bearer ` 前缀）的 `exp` 过期时间戳（毫秒），仅用于只读有效期诊断，绝不输出令牌内容。
 */
internal fun parseJwtExpiryEpochMs(token: String?): Long? {
    val cleaned = token?.trim().orEmpty()
        .removePrefix("Bearer ")
        .removePrefix("bearer ")
        .removePrefix("NTSP")
        .trim()
    val parts = cleaned.split('.')
    if (parts.size < 2 || parts[1].isBlank()) return null
    return runCatching {
        val decoded = Base64.getUrlDecoder().decode(parts[1]).toString(Charsets.UTF_8)
        val match = Regex("\"exp\"\\s*:\\s*(\\d{9,13})").find(decoded) ?: return null
        val raw = match.groupValues[1].toLongOrNull() ?: return null
        if (raw < 100_000_000_000L) raw * 1000L else raw
    }.getOrNull()
}

internal fun formatSdkTokenExpiryHint(expireMs: Long?, nowMs: Long = System.currentTimeMillis()): String? {
    if (expireMs == null || expireMs <= 0L) return null
    val remainMs = expireMs - nowMs
    if (remainMs <= 0L) return "expired"
    val totalHours = remainMs / 3_600_000L
    return if (totalHours < 48L) {
        "${totalHours.coerceAtLeast(1L)}h"
    } else {
        val days = totalHours / 24L
        val remHours = totalHours % 24L
        "${days}d${remHours}h"
    }
}

/**
 * 判断是否仍需向奇瑞 BFF 拉取 `detail-simple` / `tspVehicleInfo` 补全车系名：
 * 二代车（platform=1）在 `detail-simple` 中车系名字段常全为 null，且 UAA refresh_token 在官方 App 登录切换后易失活；
 * 若本地工程代号表已将车名精准解析为正式中文车系（如 T26MY -> 瑞虎 9、M1E -> 艾瑞泽 8、T1D -> 瑞虎 8 PLUS），直接跳过以避免无意义的 400 刷新报错。
 */
internal fun needsDetailModelEnrichment(vehicle: VehicleInfo): Boolean {
    if (vehicle.platform != PlatformKind.LEGACY_TSP_V2) return true
    val resolved = extractVehicleModelName(vehicle.vehicleName, fallback = "")
    if (resolved.isBlank() || resolved == "奇瑞汽车") return true
    val hasChinese = resolved.any { it in '\u4E00'..'\u9FFF' }
    return !hasChinese
}

/**
 * 统一清洗来自 NTSP / 智云（911/910）的车况遥测，拦截 CAN 占位哨兵值与单位异常：
 * - 胎压支持 kPa/bar 自动归一化，剔除休眠 0.0 与全 255 无效值；
 * - 车内温度剔除 -40°C / 87.5°C / 127°C / 215°C 等越界 CAN 偏移值；
 * - 油量/电量限定 0..100，若燃油续航明显大于 50km 而油量百分比为 0（智云未报占比）则置空避免误显空油箱；
 * - 百公里油耗限定 0.5..45.0 L/100km（拦截 SDK allow255=true 放过的 255.0L 哨兵值与 0.0L）；
 * - 续航、里程、油后里程与坐标微度（1e6）统一归一化。
 */
fun sanitizeVehicleState(state: VehicleState): VehicleState {
    val all255Tyres = isAllTyres255Sentinel(state.tyres)
    val rawTyreUnit = state.rawRedacted["tyreUnit"]?.toString()
    val cleanedTyres = buildMap {
        state.tyres.forEach { (key, snap) ->
            val normBar = effectiveTyreBar(snap, all255Tyres, rawTyreUnit)
            val normKpa = snap.kpa?.takeIf { !(all255Tyres && it == 255) && it in 50..550 }
                ?: normBar?.let { (it * 100.0).roundToInt() }
            val normTemp = snap.tempC?.takeIf { it.isFinite() && it in -35.0..120.0 }
            val normAlarm = snap.alarm?.trim()?.takeIf {
                it.isNotEmpty() && it.lowercase(Locale.ROOT) !in setOf("255", "65535", "ffff", "null", "none")
            }
            if (normBar != null || normKpa != null || normTemp != null || normAlarm != null) {
                put(
                    key,
                    TyreSnapshot(
                        bar = normBar,
                        kpa = normKpa,
                        tempC = normTemp,
                        alarm = normAlarm,
                    ),
                )
            }
        }
    }

    val cleanedWindows = buildMap {
        state.windowsState.forEach { (k, v) ->
            val low = v.trim().lowercase(Locale.ROOT)
            if (low in setOf("open", "vent", "closed")) put(k, low)
        }
        // 二代车窗实车验证状态码兜底（2=关闭、1=通风、3=完全开启，排除 0xFF/255 哨兵）
        if (state.rawRedacted.isNotEmpty()) {
            val windowAliases = listOf(
                "fl" to listOf("frontLeftWindowState", "flWindowState"),
                "fr" to listOf("frontRightWindowState", "frWindowState"),
                "rl" to listOf("backLeftWindowState", "blWindowState"),
                "rr" to listOf("backRightWindowState", "brWindowState"),
            )
            for ((slot, keys) in windowAliases) {
                if (containsKey(slot)) continue
                for (rawKey in keys) {
                    val code = parseNormalizedTelemetryIntCode(state.rawRedacted[rawKey]) ?: continue
                    val mapped = when (code) {
                        2 -> "closed"
                        1 -> "vent"
                        3 -> "open"
                        else -> null
                    }
                    if (mapped != null) {
                        put(slot, mapped)
                        break
                    }
                }
            }
        }
    }

    val cleanedDoorsOpen = buildMap {
        putAll(state.doorsOpen)
        if (state.rawRedacted.isNotEmpty()) {
            val doorAliases = listOf(
                "fl" to "frontLeftDoor",
                "fr" to "frontRightDoor",
                "rl" to "backLeftDoor",
                "rr" to "backRightDoor",
                "trunk" to "trunkDoor",
                "hood" to "hood",
            )
            for ((slot, rawKey) in doorAliases) {
                if (containsKey(slot)) continue
                val code = parseNormalizedTelemetryIntCode(state.rawRedacted[rawKey]) ?: continue
                if (code == 0 || code == 1) {
                    put(slot, code == 1)
                }
            }
        }
    }

    // 从原始遥测补充 SDK 未映射的座椅加热/通风别名键（如 mSeatAiry / dSeatAiryState / dSeatVentilationState / seatVentilateState 等）
    val rawCabinSupplement = if (state.rawRedacted.isNotEmpty()) {
        parseAirStatusCabinSnapshot(state.rawRedacted, fetchedAtMs = state.fetchedAtMs)
    } else {
        null
    }
    val cleanedSeatHeating = buildMap<String, Int> {
        state.seatHeating.forEach { (k, v) ->
            if (v in 0..3) put(k, v)
        }
        rawCabinSupplement?.seatHeatLevels?.forEach { (pos, lv) ->
            val key = pos.sdkPosition.stateKey
            val existing = this[key]
            if (existing == null || (existing == 0 && lv > 0)) {
                put(key, lv.coerceIn(0, 3))
            }
        }
    }
    val cleanedSeatVentilating = buildMap<String, Int> {
        state.seatVentilating.forEach { (k, v) ->
            if (v in 0..3) put(k, v)
        }
        rawCabinSupplement?.seatVentLevels?.forEach { (pos, lv) ->
            val key = pos.sdkPosition.stateKey
            val existing = this[key]
            if (existing == null || (existing == 0 && lv > 0)) {
                put(key, lv.coerceIn(0, 3))
            }
        }
    }

    fun cleanRange(v: Double?): Double? = v?.takeIf { it.isFinite() && it in 0.0..3000.0 }

    fun parseRawPositiveRange(maxValue: Double, vararg keys: String): Double? {
        for (k in keys) {
            val raw = state.rawRedacted[k] ?: continue
            val n = when (raw) {
                is Number -> raw.toDouble()
                is String -> raw.trim().toDoubleOrNull()
                else -> null
            }
            if (n != null && n.isFinite() && n > 0.0 && n <= maxValue && n != 255.0 && n != 65535.0) {
                return n
            }
        }
        return null
    }

    val rawFuelPct = state.fuelPercent?.takeIf { it in 0..100 }
    val cleanedSocPct = state.socPercent?.takeIf { it in 0..100 }
    val cleanedEvDyn = cleanRange(state.evRangeDynKm)
        ?: parseRawPositiveRange(2500.0, "electricitymileage", "electricityMileage", "pureElectricRange", "dynamicMileage")
    val cleanedEvWltc = cleanRange(state.evRangeWltcKm)
    val cleanedEvCltc = cleanRange(state.evRangeCltcKm)
    val rawTotalRange = cleanRange(state.totalRangeKm)
    val rawFuelRange = cleanRange(state.fuelRangeKm)
    val rawHhMileage = parseRawPositiveRange(3000.0, "hhMileage", "hybridMileage")
    val rawHasExplicitFuelRange = state.rawRedacted.isNotEmpty() && (
        state.rawRedacted["fuelMileage"] != null || state.rawRedacted["vcuFuelWltc"] != null
    )
    val effectiveEvForSplit = cleanedEvDyn ?: cleanedEvWltc ?: cleanedEvCltc
    // 二代插混（如风云 T9 T28PHEV）中 hhMileage = electricitymileage + mileageSurplus，此时 mileageSurplus 即纯燃油续航、hhMileage 才是综合续航
    val hhConfirmsFuelSplit = (state.platform == PlatformKind.LEGACY_TSP_V2 || state.platform == PlatformKind.ZHIYUN_V0300) &&
        !rawHasExplicitFuelRange &&
        rawHhMileage != null &&
        rawFuelRange != null &&
        rawFuelRange > 0.0 &&
        effectiveEvForSplit != null &&
        effectiveEvForSplit > 0.0 &&
        kotlin.math.abs(rawHhMileage - (rawFuelRange + effectiveEvForSplit)) <= 5.0

    val resolvedFuelRange = when {
        // 有明显余油（>=5%）但车端下发 0km 占位（如风云 T9 静置态 mileageSurplus="0"），置空避免误显 0km 燃油续航
        rawFuelRange == 0.0 && (rawFuelPct ?: 0) >= 5 -> null
        hhConfirmsFuelSplit -> rawFuelRange
        // 智云/二代插混（如风云 A8）未下发 hhMileage 且未单独下发 fuelMileage 时，mileageSurplus 实为综合续航，扣除纯电续航还原燃油续航
        (state.platform == PlatformKind.ZHIYUN_V0300 || state.platform == PlatformKind.LEGACY_TSP_V2) &&
            !rawHasExplicitFuelRange &&
            rawFuelRange != null &&
            rawTotalRange != null &&
            kotlin.math.abs(rawFuelRange - rawTotalRange) < 0.5 &&
            effectiveEvForSplit != null &&
            effectiveEvForSplit > 0.0 &&
            rawTotalRange > effectiveEvForSplit -> rawTotalRange - effectiveEvForSplit
        else -> rawFuelRange
    }
    val cleanedTotalRange = when {
        hhConfirmsFuelSplit -> rawHhMileage
        rawTotalRange == 0.0 && (
            (effectiveEvForSplit ?: 0.0) > 0.0 ||
                (resolvedFuelRange ?: 0.0) > 0.0 ||
                (rawFuelPct ?: 0) >= 5 ||
                (cleanedSocPct ?: 0) >= 5
            ) -> rawHhMileage ?: effectiveEvForSplit ?: resolvedFuelRange
        else -> rawTotalRange ?: rawHhMileage
    }
    val cleanedFuelRange = resolvedFuelRange

    val cleanedFuelPct = if (rawFuelPct == 0 && (cleanedFuelRange ?: cleanedTotalRange ?: 0.0) > 50.0) {
        null
    } else {
        rawFuelPct
    }
    val cleanedOdometer = state.odometerKm?.takeIf { it.isFinite() && it > 0.0 && it <= 2_000_000.0 }
    val rawAvgFuelFallback = parseRawPositiveRange(45.0, "avgFuel", "averageFuel")?.takeIf { it >= 0.1 }
    val cleanedAvgFuel = state.avgFuelL100km?.takeIf { it.isFinite() && it in 0.1..45.0 } ?: rawAvgFuelFallback
    val cleanedAvgElec = state.avgElecKwh100km?.takeIf { it.isFinite() && it in 1.0..80.0 }
    val cleanedAfterOil = state.afterOilKm?.takeIf { it.isFinite() && it > 0.0 && it <= 50_000.0 }
    val cleanedAfterCharge = state.afterChargeKm?.takeIf { it.isFinite() && it > 0.0 && it <= 50_000.0 }
    val cleanedCabinTemp = state.cabinTempC?.takeIf { it.isFinite() && it in -35.0..75.0 }
    val cleanedAcTargetTemp = state.acTargetTempC?.takeIf { it.isFinite() && it in 14.0..35.0 }
        ?: parseLegacyV2AreaTempC(state.rawRedacted)
    val cleanedAcOn = state.acOn
        ?: if (state.platform == PlatformKind.LEGACY_TSP_V2) parseLegacyV2AirOn(state.rawRedacted) else null
    val cleanedBatteryTemp = state.batteryTempC?.takeIf { it.isFinite() && it in -35.0..80.0 }
    // 奇瑞车况原始载荷常直接下发官方口径充电功率（chargingPower，如交流慢充 "6.4" kW），
    // SDK 默认仅按母线 totalVoltage*totalCurrent 折算 packPowerKw（含 OBC 损耗会低 0.2~0.4 kW），充电中优先采用车端直报功率对齐官方 App。
    fun parseRawChargingPowerKw(vararg keys: String): Double? {
        for (k in keys) {
            val raw = state.rawRedacted[k] ?: continue
            val n = when (raw) {
                is Number -> raw.toDouble()
                is String -> raw.trim().toDoubleOrNull()
                else -> null
            }
            if (n != null && n.isFinite() && n > 0.0 && n <= 500.0 && n != 65535.0 &&
                (n != 255.0 || state.dcGunConnected)
            ) {
                return n
            }
        }
        return null
    }
    val rawChargingPowerKw = if (state.isCharging) {
        parseRawChargingPowerKw(
            "chargingPower",
            "chargePower",
            "realTimePower",
            "dcChargingPower",
            "acChargingPower",
        )
    } else {
        null
    }
    val resolvedChargingPowerKw = if (state.isCharging) {
        rawChargingPowerKw ?: state.dcStationPowerKw
    } else {
        state.dcStationPowerKw
    }

    // 燃油车驶入地库或熄火断网时，云端常长期滞留数小时前的最后一帧行车遥测（online="0" + engineState="1" + speedCar>0）。
    // 当车机明确离线且遥测时间距服务端/拉取时间已超 15 分钟（超过远程启动自动熄火上限），将过期 engineRunning 归位为 false，
    // 既保留 engineStart 能力判定，又避免车停地库数小时后仍误报「发动机运行中」并把按钮锁死在「远程熄火」。
    val isExplicitlyOffline = state.online == false ||
        state.rawRedacted["online"]?.toString()?.trim() == "0"
    val dataEpochMs = parseVehicleTelemetryEpochMs(state.dataTime)
    val refEpochMs = parseVehicleTelemetryEpochMs(state.rawRedacted["systemDatetime"]?.toString())
        ?: state.fetchedAtMs.takeIf { it > 0L }
    val telemetryAgeMs = if (dataEpochMs != null && refEpochMs != null) {
        (refEpochMs - dataEpochMs).coerceAtLeast(0L)
    } else {
        null
    }
    val cleanedEngineRunning = if (
        state.engineRunning == true &&
        isExplicitlyOffline &&
        telemetryAgeMs != null &&
        telemetryAgeMs >= 15 * 60_000L
    ) {
        false
    } else {
        state.engineRunning
    }

    fun normalizeCoord(lat: Double?, lon: Double?): Pair<Double?, Double?> {
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) return null to null
        val nLat = if (kotlin.math.abs(lat) > 1000.0) lat / 1_000_000.0 else lat
        val nLon = if (kotlin.math.abs(lon) > 1000.0) lon / 1_000_000.0 else lon
        return if (nLat in -90.0..90.0 && nLon in -180.0..180.0 &&
            (kotlin.math.abs(nLat) > 0.01 || kotlin.math.abs(nLon) > 0.01)
        ) {
            nLat to nLon
        } else {
            null to null
        }
    }
    val (gcjLat, gcjLon) = normalizeCoord(state.gcj02Lat, state.gcj02Lon)
    val (wgsLat, wgsLon) = normalizeCoord(state.wgs84Lat, state.wgs84Lon)

    return state.copy(
        socPercent = cleanedSocPct,
        fuelPercent = cleanedFuelPct,
        odometerKm = cleanedOdometer,
        batteryTempC = cleanedBatteryTemp,
        dcStationPowerKw = resolvedChargingPowerKw,
        evRangeDynKm = cleanedEvDyn,
        evRangeWltcKm = cleanedEvWltc,
        evRangeCltcKm = cleanedEvCltc,
        fuelRangeKm = cleanedFuelRange,
        totalRangeKm = cleanedTotalRange,
        avgElecKwh100km = cleanedAvgElec,
        avgFuelL100km = cleanedAvgFuel,
        afterChargeKm = cleanedAfterCharge,
        afterOilKm = cleanedAfterOil,
        engineRunning = cleanedEngineRunning,
        doorsOpen = cleanedDoorsOpen,
        windowsState = cleanedWindows,
        acOn = cleanedAcOn,
        seatHeating = cleanedSeatHeating,
        seatVentilating = cleanedSeatVentilating,
        cabinTempC = cleanedCabinTemp,
        acTargetTempC = cleanedAcTargetTemp,
        tyres = cleanedTyres,
        gcj02Lat = gcjLat,
        gcj02Lon = gcjLon,
        wgs84Lat = wgsLat,
        wgs84Lon = wgsLon,
    )
}

/**
 * 面向大众奇瑞全系车型的动力类型分类。
 */
enum class PowertrainType(val label: String) {
    PHEV("插混"),
    BEV("纯电"),
    ICE("燃油"),
}

/**
 * 纯电续航显示口径偏好。
 */
enum class RangeStandard(val label: String) {
    Dynamic("动态"),
    Wltc("WLTC"),
    Cltc("CLTC"),
}

/**
 * 外观深浅主题模式。
 */
enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

/**
 * Material 3 Expressive 配色来源。
 */
enum class ColorPaletteMode(val label: String) {
    BrandTitanium("展厅钛灰"),
    DynamicWallpaper("壁纸动态色"),
}

/**
 * 首页与小组件官方棚拍车身漆色（全系 45 款奇瑞集团车型通用 8 色展厅漆面）。
 */
enum class CarPaintStyle(
    val label: String,
    val swatchArgb: Long,
) {
    ObsidianBlack("墨石黑", 0xFF1A1D21L),
    BasaltGrey("玄武灰", 0xFF5A6068L),
    StarSilver("星瀚银", 0xFFB8BDC5L),
    PearlWhite("珠光白", 0xFFF2F3F5L),
    AuroraGreen("极光绿", 0xFF294A40L),
    SapphireBlue("宝石蓝", 0xFF1F4278L),
    CherryRed("车厘子红", 0xFF6F202AL),
    CouturePurple("高定紫", 0xFF4B3D5DL),
}

/**
 * 奇瑞集团官方车型序列分组（用于外观选择器分页，覆盖奇瑞主站、风云、星途/星纪元、捷途/山海、QQ 六大序列）。
 */
enum class CarModelSeries(val label: String) {
    Fulwin("风云"),
    Tiggo("瑞虎"),
    Arrizo("艾瑞泽"),
    Exeed("星途"),
    Jetour("捷途"),
    Qq("QQ"),
}

/**
 * 奇瑞集团官网统一透明底棚拍车型预设（覆盖风云、瑞虎、艾瑞泽、星途/星纪元、捷途/山海、QQ 共 45 款官方车型，全系支持 8 色车身换漆）。
 */
enum class CarModelPreset(
    val id: String,
    val label: String,
    val series: CarModelSeries,
    val nativePaint: CarPaintStyle? = CarPaintStyle.ObsidianBlack,
    val supportsCustomPaint: Boolean = true,
) {
    // 风云序列（7 款）
    FulwinA9L("fulwin_a9l", "风云 A9L", CarModelSeries.Fulwin, nativePaint = CarPaintStyle.ObsidianBlack),
    FulwinA9("fulwin_a9", "风云 A9", CarModelSeries.Fulwin, nativePaint = CarPaintStyle.ObsidianBlack),
    FulwinT11("fulwin_t11", "风云 T11", CarModelSeries.Fulwin, nativePaint = CarPaintStyle.ObsidianBlack),
    FulwinT9L("fulwin_t9l", "风云 T9L", CarModelSeries.Fulwin, nativePaint = CarPaintStyle.ObsidianBlack),
    FulwinT9LongRange("fulwin_t9_longrange", "风云 T9 长续航", CarModelSeries.Fulwin, nativePaint = CarPaintStyle.ObsidianBlack),
    FulwinT9("fulwin_t9", "风云 T9", CarModelSeries.Fulwin, nativePaint = CarPaintStyle.ObsidianBlack),
    FulwinT7("fulwin_t7", "风云 T7", CarModelSeries.Fulwin, nativePaint = CarPaintStyle.ObsidianBlack),

    // 瑞虎序列（14 款）
    Tiggo9("tiggo9", "瑞虎 9", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo9X("tiggo9x", "瑞虎 9X", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo8Tiger("tiggo8_tiger", "瑞虎 8 虎款", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo8Leopard("tiggo8_leopard", "瑞虎 8 豹款", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo8Plus("tiggo8_plus", "瑞虎 8 PLUS", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo8Pro("tiggo8_pro", "瑞虎 8 PRO", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo8Zhuoyue("tiggo8_zhuoyue", "瑞虎 8 卓越版", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.BasaltGrey),
    Tiggo7L("tiggo7l", "瑞虎 7L", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo7("tiggo7", "瑞虎 7", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo7Plus("tiggo7_plus", "瑞虎 7 PLUS", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo7Gaoneng("tiggo7_gaoneng", "瑞虎 7 高能版", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.ObsidianBlack),
    Tiggo5x("tiggo5x", "瑞虎 5x 高能版", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.BasaltGrey),
    Tiggo5Yundong("tiggo5_yundong", "瑞虎 5 运动版", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.BasaltGrey),
    Tiggo5xZhuoyue("tiggo5x_zhuoyue", "瑞虎 5x 卓越版", CarModelSeries.Tiggo, nativePaint = CarPaintStyle.BasaltGrey),

    // 艾瑞泽序列（4 款）
    Arrizo8Pro("arrizo8_pro", "艾瑞泽 8 PRO", CarModelSeries.Arrizo, nativePaint = CarPaintStyle.ObsidianBlack),
    Arrizo8("arrizo8", "艾瑞泽 8", CarModelSeries.Arrizo, nativePaint = CarPaintStyle.ObsidianBlack),
    Arrizo7("arrizo7", "艾瑞泽 7", CarModelSeries.Arrizo, nativePaint = CarPaintStyle.ObsidianBlack),
    Arrizo5("arrizo5", "艾瑞泽 5", CarModelSeries.Arrizo, nativePaint = CarPaintStyle.ObsidianBlack),

    // 星途 · 星纪元序列（7 款）
    XingjiyuanES("xingjiyuan_es", "星纪元 ES", CarModelSeries.Exeed, nativePaint = CarPaintStyle.ObsidianBlack),
    XingjiyuanET("xingjiyuan_et", "星纪元 ET", CarModelSeries.Exeed, nativePaint = CarPaintStyle.ObsidianBlack),
    ExeedEt5("exeed_et5", "星途 ET5", CarModelSeries.Exeed, nativePaint = CarPaintStyle.ObsidianBlack),
    ExeedLanyueCdm("exeed_lanyue_cdm", "星途揽月 C-DM", CarModelSeries.Exeed, nativePaint = CarPaintStyle.ObsidianBlack),
    ExeedYaoguangCdm("exeed_yaoguang_cdm", "星途瑶光 C-DM", CarModelSeries.Exeed, nativePaint = CarPaintStyle.ObsidianBlack),
    ExeedYaoguang("exeed_yaoguang", "星途瑶光", CarModelSeries.Exeed, nativePaint = CarPaintStyle.ObsidianBlack),
    ExeedLingyun("exeed_lingyun", "星途凌云", CarModelSeries.Exeed, nativePaint = CarPaintStyle.ObsidianBlack),

    // 捷途 · 山海序列（9 款）
    JetourTraveler("jetour_traveler", "捷途旅行者", CarModelSeries.Jetour, nativePaint = CarPaintStyle.BasaltGrey),
    JetourTravelerCdm("jetour_traveler_cdm", "旅行者 C-DM", CarModelSeries.Jetour, nativePaint = CarPaintStyle.BasaltGrey),
    JetourShanhaiT1("jetour_shanhai_t1", "捷途山海 T1", CarModelSeries.Jetour, nativePaint = CarPaintStyle.PearlWhite),
    JetourShanhaiL7Plus("jetour_shanhai_l7_plus", "山海 L7 PLUS", CarModelSeries.Jetour, nativePaint = CarPaintStyle.SapphireBlue),
    JetourFreedom("jetour_freedom", "捷途自由者", CarModelSeries.Jetour, nativePaint = null),
    JetourX70Plus("jetour_x70_plus", "捷途 X70 PLUS", CarModelSeries.Jetour, nativePaint = CarPaintStyle.BasaltGrey),
    JetourX70L("jetour_x70l", "捷途 X70L", CarModelSeries.Jetour, nativePaint = null),
    JetourX90("jetour_x90", "全新捷途 X90", CarModelSeries.Jetour, nativePaint = CarPaintStyle.SapphireBlue),
    JetourDasheng("jetour_dasheng", "捷途大圣", CarModelSeries.Jetour, nativePaint = CarPaintStyle.ObsidianBlack),

    // QQ 新能源序列（4 款）
    Qq3("qq3", "全新 QQ3", CarModelSeries.Qq, nativePaint = CarPaintStyle.PearlWhite),
    QqXiaoMaYi("qq_xiaomayi", "QQ 小蚂蚁", CarModelSeries.Qq, nativePaint = null),
    QqDuoMi("qq_duomi", "QQ 多米", CarModelSeries.Qq, nativePaint = CarPaintStyle.PearlWhite),
    QqBingQiLin("qq_bingqilin", "QQ 冰淇淋", CarModelSeries.Qq, nativePaint = null);

    /**
     * 当前车型与目标车漆是否已有原厂直出棚拍图（命中时跳过实时换漆，零计算、零额外 IPC 负载）。
     * 风云 A9L 保留全部 6 张官网原厂分色图；其余车型在选中原厂底色时直出原图。
     */
    fun usesNativeDrawable(paint: CarPaintStyle): Boolean = when (this) {
        FulwinA9L -> paint != CarPaintStyle.PearlWhite && paint != CarPaintStyle.SapphireBlue
        else -> nativePaint == paint
    }

    companion object {
        fun fromStored(raw: String?): CarModelPreset? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.id == raw || it.name == raw }
        }
    }
}

/**
 * 座舱座椅位置定义（完整对齐 Chery SDK 1.1.0 的 7 座位枚举，含前排/二排/三排）。
 */
enum class SeatPosition(
    val id: String,
    val label: String,
    val sdkPosition: SdkSeatPosition,
) {
    Driver("fl", "主驾", SdkSeatPosition.DRIVER),
    Passenger("fr", "副驾", SdkSeatPosition.PASSENGER),
    RearLeft("rl", "左后", SdkSeatPosition.REAR_LEFT),
    RearCenter("rm", "后中", SdkSeatPosition.REAR_CENTER),
    RearRight("rr", "右后", SdkSeatPosition.REAR_RIGHT),
    ThirdLeft("3l", "三排左", SdkSeatPosition.THIRD_LEFT),
    ThirdRight("3r", "三排右", SdkSeatPosition.THIRD_RIGHT);

    companion object {
        val PrimaryFour: List<SeatPosition> = listOf(Driver, Passenger, RearLeft, RearRight)
        val ExtraSeats: List<SeatPosition> = listOf(RearCenter, ThirdLeft, ThirdRight)
        fun fromStateKey(key: String): SeatPosition? = entries.firstOrNull { it.sdkPosition.stateKey == key }
    }
}

/**
 * 座椅热舒适模式（加热 / 通风 / 关闭）。
 */
enum class SeatThermalMode(val label: String) {
    Off("关闭"),
    Heat("加热"),
    Vent("通风");

    fun toSdkModeOrNull(): SdkSeatThermalMode? = when (this) {
        Heat -> SdkSeatThermalMode.HEATING
        Vent -> SdkSeatThermalMode.VENTILATION
        Off -> null
    }
}

/**
 * 单车座椅硬件规格覆写（默认自动识别；遇特殊车型 CAN 对未配备后排也报 0 时可一键锁定）。
 */
enum class SeatLayoutOverride(val label: String) {
    Auto("自动识别"),
    FrontOnly("仅前排"),
    FourSeats("前后四座"),
    SixSeats("六座三排"),
}

@Immutable
data class SeatThermalState(
    val mode: SeatThermalMode = SeatThermalMode.Off,
    val level: Int = 0, // 0..3
) {
    val isActive: Boolean get() = mode != SeatThermalMode.Off && level > 0
}

@Immutable
data class SeatCapability(
    val heat: Boolean = false,
    val vent: Boolean = false,
) {
    val any: Boolean get() = heat || vent
}

/**
 * 当前车辆真实的座舱硬件配置能力（由实时车况字段 + 奇瑞权限树双重判定，绝不展示本车未配备的虚设按键）。
 */
@Immutable
data class CabinCapabilities(
    val seats: Map<SeatPosition, SeatCapability> = emptyMap(),
    val steeringHeat: Boolean = false,
    val frontDefrost: Boolean = true,
    val rearDefrost: Boolean = true,
    val airPurify: Boolean = false,
    val quickCool: Boolean = true,
    val quickHeat: Boolean = true,
    val supportsCustomClimateTemp: Boolean = true,
    val knownFromVehicle: Boolean = false,
    val sourceLabel: String = "自动识别",
) {
    fun seat(position: SeatPosition): SeatCapability = seats[position] ?: SeatCapability()
    val hasAnySeatThermal: Boolean get() = seats.values.any { it.any }
    val hasFrontSeatThermal: Boolean get() = seat(SeatPosition.Driver).any || seat(SeatPosition.Passenger).any
    val hasRearSeatThermal: Boolean get() = seat(SeatPosition.RearLeft).any || seat(SeatPosition.RearRight).any
    val hasThirdRowSeatThermal: Boolean get() = seat(SeatPosition.ThirdLeft).any || seat(SeatPosition.ThirdRight).any
    val extraEquippedSeats: List<SeatPosition>
        get() = SeatPosition.ExtraSeats.filter { seat(it).any }
    val equippedHeatSdkSeats: Set<SdkSeatPosition>
        get() = seats.filterValues { it.heat }.keys.mapTo(linkedSetOf()) { it.sdkPosition }
    val equippedVentSdkSeats: Set<SdkSeatPosition>
        get() = seats.filterValues { it.vent }.keys.mapTo(linkedSetOf()) { it.sdkPosition }

    fun prefersSixSeatCanvas(
        modelPreset: CarModelPreset,
        seatOverride: SeatLayoutOverride,
    ): Boolean = when (seatOverride) {
        SeatLayoutOverride.SixSeats -> true
        SeatLayoutOverride.FrontOnly, SeatLayoutOverride.FourSeats -> false
        SeatLayoutOverride.Auto -> hasThirdRowSeatThermal || modelPreset == CarModelPreset.FulwinT11
    }
}

@Immutable
data class CabinComfortState(
    val seats: Map<SeatPosition, SeatThermalState> = emptyMap(),
    val steeringHeatOn: Boolean = false,
    val rearDefrostOn: Boolean = false,
    val airPurifyOn: Boolean = false,
) {
    fun seat(position: SeatPosition): SeatThermalState = seats[position] ?: SeatThermalState()
    val hasAnySeatActive: Boolean get() = seats.values.any { it.isActive }
    val activeCount: Int
        get() = seats.values.count { it.isActive } +
            (if (steeringHeatOn) 1 else 0) +
            (if (rearDefrostOn) 1 else 0) +
            (if (airPurifyOn) 1 else 0)
    val hasAnyActive: Boolean get() = hasAnySeatActive || steeringHeatOn || rearDefrostOn || airPurifyOn
}

/**
 * 三层判定当前车辆的真实座舱硬件配置（兼顾「走 airControl 合并通道的实车」与「仅前排车型」）：
 * 1. 权限树已下发且包含明确座椅节点 → 以权限树为首要权威，避免 rtData 默认 "0" 误显未配备后排；
 * 2. 权限树为空或不含独立座椅节点（如风云 A9L 走 airControl 合并路由）→ 回退读取 rtData 有效键
 *    （VehicleStateParser 已自动剔除 null/255/65535/FFFF 等未配备占位值）；
 * 3. 若用户为当前车辆设置了单车覆写（仅前排 / 前后四座），按用户设定精准裁切或补齐。
 */
/**
 * 座椅单通道禁用键（如 `"rl:heat"` / `"fr:vent"`），用于记录云端返回无权限的未配备座椅通道并自动隐藏。
 */
const val STEERING_HEAT_DENIED_KEY = "steering:heat"

private val OFFICIAL_SEAT_HEAT_CODE_MAP: Map<String, SeatPosition> = mapOf(
    "20609" to SeatPosition.Driver,
    "21301" to SeatPosition.Driver,
    "00800" to SeatPosition.Driver,
    "00821" to SeatPosition.Driver,
    "101009" to SeatPosition.Driver,
    "20610" to SeatPosition.Passenger,
    "21302" to SeatPosition.Passenger,
    "00801" to SeatPosition.Passenger,
    "00822" to SeatPosition.Passenger,
    "101010" to SeatPosition.Passenger,
    "21305" to SeatPosition.RearLeft,
    "00823" to SeatPosition.RearLeft,
    "21309" to SeatPosition.RearCenter,
    "00824" to SeatPosition.RearCenter,
    "21306" to SeatPosition.RearRight,
    "00825" to SeatPosition.RearRight,
    "21312" to SeatPosition.ThirdRight,
    "21314" to SeatPosition.ThirdLeft,
)

private val OFFICIAL_SEAT_VENT_CODE_MAP: Map<String, SeatPosition> = mapOf(
    "20611" to SeatPosition.Driver,
    "21303" to SeatPosition.Driver,
    "00805" to SeatPosition.Driver,
    "00826" to SeatPosition.Driver,
    "101011" to SeatPosition.Driver,
    "20612" to SeatPosition.Passenger,
    "21304" to SeatPosition.Passenger,
    "00806" to SeatPosition.Passenger,
    "00827" to SeatPosition.Passenger,
    "101012" to SeatPosition.Passenger,
    "21307" to SeatPosition.RearLeft,
    "00828" to SeatPosition.RearLeft,
    "21310" to SeatPosition.RearCenter,
    "00829" to SeatPosition.RearCenter,
    "21308" to SeatPosition.RearRight,
    "00830" to SeatPosition.RearRight,
    "21311" to SeatPosition.ThirdRight,
    "21313" to SeatPosition.ThirdLeft,
)

private val OFFICIAL_STEERING_HEAT_CODES: Set<String> = setOf("20081", "00718")

fun seatChannelKey(position: SeatPosition, mode: SeatThermalMode): String =
    "${position.id}:${if (mode == SeatThermalMode.Vent) "vent" else "heat"}"

fun resolveCabinCapabilities(
    state: VehicleState?,
    permissions: List<PermissionNode>,
    isDemoMode: Boolean,
    seatOverride: SeatLayoutOverride = SeatLayoutOverride.Auto,
    vehiclePlatform: PlatformKind? = state?.platform,
    airHints: AirStatusCabinHints? = null,
    deniedSeatChannels: Set<String> = emptySet(),
    sdkCapabilities: VehicleCapabilities? = null,
): CabinCapabilities {
    val heatFlags = mutableMapOf<SeatPosition, Boolean>()
    val ventFlags = mutableMapOf<SeatPosition, Boolean>()

    // 1. 解析奇瑞云端权限树（完整对齐 SDK v1.5.0 VehicleCapabilities + 官方数字权限 ID 与英文/中文权限码，严格尊重 node.enabled）
    //    官方 LdkPermissionType 座椅与方向盘映射：
    //    - 主驾加热: 20609(ctlAirDSeatHeating), 21301(ctlDSeatHeating), 00800, 00821, 101009
    //    - 副驾加热: 20610(ctlAirFSeatHeating), 21302(ctlFSeatHeating), 00801, 00822, 101010
    //    - 主驾通风: 20611(ctlAirDSeatVentilate), 21303(ctlDSeatVentilate), 00805, 00826, 101011
    //    - 副驾通风: 20612(ctlAirFSeatVentilate), 21304(ctlFSeatVentilate), 00806, 00827, 101012
    //    - 二排左/右/中加热: 21305/00823, 21306/00825, 21309/00824
    //    - 二排左/右/中通风: 21307/00828, 21308/00830, 21310/00829
    //    - 三排右/左通风与加热: 21311(右通风), 21312(右加热), 21313(左通风), 21314(左加热)
    //    - 方向盘加热: 20081(ctlSteeringWheelHeatingOn), 00718
    val enabledPermissions = permissions.filter { it.enabled }
    val disabledPermissions = permissions.filter { !it.enabled }
    val tokens = enabledPermissions.map { "${it.code} ${it.text}".lowercase(Locale.ROOT) }
    val permsHaveExplicitCtlNodes = permissions.any { node ->
        val rawCode = node.code.trim()
        if (rawCode.startsWith("V_C_", ignoreCase = true)) return@any false
        val c = rawCode.lowercase(Locale.ROOT)
        c.startsWith("ctl") && c.length >= 6
    }
    var permMentionsSpecificSeat = false
    var permGenericHeat = false
    var permGenericVent = false

    fun markSeat(pos: SeatPosition, heat: Boolean, vent: Boolean) {
        if (heat) {
            heatFlags[pos] = true
            permMentionsSpecificSeat = true
        }
        if (vent) {
            ventFlags[pos] = true
            permMentionsSpecificSeat = true
        }
    }

    val numericHeatDenied = linkedSetOf<SeatPosition>()
    val numericVentDenied = linkedSetOf<SeatPosition>()
    for (node in disabledPermissions) {
        val rawCode = node.code.trim()
        val rawId = node.id.trim()
        if (rawCode.startsWith("V_C_", ignoreCase = true)) continue
        for (key in listOf(rawId, rawCode)) {
            if (key.isEmpty()) continue
            OFFICIAL_SEAT_HEAT_CODE_MAP[key]?.let { numericHeatDenied += it }
            OFFICIAL_SEAT_VENT_CODE_MAP[key]?.let { numericVentDenied += it }
        }
    }

    // 1A. 先按官方数字权限 ID / cmdCode 精确匹配（零误伤，区分每张座椅的加热与通风）
    for (node in enabledPermissions) {
        val rawCode = node.code.trim()
        val rawId = node.id.trim()
        if (rawCode.startsWith("V_C_", ignoreCase = true)) continue
        for (key in listOf(rawId, rawCode)) {
            if (key.isEmpty()) continue
            OFFICIAL_SEAT_HEAT_CODE_MAP[key]?.let { pos ->
                if (pos !in numericHeatDenied) markSeat(pos, heat = true, vent = false)
            }
            OFFICIAL_SEAT_VENT_CODE_MAP[key]?.let { pos ->
                if (pos !in numericVentDenied) markSeat(pos, heat = false, vent = true)
            }
        }
    }

    // 1B. 再按英文 code / 中文 text 匹配（兼容文字权限树与智云菜单）
    for (tok in tokens) {
        val isNonSeatSystem = tok.contains("车窗") || tok.contains("天窗") ||
            tok.contains("window") || tok.contains("skylight") || tok.contains("sunroof") ||
            tok.contains("电池") || tok.contains("battery") ||
            tok.contains("方向盘") || tok.contains("steering") ||
            tok.contains("前挡") || tok.contains("后挡") || tok.contains("风挡") ||
            tok.contains("windshield") || tok.contains("defrost") ||
            tok.contains("后视镜") || tok.contains("mirror")
        if (isNonSeatSystem) continue

        val isHeat = tok.contains("加热") || tok.contains("heat")
        val isVent = tok.contains("通风") || tok.contains("airy") || tok.contains("vent") ||
            tok.contains("cushionair") || tok.contains("backrestcushion")
        val isSeatRelated = tok.contains("座椅") || tok.contains("seat") ||
            tok.contains("cushionair") || tok.contains("backrestcushion") ||
            tok.contains("主驾") || tok.contains("副驾") ||
            tok.contains("前排") || tok.contains("二排") || tok.contains("后排") || tok.contains("三排") ||
            tok.contains("左后") || tok.contains("右后")

        if (!isSeatRelated || (!isHeat && !isVent)) continue

        var matchedSpecific = false
        val isRearMidCode = tok.contains("bmseat") || tok.contains("rmseat") ||
            (tok.contains("mseat") && tok.contains("2"))
        if (tok.contains("主驾") || tok.contains("驾驶") || tok.contains("前左") || tok.contains("左前") ||
            (!isRearMidCode && tok.contains("mseat")) || tok.contains("dseat") ||
            tok.contains("flseat") || tok.contains("driver") || tok.contains("mainseat")
        ) {
            markSeat(SeatPosition.Driver, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("副驾") || tok.contains("前右") || tok.contains("右前") ||
            tok.contains("fseat") || tok.contains("pseat") || tok.contains("frseat") ||
            tok.contains("passenger") || tok.contains("copilot")
        ) {
            markSeat(SeatPosition.Passenger, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("前排") || tok.contains("一排") || tok.contains("frontseat") || tok.contains("front_seat")) {
            markSeat(SeatPosition.Driver, isHeat, isVent)
            markSeat(SeatPosition.Passenger, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("左后") || tok.contains("后左") || tok.contains("二排左") || tok.contains("后排左") ||
            tok.contains("blseat") || tok.contains("rlseat") || tok.contains("rear_left") || tok.contains("rearleft") ||
            (tok.contains("lseat") && tok.contains("2"))
        ) {
            markSeat(SeatPosition.RearLeft, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("后中") || tok.contains("二排中") || tok.contains("后排中") ||
            isRearMidCode || tok.contains("rear_mid") || tok.contains("rear_center")
        ) {
            markSeat(SeatPosition.RearCenter, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("右后") || tok.contains("后右") || tok.contains("二排右") || tok.contains("后排右") ||
            tok.contains("brseat") || tok.contains("rrseat") || tok.contains("rear_right") || tok.contains("rearright") ||
            (tok.contains("rseat") && tok.contains("2"))
        ) {
            markSeat(SeatPosition.RearRight, isHeat, isVent)
            matchedSpecific = true
        }
        if ((tok.contains("后排") || tok.contains("二排") || tok.contains("rearseat") || tok.contains("rear_seat")) &&
            !tok.contains("左") && !tok.contains("右") && !tok.contains("中")
        ) {
            markSeat(SeatPosition.RearLeft, isHeat, isVent)
            markSeat(SeatPosition.RearRight, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("三排左") || tok.contains("thrleft") || tok.contains("thirdlseat") ||
            tok.contains("third_left") || (tok.contains("lseat") && tok.contains("3"))
        ) {
            markSeat(SeatPosition.ThirdLeft, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("三排右") || tok.contains("thrright") || tok.contains("thirdrseat") ||
            tok.contains("third_right") || (tok.contains("rseat") && tok.contains("3"))
        ) {
            markSeat(SeatPosition.ThirdRight, isHeat, isVent)
            matchedSpecific = true
        }
        if (tok.contains("三排") && !tok.contains("左") && !tok.contains("右")) {
            markSeat(SeatPosition.ThirdLeft, isHeat, isVent)
            markSeat(SeatPosition.ThirdRight, isHeat, isVent)
            matchedSpecific = true
        }
        if (!matchedSpecific) {
            if (isHeat) permGenericHeat = true
            if (isVent) permGenericVent = true
        }
    }

    val hasPermissionsTree = permissions.isNotEmpty()
    val permsDeclareSeats = permMentionsSpecificSeat || permGenericHeat || permGenericVent
    val sdkAuthoritativeTree = !isDemoMode &&
        sdkCapabilities != null &&
        sdkCapabilities.source == CapabilitySource.PERMISSION_TREE
    var seatSourceLabel = if (isDemoMode) "演示配置" else "自动识别"

    fun isLiveActive(pos: SeatPosition, mode: SeatThermalMode): Boolean {
        val key = pos.sdkPosition.stateKey
        val fromState = if (mode == SeatThermalMode.Heat) {
            (state?.seatHeating?.get(key) ?: 0) > 0
        } else {
            (state?.seatVentilating?.get(key) ?: 0) > 0
        }
        val fromAir = if (mode == SeatThermalMode.Heat) {
            (airHints?.seatHeatLevels?.get(pos) ?: 0) > 0
        } else {
            (airHints?.seatVentLevels?.get(pos) ?: 0) > 0
        }
        return fromState || fromAir
    }

    val isLegacyV2 = !isDemoMode && (state?.platform ?: vehiclePlatform) == PlatformKind.LEGACY_TSP_V2

    if (sdkAuthoritativeTree) {
        val sdkCaps = checkNotNull(sdkCapabilities)
        // 层级 1（SDK v1.6.0 权威权限树）：优先以 sdkCapabilities.supports(具体动作) 为准，兼顾数字 ID 拒绝态与实车运行态
        val useSupports = sdkCaps.remoteControl
        SeatPosition.entries.forEach { pos ->
            val sdkHeatOk = if (useSupports) {
                sdkCaps.supports(
                    ControlAction.SeatThermal(pos.sdkPosition, SdkSeatThermalMode.HEATING, level = 1),
                )
            } else {
                sdkCaps.seats.supportsHeating(pos.sdkPosition)
            }
            val sdkVentOk = if (useSupports) {
                sdkCaps.supports(
                    ControlAction.SeatThermal(pos.sdkPosition, SdkSeatThermalMode.VENTILATION, level = 1),
                )
            } else {
                sdkCaps.seats.supportsVentilation(pos.sdkPosition)
            }
            if (sdkHeatOk && pos !in numericHeatDenied) {
                heatFlags[pos] = true
            } else if (pos !in numericHeatDenied && isLegacyV2 && pos != SeatPosition.Driver) {
                heatFlags.remove(pos)
            }
            if (sdkVentOk && pos !in numericVentDenied) {
                ventFlags[pos] = true
            } else if (pos !in numericVentDenied && isLegacyV2 && pos != SeatPosition.Driver) {
                ventFlags.remove(pos)
            }
            if (!isLegacyV2 || pos == SeatPosition.Driver) {
                if (isLiveActive(pos, SeatThermalMode.Heat)) heatFlags[pos] = true
                if (isLiveActive(pos, SeatThermalMode.Vent)) ventFlags[pos] = true
            }
        }
        seatSourceLabel = if (heatFlags.values.any { it } || ventFlags.values.any { it }) {
            "实车权限树"
        } else {
            "实车权限树（无座椅权限）"
        }
    } else if (hasPermissionsTree && permsDeclareSeats) {
        // 层级 1：权限树明确声明了座椅权限 -> 严格以权限树为准，绝不被 rtData/airStatus 的默认 0 越权误导
        seatSourceLabel = "实车权限树"
        if (!permMentionsSpecificSeat) {
            if (permGenericHeat) {
                heatFlags[SeatPosition.Driver] = true
                heatFlags[SeatPosition.Passenger] = true
            }
            if (permGenericVent) {
                ventFlags[SeatPosition.Driver] = true
                ventFlags[SeatPosition.Passenger] = true
            }
        }
        SeatPosition.entries.forEach { pos ->
            if (isLiveActive(pos, SeatThermalMode.Heat)) heatFlags[pos] = true
            if (isLiveActive(pos, SeatThermalMode.Vent)) ventFlags[pos] = true
        }
    } else if (hasPermissionsTree && permsHaveExplicitCtlNodes && !isDemoMode) {
        // 层级 1B：云端已返回完整 ctl* 远控权限树且不含任何座椅节点 -> 明确无座椅加热/通风权限，仅展示实车正在运行的项
        seatSourceLabel = "实车权限树（无座椅权限）"
        SeatPosition.entries.forEach { pos ->
            if (isLiveActive(pos, SeatThermalMode.Heat)) heatFlags[pos] = true
            if (isLiveActive(pos, SeatThermalMode.Vent)) ventFlags[pos] = true
        }
    } else {
        // 层级 2：权限树为空或仅含只读 V_C_* 车况节点（如风云 A9L 39 节点），结合 rtData 与 /asd/v1/vehicle/air 识别，
        // 并主动过滤奇瑞平台 5 座全 0 模板占位字段（mSeatHeatingState2 / lSeatHeatingState2 / rSeatHeatingState2 全报 0）
        val frontPositions = setOf(SeatPosition.Driver, SeatPosition.Passenger)
        val rearStateKeys = listOf("rear_left", "rear_mid", "rear_center", "rear_right")
        val heatHasRearCenter = state != null &&
            (state.seatHeating.containsKey("rear_mid") || state.seatHeating.containsKey("rear_center"))
        val ventHasRearCenter = state != null &&
            (state.seatVentilating.containsKey("rear_mid") || state.seatVentilating.containsKey("rear_center"))
        val heatTemplateFlood = !isDemoMode && heatHasRearCenter &&
            rearStateKeys.all { (state.seatHeating[it] ?: 0) <= 0 }
        val ventTemplateFlood = !isDemoMode && ventHasRearCenter &&
            rearStateKeys.all { (state.seatVentilating[it] ?: 0) <= 0 }

        val airHeatValid = airHints?.seatHeatPresent
            ?.filter { it != SeatPosition.RearCenter || isLiveActive(it, SeatThermalMode.Heat) }
            ?.toSet()
            .orEmpty()
        // 二/三排座椅通风：实车 ECU 遥测常对未配备后排固定回填 0（哪怕无 rear_center 字段）；
        // 在无明确权限树声明的兜底层，绝不凭 0 值推测后排通风，仅当实车通风运行中（>0）才保留。
        val airVentValid = airHints?.seatVentPresent
            ?.filter { pos ->
                if (isDemoMode || pos in frontPositions) true
                else isLiveActive(pos, SeatThermalMode.Vent)
            }
            ?.toSet()
            .orEmpty()

        val stateHeatPositions = if (state != null) {
            SeatPosition.entries.filter { pos ->
                val key = pos.sdkPosition.stateKey
                if (!state.seatHeating.containsKey(key)) return@filter false
                val live = (state.seatHeating[key] ?: 0) > 0
                if (live) return@filter true
                // 二代车在无座椅权限树时，dSeatHeatingState="0" 仅为被动 CAN 遥测占位，且 seatHeating 网关常返 HTTP 404；
                // 绝不凭被动 0 误显必报错的座椅控制按钮（显式权限树或实车运行态 >0 与手动校准不受影响）。
                if (isLegacyV2) return@filter false
                if (!isDemoMode && pos == SeatPosition.RearCenter) return@filter false
                if (heatTemplateFlood && pos !in frontPositions) return@filter false
                true
            }.toSet()
        } else emptySet()

        val stateVentPositions = if (state != null) {
            SeatPosition.entries.filter { pos ->
                val key = pos.sdkPosition.stateKey
                if (!state.seatVentilating.containsKey(key)) return@filter false
                val live = (state.seatVentilating[key] ?: 0) > 0
                if (live) return@filter true
                if (isLegacyV2) return@filter false
                if (!isDemoMode && pos !in frontPositions) return@filter false
                if (ventTemplateFlood && pos !in frontPositions) return@filter false
                true
            }.toSet()
        } else emptySet()

        // 若 /asd/v1/vehicle/air 提供了更精简的非空集合，优先采信空调状态，避免把未配备后排带入
        val useAirHeat = airHeatValid.isNotEmpty() && (stateHeatPositions.isEmpty() || airHeatValid.size < stateHeatPositions.size)
        val useAirVent = airVentValid.isNotEmpty() && (stateVentPositions.isEmpty() || airVentValid.size < stateVentPositions.size)

        val finalHeatSet = if (useAirHeat) airHeatValid else stateHeatPositions
        val finalVentSet = if (useAirVent) airVentValid else stateVentPositions
        finalHeatSet.forEach { heatFlags[it] = true }
        finalVentSet.forEach { ventFlags[it] = true }
        SeatPosition.entries.forEach { pos ->
            if (isLiveActive(pos, SeatThermalMode.Heat)) heatFlags[pos] = true
            if (isLiveActive(pos, SeatThermalMode.Vent)) ventFlags[pos] = true
        }

        if (!isDemoMode) {
            val filteredTemplate = (heatTemplateFlood || ventTemplateFlood) && !useAirHeat && !useAirVent
            seatSourceLabel = when {
                useAirHeat || useAirVent -> "空调状态校验"
                filteredTemplate -> "前排遥测（已滤除模板占位）"
                finalHeatSet.isNotEmpty() || finalVentSet.isNotEmpty() -> "实车车况遥测"
                isLegacyV2 -> "二代未开放座椅远控"
                else -> "未检出座椅权限"
            }
        }
    }

    // 层级 2.5：过滤本车已被云端明确拒权（A00084 / 无权限 / 不支持）的座椅通道（运行中 >0 或手动校准除外）
    if (seatOverride == SeatLayoutOverride.Auto && deniedSeatChannels.isNotEmpty()) {
        SeatPosition.entries.forEach { pos ->
            if (seatChannelKey(pos, SeatThermalMode.Heat) in deniedSeatChannels && !isLiveActive(pos, SeatThermalMode.Heat)) {
                heatFlags.remove(pos)
            }
            if (seatChannelKey(pos, SeatThermalMode.Vent) in deniedSeatChannels && !isLiveActive(pos, SeatThermalMode.Vent)) {
                ventFlags.remove(pos)
            }
        }
    }

    // 层级 3：应用单车座椅规格手动覆写（仅前排 / 前后四座 / 六座三排）；
    // 二代（platform=1）座椅协议无独立座位选择字段，严格只保留主驾，绝不提供未映射的副驾/后排入口。
    val rawSeatCaps = buildMap {
        when (seatOverride) {
            SeatLayoutOverride.Auto -> {
                SeatPosition.entries.forEach { pos ->
                    val cap = SeatCapability(
                        heat = heatFlags[pos] == true,
                        vent = ventFlags[pos] == true,
                    )
                    if (cap.any) put(pos, cap)
                }
            }
            SeatLayoutOverride.FrontOnly -> {
                seatSourceLabel = "手动校准 · 仅前排"
                val frontPair = listOf(SeatPosition.Driver, SeatPosition.Passenger)
                val anyFrontDetected = frontPair.any { heatFlags[it] == true || ventFlags[it] == true }
                frontPair.forEach { pos ->
                    val cap = if (anyFrontDetected) {
                        SeatCapability(
                            heat = heatFlags[pos] == true,
                            vent = ventFlags[pos] == true,
                        )
                    } else {
                        SeatCapability(heat = true, vent = true)
                    }
                    if (cap.any) put(pos, cap)
                }
            }
            SeatLayoutOverride.FourSeats -> {
                seatSourceLabel = "手动校准 · 前后四座"
                val anyHeat = heatFlags.values.any { it }
                val anyVent = ventFlags.values.any { it }
                val fallbackHeat = if (anyHeat || anyVent) anyHeat else true
                val fallbackVent = if (anyHeat || anyVent) anyVent else true
                SeatPosition.PrimaryFour.forEach { pos ->
                    val h = heatFlags[pos] == true || fallbackHeat
                    val v = ventFlags[pos] == true || fallbackVent
                    put(pos, SeatCapability(heat = h, vent = v))
                }
            }
            SeatLayoutOverride.SixSeats -> {
                seatSourceLabel = "手动校准 · 六座三排"
                val anyHeat = heatFlags.values.any { it }
                val anyVent = ventFlags.values.any { it }
                val fallbackHeat = if (anyHeat || anyVent) anyHeat else true
                val fallbackVent = if (anyHeat || anyVent) anyVent else true
                val sixSeats = listOf(
                    SeatPosition.Driver,
                    SeatPosition.Passenger,
                    SeatPosition.RearLeft,
                    SeatPosition.RearRight,
                    SeatPosition.ThirdLeft,
                    SeatPosition.ThirdRight,
                )
                sixSeats.forEach { pos ->
                    val h = heatFlags[pos] == true || fallbackHeat
                    val v = ventFlags[pos] == true || (fallbackVent && pos != SeatPosition.ThirdLeft && pos != SeatPosition.ThirdRight)
                    put(pos, SeatCapability(heat = h, vent = v))
                }
            }
        }
    }
    val seatCaps = if (isLegacyV2) {
        rawSeatCaps.filterKeys { it == SeatPosition.Driver }
    } else {
        rawSeatCaps
    }

    val knownFromVehicle = isDemoMode || state != null || hasPermissionsTree || airHints != null

    val steeringPerm = tokens.any {
        it.contains("方向盘") || it.contains("steering") || it.contains("steerwheel") || it.contains("swheat")
    } || enabledPermissions.any { node ->
        val c = node.code.trim()
        val id = node.id.trim()
        !c.startsWith("V_C_", ignoreCase = true) && (c in OFFICIAL_STEERING_HEAT_CODES || id in OFFICIAL_STEERING_HEAT_CODES)
    }
    val frontDefrostPerm = tokens.any {
        it.contains("前除霜") || it.contains("前挡") || it.contains("前风挡") ||
            it.contains("frontwindshield") || it.contains("front_windshield") || it.contains("fwin")
    }
    val rearDefrostPerm = tokens.any {
        it.contains("后除霜") || it.contains("后挡") || it.contains("后风挡") ||
            it.contains("reardefrost") || it.contains("rear_defrost") || it.contains("rearwindow") || it.contains("rwin")
    }
    val airPurifyPerm = tokens.any {
        it.contains("净化") || it.contains("负离子") || it.contains("purif") || it.contains("pm2") || it.contains("ion")
    }
    val quickCoolPerm = tokens.any {
        it.contains("极冷") || it.contains("极速降温") || it.contains("急速降温") || it.contains("cooling") || it.contains("quick_cool")
    }
    val quickHeatPerm = tokens.any {
        it.contains("极热") || it.contains("极速升温") || it.contains("急速升温") || it.contains("heating") || it.contains("quick_heat")
    }

    // 方向盘加热：权限树仅含只读 V_C_* 节点（如风云 A9L 39 节点）或为空时，保留实车已上报的 steeringHeatOn；
    // 若 SDK v1.6.0 已判定权威权限树、或权限树已明确展开舒适控车节点且未包含方向盘、或单车运行期被 A00084/A08980 拒权，则自动隐藏。
    val permsDeclareExplicitComfort = sdkAuthoritativeTree || permsHaveExplicitCtlNodes || permsDeclareSeats || frontDefrostPerm || rearDefrostPerm
    val sdkSupportsAction: (ControlAction) -> Boolean? = { action ->
        if (!isDemoMode && sdkCapabilities != null && sdkCapabilities.remoteControl) {
            sdkCapabilities.supports(action)
        } else {
            null
        }
    }
    val steeringDenied = seatOverride == SeatLayoutOverride.Auto &&
        STEERING_HEAT_DENIED_KEY in deniedSeatChannels &&
        state?.steeringHeatOn != true
    val steeringHeat = !steeringDenied && (
        steeringPerm ||
            (sdkAuthoritativeTree && (sdkSupportsAction(ControlAction.SteeringWheelHeat(turnOn = true)) ?: sdkCapabilities.steeringWheelHeat)) ||
            state?.steeringHeatOn == true ||
            airHints?.steeringHeatPresent == true ||
            (!permsDeclareExplicitComfort && state?.steeringHeatOn != null)
        )
    val frontDefrost = !isLegacyV2 && (
        if (sdkAuthoritativeTree) {
            val caps = checkNotNull(sdkCapabilities)
            (sdkSupportsAction(ControlAction.FrontWindshield(turnOn = true)) ?: (caps.frontDefrost || caps.frontWindshieldHeat)) ||
                frontDefrostPerm || airHints?.frontDefrostPresent == true
        } else {
            frontDefrostPerm || state?.frontDefrostOn != null || airHints?.frontDefrostPresent == true || !permsHaveExplicitCtlNodes
        }
        )
    val rearDefrost = !isLegacyV2 && (
        if (sdkAuthoritativeTree) {
            val caps = checkNotNull(sdkCapabilities)
            (sdkSupportsAction(ControlAction.RearWindowDefrost(turnOn = true)) ?: caps.rearDefrost) ||
                rearDefrostPerm || airHints?.rearDefrostPresent == true
        } else {
            rearDefrostPerm || state?.rearDefrostOn != null || airHints?.rearDefrostPresent == true || !permsHaveExplicitCtlNodes
        }
        )
    val airPurify = !isLegacyV2 && (
        (sdkAuthoritativeTree && checkNotNull(sdkCapabilities).airPurify) ||
            airPurifyPerm ||
            airHints?.airPurifyPresent == true ||
            isDemoMode
        )
    val quickCool = !isLegacyV2 && (
        isDemoMode ||
            (if (sdkAuthoritativeTree) {
                sdkSupportsAction(ControlAction.QuickCool(turnOn = true)) ?: checkNotNull(sdkCapabilities).quickCool
            } else {
                quickCoolPerm || !permsHaveExplicitCtlNodes
            })
        )
    val quickHeat = isDemoMode || (
        if (sdkAuthoritativeTree) {
            sdkSupportsAction(ControlAction.QuickHeat(turnOn = true)) ?: checkNotNull(sdkCapabilities).quickHeat
        } else {
            quickHeatPerm || (!isLegacyV2 && !permsHaveExplicitCtlNodes)
        }
        )
    val supportsCustomClimateTemp = isDemoMode || (
        sdkSupportsAction(ControlAction.Climate(turnOn = true, temperatureC = 22.0, minutes = 10))
            ?: !isLegacyV2
        )

    return CabinCapabilities(
        seats = seatCaps,
        steeringHeat = steeringHeat,
        frontDefrost = frontDefrost,
        rearDefrost = rearDefrost,
        airPurify = airPurify,
        quickCool = quickCool,
        quickHeat = quickHeat,
        supportsCustomClimateTemp = supportsCustomClimateTemp,
        knownFromVehicle = knownFromVehicle,
        sourceLabel = seatSourceLabel,
    )
}

/**
 * 将实时车况中的座椅加热/通风档位、方向盘加热与后挡除霜状态同步到座舱 UI 状态。
 *
 * 重点处理三代实车中 `/asd/v1/vehicle/rtData` 与 `/asd/v1/vehicle/air` 不同步的问题：
 * - 若 `rtData` 对应座位报 `0` 或缺省，而 `/asd/v1/vehicle/air`（较新或同窗）已报有效开启档位（1..3），
 *   绝不被 `0 ?: air` 短路抹平；
 * - 若 `/asd/v1/vehicle/air` 比 `rtData` 更新，以更近的 `/asd/v1/vehicle/air` 为准；
 * - 若同一座位同时报出加热与通风非零（旧帧滞留切换模式），优先保留与当前模式或较新源一致的方向。
 */
fun syncCabinComfortFromState(
    state: VehicleState?,
    current: CabinComfortState = CabinComfortState(),
    airHints: AirStatusCabinHints? = null,
): CabinComfortState {
    if (state == null && airHints == null) return current
    val stateTs = state?.fetchedAtMs ?: 0L
    val airTs = airHints?.fetchedAtMs ?: 0L
    val airIsNewer = airHints != null && (state == null || (airTs > 0L && (stateTs <= 0L || airTs >= stateTs)))
    val airNotStale = airHints != null && (airTs <= 0L || stateTs <= 0L || airTs >= stateTs - 20_000L)

    fun pickLevel(rtVal: Int?, airVal: Int?): Int {
        val rt = rtVal?.coerceIn(0, 3)
        val air = airVal?.coerceIn(0, 3)
        return when {
            rt == null -> air ?: 0
            air == null -> rt
            airIsNewer -> air
            rt == 0 && air > 0 && airNotStale -> air
            else -> rt
        }
    }

    val seats = buildMap {
        SeatPosition.entries.forEach { pos ->
            val key = pos.sdkPosition.stateKey
            val rtHeat = state?.seatHeating?.get(key)
            val rtVent = state?.seatVentilating?.get(key)
            val airHeat = airHints?.seatHeatLevels?.get(pos)
            val airVent = airHints?.seatVentLevels?.get(pos)
            val heatLv = pickLevel(rtHeat, airHeat)
            val ventLv = pickLevel(rtVent, airVent)
            when {
                heatLv > 0 && ventLv > 0 -> {
                    val preferVent = when {
                        airIsNewer && (airVent ?: 0) > 0 && (airHeat ?: 0) == 0 -> true
                        airIsNewer && (airHeat ?: 0) > 0 && (airVent ?: 0) == 0 -> false
                        current.seat(pos).mode == SeatThermalMode.Vent -> true
                        else -> false
                    }
                    if (preferVent) {
                        put(pos, SeatThermalState(SeatThermalMode.Vent, ventLv))
                    } else {
                        put(pos, SeatThermalState(SeatThermalMode.Heat, heatLv))
                    }
                }
                ventLv > 0 -> put(pos, SeatThermalState(SeatThermalMode.Vent, ventLv))
                heatLv > 0 -> put(pos, SeatThermalState(SeatThermalMode.Heat, heatLv))
            }
        }
    }
    val airSteer = airHints?.steeringHeatOn
    val stateSteer = state?.steeringHeatOn
    val resolvedSteering = when {
        airIsNewer && airSteer != null -> airSteer
        stateSteer != null -> stateSteer
        airSteer != null -> airSteer
        else -> current.steeringHeatOn
    }
    val airRear = airHints?.rearDefrostOn
    val stateRear = state?.rearDefrostOn
    val resolvedRearDefrost = when {
        airIsNewer && airRear != null -> airRear
        stateRear != null -> stateRear
        airRear != null -> airRear
        else -> current.rearDefrostOn
    }
    return current.copy(
        seats = seats,
        steeringHeatOn = resolvedSteering,
        rearDefrostOn = resolvedRearDefrost,
        airPurifyOn = airHints?.airPurifyOn ?: current.airPurifyOn,
    )
}

/**
 * 车端已受理 / 确认执行成功后的短时座舱遥测滞后保护覆盖层（默认 45 秒自动过期）：
 * 解决奇瑞实车在座椅通风/加热、方向盘加热、除霜、空调执行 `SUCCESS` 后，
 * 紧随其后的 `STATE_SYNCED` 查回的 `rtData` 仍滞留执行前旧值（如 `dSeatVentilateState=0`）导致图标瞬间回灰的问题。
 * 只要云端回读值已追平目标态或变化为新的真实值，该字段覆盖立即自动释放。
 */
internal data class ConfirmedCabinOverlay(
    val updatedAtMs: Long,
    val seatHeatTargets: Map<String, Int> = emptyMap(),
    val seatHeatPre: Map<String, Int?> = emptyMap(),
    val seatVentTargets: Map<String, Int> = emptyMap(),
    val seatVentPre: Map<String, Int?> = emptyMap(),
    val steeringHeatTarget: Boolean? = null,
    val steeringHeatPre: Boolean? = null,
    val frontDefrostTarget: Boolean? = null,
    val frontDefrostPre: Boolean? = null,
    val rearDefrostTarget: Boolean? = null,
    val rearDefrostPre: Boolean? = null,
    val acOnTarget: Boolean? = null,
    val acOnPre: Boolean? = null,
    val acTargetTempC: Double? = null,
) {
    val isEmpty: Boolean
        get() = seatHeatTargets.isEmpty() &&
            seatVentTargets.isEmpty() &&
            steeringHeatTarget == null &&
            frontDefrostTarget == null &&
            rearDefrostTarget == null &&
            acOnTarget == null
}

internal const val CONFIRMED_CABIN_OVERLAY_TTL_MS = 45_000L

/** 根据已受理/成功执行的座舱指令构建或叠加短时覆盖层。 */
internal fun mergeCabinOverlayForControl(
    existing: ConfirmedCabinOverlay?,
    action: ControlAction,
    preState: VehicleState?,
    nowMs: Long,
): ConfirmedCabinOverlay? {
    val base = existing?.takeIf { nowMs - it.updatedAtMs <= CONFIRMED_CABIN_OVERLAY_TTL_MS }
    val heatTargets = (base?.seatHeatTargets ?: emptyMap()).toMutableMap()
    val heatPre = (base?.seatHeatPre ?: emptyMap()).toMutableMap()
    val ventTargets = (base?.seatVentTargets ?: emptyMap()).toMutableMap()
    val ventPre = (base?.seatVentPre ?: emptyMap()).toMutableMap()
    var steerTarget = base?.steeringHeatTarget
    var steerPre = base?.steeringHeatPre
    var frontDefrostTarget = base?.frontDefrostTarget
    var frontDefrostPre = base?.frontDefrostPre
    var rearDefrostTarget = base?.rearDefrostTarget
    var rearDefrostPre = base?.rearDefrostPre
    var acOnTarget = base?.acOnTarget
    var acOnPre = base?.acOnPre
    var acTempTarget = base?.acTargetTempC
    var touched = false

    fun applySeat(key: String, mode: SdkSeatThermalMode, rawLevel: Int) {
        val lv = rawLevel.coerceIn(0, 3)
        if (mode == SdkSeatThermalMode.HEATING) {
            if (key !in heatPre) heatPre[key] = preState?.seatHeating?.get(key)
            heatTargets[key] = lv
            if (lv > 0) {
                if (key !in ventPre) ventPre[key] = preState?.seatVentilating?.get(key)
                ventTargets[key] = 0
            }
        } else {
            if (key !in ventPre) ventPre[key] = preState?.seatVentilating?.get(key)
            ventTargets[key] = lv
            if (lv > 0) {
                if (key !in heatPre) heatPre[key] = preState?.seatHeating?.get(key)
                heatTargets[key] = 0
            }
        }
        touched = true
    }

    when (action) {
        is ControlAction.SeatThermal -> applySeat(action.position.stateKey, action.mode, action.level)
        is ControlAction.MultiSeatThermal -> {
            action.seats.forEach { (pair, lv) -> applySeat(pair.first.stateKey, pair.second, lv) }
        }
        is ControlAction.SteeringWheelHeat -> {
            if (steerTarget == null) steerPre = preState?.steeringHeatOn
            steerTarget = action.turnOn
            touched = true
        }
        is ControlAction.FrontWindshield -> {
            if (frontDefrostTarget == null) frontDefrostPre = preState?.frontDefrostOn
            frontDefrostTarget = action.turnOn
            touched = true
        }
        is ControlAction.RearWindowDefrost -> {
            if (rearDefrostTarget == null) rearDefrostPre = preState?.rearDefrostOn
            rearDefrostTarget = action.turnOn
            touched = true
        }
        is ControlAction.Climate -> {
            if (acOnTarget == null) acOnPre = preState?.acOn
            acOnTarget = action.turnOn
            acTempTarget = action.temperatureC
            if (action.frontDefrosting || !action.turnOn) {
                if (frontDefrostTarget == null) frontDefrostPre = preState?.frontDefrostOn
                frontDefrostTarget = if (action.turnOn) action.frontDefrosting else false
            }
            if (action.backDefrosting || !action.turnOn) {
                if (rearDefrostTarget == null) rearDefrostPre = preState?.rearDefrostOn
                rearDefrostTarget = if (action.turnOn) action.backDefrosting else false
            }
            action.seatThermal.forEach { (pair, lv) -> applySeat(pair.first.stateKey, pair.second, lv) }
            touched = true
        }
        is ControlAction.QuickCool -> {
            if (acOnTarget == null) acOnPre = preState?.acOn
            acOnTarget = action.turnOn
            acTempTarget = action.temperatureC
            action.seatVentPositions.forEach { pos -> applySeat(pos.stateKey, SdkSeatThermalMode.VENTILATION, if (action.turnOn) 3 else 0) }
            touched = true
        }
        is ControlAction.QuickHeat -> {
            if (acOnTarget == null) acOnPre = preState?.acOn
            acOnTarget = action.turnOn
            acTempTarget = action.temperatureC
            if (action.frontWindshield || !action.turnOn) {
                if (frontDefrostTarget == null) frontDefrostPre = preState?.frontDefrostOn
                frontDefrostTarget = if (action.turnOn) action.frontWindshield else false
            }
            if (action.rearDefrost || !action.turnOn) {
                if (rearDefrostTarget == null) rearDefrostPre = preState?.rearDefrostOn
                rearDefrostTarget = if (action.turnOn) action.rearDefrost else false
            }
            if (action.steeringWheel || (!action.turnOn && preState?.steeringHeatOn == true)) {
                if (steerTarget == null) steerPre = preState?.steeringHeatOn
                steerTarget = if (action.turnOn) action.steeringWheel else false
            }
            action.seatHeatPositions.forEach { pos -> applySeat(pos.stateKey, SdkSeatThermalMode.HEATING, if (action.turnOn) 3 else 0) }
            touched = true
        }
        else -> return base
    }
    if (!touched) return base
    return ConfirmedCabinOverlay(
        updatedAtMs = nowMs,
        seatHeatTargets = heatTargets.toMap(),
        seatHeatPre = heatPre.toMap(),
        seatVentTargets = ventTargets.toMap(),
        seatVentPre = ventPre.toMap(),
        steeringHeatTarget = steerTarget,
        steeringHeatPre = steerPre,
        frontDefrostTarget = frontDefrostTarget,
        frontDefrostPre = frontDefrostPre,
        rearDefrostTarget = rearDefrostTarget,
        rearDefrostPre = rearDefrostPre,
        acOnTarget = acOnTarget,
        acOnPre = acOnPre,
        acTargetTempC = acTempTarget,
    )
}

/**
 * 将云端回读的 [VehicleState] 与短时确认覆盖层对齐：
 * - 若云端已反映目标态或发生变化，自动释放对应项覆盖；
 * - 若云端仍滞留执行前旧值（或缺失该键），保留车端已确认执行成功的目标态，防止图标闪烁回灰。
 * 返回 `(对齐后的状态, 剩余未追平覆盖层或 null, 被保护的字段描述列表)`。
 */
internal fun reconcileVehicleStateWithCabinOverlay(
    state: VehicleState,
    overlay: ConfirmedCabinOverlay?,
    nowMs: Long,
): Triple<VehicleState, ConfirmedCabinOverlay?, List<String>> {
    if (overlay == null || nowMs - overlay.updatedAtMs > CONFIRMED_CABIN_OVERLAY_TTL_MS || overlay.isEmpty) {
        return Triple(state, null, emptyList())
    }
    val preserved = mutableListOf<String>()
    val hMut = state.seatHeating.toMutableMap()
    val vMut = state.seatVentilating.toMutableMap()
    val nextHeatTargets = mutableMapOf<String, Int>()
    val nextHeatPre = mutableMapOf<String, Int?>()
    val nextVentTargets = mutableMapOf<String, Int>()
    val nextVentPre = mutableMapOf<String, Int?>()

    overlay.seatHeatTargets.forEach { (key, target) ->
        val live = hMut[key]
        val pre = overlay.seatHeatPre[key]
        val isStale = live == null || (live != target && (live == pre || (target > 0 && live == 0)))
        if (isStale) {
            hMut[key] = target
            nextHeatTargets[key] = target
            nextHeatPre[key] = pre
            preserved += "heat:$key=$target"
        }
    }
    overlay.seatVentTargets.forEach { (key, target) ->
        val live = vMut[key]
        val pre = overlay.seatVentPre[key]
        val isStale = live == null || (live != target && (live == pre || (target > 0 && live == 0)))
        if (isStale) {
            vMut[key] = target
            nextVentTargets[key] = target
            nextVentPre[key] = pre
            preserved += "vent:$key=$target"
        }
    }

    var nextSteer = state.steeringHeatOn
    var remainSteerTarget: Boolean? = null
    var remainSteerPre: Boolean? = null
    overlay.steeringHeatTarget?.let { target ->
        val live = state.steeringHeatOn
        if (live == null || (live != target && live == overlay.steeringHeatPre)) {
            nextSteer = target
            remainSteerTarget = target
            remainSteerPre = overlay.steeringHeatPre
            preserved += "steer=$target"
        }
    }

    var nextFrontDefrost = state.frontDefrostOn
    var remainFrontTarget: Boolean? = null
    var remainFrontPre: Boolean? = null
    overlay.frontDefrostTarget?.let { target ->
        val live = state.frontDefrostOn
        if (live == null || (live != target && live == overlay.frontDefrostPre)) {
            nextFrontDefrost = target
            remainFrontTarget = target
            remainFrontPre = overlay.frontDefrostPre
            preserved += "frontDefrost=$target"
        }
    }

    var nextRearDefrost = state.rearDefrostOn
    var remainRearTarget: Boolean? = null
    var remainRearPre: Boolean? = null
    overlay.rearDefrostTarget?.let { target ->
        val live = state.rearDefrostOn
        if (live == null || (live != target && live == overlay.rearDefrostPre)) {
            nextRearDefrost = target
            remainRearTarget = target
            remainRearPre = overlay.rearDefrostPre
            preserved += "rearDefrost=$target"
        }
    }

    var nextAcOn = state.acOn
    var nextAcTemp = state.acTargetTempC
    var remainAcTarget: Boolean? = null
    var remainAcPre: Boolean? = null
    var remainAcTemp: Double? = null
    overlay.acOnTarget?.let { target ->
        val live = state.acOn
        if (live == null || (live != target && live == overlay.acOnPre)) {
            nextAcOn = target
            if (target && overlay.acTargetTempC != null) nextAcTemp = overlay.acTargetTempC
            remainAcTarget = target
            remainAcPre = overlay.acOnPre
            remainAcTemp = overlay.acTargetTempC
            preserved += "ac=$target"
        }
    }

    val nextOverlay = ConfirmedCabinOverlay(
        updatedAtMs = overlay.updatedAtMs,
        seatHeatTargets = nextHeatTargets,
        seatHeatPre = nextHeatPre,
        seatVentTargets = nextVentTargets,
        seatVentPre = nextVentPre,
        steeringHeatTarget = remainSteerTarget,
        steeringHeatPre = remainSteerPre,
        frontDefrostTarget = remainFrontTarget,
        frontDefrostPre = remainFrontPre,
        rearDefrostTarget = remainRearTarget,
        rearDefrostPre = remainRearPre,
        acOnTarget = remainAcTarget,
        acOnPre = remainAcPre,
        acTargetTempC = remainAcTemp,
    ).takeIf { !it.isEmpty }

    val reconciled = if (preserved.isEmpty()) {
        state
    } else {
        state.copy(
            seatHeating = hMut.toMap(),
            seatVentilating = vMut.toMap(),
            steeringHeatOn = nextSteer,
            frontDefrostOn = nextFrontDefrost,
            rearDefrostOn = nextRearDefrost,
            acOn = nextAcOn,
            acTargetTempC = nextAcTemp,
        )
    }
    return Triple(reconciled, nextOverlay, preserved)
}

/** 同步更新内存缓存的 `/asd/v1/vehicle/air` 快照，避免控车后残留旧 0 值覆盖最新已确认档位。 */
internal fun patchAirHintsWithCabinOverlay(
    hints: AirStatusCabinHints?,
    overlay: ConfirmedCabinOverlay?,
    nowMs: Long,
): AirStatusCabinHints? {
    if (hints == null || overlay == null || nowMs - overlay.updatedAtMs > CONFIRMED_CABIN_OVERLAY_TTL_MS || overlay.isEmpty) {
        return hints
    }
    val hLevels = hints.seatHeatLevels.toMutableMap()
    val vLevels = hints.seatVentLevels.toMutableMap()
    val hPresent = hints.seatHeatPresent.toMutableSet()
    val vPresent = hints.seatVentPresent.toMutableSet()

    overlay.seatHeatTargets.forEach { (key, target) ->
        val pos = SeatPosition.fromStateKey(key) ?: return@forEach
        val live = hLevels[pos]
        val pre = overlay.seatHeatPre[key]
        if (live == null || (live != target && (live == pre || (target > 0 && live == 0)))) {
            hLevels[pos] = target
            if (target > 0) hPresent += pos
        }
    }
    overlay.seatVentTargets.forEach { (key, target) ->
        val pos = SeatPosition.fromStateKey(key) ?: return@forEach
        val live = vLevels[pos]
        val pre = overlay.seatVentPre[key]
        if (live == null || (live != target && (live == pre || (target > 0 && live == 0)))) {
            vLevels[pos] = target
            if (target > 0) vPresent += pos
        }
    }
    return hints.copy(
        seatHeatPresent = hPresent,
        seatVentPresent = vPresent,
        seatHeatLevels = hLevels,
        seatVentLevels = vLevels,
        steeringHeatOn = overlay.steeringHeatTarget ?: hints.steeringHeatOn,
        frontDefrostOn = overlay.frontDefrostTarget ?: hints.frontDefrostOn,
        rearDefrostOn = overlay.rearDefrostTarget ?: hints.rearDefrostOn,
    )
}

/**
 * 首页实车展示方式：支持参考图静态展厅与奇瑞官网驶入动效自由切换。
 */
enum class CarHeroDisplayMode(val label: String) {
    StaticShowcase("静态展厅"),
    DriveInMotion("驶入动效"),
}

/**
 * 首页右上角停车地图视觉样式。
 */
enum class HomeMapStyle(
    val label: String,
    val description: String,
) {
    ShowroomSlate("默认", "展厅冷灰蓝路网，深浅主题自适应"),
    Satellite("卫星实景", "高德航拍影像，看清周边建筑与车位"),
}

/**
 * 首页实车后方超大背景字模式（历史键位兼容保留）。
 */
enum class HeroBackdropMode(val label: String) {
    ModelName("车型名称"),
    PrimaryRange("续航数字"),
}

/**
 * 桌面小组件可自定义快捷控车槽位。
 */
enum class QuickControlSlot(val id: String, val label: String) {
    LockToggle("lock_toggle", "锁车/解锁"),
    Climate("climate", "空调"),
    Windows("windows", "关窗"),
    WindowVent("window_vent", "开窗透气"),
    Tailgate("tailgate", "尾门"),
    FindCar("find_car", "寻车"),
    EngineStart("engine_start", "远程启动"),
    Sentinel("sentinel", "哨兵模式"),
    FrontDefrost("front_defrost", "前挡除霜"),
    SteeringHeat("steering_heat", "方向盘加热"),
    ChargeToggle("charge_toggle", "启停充电");

    companion object {
        fun fromId(id: String): QuickControlSlot? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 当前车辆真实的远程控车与硬件功能能力（由权限树 + 实时车况 + 动力类型联合判定，严格遵循「有就显示、没有就隐藏」）。
 */
@Immutable
data class VehicleControlCapabilities(
    val lock: Boolean = true,
    val climate: Boolean = true,
    val tailgate: Boolean = true,
    val findCar: Boolean = true,
    val windows: Boolean = true,
    val windowVent: Boolean = true,
    val windowOpen: Boolean = true,
    val engineStart: Boolean = false,
    val steeringHeat: Boolean = false,
    val sentinel: Boolean = false,
    val frontDefrost: Boolean = true,
    val chargeControl: Boolean = false,
    val tyres: Boolean = true,
) {
    val supportedSlots: List<QuickControlSlot>
        get() = buildList {
            if (lock) add(QuickControlSlot.LockToggle)
            if (climate) add(QuickControlSlot.Climate)
            if (windows) add(QuickControlSlot.Windows)
            if (windowVent) add(QuickControlSlot.WindowVent)
            if (tailgate) add(QuickControlSlot.Tailgate)
            if (findCar) add(QuickControlSlot.FindCar)
            if (engineStart) add(QuickControlSlot.EngineStart)
            if (sentinel) add(QuickControlSlot.Sentinel)
            if (frontDefrost) add(QuickControlSlot.FrontDefrost)
            if (steeringHeat) add(QuickControlSlot.SteeringHeat)
            if (chargeControl) add(QuickControlSlot.ChargeToggle)
        }

    fun supportsSlot(slot: QuickControlSlot): Boolean = when (slot) {
        QuickControlSlot.LockToggle -> lock
        QuickControlSlot.Climate -> climate
        QuickControlSlot.Windows -> windows
        QuickControlSlot.WindowVent -> windowVent
        QuickControlSlot.Tailgate -> tailgate
        QuickControlSlot.FindCar -> findCar
        QuickControlSlot.EngineStart -> engineStart
        QuickControlSlot.Sentinel -> sentinel
        QuickControlSlot.FrontDefrost -> frontDefrost
        QuickControlSlot.SteeringHeat -> steeringHeat
        QuickControlSlot.ChargeToggle -> chargeControl
    }
}

/**
 * 过滤桌面小组件快捷按钮：剔除当前车型不支持的功能（如燃油车的启停充电、无硬件车的哨兵/方向盘加热），
 * 并在原有槽位被裁掉时按常用顺序自动补齐当前车真实支持的按钮，避免出现失效按键。
 */
fun effectiveWidgetSlots(
    preferred: List<QuickControlSlot>,
    supported: List<QuickControlSlot>,
    maxCount: Int = 4,
): List<QuickControlSlot> {
    if (supported.isEmpty() || maxCount <= 0) return emptyList()
    val supportedSet = supported.toSet()
    val targetCount = preferred.size.coerceIn(1, maxCount).coerceAtMost(supported.size)
    val kept = preferred.filter { it in supportedSet }.distinct().toMutableList()
    if (kept.size < targetCount) {
        val backfillOrder = listOf(
            QuickControlSlot.LockToggle,
            QuickControlSlot.Climate,
            QuickControlSlot.Windows,
            QuickControlSlot.Tailgate,
            QuickControlSlot.FindCar,
            QuickControlSlot.EngineStart,
            QuickControlSlot.WindowVent,
            QuickControlSlot.FrontDefrost,
            QuickControlSlot.SteeringHeat,
            QuickControlSlot.Sentinel,
            QuickControlSlot.ChargeToggle,
        )
        for (slot in backfillOrder) {
            if (kept.size >= targetCount) break
            if (slot in supportedSet && slot !in kept) kept.add(slot)
        }
    }
    return kept.take(maxCount)
}

private fun permissionTokens(permissions: List<PermissionNode>): List<String> =
    permissions.filter { it.enabled }.map { "${it.code} ${it.text}".lowercase(Locale.ROOT) }

/**
 * 解析智云 969 控制菜单（authoriy.children["远程监控"]），提取 state == "0" 的真实已开通远控权限节点，
 * 供能力裁切引擎精准识别该车实际配备的门锁/空调/尾门/寻车/车窗/除霜/座椅加热通风能力。
 */
fun parseZhiyunAuthorityPermissions(payload: Any?): List<PermissionNode> {
    val result = mutableListOf<PermissionNode>()
    fun collectEnabledLeaves(node: Any?, depth: Int, inRemoteMonitor: Boolean) {
        if (node == null || depth > 10) return
        when (node) {
            is Map<*, *> -> {
                val id = node["id"]?.toString()?.trim().orEmpty()
                val parentId = (node["parentId"] ?: node["pid"])?.toString()?.trim().orEmpty()
                val text = (node["text"] ?: node["name"] ?: node["menuName"])?.toString()?.trim().orEmpty()
                val stateStr = node["state"]?.toString()?.trim().orEmpty()
                val enabled = stateStr.isEmpty() || stateStr == "0" || stateStr.equals("true", ignoreCase = true)
                val children = node["children"] as? Iterable<*>
                val isRemoteRoot = id == "1" || text.contains("远程监控")
                val underRemote = inRemoteMonitor || isRemoteRoot

                if (underRemote && !isRemoteRoot && enabled && text.isNotEmpty() && (children == null || !children.iterator().hasNext())) {
                    result += PermissionNode(
                        code = if (id.isNotEmpty()) "zy_$id" else "",
                        id = id,
                        pid = parentId,
                        text = text,
                    )
                }
                if (children != null) {
                    if (enabled || !underRemote) {
                        for (child in children) collectEnabledLeaves(child, depth + 1, underRemote)
                    }
                } else {
                    for ((_, v) in node) {
                        if (v is Map<*, *> || v is Iterable<*>) {
                            collectEnabledLeaves(v, depth + 1, underRemote)
                        }
                    }
                }
            }
            is Iterable<*> -> {
                for (item in node) collectEnabledLeaves(item, depth + 1, inRemoteMonitor)
            }
        }
    }
    collectEnabledLeaves(payload, 0, inRemoteMonitor = false)
    return result.distinctBy { "${it.id}:${it.text}" }
}

/**
 * 递归解析第 2 代雄狮（platform=1 / cloudrivechery）`/cheryAppData/baseData/vehicle/permissionList` 原始响应。
 * 兼容外层任意列表包装键（如 `permissionList` / `list` / `menuList` / `rows` / `data`）及常见字段别名，
 * 补足 SDK 默认仅遍历 `children`/`childList`/`subList` 导致二代权限树常为空的问题。
 */
fun parseLegacyV2Permissions(payload: Any?): List<PermissionNode> {
    val result = mutableListOf<PermissionNode>()
    fun isExplicitlyDisabled(node: Map<*, *>): Boolean {
        for (k in listOf("enabled", "enable", "hasPermission", "isOpen", "allow", "canUse")) {
            val v = node[k] ?: continue
            if (v == false) return true
            if (v is String && v.trim().equals("false", ignoreCase = true)) return true
        }
        return false
    }
    fun walk(node: Any?, depth: Int) {
        if (node == null || depth > 12) return
        when (node) {
            is Iterable<*> -> {
                for (item in node) walk(item, depth + 1)
            }
            is Map<*, *> -> {
                if (isExplicitlyDisabled(node)) return
                val code = (
                    node["code"]
                        ?: node["permissionCode"]
                        ?: node["funcCode"]
                        ?: node["command"]
                        ?: node["cmd"]
                        ?: node["menuCode"]
                    )?.toString()?.trim().orEmpty()
                val text = (
                    node["text"]
                        ?: node["name"]
                        ?: node["permissionName"]
                        ?: node["funcName"]
                        ?: node["menuName"]
                        ?: node["title"]
                        ?: node["label"]
                    )?.toString()?.trim().orEmpty()
                val id = (node["id"] ?: node["permissionId"] ?: node["funcId"] ?: node["menuId"])
                    ?.toString()?.trim().orEmpty()
                val pid = (node["pid"] ?: node["parentId"])?.toString()?.trim().orEmpty()
                if (code.isNotEmpty() || text.isNotEmpty()) {
                    result += PermissionNode(
                        code = code,
                        id = id,
                        pid = pid,
                        text = text,
                    )
                }
                for ((_, v) in node) {
                    if (v is Map<*, *> || v is Iterable<*>) {
                        walk(v, depth + 1)
                    }
                }
            }
        }
    }
    walk(payload, 0)
    return result.distinctBy { "${it.code}:${it.id}:${it.text}" }
}

private fun hasChargePermission(tokens: List<String>): Boolean = tokens.any { tok ->
    // 奇瑞 NTSP v3 会给纯油车型（如 26 款艾瑞泽 8 M1E_26MY_ICE）统一下发只读车况展示节点
    // V_C_10211:充电枪连接状态 / V_C_10212:充电状态 / V_C_10213:剩余充电时长，严禁把只读状态项当成充电控制权限
    val isReadOnlyDisplayNode = tok.contains("v_c_102") ||
        tok.contains("v_c_202") ||
        tok.contains("v_c_302") ||
        ((tok.contains("状态") || tok.contains("时长") || tok.contains("报警")) &&
            !tok.contains("控制") && !tok.contains("启停") && !tok.contains("预约") && !tok.contains("设置"))
    val isChargeRelated = tok.contains("charge") || tok.contains("charging") ||
        tok.contains("evcharge") || tok.contains("chargestart") || tok.contains("chargestop") ||
        tok.contains("充电") || tok.contains("预约充电") || tok.contains("慢充") || tok.contains("快充") ||
        tok.contains("补能") || tok.contains("充放电") || tok.contains("保电") ||
        tok.contains("batterykeep") || tok.contains("battery_keep") ||
        tok.contains("batterypackheat") || tok.contains("battery_heat") ||
        tok.contains("电池预热") || tok.contains("电池加热")
    !isReadOnlyDisplayNode && isChargeRelated && !tok.contains("flap") && !tok.contains("口盖")
}

/**
 * 综合权限树、实车车况与动力类型，精准判定当前车辆的远程控车与硬件能力：
 * - 权限树命名差异或仅返回部分节点时，结合实车有效遥测（!= null）兜底，严防风云 A9L 等完整车型丢失按钮；
 * - 燃油车（ICE）绝不展示充电功能，无对应硬件（遥测为 null 且无权限）自动隐藏对应入口。
 */
fun resolveVehicleControlCapabilities(
    state: VehicleState?,
    permissions: List<PermissionNode>,
    powertrain: PowertrainType,
    isDemoMode: Boolean,
    vehiclePlatform: PlatformKind? = state?.platform,
    sdkCapabilities: VehicleCapabilities? = null,
): VehicleControlCapabilities {
    val enabledPermissions = permissions.filter { it.enabled }
    val tokens = permissionTokens(permissions)

    val lockPerm = tokens.any { tok ->
        val isTailgate = tok.contains("backlock") || tok.contains("back_lock") ||
            tok.contains("trunk") || tok.contains("tailgate") ||
            tok.contains("尾门") || tok.contains("后备箱") || tok.contains("后备厢") ||
            tok.contains("枪") || tok.contains("gun") || tok.contains("child") || tok.contains("童锁")
        !isTailgate && (
            tok.contains("lock") || tok.contains("doorstate") || tok.contains("door_state") ||
                tok.contains("门锁") || tok.contains("车锁") || tok.contains("中控锁") ||
                tok.contains("锁车") || tok.contains("解锁") || tok.contains("闭锁") ||
                tok.contains("开锁") || tok.contains("关锁")
            )
    }
    val climatePerm = tokens.any { tok ->
        val isPurePurify = (tok.contains("purif") || tok.contains("净化")) &&
            !tok.contains("aircontrol") && !tok.contains("airstate") && !tok.contains("空调")
        !isPurePurify && (
            tok.contains("aircontrol") || tok.contains("air_control") ||
                tok.contains("airstate") || tok.contains("air_state") ||
                tok.contains("climate") || tok.contains("空调") || tok.contains("温控") ||
                Regex("\\bair\\b").containsMatchIn(tok)
            )
    }
    val tailgatePerm = tokens.any { tok ->
        tok.contains("tailgate") || tok.contains("liftgate") || tok.contains("trunk") || tok.contains("backdoor") ||
            tok.contains("back_door") || tok.contains("backlock") || tok.contains("back_lock") ||
            tok.contains("reardoor") || tok.contains("rear_door") || tok.contains("backbox") ||
            tok.contains("luggage") || tok.contains("boot") ||
            tok.contains("尾门") || tok.contains("电尾") || tok.contains("后备箱") ||
            tok.contains("后备厢") || tok.contains("后背箱") || tok.contains("尾箱") ||
            tok.contains("后箱") || tok.contains("后备门") || tok.contains("行李箱") ||
            tok.contains("行李厢") || tok.contains("背门")
    }
    val findCarPerm = tokens.any { tok ->
        tok.contains("findcar") || tok.contains("find_car") ||
            tok.contains("searchcar") || tok.contains("search_car") ||
            tok.contains("寻车") || tok.contains("找车") || tok.contains("声光") ||
            tok.contains("鸣笛") || tok.contains("闪灯") || tok.contains("双闪") ||
            tok.contains("喇叭") || tok.contains("horn") || tok.contains("whistle") || tok.contains("flash")
    }
    val windowPerm = tokens.any { tok ->
        val isWindshield = tok.contains("windshield") || tok.contains("defrost") ||
            tok.contains("前挡") || tok.contains("后挡") || tok.contains("风挡") ||
            tok.contains("除霜") || tok.contains("rearwindow") || tok.contains("rear_window")
        !isWindshield && (
            tok.contains("window") || tok.contains("wincontrol") || tok.contains("win_control") ||
                tok.contains("carwin") || tok.contains("车窗") || tok.contains("门窗") ||
                tok.contains("控窗") || tok.contains("四窗") || tok.contains("关窗") ||
                tok.contains("开窗") || tok.contains("降窗") || tok.contains("升窗") ||
                tok.contains("透气")
            )
    }
    val steeringPerm = tokens.any { tok ->
        tok.contains("steering") || tok.contains("steerwheel") || tok.contains("steer_wheel") ||
            tok.contains("swheat") || tok.contains("wheelheat") || tok.contains("方向盘")
    } || enabledPermissions.any { node ->
        val c = node.code.trim()
        val id = node.id.trim()
        !c.startsWith("V_C_", ignoreCase = true) && (c in OFFICIAL_STEERING_HEAT_CODES || id in OFFICIAL_STEERING_HEAT_CODES)
    }
    val sentinelPerm = tokens.any { tok ->
        tok.contains("sentinel") || tok.contains("sentry") ||
            tok.contains("guard") || tok.contains("哨兵") || tok.contains("守卫") ||
            tok.contains("守护") || tok.contains("安防")
    } || enabledPermissions.any { node ->
        // 奇瑞官方 LdkPermissionType.setSentinelMode 权限码：三代 NTSP="214"，二代 STSP="00766"
        val c = node.code.trim()
        val id = node.id.trim()
        c == "214" || id == "214" || c == "00766" || id == "00766"
    }
    val frontDefrostPerm = tokens.any { tok ->
        val isRearOnly = (tok.contains("后除霜") || tok.contains("后挡") || tok.contains("后风挡") ||
            tok.contains("reardefrost") || tok.contains("rear_defrost") || tok.contains("rwin")) &&
            !tok.contains("前") && !tok.contains("front") && !tok.contains("fwin")
        !isRearOnly && (
            tok.contains("前除霜") || tok.contains("前挡") || tok.contains("前风挡") || tok.contains("前风窗") ||
                tok.contains("风挡除霜") || tok.contains("风挡加热") || tok.contains("除霜") || tok.contains("除雾") ||
                tok.contains("frontwindshield") || tok.contains("front_windshield") ||
                tok.contains("windshield") || tok.contains("fwin") || tok.contains("defrost")
            )
    }
    val chargePerm = hasChargePermission(tokens)
    val engineStartPerm = tokens.any { tok ->
        val isReadOnlyStatus = tok.contains("状态") && !tok.contains("控制") && !tok.contains("启动")
        !isReadOnlyStatus && (
            tok.contains("enginecontrol") || tok.contains("engine_control") ||
                tok.contains("enginestart") || tok.contains("engine_start") ||
                tok.contains("oneclickstart") || tok.contains("one_click_start") ||
                tok.contains("remotestart") || tok.contains("remote_start") ||
                tok.contains("发动机控制") || tok.contains("远程启动") ||
                tok.contains("启动发动机") || tok.contains("远程点火") || tok.contains("一键启动")
            )
    }

    val matchedCategories = listOf(
        lockPerm,
        climatePerm,
        tailgatePerm,
        findCarPerm,
        windowPerm,
        engineStartPerm,
        steeringPerm,
        sentinelPerm,
        frontDefrostPerm,
        chargePerm,
    ).count { it }
    // 只有命中 >= 3 类独立控制权限时，才认为权限树具备完整裁切参考价值；避免权限编码命名不同或仅下发 1-2 个节点时误砍全车按钮
    val permsAreComprehensive = !isDemoMode && matchedCategories >= 3

    val all255Tyres = state?.let { isAllTyres255Sentinel(it.tyres) } == true
    val tyresAvailable = state?.tyres?.values?.any { tyre ->
        effectiveTyreBar(tyre, all255Tyres) != null
    } == true

    val hasWindowsData = state?.windowsState?.values?.any {
        it.trim().lowercase(Locale.ROOT) in setOf("open", "vent", "closed")
    } == true

    val isLegacyV2 = !isDemoMode && (state?.platform ?: vehiclePlatform) == PlatformKind.LEGACY_TSP_V2
    val legacyTailgateUnavailable = isLegacyV2 && isLegacyV2TailgateUnavailable(state)

    if (!isDemoMode && sdkCapabilities != null && sdkCapabilities.source == CapabilitySource.PERMISSION_TREE) {
        val trustTelemetryForOptional = powertrain != PowertrainType.ICE
        val useSupports = sdkCapabilities.remoteControl
        fun sdkOk(action: ControlAction, flag: Boolean): Boolean =
            if (useSupports) sdkCapabilities.supports(action) else flag

        val hasWindows = sdkOk(ControlAction.WindowClose, sdkCapabilities.windowControl) || hasWindowsData
        val hasWindowVent = sdkOk(ControlAction.WindowVent, sdkCapabilities.windowVent) || hasWindows
        val hasWindowOpen = !isLegacyV2 && (
            if (useSupports) {
                sdkCapabilities.supports(ControlAction.WindowOpen) || (hasWindowsData && sdkCapabilities.supports(ControlAction.WindowClose))
            } else {
                hasWindows
            }
            )
        val hasCharge = powertrain != PowertrainType.ICE && (
            sdkOk(ControlAction.ChargeStartStop(start = true), sdkCapabilities.chargeStartStop) ||
                chargePerm ||
                state?.isCharging == true ||
                state?.acGunConnected == true ||
                state?.dcGunConnected == true ||
                (state?.socPercent ?: 0) > 0 ||
                (state?.packVoltageV ?: 0.0) > 50.0
            )
        return VehicleControlCapabilities(
            lock = sdkOk(ControlAction.Lock, sdkCapabilities.lock) || lockPerm || state?.doorLocked != null,
            climate = sdkOk(ControlAction.Climate(turnOn = true), sdkCapabilities.climate) || climatePerm || state?.acOn != null,
            tailgate = (!legacyTailgateUnavailable || tailgatePerm) && (
                sdkOk(ControlAction.TailgateOpen, sdkCapabilities.tailgate) ||
                    tailgatePerm ||
                    (trustTelemetryForOptional && state?.trunkLocked != null)
                ),
            findCar = sdkOk(ControlAction.FindCar(), sdkCapabilities.findCar) || findCarPerm || sdkCapabilities.lock || lockPerm,
            windows = hasWindows,
            windowVent = hasWindowVent,
            windowOpen = hasWindowOpen,
            engineStart = powertrain != PowertrainType.BEV && (
                sdkOk(ControlAction.EngineStart(minutes = 15), sdkCapabilities.engineControl) ||
                    engineStartPerm ||
                    (powertrain == PowertrainType.ICE && state?.engineRunning != null)
                ),
            steeringHeat = sdkOk(ControlAction.SteeringWheelHeat(turnOn = true), sdkCapabilities.steeringWheelHeat) ||
                steeringPerm ||
                state?.steeringHeatOn == true,
            sentinel = sdkOk(ControlAction.SentinelMode(turnOn = true), sdkCapabilities.sentinelMode) ||
                sentinelPerm ||
                state?.sentinelMode == true,
            frontDefrost = !isLegacyV2 && (
                sdkOk(ControlAction.FrontWindshield(turnOn = true), sdkCapabilities.frontDefrost || sdkCapabilities.frontWindshieldHeat) ||
                    frontDefrostPerm ||
                    state?.frontDefrostOn == true
                ),
            chargeControl = hasCharge,
            tyres = tyresAvailable,
        )
    }

    if (permsAreComprehensive) {
        val hasWindows = windowPerm || hasWindowsData
        val hasCharge = powertrain != PowertrainType.ICE && (
            chargePerm ||
                state?.isCharging == true ||
                state?.acGunConnected == true ||
                state?.dcGunConnected == true ||
                (state?.socPercent ?: 0) > 0 ||
                (state?.packVoltageV ?: 0.0) > 50.0
            )
        // 对于新能源旗舰（如风云 A9L），方向盘加热 / 哨兵 / 前除霜在车端真实上报有效状态（包含关闭态 false，缺失硬件已被 SDK 清洗为 null）时亦保留入口；
        // 对于纯燃油低配车（权限树明确不含且为 ICE），优先信任权限树避免 CAN 占位 "0" 误显
        val trustTelemetryForOptional = powertrain != PowertrainType.ICE
        return VehicleControlCapabilities(
            lock = lockPerm || state?.doorLocked != null,
            climate = climatePerm || state?.acOn != null,
            tailgate = (!legacyTailgateUnavailable || tailgatePerm) &&
                (tailgatePerm || (trustTelemetryForOptional && state?.trunkLocked != null)),
            findCar = findCarPerm || lockPerm,
            windows = hasWindows,
            windowVent = hasWindows,
            windowOpen = !isLegacyV2 && hasWindows,
            engineStart = powertrain != PowertrainType.BEV && (
                engineStartPerm || (powertrain == PowertrainType.ICE && state?.engineRunning != null)
                ),
            steeringHeat = steeringPerm || (if (trustTelemetryForOptional) state?.steeringHeatOn != null else state?.steeringHeatOn == true),
            sentinel = if (isLegacyV2) {
                sentinelPerm || state?.sentinelMode == true
            } else {
                sentinelPerm || (if (trustTelemetryForOptional) state?.sentinelMode != null else state?.sentinelMode == true)
            },
            frontDefrost = !isLegacyV2 && (frontDefrostPerm || (if (trustTelemetryForOptional) state?.frontDefrostOn != null else state?.frontDefrostOn == true)),
            chargeControl = hasCharge,
            tyres = tyresAvailable,
        )
    }

    // 演示模式、权限树为空或权限树读取失败时的安全推断：基础项可用，选装硬件与代际边界严格按车况与平台决定
    val fallbackWindows = isDemoMode || state == null || windowPerm || hasWindowsData
    return VehicleControlCapabilities(
        lock = true,
        climate = true,
        tailgate = !legacyTailgateUnavailable || tailgatePerm,
        findCar = true,
        windows = fallbackWindows,
        windowVent = fallbackWindows,
        windowOpen = !isLegacyV2 && fallbackWindows,
        engineStart = powertrain != PowertrainType.BEV && (
            engineStartPerm || (powertrain == PowertrainType.ICE && (isDemoMode || state == null || state.engineRunning != null))
            ),
        steeringHeat = steeringPerm || state?.steeringHeatOn != null,
        sentinel = if (isLegacyV2) {
            sentinelPerm || state?.sentinelMode == true
        } else {
            sentinelPerm || state?.sentinelMode != null
        },
        frontDefrost = !isLegacyV2 && (isDemoMode || state == null || frontDefrostPerm || state.frontDefrostOn != null),
        chargeControl = powertrain != PowertrainType.ICE,
        tyres = isDemoMode || tyresAvailable,
    )
}

/**
 * 在车况尚未拉回前，按车型名称/内部代号给出首屏动力类型提示，避免纯燃油车冷启闪现电量卡片。
 * 一旦真实车况与权限树到达，始终以实车遥测为准。
 */
fun inferPowertrainHintFromVehicle(
    vehicle: VehicleInfo?,
    fallback: PowertrainType = PowertrainType.PHEV,
): PowertrainType {
    if (vehicle == null) return fallback
    val rawUpper = "${vehicle.vehicleName}|${vehicle.vehicleTypeId}".uppercase(Locale.ROOT)
    val key = "${extractVehicleModelName(vehicle.vehicleName, "")}|${vehicle.vehicleName}|${vehicle.vehicleTypeId}"
        .uppercase(Locale.ROOT)
        .replace(Regex("[\\s\\-_·]+"), "")
    return when {
        key.contains("奇瑞纯电") || key.contains("纯电") || key.contains("BEV") ||
            key.contains("QQ3") || key.contains("小蚂蚁") || key.contains("冰淇淋") || key.contains("多米") ||
            key.contains("ICAR") || key.contains("S51") || key.contains("S56") || key.contains("EQ1") || key.contains("EC1") ||
            key.contains("E03") || key.contains("星纪元ES") ||
            Regex("(?:^|[^A-Z])EV(?:$|[^A-Z])").containsMatchIn(key) -> PowertrainType.BEV

        key.contains("CDM") || key.contains("PHEV") || key.contains("DPI") || key.contains("REEV") ||
            key.contains("插混") || key.contains("增程") || key.contains("混动") || key.contains("新能源") ||
            key.contains("鲲鹏E") || key.contains("风云") || key.contains("E01") || key.contains("E02") ||
            key.contains("E0Y") || key.contains("T28") || key.contains("T36") || key.contains("M1EPHEV") ||
            key.contains("T18FL3E") || key.contains("T18FL3PHEV") -> PowertrainType.PHEV

        Regex("(?:^|[^A-Z0-9])ICE(?:$|[^A-Z0-9])").containsMatchIn(rawUpper) ||
            key.contains("奇瑞燃油") || key.contains("燃油") || key.contains("瑞虎") || key.contains("TIGGO") ||
            key.contains("艾瑞泽") || key.contains("ARRIZO") || key.contains("探索06") ||
            key.contains("欧萌达") || key.contains("OMODA") ||
            key.contains("T18") || key.contains("T26") || key.contains("T1E") || key.contains("T15") ||
            key.contains("T17") || key.contains("T19") || key.contains("T1C") || key.contains("T1D") ||
            key.contains("T1G") || key.contains("T13") || key.contains("T11") || key.contains("T21") ||
            key.contains("M1E") || key.contains("M1D") || key.contains("M1A") || key.contains("M16") ||
            key.contains("M1X") || key.contains("S15") ||
            Regex("(?:^|[^A-Z0-9])(?:15T|16T|20T|15L|16L|730DHB|7DCT|8AT|6MT|5MT|CVT|SQRF4J16|SQRF4J20|SQRE4T15|SQRE4G15)").containsMatchIn(rawUpper) -> PowertrainType.ICE

        else -> fallback
    }
}

private fun parsePositiveRawDouble(value: Any?): Boolean {
    val num = when (value) {
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    } ?: return false
    return num.isFinite() && num > 0.0 && num != 255.0 && num != 65535.0
}

/**
 * 综合实时车况、权限树与车型信息精准识别动力类型（PHEV 插混 / BEV 纯电 / ICE 燃油）：
 * - 过滤纯燃油车上报的 "0" 占位电量/电续航，严防纯油车（如瑞虎 8 PRO）被误判为插混；
 * - 过滤纯电车由 mileageSurplus 回退写入 fuelRangeKm 的续航值，严防纯电车被误判为带油箱插混；
 * - 保留 0% 亏电真实新能源车的正确判定（结合高压母线电压 >50V、充电权限与车型标识）。
 */
fun detectPowertrain(
    state: VehicleState,
    permissions: List<PermissionNode> = emptyList(),
    vehicle: VehicleInfo? = null,
): PowertrainType {
    val hint = vehicle?.let { inferPowertrainHintFromVehicle(it, PowertrainType.ICE) }
    val chargePerm = hasChargePermission(permissionTokens(permissions))
    val isLikelyIceVehicle = hint == PowertrainType.ICE || state.platform == PlatformKind.ZHIYUN_V0300

    val activeGunOrPower = state.acGunConnected ||
        state.dcGunConnected ||
        state.chargingPortOpen ||
        (state.dcStationPowerKw ?: 0.0) > 0.2 ||
        (state.remainingChargeMin ?: 0) in 1..2000
    val positiveSoc = (state.socPercent ?: 0) in 1..100
    val positiveEvRange = (state.evRangeDynKm ?: 0.0) in 0.5..2500.0 ||
        (state.evRangeWltcKm ?: 0.0) in 0.5..2500.0 ||
        (state.evRangeCltcKm ?: 0.0) in 0.5..2500.0
    val hvPackPresent = (state.packVoltageV ?: 0.0) > 50.0 ||
        (state.avgElecKwh100km ?: 0.0) in 1.0..80.0 ||
        (state.afterChargeKm ?: 0.0) in 0.5..50_000.0 ||
        (state.batteryTempC != null && (state.packVoltageV ?: 0.0) > 50.0)
    val bmsTrimmed = state.bmsState.trim().lowercase(Locale.ROOT)
    val validBmsState = bmsTrimmed.isNotEmpty() &&
        bmsTrimmed !in setOf("0", "255", "none", "null", "unknown")
    val zeroSocOnElectrifiedVehicle = state.socPercent == 0 && (
        chargePerm ||
            hint == PowertrainType.BEV ||
            hint == PowertrainType.PHEV
        )

    // 强新能源证据（高压母线/纯电续航/充电枪/充电权限）：即使车名带瑞虎/艾瑞泽，只要具备这些高压特征仍准确判为混动/纯电
    val strongElectricEvidence = activeGunOrPower ||
        positiveEvRange ||
        hvPackPresent ||
        chargePerm ||
        zeroSocOnElectrifiedVehicle

    // 智云老平台或已知纯油车型（如艾瑞泽 8 / 瑞虎 8 燃油版）常把 12V 低压蓄电池电量或发电状态填进 electricitySurplus / bmsState / chargingFlag，
    // 若无任何高压新能源证据，绝不能据此将纯油车误判为插混！
    val hasElectric = if (isLikelyIceVehicle && hint != PowertrainType.BEV && hint != PowertrainType.PHEV) {
        strongElectricEvidence
    } else {
        strongElectricEvidence || state.isCharging || positiveSoc || validBmsState
    }

    val positiveFuelPct = (state.fuelPercent ?: 0) in 1..100
    val positiveAvgFuel = (state.avgFuelL100km ?: 0.0) in 0.5..45.0
    val positiveAfterOil = (state.afterOilKm ?: 0.0) in 0.5..50_000.0
    val rawExplicitFuelMileage = state.rawRedacted.isNotEmpty() && (
        parsePositiveRawDouble(state.rawRedacted["fuelMileage"]) ||
            parsePositiveRawDouble(state.rawRedacted["vcuFuelWltc"])
        )
    val evMaxRange = maxOf(
        state.evRangeDynKm ?: 0.0,
        state.evRangeWltcKm ?: 0.0,
        state.evRangeCltcKm ?: 0.0,
    )
    // 无电驱动时或 rawRedacted 为空（如本地缓存/演示态）时，仅在非纯电回退场景下采用 fuelRangeKm
    val nonFallbackFuelRange = (state.fuelRangeKm ?: 0.0) in 0.5..3000.0 && (
        !hasElectric ||
            (
                state.rawRedacted.isEmpty() && (
                    state.fuelPercent != null ||
                        state.avgFuelL100km != null ||
                        state.afterOilKm != null ||
                        ((state.totalRangeKm ?: 0.0) > evMaxRange + 20.0)
                    )
                )
        )
    val emptyTankOnFuelVehicle = state.fuelPercent == 0 &&
        hint != PowertrainType.BEV &&
        (
            rawExplicitFuelMileage ||
                nonFallbackFuelRange ||
                positiveAvgFuel ||
                state.engineRunning != null ||
                hint == PowertrainType.PHEV
            )

    val hasFuel = positiveFuelPct ||
        positiveAvgFuel ||
        positiveAfterOil ||
        rawExplicitFuelMileage ||
        nonFallbackFuelRange ||
        emptyTankOnFuelVehicle

    return when {
        hasElectric && hasFuel -> PowertrainType.PHEV
        hasElectric -> PowertrainType.BEV
        hasFuel -> PowertrainType.ICE
        else -> hint ?: PowertrainType.ICE
    }
}

/**
 * 根据用户偏好的续航口径从 VehicleState 取出最匹配的纯电续航。
 */
fun VehicleState.preferredEvRangeKm(standard: RangeStandard): Double? = when (standard) {
    RangeStandard.Dynamic -> evRangeDynKm ?: evRangeWltcKm ?: evRangeCltcKm
    RangeStandard.Wltc -> evRangeWltcKm ?: evRangeDynKm ?: evRangeCltcKm
    RangeStandard.Cltc -> evRangeCltcKm ?: evRangeWltcKm ?: evRangeDynKm
}

/**
 * 返回当前车况实际命中的纯电续航口径（若车端未上报用户所选口径，返回实际回退到的口径，确保标签与数值一致）。
 */
fun VehicleState.resolvedEvRangeStandard(preferred: RangeStandard): RangeStandard = when (preferred) {
    RangeStandard.Dynamic -> when {
        evRangeDynKm != null -> RangeStandard.Dynamic
        evRangeWltcKm != null -> RangeStandard.Wltc
        evRangeCltcKm != null -> RangeStandard.Cltc
        else -> preferred
    }
    RangeStandard.Wltc -> when {
        evRangeWltcKm != null -> RangeStandard.Wltc
        evRangeDynKm != null -> RangeStandard.Dynamic
        evRangeCltcKm != null -> RangeStandard.Cltc
        else -> preferred
    }
    RangeStandard.Cltc -> when {
        evRangeCltcKm != null -> RangeStandard.Cltc
        evRangeWltcKm != null -> RangeStandard.Wltc
        evRangeDynKm != null -> RangeStandard.Dynamic
        else -> preferred
    }
}

/**
 * 计算界面展示的主续航数值（插混优先综合续航并随 WLTC/CLTC 口径同步更新，纯电优先对应口径电续航，燃油优先油续航）。
 */
fun VehicleState.primaryRangeKm(
    powertrain: PowertrainType,
    standard: RangeStandard,
): Int? = when (powertrain) {
    PowertrainType.PHEV -> {
        val positiveTotal = totalRangeKm?.takeIf { it > 0.0 }
        when (standard) {
            RangeStandard.Dynamic -> {
                positiveTotal
                    ?: ((preferredEvRangeKm(standard) ?: 0.0) + (fuelRangeKm ?: 0.0)).takeIf { it > 0.0 }
                    ?: preferredEvRangeKm(standard)
                    ?: fuelRangeKm
                    ?: totalRangeKm
            }
            RangeStandard.Wltc, RangeStandard.Cltc -> {
                val ev = preferredEvRangeKm(standard)
                val fuel = fuelRangeKm
                if (ev != null && fuel != null) ev + fuel
                else positiveTotal ?: ev ?: fuel ?: totalRangeKm
            }
        }
    }
    PowertrainType.BEV -> preferredEvRangeKm(standard) ?: totalRangeKm
    PowertrainType.ICE -> fuelRangeKm ?: totalRangeKm
}?.roundToInt()

enum class WidgetSurfaceStyle(val label: String) {
    Showroom("展厅实底"),
    LiquidGlass("液态玻璃"),
    PureTransparent("纯透浮空"),
}

enum class WidgetTextTone(val label: String) {
    Auto("跟随系统"),
    Light("纯白文字"),
    Dark("深墨文字"),
}

@Immutable
data class RuiUserSettings(
    val confirmHighRiskActions: Boolean = false,
    val rangeStandard: RangeStandard = RangeStandard.Dynamic,
    val includeLocation: Boolean = true,
    val widgetAutoSyncActive: Boolean = true,
    val widgetRefreshMinutes: Int = 30,
    val widgetSlots: List<QuickControlSlot> = listOf(
        QuickControlSlot.LockToggle,
        QuickControlSlot.Climate,
        QuickControlSlot.Windows,
        QuickControlSlot.Tailgate,
    ),
    val widgetSurfaceStyle: WidgetSurfaceStyle = WidgetSurfaceStyle.Showroom,
    val widgetOpacityPercent: Int = 100,
    val widgetTextTone: WidgetTextTone = WidgetTextTone.Auto,
    val demoPowertrain: PowertrainType = PowertrainType.PHEV,
    val themeMode: ThemeMode = ThemeMode.Dark,
    val colorPaletteMode: ColorPaletteMode = ColorPaletteMode.BrandTitanium,
    val pureBlackDark: Boolean = false,
    val heroBackdropMode: HeroBackdropMode = HeroBackdropMode.ModelName,
    val carPaint: CarPaintStyle = CarPaintStyle.ObsidianBlack,
    val carHeroDisplayMode: CarHeroDisplayMode = CarHeroDisplayMode.DriveInMotion,
    val homeMapStyle: HomeMapStyle = HomeMapStyle.ShowroomSlate,
    val customVehicleNames: Map<String, String> = emptyMap(),
    val seatLayoutOverrides: Map<String, SeatLayoutOverride> = emptyMap(),
    val deniedSeatChannels: Map<String, Set<String>> = emptyMap(),
    val carModelOverrides: Map<String, CarModelPreset> = emptyMap(),
    val startupPermissionPrompted: Boolean = false,
    val acceptedDisclaimerVersion: Int = 0,
    val dismissedAnnouncementIds: Set<String> = emptySet(),
)

@Immutable
data class ControlProgressState(
    val actionLabel: String = "",
    val phase: ControlEventType? = null,
    val message: String = "",
    val elapsedMs: Long = 0L,
    val ticket: CommandTicket? = null,
    val uncertain: Boolean = false,
    val inProgress: Boolean = false,
) {
    val canQueryReceipt: Boolean get() = uncertain && ticket?.canQueryReceipt == true
    val isVisible: Boolean get() = actionLabel.isNotBlank() && (inProgress || message.isNotBlank() || uncertain)
}

@Immutable
data class EnergyChartPoint(
    val label: String,
    val value: Float,
)

/**
 * 当前车辆是否已开通云端远程控车（支持第 3 代 NTSP 与 SDK 1.4.0 原生第 2 代 DTSP 平台）。
 */
val VehicleInfo.isRemoteControlSupported: Boolean
    get() = supportControl && (platform == PlatformKind.NTSP_V3 || platform == PlatformKind.LEGACY_TSP_V2)

@Immutable
data class RuiUiState(
    val isInitialized: Boolean = false,
    val isLoggedIn: Boolean = false,
    val isDemoMode: Boolean = true,
    val accountPhoneMasked: String = "",
    val accountRevision: Long = 0L,
    val accountProfile: RuiAccountProfile? = null,
    val vehicles: List<VehicleInfo> = emptyList(),
    val selectedVehicle: VehicleInfo? = null,
    val vehicleState: VehicleState? = null,
    val powertrain: PowertrainType = PowertrainType.PHEV,
    val permissions: List<PermissionNode> = emptyList(),
    val isRefreshing: Boolean = false,
    val controlProgress: ControlProgressState = ControlProgressState(),
    val rateLimitRemainingSec: Long = 0L,
    val bannerMessage: String? = null,
    val settings: RuiUserSettings = RuiUserSettings(),
    val cabinComfort: CabinComfortState = CabinComfortState(),
    val cabinCapabilities: CabinCapabilities = CabinCapabilities(),
    val controlCapabilities: VehicleControlCapabilities = VehicleControlCapabilities(),
    val sdkCapabilities: VehicleCapabilities? = null,
    val energyHistory: List<EnergyChartPoint> = emptyList(),
    val chargingCurveKw: List<EnergyChartPoint> = emptyList(),
) {
    val canRemoteControl: Boolean
        get() = isDemoMode || (selectedVehicle?.isRemoteControlSupported == true)
}

/**
 * 奇瑞 NTSP / 智云云端接口常见内部研发代号 → 官方正式车型名称映射表。
 * 例如风云 A9L 实车接口常下发 "E01_普通_2023 车型..."，瑞虎 8 PRO 常下发 "T18FL3_普通_2022 车型..."。
 */
private val CHERY_INTERNAL_CODE_MAP: Map<String, String> = mapOf(
    // 风云 / 星纪元高端新能源
    "E01" to "风云 A9L",
    "E01PHEV" to "风云 A9L",
    "E01REEV" to "风云 A9L",
    "E02" to "风云 A9",
    "E03" to "星纪元 ES",
    "E03REEV" to "星纪元 ES",
    "E03BEV" to "星纪元 ES",
    "E0Y" to "星纪元 ET",
    "E0YREEV" to "星纪元 ET",
    "E0YBEV" to "星纪元 ET",
    "E05" to "星途 ET5",
    "T28" to "风云 T9",
    "T28PHEV" to "风云 T9",
    "T28L" to "风云 T9L",
    "T36" to "风云 T10",
    "T36PHEV" to "风云 T10",
    "M1EPHEV" to "风云 A8",
    "M1ECDM" to "风云 A8",
    "M1EL" to "风云 A8L",
    "M1ELPHEV" to "风云 A8L",
    "M1ELCDM" to "风云 A8L",
    "T1EJPHEV" to "风云 T6",
    "T1EJCDM" to "风云 T6",
    // 星途燃油 / 混动家族
    "M36T" to "星途揽月",
    "M36TFL" to "星途揽月",
    "M36TPHEV" to "星途揽月 C-DM",
    "M36TCDM" to "星途揽月 C-DM",
    "M38T" to "星途瑶光",
    "M38TPHEV" to "星途瑶光 C-DM",
    "M38TCDM" to "星途瑶光 C-DM",
    "M31T" to "星途凌云",
    "M31TFL" to "星途凌云",
    "M31TFL2" to "星途凌云",
    "T1CFL" to "星途追风",
    // 捷途 / 山海家族
    "T1P" to "捷途山海 T2",
    "T1PPHEV" to "捷途山海 T2",
    "T1PCDM" to "捷途山海 T2",
    "T1J" to "捷途旅行者",
    "T1JFL" to "捷途旅行者",
    "T2J" to "捷途山海 T1",
    "F01" to "捷途 X70 PLUS",
    "F01FL" to "捷途 X70 PLUS",
    "X70PLUS" to "捷途 X70 PLUS",
    "X70L" to "捷途 X70L",
    "X90PRO" to "全新捷途 X90",
    "X90PLUS" to "全新捷途 X90",
    "X90" to "全新捷途 X90",
    "T1DFL" to "捷途大圣",
    "X-1" to "捷途大圣",
    // 瑞虎 9 / 瑞虎 8 家族（长代号优先）
    "T26X" to "瑞虎 9X",
    "T26PHEV" to "瑞虎 9 C-DM",
    "T26CDM" to "瑞虎 9 C-DM",
    "T26FL" to "瑞虎 9",
    "T26" to "瑞虎 9",
    "T26J" to "瑞虎 9",
    "M36" to "瑞虎 9",
    "T18FL3" to "瑞虎 8 PRO",
    "T18FL3C" to "瑞虎 8 PRO",
    "T18FL3E" to "瑞虎 8 PRO",
    "T18FL3PHEV" to "瑞虎 8 PRO",
    "T18PRO" to "瑞虎 8 PRO",
    "T18P" to "瑞虎 8 PRO",
    "T18FL4" to "瑞虎 8 PLUS",
    "T18FL2" to "瑞虎 8 PLUS",
    "T18PLUS" to "瑞虎 8 PLUS",
    "T1D" to "瑞虎 8 PLUS",
    "T18D" to "瑞虎 8L",
    "T18L" to "瑞虎 8L",
    "T18FL" to "瑞虎 8",
    "T18C" to "瑞虎 8",
    "T18" to "瑞虎 8",
    // 瑞虎 7 / 探索 06 / 欧萌达 / 瑞虎 5x / 瑞虎 5 / 瑞虎 3 家族
    "T1EJ" to "探索 06",
    "T1EJFL" to "探索 06",
    "T1EFL" to "瑞虎 7 PLUS",
    "T1EFL2" to "瑞虎 7 PLUS",
    "T1EFL3" to "瑞虎 7 PLUS",
    "T1EPLUS" to "瑞虎 7 PLUS",
    "T1GC" to "瑞虎 7 PLUS",
    "T1E" to "瑞虎 7",
    "T15" to "瑞虎 7",
    "T15FL" to "瑞虎 7",
    "T1G" to "瑞虎 7",
    "T1C" to "欧萌达",
    "T19C" to "瑞虎 5x",
    "T19FL" to "瑞虎 5x",
    "T19" to "瑞虎 5x",
    "T17" to "瑞虎 5x",
    "T17FL" to "瑞虎 5x",
    "T21" to "瑞虎 5",
    "T21FL" to "瑞虎 5",
    "T13" to "瑞虎 3x",
    "T13FL" to "瑞虎 3x",
    "S15" to "瑞虎 3x",
    "A13T" to "瑞虎 3x",
    "T11" to "瑞虎 3",
    "T11FL" to "瑞虎 3",
    // 艾瑞泽家族
    "M1EPRO" to "艾瑞泽 8 PRO",
    "M1EFL" to "艾瑞泽 8 PRO",
    "M1E" to "艾瑞泽 8",
    "M16" to "艾瑞泽 7",
    "A16" to "艾瑞泽 7",
    "M1D" to "艾瑞泽 5 PLUS",
    "M1DFL" to "艾瑞泽 5 PLUS",
    "M1A" to "艾瑞泽 5",
    "M1AFL" to "艾瑞泽 5",
    "M1X" to "艾瑞泽 5",
    "A19" to "艾瑞泽 5",
    "A13" to "艾瑞泽 5",
    // QQ / 奇瑞新能源 / iCAR
    "S51" to "QQ 小蚂蚁",
    "EQ1" to "QQ 小蚂蚁",
    "EC1" to "QQ 冰淇淋",
    "S61" to "奇瑞大蚂蚁",
    "EQ5" to "奇瑞大蚂蚁",
    "S56" to "iCAR 03",
)

private val CHERY_INTERNAL_CODE_PREFIXES: List<Pair<String, String>> =
    CHERY_INTERNAL_CODE_MAP.entries
        .sortedByDescending { it.key.length }
        .map { it.key to it.value }

private fun lookupCheryInternalCode(rawToken: String): String? {
    val compact = rawToken.uppercase(Locale.ROOT).replace("-", "")
    CHERY_INTERNAL_CODE_MAP[compact]?.let { return it }
    // 先剥离纯 MY 后缀（如 T26MY -> T26「瑞虎 9」，避免 26MY 误吞型号两位数字）
    if (compact.endsWith("MY") && compact.length > 2) {
        CHERY_INTERNAL_CODE_MAP[compact.removeSuffix("MY")]?.let { return it }
    }
    // 再剥离云端直连的年款标记（如 T18FL323MY -> T18FL3、M1E26MY -> M1E、M1E24MYPHEV -> M1EPHEV）
    val withoutModelYear = compact.replace(Regex("(?:20)?\\d{2}MY"), "")
    if (withoutModelYear.isNotEmpty() && withoutModelYear != compact) {
        CHERY_INTERNAL_CODE_MAP[withoutModelYear]?.let { return it }
    }
    // 兼容带动力后缀的衍生工程代号（如 T28PHEV / T36CDM / M1E26MYICE，先精确匹配再剥离后缀，避免 M1EPHEV 误落到 M1E）
    val strippedPowertrain = withoutModelYear.replace(Regex("(?:PHEV|REEV|BEV|CDM|ICE|EV|HEV|MHEV|DPI)$"), "")
    if (strippedPowertrain.isNotEmpty() && strippedPowertrain != withoutModelYear) {
        CHERY_INTERNAL_CODE_MAP[strippedPowertrain]?.let { return it }
    }
    val candidate = strippedPowertrain.ifEmpty { withoutModelYear }
    if (candidate.length >= 4) {
        CHERY_INTERNAL_CODE_PREFIXES.firstOrNull { (code, _) ->
            code.length >= 4 && candidate.startsWith(code)
        }?.let { return it.second }
    }
    return null
}

/**
 * 解析车辆最终展示名称：优先使用车主自定义车名，其次自动映射内部代号并精简正式车型名。
 */
fun resolveVehicleDisplayName(
    vehicle: VehicleInfo?,
    customNames: Map<String, String> = emptyMap(),
    fallback: String = "奇瑞车辆",
): String {
    if (vehicle != null) {
        val custom = customNames[vehicle.vinKey]?.trim()
        if (!custom.isNullOrEmpty()) return custom
    }
    return extractVehicleModelName(vehicle?.vehicleName, fallback = fallback)
}

/**
 * ISO 3779 车架号（VIN）第 10 位（0-based index 9）年款码解码（仅限内存计算，绝不落盘或打印明文 VIN）。
 */
private val VIN_MODEL_YEAR_CODE_MAP: Map<Char, Int> = mapOf(
    'F' to 2015,
    'G' to 2016,
    'H' to 2017,
    'J' to 2018,
    'K' to 2019,
    'L' to 2020,
    'M' to 2021,
    'N' to 2022,
    'P' to 2023,
    'R' to 2024,
    'S' to 2025,
    'T' to 2026,
    'V' to 2027,
    'W' to 2028,
    'X' to 2029,
    'Y' to 2030,
)

internal fun decodeVinModelYear(vin: String?): Int? {
    val clean = vin?.trim()?.uppercase(Locale.ROOT).orEmpty()
    if (clean.length != 17 || clean.contains('*') || clean.startsWith("DEMO")) return null
    return VIN_MODEL_YEAR_CODE_MAP[clean[9]]
}

/**
 * 精准提取车辆年款（如 `2025` / `2026`）：
 * 1. 优先识别商用年款标注（如 `2026款`、`25款`、`M1E26MY`、`T18FL323MY`、`2025年款`）；
 * 2. 若云端仅下发工程立项年（如 `E01_普通_2023车型年`）而实车 17 位 VIN 第 10 位给出更新的生产年款（如 `S -> 2025`），以实车 VIN 年款为准；
 * 3. 若名称无显式年款，则回退使用 ISO 3779 VIN 第 10 位年款码。
 */
fun extractVehicleModelYear(
    rawName: String?,
    vin: String? = null,
): Int? {
    val text = rawName?.trim().orEmpty()
    val vinYear = decodeVinModelYear(vin)
    if (text.isEmpty()) return vinYear

    // 1A. 显式 4 位商用年款（如「2026款」「2025年款」「2025MY」）
    val commercial4 = Regex("(20[12][0-9])\\s*(?:款|年款|MY\\b)", RegexOption.IGNORE_CASE)
        .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf { it in 2015..2030 }
    if (commercial4 != null) return commercial4

    // 1B. 工程代号直连 MY 年款（如「M1E26MY」「T18FL323MY_16T」「M1E24MYPHEV」「25MY」；
    //     排除 T26MY / T18MY / T28MY 等「单字母+两位车型号+MY」，防止把车型号数字 26 误认作 2026 款）
    val myMatch = Regex("([A-Za-z0-9]*)([12][0-9])MY(?=$|[^A-Za-z]|PHEV|REEV|BEV|CDM|ICE|EV)", RegexOption.IGNORE_CASE)
        .find(text)
    val myShort = myMatch?.let { m ->
        val prefix = m.groupValues[1]
        val isModelCodeWithBareMy = prefix.length == 1 && prefix[0].isLetter()
        if (isModelCodeWithBareMy) null
        else m.groupValues[2].toIntOrNull()?.let { 2000 + it }?.takeIf { it in 2015..2030 }
    }
    if (myShort != null) return myShort

    // 1C. 简称年款（如「25款」「26款」）
    val shortKuan = Regex("(?<!\\d)([12][0-9])\\s*款")
        .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.let { 2000 + it }
        ?.takeIf { it in 2015..2030 }
    if (shortKuan != null) return shortKuan

    // 2. 工程立项年（如「E01_普通_2023 车型」「E01_普通_2023车型年」「T18FL3_普通_2022」）：
    //    若实车 17 位 VIN 第 10 位给出更新的生产年款，优先以实车 VIN 年款为准，避免新上市车误显旧立项年
    val projectYear = Regex("(?:_|\\s)(20[12][0-9])(?:\\s*车型年?|\\s*$)")
        .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf { it in 2015..2030 }
        ?: Regex("(20[12][0-9])\\s*车型年?")
            .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 2015..2030 }
    if (projectYear != null) {
        return if (vinYear != null && vinYear > projectYear) vinYear else projectYear
    }

    // 3. 兜底：4 位年份词或 VIN 第 10 位
    val bareYear = Regex("(?<!\\d)(20[12][0-9])(?!\\d)")
        .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf { it in 2015..2030 }
    return if (bareYear != null) {
        if (vinYear != null && vinYear > bareYear && isInternalCodeLikeName(text)) vinYear else bareYear
    } else {
        vinYear
    }
}

/**
 * 车辆精准识别结果（精简正式型号 + 识别年款 + 自动匹配的官网车图预设）。
 */
@Immutable
data class RuiVehicleIdentity(
    val modelName: String,
    val modelYear: Int?,
    val autoMatchedPreset: CarModelPreset,
) {
    val labelWithYear: String
        get() = if (modelYear != null) "${modelYear}款 $modelName" else modelName
}

fun resolveVehicleIdentity(
    vehicle: VehicleInfo?,
    customNames: Map<String, String> = emptyMap(),
    fallback: CarModelPreset = CarModelPreset.FulwinA9L,
): RuiVehicleIdentity {
    val modelName = resolveVehicleDisplayName(vehicle, customNames)
    val year = extractVehicleModelYear(vehicle?.vehicleName, vehicle?.vin)
        ?: extractVehicleModelYear(vehicle?.vehicleTypeId, vehicle?.vin)
    val preset = resolveCarModelPreset(
        vehicle = vehicle,
        customNames = customNames,
        modelOverrides = emptyMap(),
        fallback = fallback,
    )
    return RuiVehicleIdentity(
        modelName = modelName,
        modelYear = year,
        autoMatchedPreset = preset,
    )
}

internal fun matchCarModelPresetOrNull(
    rawName: String?,
    modelYear: Int? = extractVehicleModelYear(rawName),
): CarModelPreset? {
    val raw = rawName?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val extracted = extractVehicleModelName(raw, fallback = "")
    val key = "$extracted|$raw"
        .uppercase(Locale.ROOT)
        .replace(Regex("[\\s\\-_·]+"), "")

    return when {
        // 风云序列（长后缀优先；严防老瑞虎 3 工程代号 T11 误匹配风云 T11）
        key.contains("A9L") -> CarModelPreset.FulwinA9L
        key.contains("风云A9") || key.contains("风云9") -> CarModelPreset.FulwinA9
        key.contains("风云T11") || key.contains("FULWINT11") -> CarModelPreset.FulwinT11
        key.contains("T9L") -> CarModelPreset.FulwinT9L
        (key.contains("风云T9") || key.contains("FULWINT9")) &&
            (key.contains("长续航") || key.contains("220") || key.contains("210") || (modelYear != null && modelYear >= 2026)) ->
            CarModelPreset.FulwinT9LongRange
        key.contains("T9长续航") -> CarModelPreset.FulwinT9LongRange
        key.contains("风云T9") || key.contains("FULWINT9") -> CarModelPreset.FulwinT9
        key.contains("风云T7") || key.contains("FULWINT7") -> CarModelPreset.FulwinT7
        key.contains("风云A8L") -> CarModelPreset.Arrizo8Pro
        key.contains("风云A8") -> CarModelPreset.Arrizo8
        key.contains("风云T10") -> CarModelPreset.FulwinT11
        key.contains("风云T8") -> CarModelPreset.FulwinT9
        key.contains("风云T6") -> CarModelPreset.FulwinT7

        // 星途 · 星纪元序列（专属官网实车图，独立于瑞虎）
        key.contains("星纪元ES") || key.contains("STERRES") || key.contains("EXLANTIXES") -> CarModelPreset.XingjiyuanES
        key.contains("星纪元ET") || key.contains("STERRET") || key.contains("EXLANTIXET") -> CarModelPreset.XingjiyuanET
        key.contains("星途ET5") || key.contains("EXEEDET5") -> CarModelPreset.ExeedEt5
        key.contains("揽月") || key.contains("LANYUE") || key.contains("EXEEDVX") -> CarModelPreset.ExeedLanyueCdm
        key.contains("瑶光") && (key.contains("CDM") || key.contains("PHEV") || key.contains("电混") || key.contains("插混")) ->
            CarModelPreset.ExeedYaoguangCdm
        key.contains("瑶光") || key.contains("YAOGUANG") || key.contains("EXEEDRX") -> CarModelPreset.ExeedYaoguang
        key.contains("凌云") || key.contains("LINGYUN") || key.contains("EXEEDTXL") -> CarModelPreset.ExeedLingyun

        // 捷途 · 山海序列（专属官网实车图）
        (key.contains("旅行者") && (key.contains("CDM") || key.contains("PHEV") || key.contains("混动"))) ||
            key.contains("山海T2") || key.contains("SHANHAIT2") -> CarModelPreset.JetourTravelerCdm
        key.contains("旅行者") || key.contains("TRAVELER") -> CarModelPreset.JetourTraveler
        key.contains("山海T1") || key.contains("SHANHAIT1") -> CarModelPreset.JetourShanhaiT1
        key.contains("山海L7") || key.contains("山海L9") || key.contains("山海L6") || key.contains("SHANHAIL") ->
            CarModelPreset.JetourShanhaiL7Plus
        key.contains("自由者") || key.contains("FREEDOM") -> CarModelPreset.JetourFreedom
        key.contains("X70L") -> CarModelPreset.JetourX70L
        key.contains("X70") -> CarModelPreset.JetourX70Plus
        key.contains("X90") || key.contains("X95") -> CarModelPreset.JetourX90
        key.contains("大圣") || key.contains("DASHING") -> CarModelPreset.JetourDasheng

        // 瑞虎序列（结合年款与细分子型号精准匹配，严防 瑞虎8 PRO / 第五代瑞虎8 误落老款）
        key.contains("瑞虎9X") || key.contains("TIGGO9X") -> CarModelPreset.Tiggo9X
        key.contains("瑞虎9") || key.contains("TIGGO9") -> CarModelPreset.Tiggo9
        key.contains("瑞虎8PRO") || key.contains("TIGGO8PRO") -> CarModelPreset.Tiggo8Pro
        key.contains("瑞虎8PLUS") || key.contains("TIGGO8PLUS") || key.contains("瑞虎8L") || key.contains("TIGGO8L") -> CarModelPreset.Tiggo8Plus
        key.contains("瑞虎8") && key.contains("豹") -> CarModelPreset.Tiggo8Leopard
        key.contains("瑞虎8") && (key.contains("虎款") || key.contains("第五代") || (modelYear != null && modelYear >= 2026 && !key.contains("卓越"))) ->
            CarModelPreset.Tiggo8Tiger
        key.contains("瑞虎8") || key.contains("TIGGO8") -> CarModelPreset.Tiggo8Zhuoyue
        key.contains("瑞虎7L") || key.contains("TIGGO7L") -> CarModelPreset.Tiggo7L
        key.contains("瑞虎7PLUS") || key.contains("TIGGO7PLUS") || key.contains("欧萌达") || key.contains("OMODA") -> CarModelPreset.Tiggo7Plus
        (key.contains("瑞虎7") && key.contains("高能")) || key.contains("探索06") -> CarModelPreset.Tiggo7Gaoneng
        key.contains("瑞虎7") || key.contains("TIGGO7") -> CarModelPreset.Tiggo7
        (key.contains("瑞虎5") && key.contains("运动")) -> CarModelPreset.Tiggo5Yundong
        (key.contains("瑞虎5") && key.contains("卓越")) || key.contains("瑞虎3X") || key.contains("TIGGO3X") -> CarModelPreset.Tiggo5xZhuoyue
        key.contains("瑞虎5X") || key.contains("TIGGO5X") -> CarModelPreset.Tiggo5x
        key.contains("瑞虎5") || key.contains("TIGGO5") || key.contains("瑞虎3") || key.contains("TIGGO3") -> CarModelPreset.Tiggo5Yundong

        // 艾瑞泽序列
        key.contains("艾瑞泽8PRO") || key.contains("ARRIZO8PRO") -> CarModelPreset.Arrizo8Pro
        key.contains("艾瑞泽8") || key.contains("ARRIZO8") -> CarModelPreset.Arrizo8
        key.contains("艾瑞泽7") || key.contains("ARRIZO7") -> CarModelPreset.Arrizo7
        key.contains("艾瑞泽5") || key.contains("艾瑞泽GX") || key.contains("艾瑞泽3") || key.contains("ARRIZO5") || key.contains("ARRIZOGX") -> CarModelPreset.Arrizo5

        // QQ 新能源序列
        key.contains("QQ3") -> CarModelPreset.Qq3
        key.contains("大蚂蚁") || key.contains("EQ5") -> CarModelPreset.FulwinT7
        key.contains("小蚂蚁") || key.contains("XIAOMAYI") || key.contains("EQ1") -> CarModelPreset.QqXiaoMaYi
        key.contains("多米") || key.contains("DUOMI") -> CarModelPreset.QqDuoMi
        key.contains("冰淇淋") || key.contains("BINGQILIN") || key.contains("ICECREAM") -> CarModelPreset.QqBingQiLin

        // 演示车型按动力类型自动映射代表官方车图
        key.contains("奇瑞纯电") -> CarModelPreset.XingjiyuanES
        key.contains("奇瑞燃油") -> CarModelPreset.Tiggo9
        else -> null
    }
}

/**
 * 根据车名或奇瑞内部研发代号自动匹配官网实车图预设。
 */
fun matchCarModelPreset(
    rawName: String?,
    fallback: CarModelPreset = CarModelPreset.FulwinA9L,
    modelYear: Int? = extractVehicleModelYear(rawName),
): CarModelPreset = matchCarModelPresetOrNull(rawName, modelYear) ?: fallback

/**
 * 解析当前车辆应使用的官网实车图预设：优先用户单车手动指定，其次结合年款与车名/内部代号/车型编码精准匹配，再尝试自定义车名。
 */
fun resolveCarModelPreset(
    vehicle: VehicleInfo?,
    customNames: Map<String, String> = emptyMap(),
    modelOverrides: Map<String, CarModelPreset> = emptyMap(),
    fallback: CarModelPreset = CarModelPreset.FulwinA9L,
): CarModelPreset {
    if (vehicle != null) {
        modelOverrides[vehicle.vinKey]?.let { return it }
        val year = extractVehicleModelYear(vehicle.vehicleName, vehicle.vin)
            ?: extractVehicleModelYear(vehicle.vehicleTypeId, vehicle.vin)
        matchCarModelPresetOrNull(vehicle.vehicleName, year)?.let { return it }
        matchCarModelPresetOrNull(vehicle.vehicleTypeId, year)?.let { return it }
        matchCarModelPresetOrNull(customNames[vehicle.vinKey], year)?.let { return it }
    }
    return fallback
}

private val DETAIL_MODEL_NAME_KEYS: Set<String> = setOf(
    "seriesname",
    "vehicleseriesname",
    "carseriesname",
    "carseries",
    "modelname",
    "vehiclemodelname",
    "carmodelname",
    "carmodel",
    "vehiclemodel",
    "brandmodel",
    "vehiclebrandmodel",
    "standardname",
    "vehicletypename",
    "cartypename",
    "cartype",
    "vehicletype",
    "carstyle",
    "carstylename",
    "vehiclestylename",
    "modeldesc",
    "vehiclename",
    "carname",
    "series",
    "model",
)

private val DETAIL_MODEL_YEAR_KEYS: Set<String> = setOf(
    "modelyear",
    "caryear",
    "vehicleyear",
    "vehiclemodelyear",
    "seriesyear",
    "yearmodel",
    "year",
    "carstyleyear",
)

private val SPECIFIC_CAR_PRESETS: Set<CarModelPreset> = setOf(
    CarModelPreset.FulwinA9L,
    CarModelPreset.FulwinT11,
    CarModelPreset.FulwinT9L,
    CarModelPreset.FulwinT9LongRange,
    CarModelPreset.Tiggo9X,
    CarModelPreset.Tiggo8Pro,
    CarModelPreset.Tiggo8Plus,
    CarModelPreset.Tiggo8Tiger,
    CarModelPreset.Tiggo8Leopard,
    CarModelPreset.Tiggo7L,
    CarModelPreset.Tiggo7Plus,
    CarModelPreset.Tiggo7Gaoneng,
    CarModelPreset.Tiggo5Yundong,
    CarModelPreset.Tiggo5xZhuoyue,
    CarModelPreset.Arrizo8Pro,
    CarModelPreset.XingjiyuanES,
    CarModelPreset.XingjiyuanET,
    CarModelPreset.ExeedEt5,
    CarModelPreset.ExeedLanyueCdm,
    CarModelPreset.ExeedYaoguangCdm,
    CarModelPreset.ExeedYaoguang,
    CarModelPreset.ExeedLingyun,
    CarModelPreset.JetourTraveler,
    CarModelPreset.JetourTravelerCdm,
    CarModelPreset.JetourShanhaiT1,
    CarModelPreset.JetourShanhaiL7Plus,
    CarModelPreset.JetourFreedom,
    CarModelPreset.JetourX70Plus,
    CarModelPreset.JetourX70L,
    CarModelPreset.JetourX90,
    CarModelPreset.JetourDasheng,
)

private fun isInternalCodeLikeName(rawName: String?): Boolean {
    val trimmed = rawName?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    return Regex("^[A-Za-z][A-Za-z0-9\\-]{1,11}(?:[_\\s].*)?$").matches(trimmed) &&
        !trimmed.contains(Regex("[\\u4E00-\\u9FFF]"))
}

private val GENERIC_VEHICLE_NAME_REGEX = Regex("^(?:奇瑞|智云|我的)?(?:汽车|车辆|爱车)(?:\\s*#?\\d+)?$")

private fun modelSpecificityScore(rawName: String?): Int {
    val trimmed = rawName?.trim().orEmpty()
    if (trimmed.isEmpty()) return 0
    if (trimmed in setOf("奇瑞车辆", "奇瑞汽车", "奇瑞", "未知车型", "智云车辆") ||
        GENERIC_VEHICLE_NAME_REGEX.matches(trimmed)
    ) {
        return 0
    }
    val preset = matchCarModelPresetOrNull(trimmed)
    return when {
        preset in SPECIFIC_CAR_PRESETS -> 3
        preset != null -> 2
        trimmed.contains(Regex("[\\u4E00-\\u9FFF]")) -> 1
        else -> 0
    }
}

/**
 * 从奇瑞云端 detail-simple / tspVehicleInfo 响应载荷中提取最具辨识度的官方车系/车型名并保留显式年款（如「2025款 瑞虎8 PRO」）。
 */
fun extractBestModelNameFromDetailPayload(payload: Any?): String? {
    val candidates = mutableListOf<String>()
    var explicitYear: Int? = null
    fun walk(node: Any?, depth: Int) {
        if (node == null || depth > 4) return
        when (node) {
            is Map<*, *> -> {
                for ((k, v) in node) {
                    val key = k?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    if (key in DETAIL_MODEL_YEAR_KEYS && explicitYear == null) {
                        val y = Regex("(20[12][0-9])").find(v?.toString().orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()
                            ?: Regex("^([12][0-9])$").find(v?.toString()?.trim().orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { 2000 + it }
                        if (y != null && y in 2015..2030) explicitYear = y
                    }
                    if (v is String) {
                        val value = v.trim()
                        if (key in DETAIL_MODEL_NAME_KEYS && value.length in 2..64 && !value.startsWith("http")) {
                            candidates += value
                        }
                    } else if (v is Map<*, *> || v is Iterable<*>) {
                        walk(v, depth + 1)
                    }
                }
            }
            is Iterable<*> -> {
                for (item in node) walk(item, depth + 1)
            }
        }
    }
    walk(payload, 0)
    val best = candidates
        .distinct()
        .maxByOrNull { cand ->
            val score = modelSpecificityScore(cand)
            val humanBonus = if (!isInternalCodeLikeName(cand)) 2 else 0
            val yearBonus = if (extractVehicleModelYear(cand) != null) 1 else 0
            score * 10 + humanBonus + yearBonus
        }
        ?.takeIf { modelSpecificityScore(it) > 0 }
        ?: return null
    val hasYearAlready = extractVehicleModelYear(best) != null
    return if (!hasYearAlready && explicitYear != null) {
        "${explicitYear}款 $best"
    } else {
        best
    }
}

/**
 * 判断 detail-simple 返回的车系/车型名是否比列表接口原车名更准确（避免把已知子型号降级，并允许补齐缺失年款）。
 */
fun shouldUpgradeVehicleModelName(currentName: String?, candidateName: String?): Boolean {
    val cand = candidateName?.trim().orEmpty()
    if (cand.isEmpty()) return false
    val curScore = modelSpecificityScore(currentName)
    val candScore = modelSpecificityScore(cand)
    if (candScore > curScore) return true
    if (candScore >= 2 && candScore == curScore) {
        if (isInternalCodeLikeName(currentName) && !isInternalCodeLikeName(cand)) return true
        if (extractVehicleModelYear(currentName) == null && extractVehicleModelYear(cand) != null) return true
    }
    return false
}

/**
 * 从奇瑞接口返回的完整车名/内部代号中提取精简车型型号：
 * - 自动识别内部研发代号（如「E01_普通_2023 车型」→「风云 A9L」，「T18FL3_普通_2022 车型」→「瑞虎 8 PRO」）
 * - 自动精简商用长配置名（如「奇瑞风云A9L 2025款 260伯牙奢享版」→「风云 A9L」）
 */
fun extractVehicleModelName(rawName: String?, fallback: String = "奇瑞车辆"): String {
    val trimmed = rawName?.trim().orEmpty()
    if (trimmed.isEmpty()) return fallback

    // 0. 识别奇瑞云端返回的内部研发代号格式（如 "E01_普通_2023 车型..." / "T18FL323MY_16T_730DHB_标准型" / "M1E26MY"）
    val codeHead = Regex("^([A-Za-z][A-Za-z0-9\\-]{1,20})(?:[_\\s].*)?$")
        .find(trimmed)
        ?.groupValues
        ?.getOrNull(1)
    if (codeHead != null) {
        if (codeHead.equals("E02", ignoreCase = true) &&
            (trimmed.contains("增程") || trimmed.contains("130HHC", ignoreCase = true) || trimmed.contains("六座") || trimmed.contains("6座"))
        ) {
            return "风云 T11"
        }
        lookupCheryInternalCode(codeHead)?.let { return it }
    }
    // 未知内部下划线工装串（如 "X99_普通_2023 车型"）剥离 "_普通" / "_20xx" / "车型" 噪音
    if (trimmed.contains('_')) {
        val firstSegment = trimmed.substringBefore('_').trim()
        if (firstSegment.isNotEmpty()) {
            lookupCheryInternalCode(firstSegment)?.let { return it }
            if (trimmed.contains("_普通") || Regex("_20\\d{2}").containsMatchIn(trimmed)) {
                return firstSegment
            }
        }
    }

    // 1. 去除括号备注、前置年款（如「2025款 瑞虎8 PRO」）与后置年款尾巴（如「瑞虎8 PRO 2025款 / 2026年 / 25款」）
    var cleaned = trimmed
        .replace('_', ' ')
        .replace(Regex("[（(][^）)]*[）)]"), " ")
        .replace(Regex("^(?:20\\d{2}|19\\d{2}|[12]\\d)\\s*[款年]\\s*"), "")
        .replace(Regex("(?:20\\d{2}|19\\d{2})\\s*[款年]?\\s*(?:车型|版)?.*$"), "")
        .replace(Regex("\\s+\\d{2}款.*$"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    // 2. 若以母品牌前缀开头且后接具体车系（排除“奇瑞纯电版/奇瑞燃油版/奇瑞汽车”以及“星途 ET5 / 捷途 X70”等纯字母数字代号），去掉母品牌前缀
    val brandPrefixes = listOf("奇瑞新能源", "奇瑞汽车", "奇瑞", "星途", "捷途")
    for (prefix in brandPrefixes) {
        if (cleaned.startsWith(prefix) && cleaned.length > prefix.length) {
            val rest = cleaned.removePrefix(prefix).trimStart(' ', '-', '·')
            val isSubBrandAlphaNumeric = (prefix == "星途" || prefix == "捷途") &&
                Regex("^[A-Za-z]{1,2}\\d.*").matches(rest)
            val isGenericTail = rest.startsWith("纯电") ||
                rest.startsWith("燃油") ||
                rest.startsWith("插混") ||
                rest.startsWith("汽车") ||
                rest.startsWith("车辆") ||
                isSubBrandAlphaNumeric ||
                rest.length < 2
            if (!isGenericTail) {
                cleaned = rest
                break
            }
        }
    }

    // 2.5 规范紧贴在数字后的 PRO/PLUS/MAX（如「瑞虎8PRO新能源」→「瑞虎8 PRO 新能源」，「艾瑞泽8Pro」→「艾瑞泽8 PRO」）
    cleaned = cleaned
        .replace(Regex("(?i)(\\d)(PRO|PLUS|MAX)(?![A-Za-z])")) { m ->
            "${m.groupValues[1]} ${m.groupValues[2].uppercase(Locale.ROOT)}"
        }
        .replace(Regex("(?i)(^|\\s)(PRO|PLUS|MAX)(?=[\\u4E00-\\u9FFF]|\\s|$)")) { m ->
            "${m.groupValues[1]}${m.groupValues[2].uppercase(Locale.ROOT)}"
        }
        .replace(Regex("(?i)(PRO|PLUS|MAX)([\\u4E00-\\u9FFF])")) { m ->
            "${m.groupValues[1].uppercase(Locale.ROOT)} ${m.groupValues[2]}"
        }
        .replace(Regex("\\s+"), " ")
        .trim()

    // 3. 按空格拆分并剔除配置版型、排量、纯电里程与驱式后缀，仅保留具体型号与 PRO/PLUS/MAX/GT 等车型后缀
    val trimPattern = Regex(
        "^(?:\\d\\.\\d[TtLlDd]*|\\d{2,4}(?:[Kk][Mm]|[Tt][Dd]?|公里|续航).*|C-?DM|DP-?i|DHT|DM-?i|EV|PHEV|REEV|新能源|鲲鹏|" +
            ".*(?:奢享|尊贵|尊享|豪华|舒享|舒适|旗舰|巅峰|标准|领航|进阶|高能|穿越|卓越|精英|风尚|智驾|伯牙|冠军|荣耀|征服|超长|长续航|增程|四驱|两驱|座|版本|版|型))$",
    )
    val keepSuffixTokens = setOf("PRO", "PLUS", "MAX", "GT", "L", "S", "X", "RS", "EV", "ES", "ET")
    val tokens = cleaned.split(" ").filter { it.isNotBlank() }
    val kept = mutableListOf<String>()
    for ((idx, token) in tokens.withIndex()) {
        if (idx == 0) {
            kept.add(token)
            continue
        }
        val upper = token.uppercase(Locale.ROOT)
        if (upper in keepSuffixTokens || Regex("^[A-Za-z]{1,2}\\d{1,2}[A-Za-z]?$").matches(token)) {
            kept.add(if (upper in setOf("PRO", "PLUS", "MAX", "GT")) upper else token)
            continue
        }
        if (trimPattern.matches(token)) {
            break
        }
        // 最多保留前两段，避免把长配置名重新带入
        if (kept.size >= 2) break
        kept.add(token)
    }
    cleaned = kept.joinToString(" ").trim()

    // 4. 处理无空格直连的配置尾巴（如“风云A9L260伯牙奢享版”→“风云A9L”）
    cleaned = cleaned.replace(
        Regex("([\\u4E00-\\u9FFF]+[A-Za-z]?\\d+[A-Za-z]?)(?:\\d{2,3}.*|C-?DM.*|DP-?i.*|DHT.*|(?:奢享|尊贵|豪华|旗舰|标准|舒享|高能|冠军|荣耀|征服|新能源|超长|长续航|四驱|两驱|伯牙).*)$"),
        "$1",
    ).trim()

    // 5. 温和规范中英文数字间距（如“风云A9L”→“风云 A9L”、“星纪元ES”→“星纪元 ES”）
    cleaned = cleaned
        .replace(Regex("([\\u4E00-\\u9FFF])([A-Za-z0-9])"), "$1 $2")
        .replace(Regex("([A-Za-z0-9])([\\u4E00-\\u9FFF])"), "$1 $2")
        .replace(Regex("\\s+"), " ")
        .trim()

    return cleaned.ifBlank { trimmed }
}

/**
 * 面向界面与桌面小组件的相对时间格式化（无 Emoji，简洁中文）。
 */
fun formatRelativeSyncTime(fetchedAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (fetchedAtMs <= 0L) return "未同步"
    val diffSec = ((nowMs - fetchedAtMs).coerceAtLeast(0L)) / 1000L
    return when {
        diffSec < 45L -> "刚刚更新"
        diffSec < 3600L -> "${diffSec / 60L} 分钟前"
        diffSec < 86400L -> "${diffSec / 3600L} 小时前"
        else -> "${diffSec / 86400L} 天前"
    }
}

/**
 * 结合车机在线状态与遥测上报时间生成诚实简洁的同步标签：
 * - 车机明确离线且遥测已滞后 >=10 分钟时，直接提示「离线 · 18:25」（跨天提示「离线 · 12-01 17:52」），避免误导为「刚刚更新」；
 * - 遥测滞后 >=30 分钟但未明确离线时，提示「上报于 HH:mm」；
 * - 其余情况沿用相对拉取时间。
 */
fun formatVehicleSyncStatus(
    state: VehicleState?,
    nowMs: Long = System.currentTimeMillis(),
): String {
    if (state == null) return "未同步"
    val dataEpochMs = parseVehicleTelemetryEpochMs(state.dataTime)
    if (dataEpochMs != null) {
        val refMs = parseVehicleTelemetryEpochMs(state.rawRedacted["systemDatetime"]?.toString())
            ?: nowMs
        val staleMs = (refMs - dataEpochMs).coerceAtLeast(0L)
        val isOffline = state.online == false || state.rawRedacted["online"]?.toString()?.trim() == "0"
        val timeText = formatShortTelemetryTime(state.dataTime, dataEpochMs, refMs)
        if (isOffline && staleMs >= 10 * 60_000L && timeText != null) {
            return "离线 · $timeText"
        }
        if (staleMs >= 30 * 60_000L && timeText != null) {
            return "上报于 $timeText"
        }
    }
    return formatRelativeSyncTime(state.fetchedAtMs, nowMs)
}

private fun formatShortTelemetryTime(rawDataTime: String, dataEpochMs: Long, refEpochMs: Long): String? {
    val match = Regex("(\\d{4})[-/](\\d{2})[-/](\\d{2})[T\\s](\\d{2}:\\d{2})").find(rawDataTime.trim())
        ?: return null
    val mmDd = "${match.groupValues[2]}-${match.groupValues[3]}"
    val hhMm = match.groupValues[4]
    val dataDay = java.time.Instant.ofEpochMilli(dataEpochMs).atZone(CHINA_ZONE).toLocalDate()
    val refDay = java.time.Instant.ofEpochMilli(refEpochMs).atZone(CHINA_ZONE).toLocalDate()
    return if (dataDay == refDay) hhMm else "$mmDd $hhMm"
}
