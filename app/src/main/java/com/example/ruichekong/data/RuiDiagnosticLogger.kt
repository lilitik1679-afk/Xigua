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
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 严格脱敏工具：确保任何写入日志、剪贴板或导出文件的文本都不含明文 VIN、发动机号（零数字残留）、
 * 车牌号、手机号、密码、令牌、PIN、设备/SIM 识别号、定位坐标、轨迹点或地址信息。
 */
object RuiLogSanitizer {

    private const val SENSITIVE_TEXT_FIELD_PATTERN =
        "access_?token|refresh_?token|sdk_?token|id_?token|auth_?token|token|global_?id|authorization|" +
            "password|passwd|safe_?passwd|vehicle_?pass|car_?password|pin_?pwd|verification_?code|verify_?code|sms_?code|auth_?code|secret|cookie|" +
            "phone|phone_?number|mobile|mobile_?phone|tel|telephone|owner_?phone|owner_?mobile|owner_?tel|buyer_?phone|" +
            "device_?id|android_?id|oaid|gaid|ble_?mac|bt_?mac|wifi_?mac|mac_?addr(?:ess)?|wifi_?ssid|ssid|bssid|" +
            "ble_?key|bluetooth_?key|digital_?key|nfc_?key|" +
            "license_?num|license_?no|license_?plate|plate_?no|plate_?num|plate_?number|car_?plate|car_?no|car_?number|plate|" +
            "drive_?license|driver_?license|driving_?license|" +
            "engine_?num|engine_?no|engine_?number|engine_?sn|engine_?serial(?:_?no)?|engine_?code|engine_?id|engine_?model|" +
            "eng_?no|eng_?num|eng_?code|eng_?sn|" +
            "motor_?no|motor_?num|motor_?number|motor_?sn|motor_?code|motor_?serial|drive_?motor_?no|drive_?motor_?num|drive_?motor_?code|drive_?motor_?sn|front_?motor_?no|rear_?motor_?no|" +
            "fdj|fdjh|fdjhm|powertrain_?no|vin_?engine_?no|chassis_?no|chassis_?num|chassis_?number|frame_?no|frame_?num|frame_?code|" +
            "battery_?no|battery_?sn|battery_?pack_?sn|battery_?pack_?no|battery_?code|pack_?sn|pack_?no|pack_?code|bms_?sn|vcu_?sn|mcu_?sn|ecu_?sn|" +
            "serial_?no|serial_?num|tbox_?sn|tbox_?no|tbox_?code|tbox_?id|tbox_?imei|tbox_?iccid|device_?sn|sn|" +
            "sim_?iccid|sim_?no|sim_?card|iccid|imsi|imei|msisdn|meid|" +
            "gcj02_?lat|gcj02_?lon|wgs84_?lat|wgs84_?lon|vehicle_?lat|vehicle_?lon|gps_?lat|gps_?lon|bd_?lat|bd_?lon|car_?lat|car_?lon|pos_?lat|pos_?lon|latitude|longitude|lat|lon|lng|" +
            "start_?place|end_?place|start_?addr(?:ess)?|end_?addr(?:ess)?|home_?addr(?:ess)?|company_?addr(?:ess)?|work_?addr(?:ess)?|owner_?addr(?:ess)?|park_?addr(?:ess)?|park_?location|poi_?name|poi_?address|vehicle_?location|location|address|addr|" +
            "id_?card(?:_?no|_?num)?|cert_?no|cert_?num|buyer_?cert_?no|invoice_?no|order_?no|contract_?no|" +
            "union_?id|open_?id|email|owner_?name|real_?name|user_?name|nick_?name|buyer_?name|dealer_?name|dealer_?code|shop_?name|store_?name|" +
            "sig|sign|signature|user_?sig|private_?map_?key|stream_?key|play_?key|auth_?key|access_?key|secret_?key|app_?key|tx_?secret|tx_?time|" +
            "encrypt_?param|encrypted_?param|encrypt_?data|" +
            "room_?id|room_?no|room_?code|trtc_?room_?id|" +
            "tuser_?id|tsp_?user_?id|dtsp_?user_?id|stsp_?user_?id|hu_?user_?id|master_?user_?id|user_?id|user_?code|account_?id|member_?id|bind_?id|owner_?id|vehicle_?id|car_?id|client_?id|session_?id"

