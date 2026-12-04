package com.example.ruichekong

import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.PlatformKind
import com.chery.sdk.VehicleState
import com.example.ruichekong.data.HomeMapStyle
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.RuiAnnouncement
import com.example.ruichekong.data.RuiAnnouncementKind
import com.example.ruichekong.data.RuiAnnouncementSection
import com.example.ruichekong.data.RuiAnnouncements
import com.example.ruichekong.data.RuiUserSettings
import com.example.ruichekong.data.TripRecordItem
import com.example.ruichekong.data.TripTrackPoint
import com.example.ruichekong.data.buildSanitizedTripSchemaReport
import com.example.ruichekong.data.buildTripMonthCalendar
import com.example.ruichekong.data.buildTripWeekCalendar
import com.example.ruichekong.data.canGoNextChinaMonth
import com.example.ruichekong.data.computeTrackDistanceKm
import com.example.ruichekong.data.demoTripFootprintState
import com.example.ruichekong.data.describeTripCostBasis
import com.example.ruichekong.data.estimateTripCo2SavedKg
import com.example.ruichekong.data.estimateTripCostYuan
import com.example.ruichekong.data.extractEnergySegmentBreakdown
import com.example.ruichekong.data.formatChinaDateLabel
import com.example.ruichekong.data.formatChinaMonthTitle
import com.example.ruichekong.data.formatCompactChineseAddressText
import com.example.ruichekong.data.hasNextTripPage
import com.example.ruichekong.data.mergeTripRecord
import com.example.ruichekong.data.parseDriveRecordDates
import com.example.ruichekong.data.parseDriveRecordSwitchState
import com.example.ruichekong.data.parseLastDriveDistanceSum
import com.example.ruichekong.data.parseSingleTripRecord
import com.example.ruichekong.data.parseTripAnalysisItems
import com.example.ruichekong.data.parseTripRecords
import com.example.ruichekong.data.parseTripTrackPoints
import com.example.ruichekong.data.resolveTripPowertrainLabel
import com.example.ruichekong.data.shiftChinaDateKey
import com.example.ruichekong.data.shiftChinaMonthAnchor
import com.example.ruichekong.data.simplifyChinesePlaceDisplay
import com.example.ruichekong.data.summarizeTripPeriod
import com.example.ruichekong.ui.components.RuiMiniMapThemeVariant
import com.example.ruichekong.ui.components.RuiTripMapMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripFootprintTest {

    @Test
    fun parseDriveRecordSwitchStateHandlesMultipleFormats() {
        assertEquals(true, parseDriveRecordSwitchState(mapOf("switchState" to "1")))
        assertEquals(false, parseDriveRecordSwitchState(mapOf("data" to mapOf("switchStatus" to 0))))
        assertEquals(true, parseDriveRecordSwitchState(mapOf("result" to mapOf("isOpen" to true))))
        assertEquals(false, parseDriveRecordSwitchState("off"))
        assertNull(parseDriveRecordSwitchState(mapOf("unrelated" to "abc")))
    }

    @Test
    fun parseTripRecordsSupportsGen3AndGen2FieldVariants() {
        val gen3Payload = mapOf(
            "total" to 25,
            "records" to listOf(
                mapOf(
                    "recordId" to "rec-1001",
                    "startTime" to "2026-12-04 08:10:00",
                    "endTime" to "2026-12-04 08:42:00",
                    "drivMileage" to 19.6,
                    "avgElecConsume" to 14.8,
                    "avgFuelConsume" to 1.4,
                    "score" to 95,
                    "startAddress" to "滨江大道起点",
                    "endAddress" to "科创中心东门",
                ),
            ),
        )
        val gen3List = parseTripRecords(gen3Payload, defaultCanDelete = true)
        assertEquals(1, gen3List.size)
        val item = gen3List.first()
        assertEquals("rec-1001", item.rawRecordId)
        assertEquals("2026-12-04", item.dateKey)
        assertEquals(19.6, item.distanceKm!!, 0.01)
        assertEquals(32, item.durationMin)
        assertEquals(14.8, item.avgElecKwh100km!!, 0.01)
        assertEquals(1.4, item.avgFuelL100km!!, 0.01)
        assertEquals(95, item.score)
        assertTrue(item.canDelete)
        assertTrue(hasNextTripPage(gen3Payload, itemCount = 1, pageNum = 1, pageSize = 10))

        val gen2Payload = mapOf(
            "data" to mapOf(
                "tripList" to listOf(
                    mapOf(
                        "tripId" to "v2-99",
                        "distanceM" to 12500,
                        "durationSec" to 1500,
                        "avgFuel" to 6.9,
                    ),
                ),
            ),
        )
        val gen2List = parseTripRecords(gen2Payload, defaultCanDelete = false, fallbackDateKey = "2026-12-03")
        assertEquals(1, gen2List.size)
        assertEquals(12.5, gen2List.first().distanceKm!!, 0.01)
        assertEquals(25, gen2List.first().durationMin)
        assertEquals("2026-12-03", gen2List.first().dateKey)
        assertFalse(gen2List.first().canDelete)
    }

    @Test
    fun parseTripTrackPointsSupportsMapsArraysStringsAndMicrodegrees() {
        val fromMaps = parseTripTrackPoints(
            mapOf(
                "detail" to mapOf(
                    "trackList" to listOf(
                        mapOf("lat" to 31.3210, "lon" to 118.3680),
                        mapOf("latitude" to 31325000, "longitude" to 118374000),
                    ),
                ),
            ),
        )
        assertEquals(2, fromMaps.size)
        assertEquals(31.3210, fromMaps[0].lat, 0.0001)
        assertEquals(118.3740, fromMaps[1].lon, 0.0001)

        val fromString = parseTripTrackPoints(
            mapOf("polyline" to "118.3680,31.3210;118.3720,31.3250;118.3790,31.3290"),
        )
        assertEquals(3, fromString.size)
        assertEquals(31.3210, fromString[0].lat, 0.0001)
        assertEquals(118.3790, fromString[2].lon, 0.0001)

        val fromArrays = parseTripTrackPoints(
            mapOf(
                "coordinates" to listOf(
                    listOf(118.36, 31.32),
                    listOf(118.39, 31.35),
                ),
            ),
        )
        assertEquals(2, fromArrays.size)
        assertEquals(31.32, fromArrays[0].lat, 0.0001)
        assertEquals(118.39, fromArrays[1].lon, 0.0001)
    }

    @Test
    fun mergeTripRecordCombinesSummaryAndDetailTrack() {
        val summary = parseSingleTripRecord(
            mapOf("recordId" to "t-7", "drivMileage" to 24.0, "duration" to 30, "avgElec" to 15.0),
            defaultCanDelete = true,
        )
        val detail = parseSingleTripRecord(
            mapOf("startAddress" to "南站广场", "endAddress" to "政务新区", "maxSpeed" to 92.0),
            defaultCanDelete = true,
        )
        val track = listOf(TripTrackPoint(31.31, 118.36), TripTrackPoint(31.35, 118.41))
        val merged = mergeTripRecord(summary, detail, track)
        assertNotNull(merged)
        assertEquals("t-7", merged!!.rawRecordId)
        assertEquals(24.0, merged.distanceKm!!, 0.01)
        assertEquals(92.0, merged.maxSpeedKmh!!, 0.01)
        assertEquals("南站广场", merged.startLabel)
        assertEquals("政务新区", merged.endLabel)
        assertEquals(2, merged.trackPoints.size)
    }

    @Test
    fun parseTripAnalysisItemsAndEnergyBreakdownFilterSentinels() {
        val analysis = parseTripAnalysisItems(
            mapOf(
                "records" to listOf(
                    mapOf(
                        "reportId" to "rep-1",
                        "period" to "2026-11",
                        "score" to 93,
                        "grade" to "优秀",
                        "totalMileage" to 420.5,
                        "rapidAccelCount" to 2,
                        "rapidDecelCount" to 1,
                    ),
                ),
            ),
        )
        assertEquals(1, analysis.size)
        assertEquals(93, analysis[0].score)
        assertEquals("优秀", analysis[0].grade)
        assertTrue(analysis[0].highlights.any { it.contains("急加速 2 次") })

        val state = VehicleState(
            vinKey = "vk1",
            vinMasked = "LNNA*********2165",
            platform = PlatformKind.NTSP_V3,
            dataTime = "2026-12-04 12:00:00",
            fetchedAtMs = 1L,
            odometerKm = 8650.0,
            afterChargeKm = 68.4,
            afterOilKm = 312.0,
            avgElecKwh100km = 14.6,
            avgFuelL100km = 4.2,
            rawRedacted = mapOf(
                "afterChargingAverageSpeed" to 38.5,
                "afterEnergyTravelRate" to 74,
                "afterEnergyThermalRate" to 16,
                "afterEnergyLowVoltageRate" to 7,
                "afterEnergyOtherRate" to 255, // CAN 哨兵值应被过滤
            ),
        )
        val breakdown = extractEnergySegmentBreakdown(state)
        assertTrue(breakdown.hasAnyMetrics)
        assertTrue(breakdown.hasEnergyRates)
        assertEquals(8650.0, breakdown.odometerKm!!, 0.01)
        assertEquals(38.5, breakdown.afterChargeAvgSpeedKmh!!, 0.01)
        assertEquals(74.0, breakdown.travelRatePct!!, 0.01)
        assertNull(breakdown.otherRatePct)
    }

    @Test
    fun dateShiftClampsFutureAndSchemaReportRedactsAllPii() {
        assertEquals("2026-12-03", shiftChinaDateKey("2026-12-04", -1L, maxDateKey = "2026-12-04"))
        assertEquals("2026-12-04", shiftChinaDateKey("2026-12-04", 1L, maxDateKey = "2026-12-04"))
        assertEquals("2026-12-04 · 今天", formatChinaDateLabel("2026-12-04", todayKey = "2026-12-04"))
        assertEquals("2026-12-03 · 昨天", formatChinaDateLabel("2026-12-03", todayKey = "2026-12-04"))

        val sensitivePayload = mapOf(
            "vin" to "LNNA1234567892165",
            "phone" to "13812345678",
            "startAddress" to "芜湖市弋江区中山南路88号私密小区",
            "lat" to 31.321045,
            "lon" to 118.368099,
            "drivMileage" to 18.6,
            "trackList" to listOf(
                mapOf("lat" to 31.321045, "lon" to 118.368099),
                mapOf("lat" to 31.341012, "lon" to 118.398011),
            ),
        )
        val report = buildSanitizedTripSchemaReport(
            vinMasked = "LNNA*********2165",
            platform = PlatformKind.NTSP_V3,
            selectedDay = "2026-12-04",
            sections = linkedMapOf(
                "detail" to Result.success(sensitivePayload),
                "analysis" to Result.failure(
                    BusinessRejectedException("/asd/v1/vehicle/drive/analysis", "A00084", "无权限"),
                ),
            ),
            trackPointCount = 2,
        )
        assertFalse("不得泄露明文 VIN", report.contains("LNNA1234567892165"))
        assertFalse("不得泄露手机号", report.contains("13812345678"))
        assertFalse("不得泄露具体地址", report.contains("私密小区"))
        assertFalse("不得泄露精确经纬度", report.contains("31.321045") || report.contains("118.368099"))
        assertTrue("应保留字段结构与轨迹点计数", report.contains("track(pts=2)") && report.contains("drivMileage:num"))
        assertTrue("应保留业务错误码", report.contains("A00084"))

        val demo = demoTripFootprintState("风云 A9L", PowertrainType.PHEV)
        val summary = summarizeTripPeriod(demo.records)
        assertEquals(3, summary.tripCount)
        assertTrue(summary.totalDistanceKm > 100.0)
        assertNotNull(demo.lastTrip)
        assertTrue(demo.lastTripTrack.size >= 2)
    }

    @Test
    fun tripMapMathFitsTrackInsideViewportAndSelectsZoomBySpan() {
        val shortCityTrack = listOf(
            TripTrackPoint(31.3264, 118.3596),
            TripTrackPoint(31.3372, 118.3610),
            TripTrackPoint(31.3452, 118.3782),
        )
        val cityVp = RuiTripMapMath.computeTrackViewport(shortCityTrack)
        assertTrue("城市短途缩放应在合理范围内", cityVp.zoom in RuiTripMapMath.MinZoom..RuiTripMapMath.MaxZoom)
        assertTrue("瓦片计划不得为空", cityVp.placements.isNotEmpty())
        shortCityTrack.forEach { pt ->
            val (nx, ny) = RuiTripMapMath.projectNormalized(pt.lat, pt.lon, cityVp)
            assertTrue("轨迹点 X 应落在视口安全区内: $nx", nx in 0.08f..0.92f)
            assertTrue("轨迹点 Y 应落在视口安全区内（避开底部文字遮罩）: $ny", ny in 0.12f..0.82f)
        }

        val longIntercityTrack = listOf(
            TripTrackPoint(31.3264, 118.3596),
            TripTrackPoint(31.8612, 117.2830),
        )
        val longVp = RuiTripMapMath.computeTrackViewport(longIntercityTrack)
        assertTrue("跨城长途缩放级别应小于市内短途", longVp.zoom < cityVp.zoom)

        val singleVp = RuiTripMapMath.computeTrackViewport(listOf(TripTrackPoint(31.3264, 118.3596)))
        assertEquals(RuiTripMapMath.SinglePointZoom, singleVp.zoom)
        val (sx, sy) = RuiTripMapMath.projectNormalized(31.3264, 118.3596, singleVp)
        assertEquals(0.5f, sx, 0.01f)
        assertTrue(sy in 0.35f..0.60f)

        val keyStandard = RuiTripMapMath.buildViewportCacheKey(cityVp, HomeMapStyle.ShowroomSlate, RuiMiniMapThemeVariant.Dark)
        val keySat = RuiTripMapMath.buildViewportCacheKey(cityVp, HomeMapStyle.Satellite, RuiMiniMapThemeVariant.Dark)
        assertTrue(keyStandard != keySat)
    }

    @Test
    fun groupedDatePayloadCalendarStripGeocoderAndCostEstimateWork() {
        val groupedPayload = mapOf(
            "data" to mapOf(
                "dayList" to listOf(
                    mapOf(
                        "date" to "2026-12-03",
                        "recordList" to listOf(
                            mapOf(
                                "recordId" to "g-1",
                                "drivMileage" to 15.0,
                                "duration" to 24,
                                "startLat" to 31.3264,
                                "startLon" to 118.3596,
                                "endLat" to 31.3660,
                                "endLon" to 118.3994,
                                "startDistrict" to "弋江区",
                                "startRoad" to "滨江大道",
                                "endDistrict" to "镜湖区",
                                "endRoad" to "中山南路",
                                "energyConsume" to 2.2,
                                "totalFuel" to 0.3,
                                "rapidAccelCount" to 1,
                            ),
                        ),
                    ),
                ),
            ),
        )
        val parsed = parseTripRecords(groupedPayload, defaultCanDelete = true)
        assertEquals(1, parsed.size)
        val item = parsed.first()
        assertEquals("2026-12-03", item.dateKey)
        assertEquals("弋江区 滨江大道", item.startLabel)
        assertEquals("镜湖区 中山南路", item.endLabel)
        assertEquals(2, item.effectiveMapPoints.size)
        assertEquals(1, item.rapidAccelCount)

        val cost = estimateTripCostYuan(item, PowertrainType.PHEV)
        assertNotNull(cost)
        assertEquals(2.2 * 0.8 + 0.3 * 7.8, cost!!, 0.05)
        val co2 = estimateTripCo2SavedKg(item, PowertrainType.PHEV)
        assertNotNull(co2)
        assertTrue(co2!! > 0.5)

        // 周日历条：2026-12-04 为周五，周六周日应标为 isFuture=true
        val week = buildTripWeekCalendar(
            anchorDateKey = "2026-12-04",
            todayKey = "2026-12-04",
            activeTripDates = setOf("2026-12-03", "2026-12-04"),
        )
        assertEquals(7, week.size)
        assertEquals("2026年12月", formatChinaMonthTitle("2026-12-04"))
        assertTrue(week.first { it.dateKey == "2026-12-04" }.isToday)
        assertTrue(week.first { it.dateKey == "2026-12-03" }.hasTrips)
        assertTrue(week.last().isFuture)

        assertEquals(
            "镜湖区 · 中山南路",
            formatCompactChineseAddressText(
                district = "镜湖区",
                road = "中山南路",
                feature = "",
                fullLine = "中国安徽省芜湖市镜湖区中山南路88号",
                city = "芜湖市",
                province = "安徽省",
            ),
        )
    }

    @Test
    fun realA9lReportSchemaParsesDatesRunningTimePureEvAndLongRouteFitsMap() {
        // 1. [records] 实车日期索引列表
        val recordsIndexPayload = mapOf(
            "dataList" to listOf(
                mapOf("date" to "2026-12-01"),
                mapOf("date" to "2026-12-04"),
                mapOf("date" to "2026-12-03"),
            ),
        )
        assertEquals(listOf("2026-12-04", "2026-12-03", "2026-12-01"), parseDriveRecordDates(recordsIndexPayload))

        // 2. [last] 实车摘要
        val lastPayload = mapOf(
            "consumeTime" to "28",
            "distance" to "18.6",
            "distanceSum" to "420",
            "consumeTimeSum" to "9",
        )
        val lastItem = parseSingleTripRecord(lastPayload, defaultCanDelete = true)
        assertNotNull(lastItem)
        assertEquals(28, lastItem!!.durationMin)
        assertEquals(18.6, lastItem.distanceKm!!, 0.01)
        assertEquals(420.0, parseLastDriveDistanceSum(lastPayload)!!, 0.01)

        // 3. [daily] 实车 14 字段（含 runningTime / curDate / startPlace / endPlace / distance vs mileage 表显 / 0.0 纯电零油耗）
        val dailyPayload = mapOf(
            "dataList" to listOf(
                mapOf(
                    "id" to 99887766L,
                    "curDate" to "2026-12-04",
                    "startTime" to "08:20:00",
                    "endTime" to "08:48:00",
                    "runningTime" to "28",
                    "startPlace" to "安徽省芜湖市弋江区中山南路88号",
                    "endPlace" to "安徽省芜湖市镜湖区银湖中路12号",
                    "distance" to "18.6",
                    "mileage" to "5820",
                    "avgSpeed" to "39.8",
                    "maxSpeed" to "78.0",
                    "fuelConsumption" to "0.0",
                    "points" to listOf(
                        mapOf("lat" to 31.3264, "lon" to 118.3596),
                        mapOf("lat" to 31.3660, "lon" to 118.3994),
                    ),
                ),
            ),
        )
        val dailyTrips = parseTripRecords(dailyPayload, defaultCanDelete = true, fallbackDateKey = "2026-12-04")
        assertEquals(1, dailyTrips.size)
        val trip = dailyTrips.first()
        assertEquals("99887766", trip.rawRecordId)
        assertEquals("2026-12-04", trip.dateKey)
        assertEquals(18.6, trip.distanceKm!!, 0.01)
        assertEquals(5820.0, trip.odometerAtEndKm!!, 0.01)
        assertEquals(28, trip.durationMin)
        assertEquals(39.8, trip.avgSpeedKmh!!, 0.01)
        assertEquals(78.0, trip.maxSpeedKmh!!, 0.01)
        assertEquals(0.0, trip.avgFuelL100km!!, 0.001)
        assertTrue(trip.isZeroFuelTrip)
        assertEquals("弋江区 中山南路88号", trip.startLabel)
        assertEquals("镜湖区 银湖中路12号", trip.endLabel)
        assertEquals("安徽省芜湖市弋江区中山南路88号", trip.startFullAddress)
        assertEquals("弋江区 滨江公园", simplifyChinesePlaceDisplay("中国安徽省芜湖市弋江区滨江公园"))

        // 4. 超长跨省行程（500+ km）及单点飞点过滤：投影点必须全部落在地图视口内，绝不溢出遮挡下方公里数
        val veryLongTrackWithOutlier = listOf(
            TripTrackPoint(31.3264, 118.3596),
            TripTrackPoint(32.0603, 118.7969),
            TripTrackPoint(34.2610, 117.1859),
            TripTrackPoint(35.8000, 117.1000),
            TripTrackPoint(10.0000, 95.0000), // 偶发飞点
        )
        val filtered = RuiTripMapMath.filterTrackOutliers(veryLongTrackWithOutlier)
        assertEquals(4, filtered.size)
        val longVp = RuiTripMapMath.computeTrackViewport(veryLongTrackWithOutlier)
        assertTrue("跨省长途应降到低缩放级: zoom=${longVp.zoom}", longVp.zoom < 10)
        filtered.forEach { pt ->
            val (nx, ny) = RuiTripMapMath.projectNormalized(pt.lat, pt.lon, longVp)
            assertTrue("长途轨迹 X 必须完全落在视口内: $nx", nx in 0.05f..0.95f)
            assertTrue("长途轨迹 Y 必须完全落在视口内: $ny", ny in 0.05f..0.95f)
        }
    }

    @Test
    fun tripSortingMetersCalibrationAndImpossibleSpeedGuardWork() {
        // 1. 升序返回多段日行程时，必须按时间倒序排列（最新一段排首位，不误选清晨低速挪车）
        val ascendingDaily = mapOf(
            "dataList" to listOf(
                mapOf(
                    "id" to 101L,
                    "curDate" to "2026-12-04",
                    "startTime" to "07:30:00",
                    "endTime" to "07:32:00",
                    "runningTime" to "2",
                    "distance" to "0.2",
                    "avgSpeed" to "6.0",
                    "maxSpeed" to "6.0",
                ),
                mapOf(
                    "id" to 102L,
                    "curDate" to "2026-12-04",
                    "startTime" to "14:10:00",
                    "endTime" to "14:40:00",
                    "runningTime" to "30",
                    "distance" to "20.0",
                    "avgSpeed" to "40.0",
                    "maxSpeed" to "6.0", // 物理上不可能低于均速 40 km/h，必须被拦截丢弃
                ),
            ),
        )
        val sorted = parseTripRecords(ascendingDaily, defaultCanDelete = true, fallbackDateKey = "2026-12-04")
        assertEquals(2, sorted.size)
        assertEquals("102", sorted[0].rawRecordId)
        assertEquals("101", sorted[1].rawRecordId)
        assertEquals(40.0, sorted[0].avgSpeedKmh!!, 0.1)
        assertNull("物理异常的 6 km/h 最高时速不得展示", sorted[0].maxSpeedKmh)

        // 2. 云端返回 m/s 车速时，通过「里程 ÷ 时长」自动校验并精准换算为 km/h
        val msSpeedTrip = parseSingleTripRecord(
            mapOf(
                "id" to 201L,
                "curDate" to "2026-12-04",
                "startTime" to "09:00:00",
                "endTime" to "09:30:00",
                "distance" to "18.0",
                "avgSpeed" to "10.0", // 10 m/s = 36 km/h，与 18km / 0.5h 吻合
                "maxSpeed" to "22.0", // 22 m/s = 79.2 km/h
            ),
            fallbackDateKey = "2026-12-04",
        )
        assertNotNull(msSpeedTrip)
        assertEquals(36.0, msSpeedTrip!!.avgSpeedKmh!!, 0.2)
        assertEquals(79.2, msSpeedTrip.maxSpeedKmh!!, 0.2)

        // 3. GPS 轨迹测距辅助识别米制 distance（如 5800 米 vs 5.8 公里）
        val track = listOf(
            TripTrackPoint(31.3264, 118.3596),
            TripTrackPoint(31.3460, 118.3800),
            TripTrackPoint(31.3660, 118.3994),
        )
        val trackKm = computeTrackDistanceKm(track)
        assertNotNull(trackKm)
        assertTrue("轨迹测距应落在 5~7 km 合理区间: $trackKm", trackKm!! in 5.0..7.0)
        val meterTrip = parseSingleTripRecord(
            mapOf(
                "id" to 301L,
                "distance" to "5800",
                "points" to track.map { mapOf("lat" to it.lat, "lon" to it.lon) },
            ),
        )
        assertNotNull(meterTrip)
        assertEquals(5.8, meterTrip!!.distanceKm!!, 0.05)
    }

    @Test
    fun mandatoryDisclaimerGateAndPlaceholderNoticeFlowWorkCorrectly() {
        // 1. 首次启动（acceptedDisclaimerVersion = 0）强制返回免责声明门禁
        val freshSettings = RuiUserSettings()
        val firstPopup = RuiAnnouncements.pendingStartupAnnouncement(freshSettings)
        assertNotNull(firstPopup)
        assertEquals(RuiAnnouncementKind.MandatoryDisclaimer, firstPopup!!.kind)
        assertEquals("免责声明与安全提示", firstPopup.title)
        assertEquals(5, firstPopup.sections.size)
        assertEquals(
            listOf(
                "非官方声明",
                "账号安全红线（重点提示）",
                "技术特性说明（不构成安全保证）",
                "远程车控与人身财产安全",
                "合法合规与停止使用",
            ),
            firstPopup.sections.map { it.heading },
        )
        assertTrue(firstPopup.sections[1].highlighted)
        assertTrue(firstPopup.sections[0].paragraphs.first().contains("无任何官方合作、授权、赞助或隶属关系"))
        assertTrue(firstPopup.sections[4].paragraphs.first().contains("若不同意，请立即停止使用并卸载"))

        // 2. 同意一次后，因系统公告占位默认关闭，后续启动不再弹出任何公告
        val acceptedSettings = freshSettings.copy(acceptedDisclaimerVersion = RuiAnnouncements.DISCLAIMER_VERSION)
        assertNull(RuiAnnouncements.pendingStartupAnnouncement(acceptedSettings))
        assertTrue(RuiAnnouncements.activeNotices().isEmpty())

        // 3. 未来启用普通系统公告时，单次弹出，关闭写入 dismissedAnnouncementIds 后不再弹出
        val sampleNotice = RuiAnnouncement(
            id = "notice_2026_12_test",
            version = 1,
            kind = RuiAnnouncementKind.Notice,
            title = "测试公告",
            subtitle = "版本说明",
            sections = listOf(RuiAnnouncementSection("01", "更新内容", listOf("新增行程测速校验。"))),
            primaryActionText = "我知道了",
            enabled = true,
        )
        val pendingNotice = RuiAnnouncements.pendingStartupAnnouncement(acceptedSettings, listOf(sampleNotice))
        assertNotNull(pendingNotice)
        assertEquals("notice_2026_12_test", pendingNotice!!.id)
        val afterDismiss = acceptedSettings.copy(dismissedAnnouncementIds = setOf("notice_2026_12_test"))
        assertNull(RuiAnnouncements.pendingStartupAnnouncement(afterDismiss, listOf(sampleNotice)))
    }

    @Test
    fun monthCalendarGridAndPowertrainCostDifferentiationWork() {
        // 1. 整月日历网格：2026-12-01 为周二（1 个前置空格），共 31 天，末尾补齐到 7 的倍数
        val decCells = buildTripMonthCalendar(
            monthAnchorDateKey = "2026-12-04",
            todayKey = "2026-12-04",
            activeTripDates = setOf("2026-12-01", "2026-12-04"),
        )
        assertEquals(0, decCells.size % 7)
        assertNull(decCells[0])
        assertEquals("2026-12-01", decCells[1]?.dateKey)
        assertTrue(decCells[1]?.hasTrips == true)
        assertEquals("一", decCells[7]?.weekdayLabel)
        val todayCell = decCells.filterNotNull().first { it.dateKey == "2026-12-04" }
        assertTrue(todayCell.isToday)
        assertFalse(todayCell.isFuture)
        assertTrue(todayCell.hasTrips)
        val futureCell = decCells.filterNotNull().first { it.dateKey == "2026-12-05" }
        assertTrue(futureCell.isFuture)

        // 月份偏移与翻页边界限制（不得越过今日所在月份）
        assertEquals("2026-11-01", shiftChinaMonthAnchor("2026-12-04", -1L, todayKey = "2026-12-04"))
        assertEquals("2026-12-01", shiftChinaMonthAnchor("2026-12-04", 1L, todayKey = "2026-12-04"))
        assertFalse(canGoNextChinaMonth("2026-12-01", todayKey = "2026-12-04"))
        assertTrue(canGoNextChinaMonth("2026-11-01", todayKey = "2026-12-04"))

        // 2. 三动力标签与增程识别
        assertEquals("燃油", resolveTripPowertrainLabel(PowertrainType.ICE, "T26MY_F4J20C_7DCT400标准型"))
        assertEquals("纯电", resolveTripPowertrainLabel(PowertrainType.BEV, "星纪元 ES"))
        assertEquals("插混", resolveTripPowertrainLabel(PowertrainType.PHEV, "风云 A9L"))
        assertEquals("增程", resolveTripPowertrainLabel(PowertrainType.PHEV, "E02_增程式混合动力_1.5T_130HHC_舒适型_中国"))

        // 3. 花费口径按动力精准区分（油车绝不提电价，电车绝不提油价，插混按实际耗能自适应）
        val iceTrip = TripRecordItem(id = "ice-1", distanceKm = 20.0, avgFuelL100km = 8.5)
        assertEquals("按汽油 7.8 元/L 估算", describeTripCostBasis(iceTrip, PowertrainType.ICE))
        assertFalse(describeTripCostBasis(iceTrip, PowertrainType.ICE).contains("电"))

        val bevTrip = TripRecordItem(id = "bev-1", distanceKm = 20.0, avgElecKwh100km = 14.5)
        assertEquals("按家充 0.8 元/度估算", describeTripCostBasis(bevTrip, PowertrainType.BEV))
        assertFalse(describeTripCostBasis(bevTrip, PowertrainType.BEV).contains("油"))

        val phevPureEv = TripRecordItem(id = "phev-ev", distanceKm = 18.0, avgElecKwh100km = 15.0, avgFuelL100km = 0.0)
        assertEquals("按电 0.8 元/度估算", describeTripCostBasis(phevPureEv, PowertrainType.PHEV))
        val phevMixed = TripRecordItem(id = "phev-mix", distanceKm = 50.0, avgElecKwh100km = 12.0, avgFuelL100km = 4.2)
        assertEquals("按电 0.8 元/度、油 7.8 元/L 估算", describeTripCostBasis(phevMixed, PowertrainType.PHEV))
    }
}
