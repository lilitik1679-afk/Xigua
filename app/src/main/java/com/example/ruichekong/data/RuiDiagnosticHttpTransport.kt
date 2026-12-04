package com.example.ruichekong.data

import com.chery.sdk.transport.CheryHttpTransport
import com.chery.sdk.transport.HostDiagnostic
import com.chery.sdk.transport.RawHttpResponse
import kotlinx.coroutines.CancellationException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * SDK 底层 HTTP 诊断拦截包装器：
 * - 完整透明代理 [CheryHttpTransport]，不改动任何超时、重试、代理或异常语义；
 * - 精准抓取每条接口（尤其是二代雄狮 `cloudrivechery.mychery.com` 控车、回执、权限、行程与车况接口）的
 *   方法、脱敏路径/查询键、请求头键名（绝不记录值）、脱敏请求参数、HTTP 状态、耗时、业务返回码与脱敏响应体；
 * - 鉴权/登录/短信/密码/绑车/个人资料接口严格屏蔽请求体与响应体，仅保留状态与错误码；
 * - 对连续完全相同的回执轮询帧去重压缩，避免淹没关键排障上下文。
 */
class RuiDiagnosticHttpTransport(
    private val delegate: CheryHttpTransport,
    private val logger: RuiDiagnosticLogger,
) : CheryHttpTransport {

    private val lastPollSignatureByPath = ConcurrentHashMap<String, String>()
    private val lastStateKeysSignatureByPath = ConcurrentHashMap<String, String>()

    override suspend fun requestJson(
        method: String,
        url: String,
        headers: Map<String, String>,
        queryParams: Map<String, String>,
        bodyBytes: ByteArray?,
        readTimeoutMs: Long?,
        operation: String,
        allowConnectionRetry: Boolean,
    ): RawHttpResponse {
        val startedMs = System.currentTimeMillis()
        val bodyUtf8 = decodeBodyUtf8(bodyBytes)
        val kind = classifyEndpoint(url, operation, bodyUtf8)
        val safeUrl = if (kind.isAuthOrProfile) {
            sanitizeAuthUrl(url, queryParams)
        } else {
            RuiLogSanitizer.sanitizeHttpUrl(url, queryParams)
        }
        val hdrKeys = headers.keys
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sorted()
            .joinToString(",")
        val reqSummary = formatRequestBody(bodyBytes, bodyUtf8, kind)

        try {
            val response = delegate.requestJson(
                method = method,
                url = url,
                headers = headers,
                queryParams = queryParams,
                bodyBytes = bodyBytes,
                readTimeoutMs = readTimeoutMs,
                operation = operation,
                allowConnectionRetry = allowConnectionRetry,
            )
            runCatching {
                logResponse(
                    method = method,
                    safeUrl = safeUrl,
                    operation = operation,
                    hdrKeys = hdrKeys,
                    reqSummary = reqSummary,
                    kind = kind,
                    response = response,
                )
            }
            return response
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            val elapsed = (System.currentTimeMillis() - startedMs).coerceAtLeast(0L)
            runCatching {
                val genTag = if (kind.isGen2) "[GEN2] " else ""
                val msg = buildString {
                    append(genTag)
                    append(method.uppercase(Locale.ROOT)).append(' ').append(safeUrl)
                    if (operation.isNotBlank()) append(" op=").append(RuiLogSanitizer.sanitizeText(operation))
                    if (hdrKeys.isNotBlank()) append(" hdrKeys=[").append(hdrKeys).append(']')
                    if (reqSummary.isNotBlank()) append(" req=").append(reqSummary)
                    append(" elapsed=").append(elapsed).append("ms")
                    append(" err=").append(RuiLogSanitizer.describeThrowable(err))
                }
                logger.warn("HTTP_ERR", msg)
            }
            throw err
        }
    }

    override suspend fun warmup(hosts: List<String>): Map<String, Long> =
        delegate.warmup(hosts)

    override suspend fun diagnose(hosts: List<String>): List<HostDiagnostic> =
        delegate.diagnose(hosts)

    override fun tripRateLimit(url: String, retryAfterMs: Long?) {
        runCatching {
            logger.warn("HTTP_RATE", "tripRateLimit host=${RuiLogSanitizer.sanitizeHttpUrl(url)} retryAfterMs=$retryAfterMs")
        }
        delegate.tripRateLimit(url, retryAfterMs)
    }

    override fun clearRateLimits() = delegate.clearRateLimits()

    override fun close() = delegate.close()

    private fun logResponse(
        method: String,
        safeUrl: String,
        operation: String,
        hdrKeys: String,
        reqSummary: String,
        kind: EndpointKind,
        response: RawHttpResponse,
    ) {
        val biz = extractBizStatus(response.data)
        val isHttpErr = response.statusCode !in 200..299
        val isBizErr = biz.isError
        val isError = isHttpErr || isBizErr

        // 连续相同的回执轮询成功帧去重，仅记录首次与状态变更帧，避免 15 次轮询刷屏
        val basePath = safeUrl.substringBefore('?')
        if (kind.isReceiptPoll && !isError) {
            val sig = "${response.statusCode}|${biz.code}|${biz.msg}|${RuiLogSanitizer.sanitizePayload(response.data, maxChars = 480)}"
            val prev = lastPollSignatureByPath.put(basePath, sig)
            if (prev == sig) return
        } else if (kind.isReceiptPoll) {
            lastPollSignatureByPath.remove(basePath)
        }

        // 例行成功高频车况快照：字段结构未变时保持紧凑摘要，异常或新字段结构时完整记录
        val respBody = when {
            kind.isAuthOrProfile -> formatAuthResponseSummary(response.data, biz)
            kind.isMqtt -> formatMqttResponseSummary(response.data, biz)
            kind.isStream -> RuiLogSanitizer.sanitizeStreamPayload(response.data, maxChars = 1400, maxDepth = 8)
            isError -> RuiLogSanitizer.sanitizePayload(response.data, maxChars = 3200, maxDepth = 10)
            kind.isGen2 && (kind.isControl || kind.isPermissions || kind.isTrip) ->
                RuiLogSanitizer.sanitizePayload(response.data, maxChars = 3600, maxDepth = 10)
            kind.isStateSnapshot -> {
                val keysSig = RuiLogSanitizer.extractPayloadFieldNames(response.data, maxFields = 90, maxDepth = 4).joinToString(",")
                val prevKeys = lastStateKeysSignatureByPath.put(basePath, keysSig)
                if (prevKeys == keysSig) {
                    "keys_unchanged(${keysSig.count { it == ',' } + if (keysSig.isNotEmpty()) 1 else 0})"
                } else {
                    "schema=[$keysSig]"
                }
            }
            kind.isControl || kind.isPermissions || kind.isVehicleMeta || kind.isTrip ->
                RuiLogSanitizer.sanitizePayload(response.data, maxChars = 2400, maxDepth = 8)
            else -> RuiLogSanitizer.sanitizePayload(response.data, maxChars = 1200, maxDepth = 6)
        }

        val genTag = if (kind.isGen2) "[GEN2] " else ""
        val line = buildString {
            append(genTag)
            append(method.uppercase(Locale.ROOT)).append(' ').append(safeUrl)
            if (operation.isNotBlank()) append(" op=").append(RuiLogSanitizer.sanitizeText(operation))
            append(" http=").append(response.statusCode)
            append('(').append(response.elapsedMs).append("ms")
            if (response.protocol.isNotBlank()) append(',').append(response.protocol)
            append(')')
            if (biz.code.isNotBlank()) append(" bizCode=").append(biz.code)
            if (biz.msg.isNotBlank()) append(" bizMsg=").append(biz.msg)
            if ((isError || kind.isGen2) && hdrKeys.isNotBlank()) {
                append(" hdrKeys=[").append(hdrKeys).append(']')
            }
            if (reqSummary.isNotBlank() && (isError || kind.isAuthOrProfile || kind.isGen2 || kind.isControl || kind.isTrip || kind.isPermissions)) {
                append(" req=").append(reqSummary)
            }
            if (respBody.isNotBlank()) {
                append(" resp=").append(respBody)
            }
        }

        when {
            isError -> logger.warn("HTTP_ERR", line)
            kind.isGen2 -> logger.info("HTTP_GEN2", line)
            kind.isControl -> logger.info("HTTP_CTRL", line)
            else -> logger.info("HTTP", line)
        }
    }

    private fun decodeBodyUtf8(bodyBytes: ByteArray?): String? {
        if (bodyBytes == null || bodyBytes.isEmpty()) return null
        if (bodyBytes.size > 65_536) return null
        // 若包含大量不可打印控制字符（二进制/密文），直接判定为非 UTF-8 文本
        val sampleLimit = minOf(bodyBytes.size, 256)
        var nonPrintable = 0
        for (i in 0 until sampleLimit) {
            val b = bodyBytes[i].toInt() and 0xFF
            if (b < 0x09 || (b in 0x0E..0x1F) || b == 0x7F) nonPrintable++
        }
        if (nonPrintable > 4) return null
        return runCatching { bodyBytes.toString(Charsets.UTF_8) }.getOrNull()
    }

    private fun formatRequestBody(bodyBytes: ByteArray?, bodyUtf8: String?, kind: EndpointKind): String {
        if (bodyBytes == null || bodyBytes.isEmpty()) return ""
        if (kind.isAuthOrProfile) return "[AUTH_REDACTED len=${bodyBytes.size}]"
        if (bodyUtf8 == null) return "[BINARY_BODY len=${bodyBytes.size}]"
        val maxChars = if (kind.isGen2 || kind.isControl) 1600 else 900
        return RuiLogSanitizer.sanitizeJsonOrBodyText(bodyUtf8, maxChars = maxChars)
    }

    private fun sanitizeAuthUrl(url: String, extraQuery: Map<String, String>): String {
        val base = RuiLogSanitizer.sanitizeHttpUrl(url.substringBefore('?'))
        val keys = LinkedHashSet<String>()
        val rawQuery = url.substringAfter('?', "")
        if (rawQuery.isNotBlank()) {
            rawQuery.split('&').forEach { seg ->
                val k = seg.substringBefore('=').trim()
                if (k.isNotEmpty()) keys += RuiLogSanitizer.sanitizeText(k)
            }
        }
        extraQuery.keys.forEach { k ->
            if (k.isNotBlank()) keys += RuiLogSanitizer.sanitizeText(k)
        }
        return if (keys.isEmpty()) base else "$base?keys=[${keys.joinToString(",")}]"
    }

    private fun formatAuthResponseSummary(data: Map<String, Any?>, biz: BizStatus): String {
        val keys = data.keys.take(16).joinToString(",") { RuiLogSanitizer.sanitizeText(it) }
        return "[AUTH_RESP_REDACTED keys=[$keys] code=${biz.code.ifBlank { "-" }}]"
    }

    private fun formatMqttResponseSummary(data: Map<String, Any?>, biz: BizStatus): String {
        val fields = RuiLogSanitizer.extractPayloadFieldNames(data, maxFields = 32, maxDepth = 4)
        return "[MQTT_CREDS_REDACTED fields=[${fields.joinToString(",")}] code=${biz.code.ifBlank { "-" }}]"
    }

    private fun extractBizStatus(data: Map<String, Any?>): BizStatus {
        val rawCode = (data["code"] ?: data["status"] ?: data["resultCode"] ?: data["errCode"] ?: data["retCode"])
            ?.toString()
            ?.trim()
            .orEmpty()
        val rawMsg = (data["msg"] ?: data["message"] ?: data["errorMsg"] ?: data["errMsg"] ?: data["desc"] ?: data["error_description"])
            ?.toString()
            ?.trim()
            .orEmpty()
        val safeMsg = RuiLogSanitizer.sanitizeText(rawMsg).take(120)
        val successField = data["success"]
        val normCode = rawCode.uppercase(Locale.ROOT)
        val isSuccessCode = normCode.isEmpty() ||
            normCode == "200" ||
            normCode == "0" ||
            normCode == "0000" ||
            normCode == "2000" ||
            normCode == "1008" || // 二代回执轮询执行中
            normCode == "OK" ||
            normCode == "SUCCESS"
        val isError = (successField is Boolean && !successField) || !isSuccessCode
        return BizStatus(code = rawCode, msg = safeMsg, isError = isError)
    }

    private fun classifyEndpoint(url: String, operation: String, bodyUtf8: String?): EndpointKind {
        val lowUrl = url.lowercase(Locale.ROOT)
        val lowOp = operation.lowercase(Locale.ROOT)
        val lowBody = bodyUtf8?.lowercase(Locale.ROOT).orEmpty()

        val isAuthByPath = AUTH_KEYWORDS.any { lowUrl.contains(it) || lowOp.contains(it) }
        val isAuthByBody = lowBody.isNotEmpty() && (
            lowBody.contains("\"password\"") ||
                lowBody.contains("\"passwd\"") ||
                lowBody.contains("\"safepasswd\"") ||
                lowBody.contains("\"smscode\"") ||
                lowBody.contains("\"verifycode\"") ||
                lowBody.contains("\"verificationcode\"") ||
                lowBody.contains("\"refreshtoken\"") ||
                lowBody.contains("\"refresh_token\"") ||
                lowBody.contains("password=") ||
                lowBody.contains("smscode=")
            )
        val isProfile = lowUrl.contains("userinfo") ||
            lowUrl.contains("user/profile") ||
            lowUrl.contains("memberinfo") ||
            lowUrl.contains("getuser") ||
            lowOp.contains("userinfo") ||
            lowOp.contains("profile")

        val isGen2 = lowUrl.contains("cloudrivechery") ||
            lowUrl.contains("/cheryappcontrol/") ||
            lowUrl.contains("/cheryappdata/") ||
            lowOp.startsWith("dtsp:") ||
            lowOp.contains("legacy")

        val isReceiptPoll = lowUrl.contains("/remoteresult/find") ||
            lowUrl.contains("/vc/result") ||
            lowUrl.contains("/control/result") ||
            lowOp.contains("receipt")

        val isControl = isReceiptPoll ||
            lowUrl.contains("/cheryappcontrol/") ||
            lowUrl.contains("/vehiclecommand/") ||
            lowUrl.contains("/asc/v1/vc/") ||
            lowOp.contains("control") ||
            lowOp.contains("command")

        val isPermissions = lowUrl.contains("permission") ||
            lowUrl.contains("authority") ||
            lowOp.contains("perm") ||
            lowOp.contains("menu")

        val isStateSnapshot = lowUrl.contains("getvehicleconditiondata") ||
            lowUrl.contains("/rtdata") ||
            lowUrl.contains("/vehicle/state") ||
            lowOp.contains("condition") ||
            lowOp.contains("rtdata")

        val isTrip = lowUrl.contains("trip") ||
            lowUrl.contains("drive") ||
            lowUrl.contains("track") ||
            lowOp.contains("trip") ||
            lowOp.contains("drive")

        val isMqtt = lowUrl.contains("mqtt") || lowOp.contains("mqtt")

        val isVehicleMeta = lowUrl.contains("detail") ||
            lowUrl.contains("vehicle") ||
            lowUrl.contains("air") ||
            lowUrl.contains("origin")

        val isStream = lowUrl.contains("clairvoyance") ||
            lowUrl.contains("eagle") ||
            lowUrl.contains("/sbx/") ||
            lowUrl.contains("/rnc/")

        return EndpointKind(
            isAuthOrProfile = isAuthByPath || isAuthByBody || isProfile,
            isGen2 = isGen2,
            isControl = isControl,
            isReceiptPoll = isReceiptPoll,
            isPermissions = isPermissions,
            isStateSnapshot = isStateSnapshot,
            isTrip = isTrip,
            isMqtt = isMqtt,
            isVehicleMeta = isVehicleMeta,
            isStream = isStream,
        )
    }

    private data class EndpointKind(
        val isAuthOrProfile: Boolean,
        val isGen2: Boolean,
        val isControl: Boolean,
        val isReceiptPoll: Boolean,
        val isPermissions: Boolean,
        val isStateSnapshot: Boolean,
        val isTrip: Boolean,
        val isMqtt: Boolean,
        val isVehicleMeta: Boolean,
        val isStream: Boolean,
    )

    private data class BizStatus(
        val code: String,
        val msg: String,
        val isError: Boolean,
    )

    companion object {
        private val AUTH_KEYWORDS = listOf(
            "/uaa/", "uaa2c.", "/oauth/", "/login", "login", "/sms", "sendsms",
            "/token", "token/secret", "refresh_token", "refreshtoken",
            "password", "passwd", "safepass", "captcha", "verify",
            "/bind", "/unbind", "pcode", "session", "auth/token", "auth/login",
        )
    }
}
