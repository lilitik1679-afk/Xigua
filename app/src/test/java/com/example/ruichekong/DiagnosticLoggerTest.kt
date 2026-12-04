package com.example.ruichekong

import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.PermissionNode
import com.chery.sdk.RateLimitException
import com.chery.sdk.TransportException
import com.chery.sdk.transport.CheryHttpTransport
import com.chery.sdk.transport.HostDiagnostic
import com.chery.sdk.transport.RawHttpResponse
import com.example.ruichekong.data.EagleEyeAttemptResult
import com.example.ruichekong.data.EagleEyeVerdict
import com.example.ruichekong.data.RuiDiagnosticHttpTransport
import com.example.ruichekong.data.RuiDiagnosticLogger
import com.example.ruichekong.data.RuiLogSanitizer
import com.example.ruichekong.data.buildEagleEyeProbeReport
import com.example.ruichekong.data.extractEagleEyeIdentityCandidates
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.file.Files

class DiagnosticLoggerTest {

    @Test
    fun sanitizerMasksSensitiveCredentialsAndPreservesDiagnosticFields() {
        val raw = buildString {
            append("login failed phone=13812345678 ")
            append("vin=LVVDB11B0PD000801 ")
            append("access_token=abc123secret ")
            append("globalId=9988776655 ")
            append("lat=31.230416 lon=121.473701 ")
            append("jwt=eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcdef123456 ")
            append("hex=0123456789abcdef0123456789abcdef01234567 ")
            append("platform=LEGACY_TSP_V2 authMethods=[1, 2] code=A00401 ventilation=2 passengerSeat=1")
        }

        val clean = RuiLogSanitizer.sanitizeText(raw)

        // 严禁出现明文敏感数据
        assertFalse(clean.contains("13812345678"))
        assertFalse(clean.contains("LVVDB11B0PD000801"))
        assertFalse(clean.contains("abc123secret"))
        assertFalse(clean.contains("9988776655"))
        assertFalse(clean.contains("31.230416"))
        assertFalse(clean.contains("121.473701"))
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(clean.contains("0123456789abcdef0123456789abcdef01234567"))

        // 保留脱敏后车架号与关键排障字段
        assertTrue(clean.contains("LVVD*********0801"))
        assertTrue(clean.contains("platform=LEGACY_TSP_V2"))
        assertTrue(clean.contains("authMethods=[1, 2]"))
        assertTrue(clean.contains("code=A00401"))
        assertTrue(clean.contains("ventilation=2"))
        assertTrue(clean.contains("passengerSeat=1"))
    }

    @Test
    fun sanitizerPayloadRedactsNestedSecretsWithoutBreakingZhiyun969Fields() {
        val payload = linkedMapOf<String, Any?>(
            "vin" to "LVVDB11B0PD000801",
            "platform" to "ZHIYUN_V0300",
            "seriesName" to "瑞虎8 PRO",
            "simpleName" to "T18FL3",
            "authMethods" to listOf(1, 2),
            "accessToken" to "top_secret_token_val",
            "safePasswd" to "123456",
            "phone" to "13900139000",
            "plateNo" to "皖B88888",
            "location" to mapOf("lat" to 31.2304, "lon" to 121.4737),
            "ventilation" to 3,
            "passengerSeatHeating" to 2,
            "menu" to listOf(
                mapOf("instruction" to "lock", "name" to "闭锁", "serviceType" to "970"),
                mapOf("instruction" to "unlock", "name" to "解锁", "serviceType" to "970"),
            ),
        )

        val rendered = RuiLogSanitizer.sanitizePayload(payload)

        assertFalse(rendered.contains("LVVDB11B0PD000801"))
        assertFalse(rendered.contains("top_secret_token_val"))
        assertFalse(rendered.contains("123456"))
        assertFalse(rendered.contains("13900139000"))
        assertFalse(rendered.contains("皖B88888"))
        assertFalse(rendered.contains("31.2304"))
        assertFalse(rendered.contains("121.4737"))

        assertTrue(rendered.contains("LVVD*********0801"))
        assertTrue(rendered.contains("\"platform\":\"ZHIYUN_V0300\""))
        assertTrue(rendered.contains("\"seriesName\":\"瑞虎8 PRO\""))
        assertTrue(rendered.contains("\"simpleName\":\"T18FL3\""))
        assertTrue(rendered.contains("\"authMethods\":[1,2]"))
        assertTrue(rendered.contains("\"ventilation\":3"))
        assertTrue(rendered.contains("\"passengerSeatHeating\":2"))
        assertTrue(rendered.contains("\"instruction\":\"lock\""))
        assertTrue(rendered.contains("\"serviceType\":\"970\""))
    }

    @Test
    fun sanitizerDescribesSdkExceptionsClearly() {
        val rejected = BusinessRejectedException(
            code = "0843",
            serverMessage = "请绑定设备 13812345678 phone=13912345678",
            operation = "zhiyun:login",
        )
        val desc = RuiLogSanitizer.describeThrowable(rejected)
        assertTrue(desc.contains("BusinessRejectedException"))
        assertTrue(desc.contains("op=zhiyun:login"))
        assertTrue(desc.contains("code=0843"))
        assertFalse(desc.contains("13812345678"))
        assertFalse(desc.contains("13912345678"))
        assertTrue(desc.contains("138****5678"))
        assertTrue(desc.contains("phone=[REDACTED]"))

        val rl = RateLimitException("限流中", 30_000L)
        assertTrue(RuiLogSanitizer.describeThrowable(rl).contains("retryAfterMs=30000"))
    }