    private val jwtRegex = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}""")

    // 先清洗带双引号的 JSON 字段（含空格/中文/连字符，如地址、发动机号、姓名），避免仅截断空格前半段导致后半段泄露
    private val sensitiveQuotedFieldRegex = Regex(
        """(?i)(?<![A-Za-z0-9_])("(?:$SENSITIVE_TEXT_FIELD_PATTERN|engine)"\s*:\s*")(?!\[REDACTED)[^"]*(")""",
    )

    // 再清洗非引号或单 token 键值（query 参数、日志 key=value、JSON 数值坐标/ID 等）
    private val sensitiveFieldValueRegex = Regex(
        """(?i)(?<![A-Za-z0-9_])("?(?:$SENSITIVE_TEXT_FIELD_PATTERN)"?\s*[:=]\s*"?)(?!\[REDACTED)([^"',\s&}\]]+)("?)""",
    )

    // 中文标签直出敏感信息（发动机号/电机号/电池编码/身份证/驾驶证等，零数字残留，不误伤「发动机号不能为空」类中文报错）
    private val cnSensitiveLabelRegex = Regex(
        """(?i)(发动机号|发动机编号|发动机码|发动机序列号|电机号|电机编号|驱动电机号|电池包编码|电池编码|身份证号|驾驶证号|行驶证号)\s*(?:[:：=]\s*(?!\[REDACTED)[A-Za-z0-9\-_*]{2,32}|(?=\s*[A-Za-z0-9])(?!\[REDACTED)\s*[A-Za-z0-9\-_*]{4,32})""",
    )

    // 裸露的奇瑞及常见发动机号 / 驱动电机号（带 4 位以上序列号或带星号后缀，零数字残留；不误伤 T28PHEV_SQRH4J15舒适型 / T26MY_F4J20C_7DCT400标准型 等车型代号）
    private val engineSerialRegex = Regex(
        """(?i)(?<![A-Za-z0-9_])(?:SQR[A-Z0-9]{3,7}(?:[-*]?\d{4,}|[-*]{2,}\d{2,})|(?:F4J|E4T|E4G|H4J|G4J|D4T|4G15|4J16|4J20|484F|481F|477F|473F)[A-Z0-9]{1,5}(?:[-*]?\d{4,}|[-*]{2,}\d{2,})|TZ\d{3}[A-Z]{1,4}[A-Z0-9]{0,4}(?:[-*]?\d{4,}|[-*]{2,}\d{2,}))(?![A-Za-z0-9_])""",
    )

    private val phoneRegex = Regex("""(?<!\d)(?:\+?86[- ]?)?(1[3-9]\d)\d{4}(\d{4})(?!\d)""")

    private val emailRegex = Regex("""(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}(?![A-Za-z0-9._%+-])""")

    private val macAddressRegex = Regex("""(?<![A-Za-z0-9:-])(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}(?![A-Za-z0-9:-])""")

    private val cnIdCardRegex = Regex("""(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?!\d)""")

    // 车牌号整段彻底脱敏，不保留归属地或字母数字
    private val cnPlateRegex = Regex("""[京津沪渝冀豫云辽黑湘皖鲁新苏浙赣鄂桂甘晋蒙陕吉闽贵粤青藏川宁琼][A-HJ-NP-Z][A-HJ-NP-Z0-9]{5,6}""")

    private val privateLanIpRegex = Regex("""(?<!\d)(?:192\.168\.\d{1,3}\.\d{1,3}|10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})(?!\d)""")

    private val rawCoordPairRegex = Regex("""(?<!\d)-?(?:[1-8]?\d\.\d{4,})\s*,\s*-?(?:1[0-7]\d|[1-9]?\d)\.\d{4,}(?!\d)""")

    // 17 位标准车架号（含字母与数字，避开纯数字时间戳与纯英文单词）
    private val vinCandidateRegex = Regex("""(?<![A-Za-z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Za-z0-9])""")

    // 32 位以上裸露十六进制/长密钥串（避开 16 位 vinKey 与常规短 ID）
    private val longOpaqueTokenRegex = Regex("""(?<![A-Za-z0-9/_.-])[A-Fa-f0-9]{32,}(?![A-Za-z0-9/_.-])""")

    // 音视频/流媒体 URL 脱敏：仅保留协议头（https:// / webrtc:// / rtmp:// / wss:// 等）与查询参数键名，绝不保留域名、路径令牌、sig 或 key 值
    private val streamUrlRegex = Regex("""(?i)\b(https?|wss?|webrtc|rtmps?|rtsp)://([^\s"',}\]]+)""")

    private val vinKeys = setOf("vin", "carvin", "vehiclevin", "vincode")

    private val trackCollectionKeys = setOf(
        "points", "track", "tracks", "tracklist", "trackpoints",
        "locus", "gpslist", "coordlist", "polyline", "routepoints", "pathpoints",
    )

    // 短键或易与业务词（如 platform / ventilation / passenger / template / simple / engineState）撞车的敏感键采用精确匹配
    private val sensitiveExactKeys = setOf(
        "lat", "lon", "lng", "latitude", "longitude",
        "gcj02lat", "gcj02lon", "wgs84lat", "wgs84lon",
        "vehiclelat", "vehiclelon", "gpslat", "gpslon", "bdlat", "bdlon", "carlat", "carlon", "poslat", "poslon",
        "gps", "coord", "coords", "coordinate", "coordinates", "addr", "address", "location", "vehiclelocation",
        "startplace", "endplace", "startaddress", "endaddress", "startaddr", "endaddr", "startname", "endname",
        "homeaddress", "companyaddress", "workaddress", "owneraddr", "owneraddress", "parkaddr", "parkaddress", "parklocation",
        "poiname", "poiaddress", "cityname", "districtname", "provincename", "street", "roadname", "locationname", "locname",
        "tel", "telephone", "phone", "phonenumber", "mobile", "mobilephone", "ownerphone", "ownermobile", "ownertel", "buyerphone",
        "pass", "pwd", "passwd", "password", "safepasswd", "vehiclepass", "carpassword", "pin", "pincode", "pinpwd",
        "smscode", "verifycode", "verificationcode", "authcode",
        "sim", "simno", "simcard", "simiccid", "imsi", "imei", "iccid", "msisdn", "meid",
        "sn", "tboxsn", "tboxno", "tboxcode", "tboxid", "tboximei", "tboxiccid", "devicesn", "serialno", "serialnum",
        "engineno", "enginenum", "enginenumber", "enginesn", "engineserial", "engineserialno", "enginecode", "engineid", "enginemodel",
        "engno", "engnum", "engcode", "engsn",
        "motorno", "motornum", "motornumber", "motorsn", "motorcode", "motorserial",
        "drivemotorno", "drivemotornum", "drivemotorcode", "drivemotorsn", "frontmotorno", "rearmotorno",
        "fdj", "fdjh", "fdjhm", "powertrainno", "vinengineno",
        "chassisno", "chassisnum", "chassisnumber", "frameno", "framenum", "framecode", "ein",
        "batteryno", "batterysn", "batterypacksn", "batterypackno", "batterycode", "packsn", "packno", "packcode",
        "bmssn", "vcusn", "mcusn", "ecusn",
        "mac", "macaddr", "macaddress", "blemac", "btmac", "wifimac", "bssid", "ssid", "wifissid",
        "blekey", "bluetoothkey", "digitalkey", "nfckey",
        "uid", "userid", "usercode", "accountid", "memberid", "unionid", "openid", "globalid", "deviceid", "clientid",
        "tuserid", "tspuserid", "dtspuserid", "stspuserid", "huuserid", "bindid", "vehicleid", "carid", "ownerid", "masteruserid",
        "androidid", "oaid", "gaid", "hostname",
        "idcard", "idcardno", "idcardnum", "certno", "certnum", "buyercertno",
        "drivelicense", "driverlicense", "drivinglicense", "invoiceno", "orderno", "contractno",
        "realname", "ownername", "username", "nickname", "buyername", "dealername", "dealercode", "shopname", "storename", "email",
        "plate", "plateno", "platenum", "platenumber", "license", "licenseno", "licensenum", "licenseplate", "carplate", "carno", "carnumber",
        "cookie", "authorization", "signature", "sign", "sig", "usersig", "secret", "sessionid",
        "key", "appkey", "accesskey", "secretkey", "streamkey", "playkey", "authkey", "txsecret", "txtime",
        "encryptparam", "encryptedparam", "encryptdata",
        "roomid", "roomno", "roomcode", "trtcroomid", "privatemapkey",
    )

    // 仅保留无歧义长片段，避免误伤 platform / ventilation / passenger / template / simple / engineState / batterySoc 等字段
    private val sensitiveKeyFragments = listOf(
        "token", "passwd", "password", "secret", "authorization", "authtoken",
        "usersig", "accesskey", "secretkey", "streamkey", "playkey", "authkey", "txsecret",
        "encryptparam", "encryptedparam",
        "globalid", "cookie", "mobile", "phone", "idcard", "certno", "certnum",
        "latitude", "longitude", "gcj02", "wgs84", "address",
        "startplace", "endplace", "startaddr", "endaddr", "homeaddr", "companyaddr", "owneraddr", "parkaddr", "parklocation",
        "licenseplate", "licensenum", "licenseno", "carplate", "plateno", "platenum", "platenumber", "drivelicense", "drivinglicense",
        "enginenum", "engineno", "enginenumber", "enginesn", "engineserial", "enginecode", "engineid", "enginemodel",
        "motorno", "motornum", "motornumber", "motorsn", "motorcode", "motorserial",
        "fdjh", "fdjhm", "chassisno", "chassisnum", "frameno", "framenum",
        "batterysn", "batterycode", "packsn", "packcode",
        "tboxsn", "tboxcode", "tboxid", "devicesn", "serialno", "serialnum",
        "blemac", "btmac", "wifimac", "wifissid", "blekey", "bluetoothkey", "digitalkey", "nfckey", "androidid",
        "imsi", "imei", "iccid", "msisdn", "meid",
        "deviceid", "email", "realname", "ownername", "ownerphone", "ownermobile", "buyername", "buyerphone", "unionid", "openid",
        "verifycode", "verificationcode", "smscode", "safepass", "vehiclepass",
        "invoiceno", "contractno",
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
        text = sensitiveQuotedFieldRegex.replace(text) { m ->
            "${m.groupValues[1]}[REDACTED]${m.groupValues[2]}"
        }
        text = sensitiveFieldValueRegex.replace(text) { m ->
            "${m.groupValues[1]}[REDACTED]${m.groupValues[3]}"
        }
        text = cnSensitiveLabelRegex.replace(text) { m ->
            "${m.groupValues[1]}=[REDACTED]"
        }
        text = engineSerialRegex.replace(text, "[REDACTED_ENGINE_NO]")
        text = emailRegex.replace(text, "[REDACTED_EMAIL]")
        text = macAddressRegex.replace(text, "[REDACTED_MAC]")
        text = cnIdCardRegex.replace(text, "[REDACTED_ID]")
        text = cnPlateRegex.replace(text, "[REDACTED_PLATE]")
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
     * 专用于 HTTP 请求 URL 脱敏：保留协议、域名与路径（路径中如出现 VIN/发动机号/密钥段同步脱敏），
     * 查询参数保留键名，敏感键值全部置为 `[REDACTED]`，VIN 键仅留掩码。
     */
    fun sanitizeHttpUrl(rawUrl: String?, extraQuery: Map<String, String> = emptyMap()): String {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val parsed = runCatching { URI(trimmed) }.getOrNull()
        val hostPath = if (parsed != null && !parsed.host.isNullOrBlank()) {
            val path = sanitizeText(parsed.rawPath.orEmpty())
            "${parsed.host}$path"
        } else {
            sanitizeText(trimmed.substringBefore('?'))
        }
        val queryMap = LinkedHashMap<String, String>()
        val rawQuery = parsed?.rawQuery ?: trimmed.substringAfter('?', "")
        if (rawQuery.isNotBlank()) {
            rawQuery.split('&').forEach { seg ->
                if (seg.isBlank()) return@forEach
                val eq = seg.indexOf('=')
                val k = if (eq >= 0) seg.substring(0, eq) else seg
                val v = if (eq >= 0) seg.substring(eq + 1) else ""
                val decodedKey = runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k).trim()
                val decodedVal = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
                if (decodedKey.isNotEmpty()) queryMap[decodedKey] = decodedVal
            }
        }
        extraQuery.forEach { (k, v) ->
            if (k.isNotBlank()) queryMap[k] = v
        }
        if (queryMap.isEmpty()) return hostPath
        val safeQuery = queryMap.entries.take(24).joinToString("&") { (k, v) ->
            val safeV = sanitizeQueryValue(k, v)
            "${sanitizeText(k)}=$safeV"
        }
        return "$hostPath?$safeQuery"
    }

    internal fun sanitizeQueryValue(key: String, rawValue: String): String = when {
        isVinKey(key) -> maskVin(rawValue)
        isSensitiveKey(key) || isBareEngineKey(key) -> "[REDACTED]"
        else -> sanitizeText(rawValue).take(48)
    }

    /**
     * 解析并深度脱敏 UTF-8 JSON 字符串（纯 Kotlin 实现，不依赖 Android `org.json`，单测与真机行为一致）。
     * 非 JSON 文本绝不原样回吐密文或表单值，仅做键名脱敏或返回字节长度占位。
     */
    fun sanitizeJsonOrBodyText(rawBody: String?, maxChars: Int = 2400): String {
        val text = rawBody?.trim().orEmpty()
        if (text.isEmpty()) return ""
        val first = text.first()
        if (first == '{' || first == '[') {
            val parsed = SimpleJsonParser.parseOrNull(text)
            if (parsed != null) {
                return sanitizePayload(parsed, maxChars = maxChars, maxDepth = 10, maxMapEntries = 140, maxListItems = 80)
            }
        }
        // 兼容 x-www-form-urlencoded 表单（仅安全输出非敏感键值对）
        if (!text.contains('\n') && text.contains('=') && text.length <= 2048) {
            val parts = text.split('&').filter { it.isNotBlank() }
            if (parts.isNotEmpty() && parts.all { it.indexOf('=') in 1 until it.length }) {
                val rendered = parts.take(30).joinToString("&") { seg ->
                    val eq = seg.indexOf('=')
                    val k = runCatching { URLDecoder.decode(seg.substring(0, eq), "UTF-8") }.getOrDefault(seg.substring(0, eq))
                    val v = runCatching { URLDecoder.decode(seg.substring(eq + 1), "UTF-8") }.getOrDefault(seg.substring(eq + 1))
                    "${sanitizeText(k)}=${sanitizeQueryValue(k, v)}"
                }
                return rendered.take(maxChars)
            }
        }
        return "[OPAQUE_BODY len=${text.length}]"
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
        maxChars: Int = 8000,
        maxDepth: Int = 10,
        maxMapEntries: Int = 200,
        maxListItems: Int = 120,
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
                            if (key.isEmpty() || low in skipExtraKeys || isSensitiveKey(key) || isVinKey(key) || isBareEngineKey(key)) {
                                return@mapNotNull null
                            }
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
                            if (isSensitiveKey(key) || isVinKey(key) || isBareEngineKey(key)) continue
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

    internal fun isSensitiveKey(key: String): Boolean {
        val normalized = key.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (normalized == "authmethods" || normalized == "autmethod" || normalized == "authtype") return false
        if (normalized in sensitiveExactKeys) return true
        return sensitiveKeyFragments.any { normalized.contains(it) }
    }

    internal fun isVinKey(key: String): Boolean {
        val normalized = key.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        return normalized in vinKeys
    }

    private fun isBareEngineKey(key: String): Boolean =
        key.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "") == "engine"

    private fun isTrackCollectionKey(key: String): Boolean =
        key.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "") in trackCollectionKeys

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
                        isTrackCollectionKey(keyStr) -> when (v) {
                            is Collection<*> -> "\"[REDACTED_TRACK pts=${v.size}]\""
                            is Array<*> -> "\"[REDACTED_TRACK pts=${v.size}]\""
                            else -> "\"[REDACTED_TRACK]\""
                        }
                        isBareEngineKey(keyStr) && v !is Boolean -> "\"[REDACTED]\""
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

    /**
     * 轻量纯 Kotlin 递归下降 JSON 解析器（仅用于日志脱敏，带深度与字符上限保护）。
     */
    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(depth: Int): Any? {
            if (depth > 16) return "[DEPTH_LIMIT]"
            skipWhitespace()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject(depth + 1)
                '[' -> parseArray(depth + 1)
                '"' -> parseString()
                't' -> if (src.startsWith("true", pos)) { pos += 4; true } else throw IllegalArgumentException("bad bool")
                'f' -> if (src.startsWith("false", pos)) { pos += 5; false } else throw IllegalArgumentException("bad bool")
                'n' -> if (src.startsWith("null", pos)) { pos += 4; null } else throw IllegalArgumentException("bad null")
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("unexpected char")
            }
        }

        private fun parseObject(depth: Int): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"') throw IllegalArgumentException("expected key")
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') throw IllegalArgumentException("expected :")
                pos++
                val value = parseValue(depth)
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) break
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw IllegalArgumentException("expected , or }")
                }
            }
            return map
        }

        private fun parseArray(depth: Int): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list += parseValue(depth)
                skipWhitespace()
                if (pos >= src.length) break
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw IllegalArgumentException("expected , or ]")
                }
            }
            return list
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) break
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 <= src.length) {
                                    val code = src.substring(pos, pos + 4).toIntOrNull(16)
                                    if (code != null) {
                                        sb.append(code.toChar())
                                        pos += 4
                                    }
                                }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) {
                token.toDoubleOrNull() ?: throw IllegalArgumentException("bad float")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull() ?: throw IllegalArgumentException("bad int")
            }
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos] <= ' ') pos++
        }

        companion object {
            fun parseOrNull(input: String): Any? {
                if (input.length > 64_000) return null
                return runCatching {
                    val p = SimpleJsonParser(input)
                    val res = p.parseValue(0)
                    p.skipWhitespace()
                    if (p.pos == input.length) res else null
                }.getOrNull()
            }
        }
    }
}

