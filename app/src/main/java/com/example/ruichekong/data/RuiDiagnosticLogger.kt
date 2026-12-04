package com.example.ruichekong.data

import android.content.Context
import com.chery.sdk.BusinessRejectedException
import com.chery.sdk.RateLimitException
import com.chery.sdk.TransportException
import com.chery.sdk.crypto.CheryCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 严格脱敏工具：确保任何写入日志、剪贴板或导出文件的文本都不含明文 VIN、手机号、密码、令牌、PIN 或经纬度。
 */
object RuiLogSanitizer {

    private val jwtRegex = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}""")

    private val sensitiveFieldValueRegex = Regex(
        """(?i)(?<![A-Za-z0-9_])("?(?:access_?token|refresh_?token|sdk_?token|token|globalId|authorization|password|passwd|safePasswd|vehiclePass|verificationCode|verifyCode|smsCode|secret|cookie|phone|mobile|tel|deviceId|androidId|oaid|gaid|bleMac|btMac|wifiMac|macAddr|macAddress|licenseNum|licensePlate|plateNo|plateNum|engineNum|engineNo|serialNo|tboxSn|deviceSn|sn|gcj02Lat|gcj02Lon|wgs84Lat|wgs84Lon|latitude|longitude|lat|lon|lng|address|addr|idCard|unionid|openid|email|ownerName|realName|wifiSsid|ssid|bssid|sig|userSig|privateMapKey|streamKey|playKey|authKey|accessKey|secretKey|appKey|txSecret|txTime|roomId|roomNo|roomCode|tuserId|tspUserId|dtspUserId|stspUserId|huUserId|userId|tboxId|vehicleId)"?\s*[:=]\s*"?)(?!\[REDACTED)([^"',\s&}\]]+)("?)""",
    )

    private val phoneRegex = Regex("""(?<!\d)(?:\+?86[- ]?)?(1[3-9]\d)\d{4}(\d{4})(?!\d)""")

    private val emailRegex = Regex("""(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}(?![A-Za-z0-9._%+-])""")

    private val macAddressRegex = Regex("""(?<![A-Za-z0-9:-])(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}(?![A-Za-z0-9:-])""")

    private val cnIdCardRegex = Regex("""(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?!\d)""")

    private val cnPlateRegex = Regex("""([京津沪渝冀豫云辽黑湘皖鲁新苏浙赣鄂桂甘晋蒙陕吉闽贵粤青藏川宁琼][A-HJ-NP-Z])[A-HJ-NP-Z0-9]{5,6}""")

    private val privateLanIpRegex = Regex("""(?<!\d)(?:192\.168\.\d{1,3}\.\d{1,3}|10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})(?!\d)""")

    private val rawCoordPairRegex = Regex("""(?<!\d)-?(?:[1-8]?\d\.\d{4,})\s*,\s*-?(?:1[0-7]\d|[1-9]?\d)\.\d{4,}(?!\d)""")

    // 17 位标准车架号（含字母与数字，避开纯数字时间戳与纯英文单词）
    private val vinCandidateRegex = Regex("""(?<![A-Za-z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Za-z0-9])""")

    // 32 位以上裸露十六进制/长密钥串（避开 16 位 vinKey 与常规短 ID）
    private val longOpaqueTokenRegex = Regex("""(?<![A-Za-z0-9/_.-])[A-Fa-f0-9]{32,}(?![A-Za-z0-9/_.-])""")

    // 音视频/流媒体 URL 脱敏：仅保留协议头（https:// / webrtc:// / rtmp:// / wss:// 等）与查询参数键名，绝不保留域名、路径令牌、sig 或 key 值
    private val streamUrlRegex = Regex("""(?i)\b(https?|wss?|webrtc|rtmps?|rtsp)://([^\s"',}\]]+)""")

    private val vinKeys = setOf("vin", "carvin", "vehiclevin", "chassisno", "chassisnumber")

    // 短键或易与业务词（如 platform / ventilation / passenger / template / simple）撞车的敏感键采用精确匹配
    private val sensitiveExactKeys = setOf(
        "lat", "lon", "lng", "latitude", "longitude",
        "gcj02lat", "gcj02lon", "wgs84lat", "wgs84lon",
        "vehiclelat", "vehiclelon", "gpslat", "gpslon", "bdlat", "bdlon", "carlat", "carlon", "poslat", "poslon",
        "gps", "coord", "coords", "coordinate", "coordinates", "addr", "address", "location", "vehiclelocation",
        "tel", "telephone", "phone", "phonenumber", "mobile", "mobilephone",
        "pass", "pwd", "passwd", "password", "safepasswd", "vehiclepass", "pin", "pincode",
        "smscode", "verifycode", "verificationcode", "authcode",
        "sim", "simno", "simcard", "imsi", "imei", "iccid",
        "sn", "tboxsn", "devicesn", "serialno", "serialnum", "enginenum", "engineno",
        "mac", "macaddr", "macaddress", "blemac", "btmac", "wifimac", "bssid", "ssid", "wifissid",
        "uid", "userid", "usercode", "accountid", "memberid", "unionid", "openid", "globalid", "deviceid", "clientid",
        "tuserid", "tspuserid", "dtspuserid", "stspuserid", "huuserid", "bindid", "tboxid", "tboxcode", "vehicleid", "carid", "ownerid", "masteruserid",
        "androidid", "oaid", "gaid", "hostname",
        "idcard", "certno", "certnum", "realname", "ownername", "username", "nickname", "email",
        "plate", "plateno", "platenum", "platenumber", "license", "licensenum", "licenseplate", "carplate", "carno", "carnumber",
        "cookie", "authorization", "signature", "sign", "sig", "usersig", "secret", "sessionid",
        "key", "appkey", "accesskey", "secretkey", "streamkey", "playkey", "authkey", "txsecret", "txtime",
        "roomid", "roomno", "roomcode", "trtcroomid", "privatemapkey",
    )

    // 仅保留无歧义长片段，避免误伤 platform / ventilation / passenger / template / simple / engineState 等字段
    private val sensitiveKeyFragments = listOf(
        "token", "passwd", "password", "secret", "authorization", "authtoken",
        "usersig", "accesskey", "secretkey", "streamkey", "playkey", "authkey", "txsecret",
        "globalid", "cookie", "mobile", "phone", "idcard",
        "latitude", "longitude", "gcj02", "wgs84", "address",
        "licenseplate", "licensenum", "carplate", "plateno", "platenum",
        "enginenum", "engineno", "tboxsn", "devicesn", "serialno",
        "blemac", "btmac", "wifimac", "wifissid", "androidid",
        "imsi", "imei", "iccid",
        "deviceid", "email", "realname", "ownername", "unionid", "openid",
        "verifycode", "verificationcode", "smscode", "safepass", "vehiclepass",
    )

    fun maskVin(vin: String?): String {
        val clean = vin?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (clean.isEmpty()) return ""
        return CheryCrypto.maskVin(clean)
    }

    fun maskPhone(phone: String?): String {
        val clean = phone?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        return CheryCrypto.maskPhone(clean)
    }

    fun sanitizeText(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var text = raw.replace('\r', ' ').replace('\n', ' ')
        text = jwtRegex.replace(text, "[REDACTED_JWT]")
        text = sensitiveFieldValueRegex.replace(text) { m ->
            "${m.groupValues[1]}[REDACTED]${m.groupValues[3]}"
        }
        text = emailRegex.replace(text, "[REDACTED_EMAIL]")
        text = macAddressRegex.replace(text, "[REDACTED_MAC]")
        text = cnIdCardRegex.replace(text, "[REDACTED_ID]")
        text = cnPlateRegex.replace(text) { m -> "${m.groupValues[1]}*****" }
        text = privateLanIpRegex.replace(text, "[LAN_IP]")
        text = rawCoordPairRegex.replace(text, "[REDACTED_COORD]")
        text = phoneRegex.replace(text) { m ->
            "${m.groupValues[1]}****${m.groupValues[2]}"
        }
        text = vinCandidateRegex.replace(text) { m ->
            val token = m.value
            val hasLetter = token.any { it in 'A'..'Z' }
            val hasDigit = token.any { it in '0'..'9' }
            if (hasLetter && hasDigit) {
                "${token.take(4)}*********${token.takeLast(4)}"
            } else {
                token
            }
        }
        text = longOpaqueTokenRegex.replace(text, "[REDACTED_HEX]")
        return text
    }

    /**
     * 专用于千里眼/音视频接口回报的强脱敏：
     * 保留 URL 协议头（如 `https://` / `webrtc://` / `rtmp://` / `wss://`）与查询参数键名，
     * 将主机、路径令牌与所有参数值（token / sig / key 等）替换为 `***`。
     */
    fun sanitizeStreamText(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val urlScrubbed = streamUrlRegex.replace(raw) { m ->
            val scheme = m.groupValues[1].lowercase(Locale.ROOT)
            val rest = m.groupValues[2]
            if (rest.startsWith("***")) {
                return@replace m.value
            }
            val queryPart = rest.substringAfter('?', "")
            val queryKeys = if (queryPart.isNotEmpty()) {
                queryPart.split('&')
                    .mapNotNull { seg -> seg.substringBefore('=').trim().takeIf { it.isNotEmpty() } }
                    .distinct()
                    .take(12)
            } else {
                emptyList()
            }
            if (queryKeys.isNotEmpty()) {
                "$scheme://***?keys=[${queryKeys.joinToString(",")}]"
            } else {
                "$scheme://***"
            }
        }
        return sanitizeText(urlScrubbed)
    }

    /** 提取文本中出现过的流媒体/网络协议头（如 `webrtc://`、`https://`、`rtmp://`）。 */
    fun extractUrlSchemes(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return streamUrlRegex.findAll(raw)
            .map { "${it.groupValues[1].lowercase(Locale.ROOT)}://" }
            .distinct()
            .toList()
    }

    /** 递归提取载荷中的 JSON 字段名（不含任何敏感值），便于接口联调核对结构。 */
    fun extractPayloadFieldNames(value: Any?, maxFields: Int = 60, maxDepth: Int = 6): List<String> {
        val out = LinkedHashSet<String>()
        fun walk(node: Any?, prefix: String, depth: Int) {
            if (node == null || depth > maxDepth || out.size >= maxFields) return
            when (node) {
                is Map<*, *> -> {
                    for ((k, v) in node) {
                        if (out.size >= maxFields) break
                        val key = k?.toString()?.trim().orEmpty()
                        if (key.isEmpty()) continue
                        val full = if (prefix.isEmpty()) key else "$prefix.$key"
                        out += full
                        if (v is Map<*, *> || v is Iterable<*>) {
                            walk(v, full, depth + 1)
                        }
                    }
                }
                is Iterable<*> -> {
                    val first = node.firstOrNull { it is Map<*, *> }
                    if (first != null) walk(first, "$prefix[]", depth + 1)
                }
            }
        }
        walk(value, "", 0)
        return out.toList()
    }

    fun sanitizePayload(
        value: Any?,
        maxChars: Int = 5200,
        maxDepth: Int = 10,
        maxMapEntries: Int = 140,
        maxListItems: Int = 80,
    ): String {
        val rendered = renderSanitizedValue(
            value = value,
            depth = 0,
            maxDepth = maxDepth,
            maxMapEntries = maxMapEntries,
            maxListItems = maxListItems,
            scrubStreamUrls = false,
        )
        val scrubbed = sanitizeText(rendered)
        return if (scrubbed.length > maxChars) {
            scrubbed.take(maxChars) + "...(truncated,${scrubbed.length}c)"
        } else {
            scrubbed
        }
    }

    /** 专用于千里眼/流媒体响应载荷的递归脱敏：先清洗完整流地址（保留协议头与参数名），再做常规字段脱敏。 */
    fun sanitizeStreamPayload(
        value: Any?,
        maxChars: Int = 1600,
        maxDepth: Int = 8,
        maxMapEntries: Int = 140,
        maxListItems: Int = 80,
    ): String {
        val rendered = renderSanitizedValue(
            value = value,
            depth = 0,
            maxDepth = maxDepth,
            maxMapEntries = maxMapEntries,
            maxListItems = maxListItems,
            scrubStreamUrls = true,
        )
        val scrubbed = sanitizeText(rendered)
        return if (scrubbed.length > maxChars) {
            scrubbed.take(maxChars) + "...(truncated,${scrubbed.length}c)"
        } else {
            scrubbed
        }
    }

    /**
     * 扁平化提取智云 969 权限菜单树（authoriy / children），避免深层嵌套被截断，
     * 完整保留每个节点的 id / parentId / text / state 及指令相关扩展字段，并严格脱敏。
     */
    fun summarizeZhiyunAuthorityTree(payload: Any?, maxChars: Int = 5400): String {
        val nodes = mutableListOf<String>()
        val skipExtraKeys = setOf("id", "parentid", "pid", "text", "name", "children", "ischildren", "isparent")

        fun walk(node: Any?, depth: Int) {
            if (node == null || depth > 10 || nodes.size >= 160) return
            when (node) {
                is Map<*, *> -> {
                    val id = node["id"]?.toString()?.trim().orEmpty()
                    val parentId = (node["parentId"] ?: node["pid"])?.toString()?.trim().orEmpty()
                    val text = (node["text"] ?: node["name"] ?: node["menuName"])?.toString()?.trim().orEmpty()
                    if (id.isNotEmpty() || text.isNotEmpty()) {
                        val extras = node.entries.mapNotNull { (k, v) ->
                            val key = k?.toString()?.trim().orEmpty()
                            val low = key.lowercase(Locale.ROOT)
                            if (key.isEmpty() || low in skipExtraKeys || isSensitiveKey(key) || isVinKey(key)) return@mapNotNull null
                            if (v == null || v is Map<*, *> || v is Iterable<*> || v is Array<*>) return@mapNotNull null
                            val valStr = v.toString().trim()
                            if (valStr.isEmpty()) return@mapNotNull null
                            "$key=${sanitizeText(valStr).take(48)}"
                        }
                        val header = buildString {
                            if (id.isNotEmpty()) append(id)
                            if (parentId.isNotEmpty()) append("($parentId)")
                            if (isNotEmpty()) append(':')
                            append(sanitizeText(text).take(48))
                            if (extras.isNotEmpty()) {
                                append('[')
                                append(extras.joinToString(","))
                                append(']')
                            }
                        }
                        if (header.isNotBlank()) nodes += header
                    }
                    val children = node["children"]
                    if (children != null) {
                        walk(children, depth + 1)
                    } else {
                        for ((k, v) in node) {
                            val key = k?.toString()?.lowercase(Locale.ROOT).orEmpty()
                            if (isSensitiveKey(key) || isVinKey(key)) continue
                            if (v is Map<*, *> || v is Iterable<*> || v is Array<*>) {
                                walk(v, depth + 1)
                            }
                        }
                    }
                }
                is Iterable<*> -> {
                    for (item in node) {
                        if (nodes.size >= 160) break
                        walk(item, depth + 1)
                    }
                }
                is Array<*> -> {
                    for (item in node) {
                        if (nodes.size >= 160) break
                        walk(item, depth + 1)
                    }
                }
            }
        }

        walk(payload, 0)
        if (nodes.isEmpty()) return sanitizePayload(payload, maxChars = maxChars, maxDepth = 10)
        val joined = sanitizeText(nodes.joinToString(" | "))
        return if (joined.length > maxChars) {
            joined.take(maxChars) + "...(truncated,${joined.length}c)"
        } else {
            joined
        }
    }

    fun describeThrowable(throwable: Throwable): String {
        val parts = mutableListOf(throwable.javaClass.simpleName)
        when (throwable) {
            is BusinessRejectedException -> {
                if (throwable.operation.isNotBlank()) parts += "op=${throwable.operation}"
                if (throwable.code.isNotBlank()) parts += "code=${throwable.code}"
                if (throwable.serverMessage.isNotBlank()) parts += "serverMsg=${sanitizeText(throwable.serverMessage)}"
            }
            is TransportException -> {
                throwable.statusCode?.let { parts += "http=$it" }
            }
            is RateLimitException -> {
                parts += "retryAfterMs=${throwable.retryAfterMs}"
            }
        }
        val msg = sanitizeText(throwable.message)
        if (msg.isNotBlank() && parts.none { it.contains(msg) }) {
            parts += "msg=$msg"
        }
        throwable.cause?.let { cause ->
            val causeMsg = sanitizeText(cause.message)
            parts += "cause=${cause.javaClass.simpleName}${if (causeMsg.isNotBlank()) "($causeMsg)" else ""}"
        }
        return parts.joinToString(" | ")
    }

    private fun isSensitiveKey(key: String): Boolean {
        val normalized = key.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (normalized == "authmethods" || normalized == "autmethod" || normalized == "authtype") return false
        if (normalized in sensitiveExactKeys) return true
        return sensitiveKeyFragments.any { normalized.contains(it) }
    }

    private fun isVinKey(key: String): Boolean {
        val normalized = key.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        return normalized in vinKeys
    }

    private fun renderSanitizedValue(
        value: Any?,
        depth: Int,
        maxDepth: Int,
        maxMapEntries: Int,
        maxListItems: Int,
        scrubStreamUrls: Boolean,
    ): String {
        if (value == null) return "null"
        if (depth >= maxDepth) return "\"[DEPTH_LIMIT]\""
        return when (value) {
            is Map<*, *> -> {
                val entries = value.entries.take(maxMapEntries).joinToString(",") { (k, v) ->
                    val keyStr = k?.toString().orEmpty()
                    val safeVal = when {
                        isVinKey(keyStr) -> "\"${maskVin(v?.toString())}\""
                        isSensitiveKey(keyStr) -> "\"[REDACTED]\""
                        else -> renderSanitizedValue(
                            v,
                            depth + 1,
                            maxDepth,
                            maxMapEntries,
                            maxListItems,
                            scrubStreamUrls,
                        )
                    }
                    "\"${sanitizeText(keyStr)}\":$safeVal"
                }
                val suffix = if (value.size > maxMapEntries) ",\"_more\":${value.size - maxMapEntries}" else ""
                "{$entries$suffix}"
            }
            is Iterable<*> -> {
                val list = value.toList()
                val items = list.take(maxListItems).joinToString(",") {
                    renderSanitizedValue(it, depth + 1, maxDepth, maxMapEntries, maxListItems, scrubStreamUrls)
                }
                val suffix = if (list.size > maxListItems) ",\"...(+${list.size - maxListItems})\"" else ""
                "[$items$suffix]"
            }
            is Array<*> -> renderSanitizedValue(
                value.toList(),
                depth,
                maxDepth,
                maxMapEntries,
                maxListItems,
                scrubStreamUrls,
            )
            is Number, is Boolean -> value.toString()
            else -> {
                val cleaned = if (scrubStreamUrls) {
                    sanitizeStreamText(value.toString())
                } else {
                    sanitizeText(value.toString())
                }
                "\"${cleaned.take(160)}\""
            }
        }
    }
}

