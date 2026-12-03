package com.example.ruichekong

import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.RateLimitException
import com.example.ruichekong.data.RuiDiagnosticLogger
import com.example.ruichekong.data.RuiLogSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
            assertTrue(report.contains("瑞行诊断日志"))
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
}