/**
 * 本地滚动脱敏诊断日志记录器：
 * - 仅保存在应用 cacheDir/diagnostics/（不进入系统备份，不存任何凭据/完整 VIN/发动机号/定位/明文手机号）
 * - 支持页面实时预览、一键复制文本、以及通过 FileProvider 分享 .txt 日志文件发给开发者排查
 */
class RuiDiagnosticLogger(
    private val logDir: File? = null,
    private val maxEntries: Int = 1200,
) {
    private val lock = Any()
    private val buffer = ArrayDeque<String>(maxEntries + 16)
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

    /** 估算当前日志缓存体积（KB），用于界面引导大日志优先走文件发送。 */
    fun estimateSizeKb(): Int = synchronized(lock) {
        val bytes = buffer.sumOf { it.toByteArray(Charsets.UTF_8).size + 1 }
        ((bytes + 1023) / 1024).coerceAtLeast(if (buffer.isEmpty()) 0 else 1)
    }

    fun buildExportReport(headerLines: List<String>): String {
        val entries = snapshotLines()
        val lastCrash = entries.lastOrNull { it.contains(" [ERROR] [CRASH] ") }
        val issueEntries = entries
            .filter { line ->
                line.contains(" [ERROR] ") ||
                    line.contains(" [WARN] ") ||
                    line.contains(" [HTTP_ERR] ") ||
                    line.contains(" [GEN2_ADAPT] ") ||
                    line.contains(" [CTRL_GUARD] ")
            }
            .takeLast(50)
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
            if (issueEntries.isNotEmpty()) {
                appendLine("--- 异常与适配问题汇总（最近 ${issueEntries.size} 条） ---")
                issueEntries.forEach { appendLine(it) }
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
        val safeMsg = RuiLogSanitizer.sanitizeText(message).take(MAX_LINE_CHARS)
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
        private const val MAX_LINE_CHARS = 10_000

        fun create(context: Context): RuiDiagnosticLogger =
            RuiDiagnosticLogger(File(context.applicationContext.cacheDir, DIAGNOSTICS_DIR))
    }
}