/**
 * 本地滚动脱敏诊断日志记录器：
 * - 仅保存在应用 cacheDir/diagnostics/（不进入系统备份，不存任何凭据/完整 VIN/定位/明文手机号）
 * - 支持页面实时预览、一键复制文本、以及通过 FileProvider 分享 .txt 日志文件发给开发者排查
 */
class RuiDiagnosticLogger(
    private val logDir: File? = null,
    private val maxEntries: Int = 420,
) {
    private val lock = Any()
    private val buffer = ArrayDeque<String>(maxEntries + 8)
    private val rollingFile: File? = logDir?.let { File(it, ROLLING_FILE_NAME) }

    private val _recentLines = MutableStateFlow<List<String>>(emptyList())
    val recentLines: StateFlow<List<String>> = _recentLines.asStateFlow()

    private val _entryCount = MutableStateFlow(0)
    val entryCount: StateFlow<Int> = _entryCount.asStateFlow()

    init {
        loadFromDisk()
    }

    fun info(tag: String, message: String) = append("INFO", tag, message)

    fun warn(tag: String, message: String) = append("WARN", tag, message)

    fun error(tag: String, message: String, throwable: Throwable? = null) {
        val detail = if (throwable != null) {
            "$message | ${RuiLogSanitizer.describeThrowable(throwable)}"
        } else {
            message
        }
        append("ERROR", tag, detail)
    }

    /** 记录未捕获崩溃栈（脱敏并同步落盘），方便闪退重开后在日志头部直接定位根因。 */
    fun recordCrash(threadName: String, throwable: Throwable) {
        val frames = buildList {
            var cur: Throwable? = throwable
            var depth = 0
            while (cur != null && depth < 3) {
                if (depth > 0) add("CausedBy:${cur.javaClass.name}(${RuiLogSanitizer.sanitizeText(cur.message).take(160)})")
                cur.stackTrace.take(if (depth == 0) 12 else 6).forEach { el ->
                    add("${el.className}.${el.methodName}(${el.fileName ?: "?"}:${el.lineNumber})")
                }
                cur = cur.cause
                depth++
            }
        }
        val summary = buildString {
            append("thread=").append(RuiLogSanitizer.sanitizeText(threadName).take(48))
            append(" | ").append(throwable.javaClass.name)
            val msg = RuiLogSanitizer.sanitizeText(throwable.message).take(240)
            if (msg.isNotBlank()) append(": ").append(msg)
            if (frames.isNotEmpty()) append(" | stack=").append(frames.joinToString(" <- "))
        }
        append("ERROR", "CRASH", summary)
    }

    fun snapshotLines(): List<String> = synchronized(lock) { buffer.toList() }

    fun buildExportReport(headerLines: List<String>): String {
        val entries = snapshotLines()
        val lastCrash = entries.lastOrNull { it.contains(" [ERROR] [CRASH] ") }
        val now = formatTimestamp(System.currentTimeMillis())
        return buildString {
            appendLine("=== 西瓜诊断日志（已自动脱敏） ===")
            appendLine("导出时间: $now")
            headerLines.forEach { line ->
                appendLine(RuiLogSanitizer.sanitizeText(line))
            }
            if (lastCrash != null) {
                appendLine("最近崩溃记录: $lastCrash")
            }
            appendLine("--- 事件记录（共 ${entries.size} 条） ---")
            if (entries.isEmpty()) {
                appendLine("(暂无记录)")
            } else {
                entries.forEach { appendLine(it) }
            }
        }
    }

    fun writeExportFile(context: Context, headerLines: List<String>): File {
        val dir = logDir ?: File(context.cacheDir, DIAGNOSTICS_DIR)
        if (!dir.exists()) dir.mkdirs()
        cleanupOldExports(dir)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val out = File(dir, "ruixing-diag-$stamp.txt")
        out.writeText(buildExportReport(headerLines), Charsets.UTF_8)
        return out
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _recentLines.value = emptyList()
            _entryCount.value = 0
            runCatching {
                rollingFile?.delete()
                logDir?.listFiles { f -> f.name.startsWith("ruixing-diag-") && f.name.endsWith(".txt") }
                    ?.forEach { it.delete() }
            }
        }
    }

    private fun append(level: String, tag: String, message: String) {
        val ts = formatTimestamp(System.currentTimeMillis())
        val safeMsg = RuiLogSanitizer.sanitizeText(message).take(6000)
        val line = "$ts [$level] [$tag] $safeMsg"
        synchronized(lock) {
            buffer.addLast(line)
            while (buffer.size > maxEntries) {
                buffer.removeFirst()
            }
            val snapshot = buffer.toList()
            _recentLines.value = snapshot
            _entryCount.value = snapshot.size
            persistLocked(snapshot)
        }
    }

    private fun loadFromDisk() {
        val file = rollingFile ?: return
        if (!file.exists()) return
        runCatching {
            val loaded = file.readLines(Charsets.UTF_8)
                .map { RuiLogSanitizer.sanitizeText(it) }
                .filter { it.isNotBlank() }
                .takeLast(maxEntries)
            synchronized(lock) {
                buffer.clear()
                loaded.forEach { buffer.addLast(it) }
                _recentLines.value = loaded
                _entryCount.value = loaded.size
            }
        }
    }

    private fun persistLocked(lines: List<String>) {
        val file = rollingFile ?: return
        runCatching {
            file.parentFile?.let { if (!it.exists()) it.mkdirs() }
            file.writeText(lines.joinToString("\n"), Charsets.UTF_8)
        }
    }

    private fun cleanupOldExports(dir: File) {
        runCatching {
            val exports = dir.listFiles { f -> f.name.startsWith("ruixing-diag-") && f.name.endsWith(".txt") }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
            exports.drop(3).forEach { it.delete() }
        }
    }

    private fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(ms))

    companion object {
        const val DIAGNOSTICS_DIR = "diagnostics"
        private const val ROLLING_FILE_NAME = "rui_diagnostic_log.txt"

        fun create(context: Context): RuiDiagnosticLogger =
            RuiDiagnosticLogger(File(context.applicationContext.cacheDir, DIAGNOSTICS_DIR))
    }
}