    @Test
    fun diagnosticLoggerMaintainsRingBufferPersistsAndClearsCleanly() {
        val tempDir = Files.createTempDirectory("rui-diag-test").toFile()
        try {
            val logger = RuiDiagnosticLogger(logDir = tempDir, maxEntries = 3)
            logger.info("AUTH", "step1 phone=13800138000")
            logger.warn("SYNC", "step2 vin=LVVDB11B0PD000801")
            logger.error("SYNC", "step3", IllegalStateException("boom"))
            logger.info("ZHIYUN_969", "step4 menu={\"instruction\":\"lock\"}")

            // Ring buffer 最多保留 3 条，最早的 step1 已被裁剪
            assertEquals(3, logger.entryCount.value)
            val lines = logger.snapshotLines()
            assertFalse(lines.any { it.contains("step1") })
            assertTrue(lines[0].contains("LVVD*********0801"))
            assertFalse(lines[0].contains("LVVDB11B0PD000801"))
            assertTrue(lines[2].contains("ZHIYUN_969"))

            // 重建实例应从磁盘恢复滚动记录
            val reloaded = RuiDiagnosticLogger(logDir = tempDir, maxEntries = 3)
            assertEquals(3, reloaded.entryCount.value)
            assertEquals(lines, reloaded.snapshotLines())

            // 导出报告头部同样经过脱敏
            val report = reloaded.buildExportReport(
                headerLines = listOf("测试头: vin=LVVDB11B0PD000801 token=secret123"),
            )
            assertTrue(report.contains("西瓜诊断日志"))
            assertTrue(report.contains("LVVD*********0801"))
            assertFalse(report.contains("LVVDB11B0PD000801"))
            assertFalse(report.contains("secret123"))

            // 清空后内存与磁盘同步归零
            reloaded.clear()
            assertEquals(0, reloaded.entryCount.value)
            assertTrue(reloaded.snapshotLines().isEmpty())
            val afterClear = RuiDiagnosticLogger(logDir = tempDir, maxEntries = 3)
            assertEquals(0, afterClear.entryCount.value)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sanitizerAvoidsDoubleRedactionAndPreservesDeepZhiyun969AndLargeStateRaw() {
        // 1. 已脱敏的 [REDACTED] 不得二次破坏成 [REDACTED]]]
        val stateRaw = linkedMapOf<String, Any?>()
        stateRaw["lat"] = "31.230416"
        stateRaw["lon"] = "121.473701"
        stateRaw["tyreUnit"] = "kPa"
        stateRaw["lFrontTyre"] = "251"
        for (i in 1..66) {
            stateRaw["field$i"] = "v$i"
        }
        val renderedRaw = RuiLogSanitizer.sanitizePayload(stateRaw)
        assertTrue(renderedRaw.contains("\"lat\":\"[REDACTED]\""))
        assertTrue(renderedRaw.contains("\"lon\":\"[REDACTED]\""))
        assertFalse(renderedRaw.contains("[REDACTED]]]"))
        assertFalse(renderedRaw.contains("\"_more\""))
        assertTrue(renderedRaw.contains("\"field66\":\"v66\""))

        // 2. 智云 969 深层 authoriy 树完整保留全部 26 个远程监控子节点，不出现 [DEPTH_LIMIT]
        val remoteChildren = (1..26).map { idx ->
            linkedMapOf<String, Any?>(
                "id" to (100 + idx).toString(),
                "parentId" to "1",
                "text" to "远控功能$idx",
                "state" to "0",
                "code" to "CMD_$idx",
            )
        }
        val zhiyun969 = mapOf(
            "authoriy" to mapOf(
                "id" to "-2",
                "text" to "顶级节点",
                "state" to "0",
                "children" to listOf(
                    mapOf(
                        "id" to "1",
                        "parentId" to "-1",
                        "text" to "远程监控",
                        "state" to "0",
                        "children" to remoteChildren,
                    ),
                ),
            ),
        )
        val rendered969 = RuiLogSanitizer.sanitizePayload(zhiyun969, maxChars = 5600, maxDepth = 10)
        assertFalse(rendered969.contains("[DEPTH_LIMIT]"))
        assertTrue(rendered969.contains("远控功能1"))
        assertTrue(rendered969.contains("远控功能26"))
        assertTrue(rendered969.contains("CMD_26"))

        val flattened = RuiLogSanitizer.summarizeZhiyunAuthorityTree(zhiyun969)
        assertTrue(flattened.contains("1(-1):远程监控[state=0]"))
        assertTrue(flattened.contains("101(1):远控功能1[state=0,code=CMD_1]"))
        assertTrue(flattened.contains("126(1):远控功能26[state=0,code=CMD_26]"))
    }

    @Test
    fun recordCrashPersistsSanitizedStackAndSurfacesInExportHeader() {
        val tempDir = Files.createTempDirectory("rui-crash-test").toFile()
        try {
            val logger = RuiDiagnosticLogger(logDir = tempDir, maxEntries = 20)
            logger.recordCrash(
                "main",
                IllegalStateException("widget crash vin=LVVDB11B0PD000801 phone=13800138000"),
            )
            val reloaded = RuiDiagnosticLogger(logDir = tempDir, maxEntries = 20)
            val report = reloaded.buildExportReport(listOf("系统环境: Android 12"))
            val crashHeaderIdx = report.indexOf("最近崩溃记录:")
            val eventsIdx = report.indexOf("--- 事件记录")
            assertTrue(crashHeaderIdx in 1 until eventsIdx)
            assertTrue(report.contains("IllegalStateException"))
            assertTrue(report.contains("LVVD*********0801"))
            assertFalse(report.contains("LVVDB11B0PD000801"))
            assertFalse(report.contains("13800138000"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sanitizerRedactsExtendedPrivacyFieldsWithoutHurtingDiagnostics() {
        val raw = buildString {
            append("detail bleMac=AA:BB:CC:DD:EE:FF licensenum=皖B12345 engineNum=SQRF4J16C001234 sn=TB20260001 ")
            append("idCard=34020219950618123X email=owner@example.com ")
            append("socket from /192.168.1.4 to uaa2c.chery.cn/39.96.126.204 ")
            append("coord 31.230416, 121.473701 plate=沪AD88888 ")
            append("launcher=com.flyme.launcher bounds=min=250x110dp/max=360x168dp engineState=0 ts=18:04:23.062 model=T28PHEV_SQRH4J15舒适型")
        }

        val clean = RuiLogSanitizer.sanitizeText(raw)

        // 严禁泄露任何新增敏感信息
        assertFalse(clean.contains("AA:BB:CC:DD:EE:FF"))
        assertFalse(clean.contains("皖B12345"))
        assertFalse(clean.contains("SQRF4J16C001234"))
        assertFalse(clean.contains("TB20260001"))
        assertFalse(clean.contains("34020219950618123X"))
        assertFalse(clean.contains("owner@example.com"))
        assertFalse(clean.contains("192.168.1.4"))
        assertFalse(clean.contains("31.230416"))
        assertFalse(clean.contains("121.473701"))
        assertFalse(clean.contains("沪AD88888"))

        // 保留排障必须的公网地址、桌面包名、尺寸边界、时间戳与业务状态字段
        assertTrue(clean.contains("39.96.126.204"))
        assertTrue(clean.contains("[LAN_IP]"))
        assertTrue(clean.contains("launcher=com.flyme.launcher"))
        assertTrue(clean.contains("bounds=min=250x110dp/max=360x168dp"))
        assertTrue(clean.contains("engineState=0"))
        assertTrue(clean.contains("ts=18:04:23.062"))
        assertTrue(clean.contains("model=T28PHEV_SQRH4J15舒适型"))

        val detailPayload = linkedMapOf<String, Any?>(
            "bleMac" to "11:22:33:44:55:66",
            "licensenum" to "浙A99999",
            "engineNum" to "ENG987654",
            "sn" to "SN000999",
            "engineState" to "0",
            "vehicleName" to "T28PHEV_SQRH4J15舒适型",
        )
        val safePayload = RuiLogSanitizer.sanitizePayload(detailPayload)
        assertFalse(safePayload.contains("11:22:33:44:55:66"))
        assertFalse(safePayload.contains("浙A99999"))
        assertFalse(safePayload.contains("ENG987654"))
        assertFalse(safePayload.contains("SN000999"))
        assertTrue(safePayload.contains("\"engineState\":\"0\""))
        assertTrue(safePayload.contains("\"vehicleName\":\"T28PHEV_SQRH4J15舒适型\""))
    }

    @Test
    fun sanitizeStreamTextAndExtractSchemesPreserveProtocolsWithoutLeakingSecrets() {
        val sample = "play webrtc://live.chery.cn/app/s1?token=tok_secret_1&sig=sig_secret_2&key=key_secret_3 " +
            "backup https://cdn.example.com/hls/live.m3u8?txSecret=tx999&txTime=1799999999 " +
            "plain rtmp://push.example.com/live/ch1"

        val schemes = RuiLogSanitizer.extractUrlSchemes(sample)
        assertEquals(listOf("webrtc://", "https://", "rtmp://"), schemes)

        val cleaned = RuiLogSanitizer.sanitizeStreamText(sample)
        assertEquals(cleaned, RuiLogSanitizer.sanitizeStreamText(cleaned))
        assertTrue(cleaned.contains("webrtc://***?keys=[token,sig,key]"))
        assertTrue(cleaned.contains("https://***?keys=[txSecret,txTime]"))
        assertTrue(cleaned.contains("rtmp://***"))

        assertFalse(cleaned.contains("live.chery.cn"))
        assertFalse(cleaned.contains("tok_secret_1"))
        assertFalse(cleaned.contains("sig_secret_2"))
        assertFalse(cleaned.contains("key_secret_3"))
        assertFalse(cleaned.contains("tx999"))
        assertFalse(cleaned.contains("cdn.example.com"))
        assertFalse(cleaned.contains("push.example.com"))
    }

    @Test
    fun buildEagleEyeProbeReportClassifiesThreeCasesAndRedactsSecrets() {
        // 情况 1：A00084 无权限
        val case1 = buildEagleEyeProbeReport(
            vehicleMasked = "LVVD*********0801",
            platformLabel = "NTSP_V3(raw=NTSP)",
            roomResult = Result.failure(
                BusinessRejectedException("A00084", "无权限访问千里眼", "ntsp:applyClairvoyanceRoom"),
            ),
            boxResult = Result.failure(
                BusinessRejectedException("A00084", "无权限", "ntsp:getSentinelBoxDetail"),
            ),
            permissionsResult = Result.success(emptyList()),
        )
        assertEquals(EagleEyeVerdict.NotSupported, case1.verdict)
        assertTrue(case1.reportText.contains("A00084"))

        // 情况 2：缺少参数
        val case2 = buildEagleEyeProbeReport(
            vehicleMasked = "LVVD*********0801",
            platformLabel = "NTSP_V3(raw=NTSP)",
            roomResult = Result.failure(
                BusinessRejectedException("400", "缺少必要参数 cameraType", "ntsp:applyClairvoyanceRoom"),
            ),
            boxResult = Result.success(mapOf("boxStatus" to 1)),
            permissionsResult = Result.success(emptyList()),
        )
        assertEquals(EagleEyeVerdict.MissingParams, case2.verdict)
        assertTrue(case2.reportText.contains("cameraType"))

        // 情况 3：拿到房间与流地址 -> 自动判别 Ready，保留协议头与字段名，严格隐藏敏感值
        val roomPayload = linkedMapOf<String, Any?>(
            "vin" to "LVVDB11B0PD000801",
            "roomId" to "rm_secret_999",
            "webrtcUrl" to "webrtc://stream.chery.cn/live/abc?token=tok123&sig=sig456&key=k789",
            "userSig" to "u_sig_789",
            "sdkAppId" to 1400001234,
        )
        val perms = listOf(
            PermissionNode("ctlSentinel", "20101", "201", "哨兵模式"),
            PermissionNode("ctlEagleEye", "20102", "201", "千里眼远程影像"),
            PermissionNode("ctlDoorLock", "20103", "201", "车门锁"),
        )
        val case3 = buildEagleEyeProbeReport(
            vehicleMasked = "LVVD*********0801",
            platformLabel = "NTSP_V3(raw=NTSP)",
            roomResult = Result.success(roomPayload),
            boxResult = Result.success(mapOf("cameraCount" to 4, "playUrl" to "https://vod.chery.cn/v1?token=vtok")),
            permissionsResult = Result.success(perms),
        )
        assertEquals(EagleEyeVerdict.Ready, case3.verdict)
        assertEquals("rm_secret_999", case3.roomId)
        assertEquals(listOf("webrtc://", "https://"), case3.detectedProtocols)

        // 报告中保留字段名、协议头、脱敏后 VIN 与明确千里眼权限节点（普通哨兵权限不混计为千里眼权限）
        assertTrue(case3.reportText.contains("webrtc://***?keys=[token,sig,key]"))
        assertTrue(case3.reportText.contains("https://***?keys=[token]"))
        assertTrue(case3.reportText.contains("roomId: [PRESENT len=13]"))
        assertTrue(case3.reportText.contains("ctlEagleEye"))
        assertTrue(case3.eyePermsSummary.contains("matched=1"))
        assertTrue(case3.eyePermsSummary.contains("sentinelOnly=1"))
        assertFalse(case3.reportText.contains("ctlDoorLock"))

        // 严禁任何明文敏感信息进入可复制报告
        assertFalse(case3.reportText.contains("LVVDB11B0PD000801"))
        assertFalse(case3.reportText.contains("rm_secret_999"))
        assertFalse(case3.reportText.contains("tok123"))
        assertFalse(case3.reportText.contains("sig456"))
        assertFalse(case3.reportText.contains("k789"))
        assertFalse(case3.reportText.contains("u_sig_789"))
        assertFalse(case3.reportText.contains("vtok"))
        assertFalse(case3.reportText.contains("stream.chery.cn"))
        assertFalse(case3.reportText.contains("vod.chery.cn"))
    }

    @Test
    fun extractEagleEyeIdentityCandidatesPrioritizesTuserIdAndV2ReportRedactsAllIds() {
        val candidates = extractEagleEyeIdentityCandidates(
            sdkUserId = "SDK_UID_888111",
            sdkJwtUserId = "SDK_UID_888111",
            sdkJwtDtspUserId = "DTSP_UID_777222",
            appJwtUserId = "APP_UID_666333",
            appJwtDtspUserId = null,
            tspUserInfo = mapOf("data" to mapOf("tuserId" to "TUSER_999000", "userId" to "SDK_UID_888111")),
            bindData = mapOf("vehicleId" to "VEH_SECRET_555", "tuserId" to "TUSER_999000"),
            bindList = null,
        )
        assertEquals(3, candidates.size)
        assertEquals("tspUserInfo.tuserId" to "TUSER_999000", candidates[0])
        assertEquals("tspUserInfo.userId" to "SDK_UID_888111", candidates[1])
        assertEquals("sdkJwt.dtspUserId" to "DTSP_UID_777222", candidates[2])

        // 模拟 A00471: TuserID为空 命中 MissingParams，且报告中不泄露任何明文 ID
        val missingTuserReport = buildEagleEyeProbeReport(
            vehicleMasked = "LNNA*********2165",
            platformLabel = "NTSP_V3(raw=0)",
            roomAttempts = listOf(
                EagleEyeAttemptResult(
                    "body(tuserId+userId@tspUserInfo.tuserId)",
                    Result.failure(BusinessRejectedException("S0500", "未查询到绑车信息", "/ast/clairvoyance/room/apply")),
                ),
            ),
            sbxAttempts = listOf(
                EagleEyeAttemptResult(
                    "body(tuserId@tspUserInfo.tuserId)",
                    Result.failure(BusinessRejectedException("A00471", "TuserID为空", "/ast/v1/sbx/box/detail")),
                ),
            ),
            permissionsResult = Result.success(emptyList()),
            identityTags = candidates.map { (src, raw) -> "$src(len=${raw.length})" },
            tspUserInfoResult = Result.success(mapOf("tuserId" to "TUSER_999000", "dtspUserId" to "DTSP_UID_777222")),
            bindDataResult = Result.success(mapOf("vehicleId" to "VEH_SECRET_555", "bindState" to 1)),
            sentinelStatusResult = Result.success(mapOf("sentinelSwitch" to 0, "tuserId" to "TUSER_999000")),
            rncStatusResult = Result.success(mapOf("rncSwitch" to 1)),
        )
        assertEquals(EagleEyeVerdict.MissingParams, missingTuserReport.verdict)
        assertTrue(missingTuserReport.reportText.contains("tspUserInfo.tuserId(len=12)"))
        assertTrue(missingTuserReport.reportText.contains("A00471"))
        assertTrue(missingTuserReport.reportText.contains("1) 哨兵状态"))
        assertTrue(missingTuserReport.reportText.contains("rncStatus"))
        assertFalse(missingTuserReport.reportText.contains("TUSER_999000"))
        assertFalse(missingTuserReport.reportText.contains("DTSP_UID_777222"))
        assertFalse(missingTuserReport.reportText.contains("SDK_UID_888111"))
        assertFalse(missingTuserReport.reportText.contains("VEH_SECRET_555"))

        // 模拟第二次补头尝试成功 -> 自动判别 Ready 并记录生效方式
        val fallbackSuccessReport = buildEagleEyeProbeReport(
            vehicleMasked = "LNNA*********2165",
            platformLabel = "NTSP_V3(raw=0)",
            roomAttempts = listOf(
                EagleEyeAttemptResult(
                    "body(tuserId+userId@tspUserInfo.tuserId)",
                    Result.failure(BusinessRejectedException("S0500", "未查询到绑车信息", "/ast/clairvoyance/room/apply")),
                ),
                EagleEyeAttemptResult(
                    "hdr+vinCode(@tspUserInfo.tuserId)",
                    Result.success(mapOf("roomId" to "rm_v2_secret", "webrtcUrl" to "webrtc://live.chery.cn/r1?sig=s999")),
                ),
            ),
            sbxAttempts = listOf(
                EagleEyeAttemptResult("hdr(TuserID+tuserId@tspUserInfo.tuserId)", Result.success(mapOf("boxOnline" to 1))),
            ),
            permissionsResult = Result.success(emptyList()),
        )
        assertEquals(EagleEyeVerdict.Ready, fallbackSuccessReport.verdict)
        assertEquals("rm_v2_secret", fallbackSuccessReport.roomId)
        assertTrue(fallbackSuccessReport.verdictDetail.contains("hdr+vinCode(@tspUserInfo.tuserId)"))
        assertTrue(fallbackSuccessReport.reportText.contains("webrtc://***?keys=[sig]"))
        assertFalse(fallbackSuccessReport.reportText.contains("rm_v2_secret"))
        assertFalse(fallbackSuccessReport.reportText.contains("s999"))
    }

    @Test
    fun eagleEyeReadOnlySampleSeparatesFourSectionsAndStaysUnconfirmed() {
        // 真实脱敏样例回归：风云 A9L (LNNA*********2165, NTSP_V3 raw=0)
        val thirtyNineReadOnlyPerms = (1..39).map { i ->
            PermissionNode(code = "V_C_202$i", id = "202$i", pid = "202", text = "只读车况项$i")
        }
        val sampleReport = buildEagleEyeProbeReport(
            vehicleMasked = "LNNA*********2165",
            platformLabel = "NTSP_V3(raw=0)",
            roomAttempts = emptyList(),
            sbxAttempts = listOf(
                EagleEyeAttemptResult(
                    "readonly(sbxDetail)",
                    Result.failure(BusinessRejectedException("A00567", "渠道ID为空", "/ast/v1/sbx/box/detail")),
                ),
            ),
            permissionsResult = Result.success(thirtyNineReadOnlyPerms),
            sentinelStatusResult = Result.success(mapOf("vin" to "LNNA*********2165", "switchStatus" to "0")),
            rncStatusResult = Result.failure(BusinessRejectedException("A00471", "TuserID为空", "/ast/v1/rnc/status")),
        )

        // 1. 本例总状态必须为「千里眼未确认」，绝不是 Ready 或 MissingParams
        assertEquals(EagleEyeVerdict.Unconfirmed, sampleReport.verdict)
        assertEquals("千里眼未确认", sampleReport.verdict.label)

        // 2. 四项分开显示：哨兵状态 / RNC-哨兵盒查询 / 千里眼明确权限 / 视频链路是否验证
        assertTrue(sampleReport.reportText.contains("1) 哨兵状态 (/asd/v1/sub/sentinel):"))
        assertTrue(sampleReport.reportText.contains("2) RNC/哨兵盒查询:"))
        assertTrue(sampleReport.reportText.contains("3) 千里眼明确权限 (权限树筛选):"))
        assertTrue(sampleReport.reportText.contains("4) 视频链路是否验证:"))

        // 3. 分别保留 A00471（rncStatus）和 A00567（sbxDetail），且未申请房间显示「视频链路未测试」
        assertTrue(sampleReport.sentinelStatusSummary.contains("switchStatus"))
        assertTrue(sampleReport.rncAndSbxSummary.contains("A00471"))
        assertTrue(sampleReport.rncAndSbxSummary.contains("TuserID为空"))
        assertTrue(sampleReport.rncAndSbxSummary.contains("A00567"))
        assertTrue(sampleReport.rncAndSbxSummary.contains("渠道ID为空"))
        assertTrue(sampleReport.verdictDetail.contains("A00471"))
        assertTrue(sampleReport.verdictDetail.contains("A00567"))
        assertTrue(sampleReport.eyePermsSummary.contains("totalPerms=39"))
        assertTrue(sampleReport.eyePermsSummary.contains("matched=0"))
        assertTrue(sampleReport.videoLinkSummary.contains("视频链路未测试"))
        assertTrue(sampleReport.reportText.contains("视频链路未测试"))

        // 4. 负向回归 A：仅命中「哨兵」词，不能计入千里眼明确权限，也不能显示 Ready
        val sentinelKeywordOnly = buildEagleEyeProbeReport(
            vehicleMasked = "LNNA*********2165",
            platformLabel = "NTSP_V3(raw=0)",
            roomAttempts = emptyList(),
            sbxAttempts = listOf(
                EagleEyeAttemptResult(
                    "readonly(sbxDetail)",
                    Result.failure(BusinessRejectedException("A00567", "渠道ID为空", "/ast/v1/sbx/box/detail")),
                ),
            ),
            permissionsResult = Result.success(
                listOf(PermissionNode(code = "ctlSentinel", id = "214", pid = "0", text = "哨兵模式")),
            ),
            sentinelStatusResult = Result.success(mapOf("switchStatus" to "1")),
            rncStatusResult = Result.failure(BusinessRejectedException("A00471", "TuserID为空", "/ast/v1/rnc/status")),
        )
        assertEquals(EagleEyeVerdict.Unconfirmed, sentinelKeywordOnly.verdict)
        assertTrue(sentinelKeywordOnly.eyePermsSummary.contains("matched=0"))
        assertTrue(sentinelKeywordOnly.videoLinkSummary.contains("视频链路未测试"))

        // 5. 负向回归 B：仅哨兵盒详情 sbxDetail 成功（未申请房间），也不能显示 Ready
        val sbxOnlyOk = buildEagleEyeProbeReport(
            vehicleMasked = "LNNA*********2165",
            platformLabel = "NTSP_V3(raw=0)",
            roomAttempts = emptyList(),
            sbxAttempts = listOf(
                EagleEyeAttemptResult("readonly(sbxDetail)", Result.success(mapOf("boxOnline" to 1))),
            ),
            permissionsResult = Result.success(emptyList()),
            sentinelStatusResult = Result.success(mapOf("switchStatus" to "0")),
            rncStatusResult = Result.success(mapOf("rncState" to 1)),
        )
        assertEquals(EagleEyeVerdict.Unconfirmed, sbxOnlyOk.verdict)
        assertTrue(sbxOnlyOk.videoLinkSummary.contains("视频链路未测试"))

        // 6. 负向回归 C：即便命中明确千里眼权限，只要未申请房间，依然必须显示「千里眼未确认」与「视频链路未测试」
        val explicitPermNoRoom = buildEagleEyeProbeReport(
            vehicleMasked = "LNNA*********2165",
            platformLabel = "NTSP_V3(raw=0)",
            roomAttempts = emptyList(),
            sbxAttempts = listOf(
                EagleEyeAttemptResult("readonly(sbxDetail)", Result.success(mapOf("boxOnline" to 1))),
            ),
            permissionsResult = Result.success(
                listOf(PermissionNode(code = "ctlEagleEye", id = "215", pid = "0", text = "千里眼")),
            ),
            sentinelStatusResult = Result.success(mapOf("switchStatus" to "0")),
            rncStatusResult = Result.success(mapOf("rncState" to 1)),
        )
        assertEquals(EagleEyeVerdict.Unconfirmed, explicitPermNoRoom.verdict)
        assertTrue(explicitPermNoRoom.eyePermsSummary.contains("matched=1"))
        assertTrue(explicitPermNoRoom.videoLinkSummary.contains("视频链路未测试"))
    }

    @Test
    fun engineNumberZeroDigitLeakAcrossAllFormatsAndKeys() {
        val rawText = buildString {
            append("""{"engineNo":"SQRF4J20C24081234","engineNumber":"E4T15C654321","engineCode":"SQRH4J1525019876",""")
            append(""""engineSn":"ENG55667788","engineModel":"F4J20C334455","engNo":"AB998877","motorNo":"TZ210XS112233",""")
            append(""""driveMotorNo":"DM77889900","fdj":"FDJ445566","fdjh":"99112233","batteryPackSn":"PACK88776655",""")
            append(""""tboxSn":"TB20269988","iccid":"89860412345678901234","imei":"861234567890123","imsi":"460001234567890",""")
            append(""""engine":"SQRF4J16C007788","engineState":"0","engineRunning":false,"vehicleTypeId":"13846288"} """)
            append("发动机号：SQRF4J20C24081234 发动机编号: 99663311 电机号 TZ210XSA123456 ")
            append("裸露 SQRF4J16C001234 F4J20C24085566 SQRF4J20C****4321 ")
            append("正常报错: 发动机号不能为空 ")
            append("车型: T28PHEV_SQRH4J15舒适型 T26MY_F4J20C_7DCT400标准型 M1E_SQRF4J20_7DCT400_豪华型")
        }

        val clean = RuiLogSanitizer.sanitizeText(rawText)

        // 发动机号 / 电机号 / 电池包号 / TBox / SIM 等任何数字碎片均不得泄露
        val forbiddenSnippets = listOf(
            "2408", "1234", "6543", "4321", "2501", "9876", "5566", "7788", "3344",
            "9988", "1122", "8899", "4455", "9911", "8877", "9966", "3311", "0077",
            "898604", "861234", "460001", "SQRF4J20C", "SQRF4J16C", "E4T15C", "TZ210XS",
        )
        for (secret in forbiddenSnippets) {
            assertFalse("不应泄露敏感碎片 '$secret'，实际: $clean", clean.contains(secret))
        }

        // 保留排障必须字段、正常中文提示与车型代号
        assertTrue(clean.contains("\"engineState\":\"0\""))
        assertTrue(clean.contains("\"engineRunning\":false"))
        assertTrue(clean.contains("\"vehicleTypeId\":\"13846288\""))
        assertTrue(clean.contains("发动机号不能为空"))
        assertTrue(clean.contains("T28PHEV_SQRH4J15舒适型"))
        assertTrue(clean.contains("T26MY_F4J20C_7DCT400标准型"))
        assertTrue(clean.contains("M1E_SQRF4J20_7DCT400_豪华型"))

        // 结构化 Payload 同样零数字泄露，同时保留 boolean 型 engine 能力标记
        val payload = linkedMapOf<String, Any?>(
            "engineNo" to "SQRF4J20C24081234",
            "engineNumber" to "24081234",
            "engineCode" to "F4J20C998877",
            "engine" to "SQRF4J16C001234",
            "fdjh" to "77665544",
            "motorNo" to "TZ210XS889900",
            "engineState" to "0",
            "capabilities" to mapOf("engine" to true, "climate" to true),
            "vehicleName" to "T26MY_F4J20C_7DCT400标准型",
        )
        val safePayload = RuiLogSanitizer.sanitizePayload(payload)
        for (secret in listOf("2408", "1234", "9988", "0012", "7766", "5544", "8899")) {
            assertFalse("Payload 不应泄露 '$secret': $safePayload", safePayload.contains(secret))
        }
        assertTrue(safePayload.contains("\"engineNo\":\"[REDACTED]\""))
        assertTrue(safePayload.contains("\"engine\":\"[REDACTED]\""))
        assertTrue(safePayload.contains("\"capabilities\":{\"engine\":true,\"climate\":true}"))
        assertTrue(safePayload.contains("\"vehicleName\":\"T26MY_F4J20C_7DCT400标准型\""))
    }

    @Test
    fun quotedSpacesAddressPlateTrackAndHttpUrlZeroLeak() {
        val rawJson = """{"address":"安徽省 芜湖市 中山路 88号","startPlace":"合肥南站 东广场","endPlace":"芜湖 镜湖区","ownerName":"张 三","engineNo":"SQRF4J20C 24081234","plateNo":"皖B12345","airState":"1","temperature":"24"}"""
        val cleanText = RuiLogSanitizer.sanitizeText(rawJson)
        for (secret in listOf("安徽省", "芜湖市", "中山路", "88号", "合肥南站", "东广场", "镜湖区", "张 三", "2408", "1234", "皖B", "12345")) {
            assertFalse("带空格敏感值不应泄露 '$secret': $cleanText", cleanText.contains(secret))
        }
        assertTrue(cleanText.contains("\"airState\":\"1\""))
        assertTrue(cleanText.contains("\"temperature\":\"24\""))

        // 裸车牌完全脱敏（不保留省市简称与字母）
        val plateClean = RuiLogSanitizer.sanitizeText("车牌 皖B12345 与 沪AD88888")
        assertFalse(plateClean.contains("皖B"))
        assertFalse(plateClean.contains("沪A"))
        assertTrue(plateClean.contains("[REDACTED_PLATE]"))

        // 轨迹数组直接折叠为点数，绝不泄露坐标
        val trackPayload = mapOf(
            "distance" to "12.8",
            "points" to listOf(
                mapOf("lat" to 31.230416, "lon" to 121.473701),
                mapOf("lat" to 31.231000, "lon" to 121.474200),
            ),
            "startPlace" to "安徽省 芜湖市",
        )
        val safeTrack = RuiLogSanitizer.sanitizePayload(trackPayload)
        assertTrue(safeTrack.contains("\"[REDACTED_TRACK pts=2]\""))
        assertFalse(safeTrack.contains("31.23"))
        assertFalse(safeTrack.contains("121.47"))
        assertFalse(safeTrack.contains("芜湖"))

        // HTTP URL 脱敏保留非敏感查询键与值，彻底隐藏敏感参数
        val safeUrl = RuiLogSanitizer.sanitizeHttpUrl(
            "https://cloudrivechery.mychery.com/cheryAppData/vehicleTripRecord/oneDay?vin=LVTD1234567898603&engineNo=SQRF4J20C24081234&token=tok_xyz&searchDate=2026-12-04",
        )
        assertTrue(safeUrl.contains("cloudrivechery.mychery.com/cheryAppData/vehicleTripRecord/oneDay"))
        assertTrue(safeUrl.contains("vin=LVTD*********8603"))
        assertTrue(safeUrl.contains("engineNo=[REDACTED]"))
        assertTrue(safeUrl.contains("token=[REDACTED]"))
        assertTrue(safeUrl.contains("searchDate=2026-12-04"))
        assertFalse(safeUrl.contains("2408"))
        assertFalse(safeUrl.contains("tok_xyz"))
        assertFalse(safeUrl.contains("LVTD1234567898603"))
    }

    @Test
    fun diagnosticHttpTransportCapturesGen2ErrorsDedupsPollAndRedactsSecrets() = runBlocking {
        val logger = RuiDiagnosticLogger(logDir = null, maxEntries = 200)
        val responses = ArrayDeque<Result<RawHttpResponse>>()
        val fakeDelegate = object : CheryHttpTransport {
            override suspend fun requestJson(
                method: String,
                url: String,
                headers: Map<String, String>,
                queryParams: Map<String, String>,
                bodyBytes: ByteArray?,
                readTimeoutMs: Long?,
                operation: String,
                allowConnectionRetry: Boolean,
            ): RawHttpResponse = responses.removeFirst().getOrThrow()

            override suspend fun warmup(hosts: List<String>): Map<String, Long> = emptyMap()
            override suspend fun diagnose(hosts: List<String>): List<HostDiagnostic> = emptyList()
            override fun tripRateLimit(url: String, retryAfterMs: Long?) = Unit
            override fun clearRateLimits() = Unit
            override fun close() = Unit
        }
        val transport = RuiDiagnosticHttpTransport(fakeDelegate, logger)

        // 1. 二代空调 401 参数校验失败：完整抓取路径、请求头键名（不含值）、脱敏请求参数与业务报错，零敏感值泄露
        responses.addLast(
            Result.success(
                RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("code" to 401, "msg" to "请求参数格式不正确", "engineNo" to "SQRF4J20C24081234"),
                    elapsedMs = 128L,
                    protocol = "http/1.1",
                    url = "https://cloudrivechery.mychery.com/cheryAppControl/vehicleCommand/airState",
                ),
            ),
        )
        transport.requestJson(
            method = "POST",
            url = "https://cloudrivechery.mychery.com/cheryAppControl/vehicleCommand/airState",
            headers = mapOf("sign" to "TOP_SECRET_SIGN", "access_token" to "SECRET_TOK_999", "userid" to "UID_888777"),
            queryParams = emptyMap(),
            bodyBytes = """{"vin":"LVTD1234567898603","airState":"1","temperature":"24","engineNo":"SQRF4J20C24081234"}""".toByteArray(),
            readTimeoutMs = 15_000L,
            operation = "dtsp:airState",
            allowConnectionRetry = false,
        )

        // 2. 二代 MQTT 接口：绝不泄露 broker 密码或账号
        responses.addLast(
            Result.success(
                RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("code" to 200, "data" to mapOf("username" to "mqtt_u1", "password" to "mqtt_secret_pw", "host" to "mqtt.internal")),
                    elapsedMs = 88L,
                    protocol = "http/1.1",
                    url = "https://cloudrivechery.mychery.com/cheryAppData/baseData/mqttData",
                ),
            ),
        )
        transport.requestJson(
            method = "POST",
            url = "https://cloudrivechery.mychery.com/cheryAppData/baseData/mqttData",
            headers = mapOf("access_token" to "SECRET_TOK_999"),
            queryParams = emptyMap(),
            bodyBytes = """{"vin":"LVTD1234567898603"}""".toByteArray(),
            readTimeoutMs = 10_000L,
            operation = "dtsp:mqttData",
            allowConnectionRetry = true,
        )

        // 3. 登录鉴权接口：彻底隐藏请求体与响应体中的密码和令牌
        responses.addLast(
            Result.success(
                RawHttpResponse(
                    statusCode = 200,
                    data = mapOf("code" to 200, "access_token" to "LIVE_ACCESS_XYZ", "refresh_token" to "LIVE_REFRESH_XYZ"),
                    elapsedMs = 190L,
                    protocol = "h2",
                    url = "https://uaa2c.chery.cn/api/v1/uaa/mobile/token/secret/app",
                ),
            ),
        )
        transport.requestJson(
            method = "POST",
            url = "https://uaa2c.chery.cn/api/v1/uaa/mobile/token/secret/app",
            headers = mapOf("Authorization" to "Basic SECRET_BASIC"),
            queryParams = mapOf("phone" to "13812345678"),
            bodyBytes = """{"phone":"13812345678","password":"MySuperPassword!"}""".toByteArray(),
            readTimeoutMs = 10_000L,
            operation = "uaa:login",
            allowConnectionRetry = false,
        )

        // 4. 二代控车 HTTP 404 抛错：完整记录 [HTTP_ERR] 并原样重抛异常
        responses.addLast(Result.failure(TransportException("HTTP 状态异常：404", 404)))
        try {
            transport.requestJson(
                method = "POST",
                url = "https://cloudrivechery.mychery.com/cheryAppControl/vehicleCommand/seatHeating",
                headers = mapOf("sign" to "TOP_SECRET_SIGN"),
                queryParams = emptyMap(),
                bodyBytes = """{"vin":"LVTD1234567898603","seatHeating":"3"}""".toByteArray(),
                readTimeoutMs = 15_000L,
                operation = "dtsp:seatHeating",
                allowConnectionRetry = false,
            )
            fail("应当原样抛出 TransportException")
        } catch (expected: TransportException) {
            assertEquals(404, expected.statusCode)
        }

        // 5. 连续相同二代回执轮询 1008 去重，状态变为 200 时重新记录
        val pollResp1008 = RawHttpResponse(
            statusCode = 200,
            data = mapOf("code" to 1008, "msg" to "执行中"),
            elapsedMs = 60L,
            protocol = "http/1.1",
            url = "https://cloudrivechery.mychery.com/cheryAppControl/remoteResult/find",
        )
        val pollRespDone = RawHttpResponse(
            statusCode = 200,
            data = mapOf("code" to 200, "msg" to "执行成功"),
            elapsedMs = 65L,
            protocol = "http/1.1",
            url = "https://cloudrivechery.mychery.com/cheryAppControl/remoteResult/find",
        )
        responses.addLast(Result.success(pollResp1008))
        responses.addLast(Result.success(pollResp1008))
        responses.addLast(Result.success(pollRespDone))
        repeat(3) {
            transport.requestJson(
                method = "POST",
                url = "https://cloudrivechery.mychery.com/cheryAppControl/remoteResult/find",
                headers = emptyMap(),
                queryParams = emptyMap(),
                bodyBytes = """{"vin":"LVTD1234567898603","seq":"seq_001"}""".toByteArray(),
                readTimeoutMs = 10_000L,
                operation = "dtsp:receipt",
                allowConnectionRetry = false,
            )
        }

        val lines = logger.snapshotLines()
        val joined = lines.joinToString("\n")

        // 零敏感值泄露断言
        for (secret in listOf(
            "TOP_SECRET_SIGN", "SECRET_TOK_999", "UID_888777", "LVTD1234567898603",
            "SQRF4J20C24081234", "2408", "1234", "mqtt_secret_pw", "mqtt_u1",
            "MySuperPassword!", "LIVE_ACCESS_XYZ", "LIVE_REFRESH_XYZ", "SECRET_BASIC", "13812345678",
        )) {
            assertFalse("HTTP 日志不应泄露 '$secret': $joined", joined.contains(secret))
        }

        // 关键排障字段完整断言
        assertTrue(joined.contains("[HTTP_ERR] [GEN2] POST cloudrivechery.mychery.com/cheryAppControl/vehicleCommand/airState"))
        assertTrue(joined.contains("bizCode=401"))
        assertTrue(joined.contains("请求参数格式不正确"))
        assertTrue(joined.contains("hdrKeys=[access_token,sign,userid]"))
        assertTrue(joined.contains("\"airState\":\"1\""))
        assertTrue(joined.contains("\"temperature\":\"24\""))
        assertTrue(joined.contains("[MQTT_CREDS_REDACTED"))
        assertTrue(joined.contains("[AUTH_REDACTED"))
        assertTrue(joined.contains("[AUTH_RESP_REDACTED"))
        assertTrue(joined.contains("vehicleCommand/seatHeating"))
        assertTrue(joined.contains("http=404"))

        // 轮询去重：2 次相同 1008 只记 1 条，状态变为 200 时记录第 2 条
        val pollLines = lines.filter { it.contains("remoteResult/find") }
        assertEquals(2, pollLines.size)

        // 导出报告头部包含「异常与适配问题汇总」
        val report = logger.buildExportReport(listOf("应用版本: 1.2.10 (10210)"))
        val summaryIdx = report.indexOf("--- 异常与适配问题汇总")
        val eventsIdx = report.indexOf("--- 事件记录")
        assertTrue(summaryIdx in 1 until eventsIdx)
        assertTrue(report.contains("vehicleCommand/airState"))
        assertTrue(report.contains("vehicleCommand/seatHeating"))
    }

    @Test
    fun sanitizerRedactsEncryptedBffQueryParams() {
        val url = "https://mobile-consumer-sapp.chery.cn/web/chery/car-service/v2/car-manage/detail-simple?encryptParam=hZ2HwSXp-/Ej49g57z9tDSIb7pR114ZBmDfZUIHK7xhQHyv0&page=1"
        val cleanUrl = RuiLogSanitizer.sanitizeHttpUrl(url)
        assertFalse(cleanUrl.contains("hZ2HwSXp"))
        assertTrue(cleanUrl.contains("encryptParam=[REDACTED]"))
        assertTrue(cleanUrl.contains("page=1"))

        val cleanText = RuiLogSanitizer.sanitizeText("GET detail-simple?encryptParam=JJu9PiQnxpQXOEADhmhcY2McjTVQdon2jOtjXRg-JGh21kR8")
        assertFalse(cleanText.contains("JJu9PiQnxpQXOEAD"))
        assertTrue(cleanText.contains("encryptParam=[REDACTED]"))
    }
}
