package com.example.ruichekong.data

import androidx.compose.runtime.Immutable
import com.chery.sdk.MessagePage
import com.chery.sdk.json.StrictJson
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val NOTIFICATION_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val NOTIFICATION_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val NOTIFICATION_FULL_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 「我的」消息通知中心分组。
 */
enum class NotificationCategory(val label: String) {
    VehicleAlert("车辆告警"),
    Inbox("官方消息"),
    OperateLog("控车记录"),
}

@Immutable
data class RuiNotificationItem(
    val id: String,
    val category: NotificationCategory,
    val title: String,
    val content: String,
    val timeText: String,
    val isRead: Boolean,
    val statusTag: String? = null,
    val canMarkRead: Boolean = false,
)

@Immutable
data class NotificationCenterState(
    val unreadCount: Int = 0,
    val tspUnreadCount: Int = 0,
    val inboxUnreadCount: Int = 0,
    val isLoading: Boolean = false,
    val loadingMoreCategory: NotificationCategory? = null,
    val lastLoadedAtMs: Long = 0L,
    val errorMessage: String? = null,
    val categoryErrors: Map<NotificationCategory, String> = emptyMap(),
    val pageByCategory: Map<NotificationCategory, Int> = emptyMap(),
    val hasNextByCategory: Map<NotificationCategory, Boolean> = emptyMap(),
    val loadedCategories: Set<NotificationCategory> = emptySet(),
    val vehicleAlerts: List<RuiNotificationItem> = emptyList(),
    val inboxMessages: List<RuiNotificationItem> = emptyList(),
    val operateRecords: List<RuiNotificationItem> = emptyList(),
) {
    fun itemsFor(category: NotificationCategory): List<RuiNotificationItem> = when (category) {
        NotificationCategory.VehicleAlert -> vehicleAlerts
        NotificationCategory.Inbox -> inboxMessages
        NotificationCategory.OperateLog -> operateRecords
    }

    fun errorFor(category: NotificationCategory): String? = categoryErrors[category] ?: errorMessage

    fun pageFor(category: NotificationCategory): Int = pageByCategory[category] ?: 1

    fun hasNextFor(category: NotificationCategory): Boolean = hasNextByCategory[category] == true
}

internal data class NotificationPageSlice(
    val items: List<RuiNotificationItem>,
    val pageNum: Int,
    val hasNext: Boolean,
)

/**
 * 将 SDK 1.6.0 [MessagePage] 转换为脱敏后的宿主通知列表与分页状态。
 */
internal fun mapSdkMessagePage(
    page: MessagePage,
    category: NotificationCategory,
): NotificationPageSlice {
    val defaultTitle = when (category) {
        NotificationCategory.VehicleAlert -> "车辆提醒"
        NotificationCategory.Inbox -> "官方通知"
        NotificationCategory.OperateLog -> "远程控车"
    }
    val items = page.items.mapIndexed { idx, msg ->
        val cleanTitle = sanitizeNotificationText(msg.title ?: msg.content ?: defaultTitle, preserveLineBreaks = false)
        val rawBody = msg.content
        val cleanContent = cleanNotificationBody(rawBody, fallbackTitle = cleanTitle.ifBlank { defaultTitle })
        val rawId = msg.id?.trim().orEmpty()
        val effectiveId = rawId.ifEmpty { "${category.name.lowercase(Locale.ROOT)}_p${page.pageNum}_$idx" }
        RuiNotificationItem(
            id = effectiveId,
            category = category,
            title = cleanTitle.ifBlank { defaultTitle },
            content = cleanContent,
            timeText = formatNotificationTime(msg.time),
            isRead = msg.read ?: true,
            statusTag = null,
            canMarkRead = category == NotificationCategory.Inbox && rawId.isNotEmpty(),
        )
    }
    return NotificationPageSlice(
        items = items,
        pageNum = page.pageNum,
        hasNext = page.hasNext,
    )
}

internal fun hasNextFromPagedPayload(
    payload: Any?,
    itemCount: Int,
    pageNum: Int,
    pageSize: Int,
): Boolean {
    if (itemCount <= 0 || pageSize <= 0) return false
    val map = payload as? Map<*, *>
    val total = (map?.get("total") ?: map?.get("totalCount") ?: map?.get("count"))
        ?.toString()
        ?.trim()
        ?.toLongOrNull()
        ?.takeIf { it >= 0L }
    if (total != null) {
        return pageNum.toLong() * pageSize < total
    }
    return itemCount >= pageSize
}

/**
 * 合并单分类分页拉取结果：
 * - 成功且为空：更新为空列表并清除该类错误，明确区分「成功为空」；
 * - 失败：保留该类已有数据并写入该类错误，绝不覆盖为空或显示成「暂无消息」。
 */
internal fun mergeNotificationCategoryResult(
    current: NotificationCenterState,
    category: NotificationCategory,
    result: Result<NotificationPageSlice>,
    append: Boolean,
    errorFormatter: (Throwable) -> String,
): NotificationCenterState {
    return result.fold(
        onSuccess = { slice ->
            val mergedItems = if (append) {
                (current.itemsFor(category) + slice.items).distinctBy { it.id }
            } else {
                slice.items
            }
            val nextErrors = current.categoryErrors - category
            val nextPages = current.pageByCategory + (category to slice.pageNum)
            val nextHasNext = current.hasNextByCategory + (category to slice.hasNext)
            val nextLoaded = current.loadedCategories + category
            when (category) {
                NotificationCategory.VehicleAlert -> current.copy(
                    vehicleAlerts = mergedItems,
                    categoryErrors = nextErrors,
                    pageByCategory = nextPages,
                    hasNextByCategory = nextHasNext,
                    loadedCategories = nextLoaded,
                )
                NotificationCategory.Inbox -> current.copy(
                    inboxMessages = mergedItems,
                    categoryErrors = nextErrors,
                    pageByCategory = nextPages,
                    hasNextByCategory = nextHasNext,
                    loadedCategories = nextLoaded,
                )
                NotificationCategory.OperateLog -> current.copy(
                    operateRecords = mergedItems,
                    categoryErrors = nextErrors,
                    pageByCategory = nextPages,
                    hasNextByCategory = nextHasNext,
                    loadedCategories = nextLoaded,
                )
            }
        },
        onFailure = { err ->
            current.copy(
                categoryErrors = current.categoryErrors + (category to errorFormatter(err)),
            )
        },
    )
}

/**
 * 仅在服务端明确确认标记已读成功后更新本地已读态与未读计数；失败时保持原未读态并记录该类错误，绝不假报成功。
 */
internal fun applyMarkReadOutcome(
    current: NotificationCenterState,
    item: RuiNotificationItem,
    result: Result<Any?>,
    errorFormatter: (Throwable) -> String,
): NotificationCenterState {
    val err = result.exceptionOrNull()
    if (err != null) {
        return current.copy(
            categoryErrors = current.categoryErrors + (item.category to "标记已读失败：${errorFormatter(err)}"),
        )
    }
    val nextAlerts = if (item.category == NotificationCategory.VehicleAlert) {
        current.vehicleAlerts.map { if (it.id == item.id) it.copy(isRead = true) else it }
    } else current.vehicleAlerts
    val nextInbox = if (item.category == NotificationCategory.Inbox) {
        current.inboxMessages.map { if (it.id == item.id) it.copy(isRead = true) else it }
    } else current.inboxMessages
    val nextTspU = if (item.category == NotificationCategory.VehicleAlert) {
        (current.tspUnreadCount - 1).coerceAtLeast(0)
    } else current.tspUnreadCount
    val nextInboxU = if (item.category == NotificationCategory.Inbox) {
        (current.inboxUnreadCount - 1).coerceAtLeast(0)
    } else current.inboxUnreadCount
    return current.copy(
        vehicleAlerts = nextAlerts,
        inboxMessages = nextInbox,
        tspUnreadCount = nextTspU,
        inboxUnreadCount = nextInboxU,
        unreadCount = (nextTspU + nextInboxU).coerceAtLeast(0),
        categoryErrors = current.categoryErrors - item.category,
    )
}

/**
 * 从奇瑞 `/asd/v1/vehicle/air` 响应中提取的座舱硬件与热舒适辅助提示（用于与权限树/rtData 交叉校验）。
 */
@Immutable
data class AirStatusCabinHints(
    val seatHeatPresent: Set<SeatPosition> = emptySet(),
    val seatVentPresent: Set<SeatPosition> = emptySet(),
    val seatHeatLevels: Map<SeatPosition, Int> = emptyMap(),
    val seatVentLevels: Map<SeatPosition, Int> = emptyMap(),
    val steeringHeatPresent: Boolean = false,
    val steeringHeatOn: Boolean? = null,
    val frontDefrostPresent: Boolean = false,
    val frontDefrostOn: Boolean? = null,
    val rearDefrostPresent: Boolean = false,
    val rearDefrostOn: Boolean? = null,
    val airPurifyPresent: Boolean = false,
    val airPurifyOn: Boolean? = null,
    val fetchedAtMs: Long = 0L,
) {
    val hasAnySeatHint: Boolean get() = seatHeatPresent.isNotEmpty() || seatVentPresent.isNotEmpty()
}

private val MASK_VIN_REGEX = Regex("\\b([A-HJ-NPR-Z0-9]{4})[A-HJ-NPR-Z0-9]{9}([A-HJ-NPR-Z0-9]{4})\\b")
private val MASK_PHONE_REGEX = Regex("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)")
private val HTML_DOCTYPE_REGEX = Regex("(?i)<!DOCTYPE[^>]*>")
private val HTML_COMMENT_REGEX = Regex("<!--[\\s\\S]*?-->")
private val HTML_NON_TEXT_BLOCK_REGEX = Regex(
    "(?is)<(style|script|head|title|noscript|svg|iframe|object)\\b[^>]*>[\\s\\S]*?</\\1\\s*>",
)
private val HTML_BR_REGEX = Regex("(?i)<br\\s*/?>")
private val HTML_LI_OPEN_REGEX = Regex("(?i)<li\\b[^>]*>")
private val HTML_BLOCK_TAG_REGEX = Regex(
    "(?i)</?(p|div|section|article|header|footer|main|aside|blockquote|pre|tr|table|thead|tbody|h[1-6]|hr|li)\\b[^>]*>",
)
private val HTML_TABLE_CELL_END_REGEX = Regex("(?i)</t[dh]\\s*>")
private val HTML_ANY_TAG_REGEX = Regex("<[a-zA-Z!/][^>]*>")
private val HTML_TRUNCATED_TAG_REGEX = Regex("<[a-zA-Z!/][^>\\n]*$")
private val HTML_IMG_TAG_REGEX = Regex("(?i)<img\\b|&lt;img\\b")
private val HTML_NUMERIC_ENTITY_REGEX = Regex("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});")
private val ZERO_WIDTH_REGEX = Regex("[\\u200B-\\u200D\\uFEFF]")
private val HORIZONTAL_SPACES_REGEX = Regex("[ \\t]+")
private val MULTI_NEWLINES_REGEX = Regex("\\n{3,}")
private val SURROGATE_EMOJI_REGEX = Regex("[\\uD83C-\\uDBFF][\\uDC00-\\uDFFF]")

private val JSON_READABLE_TEXT_KEYS = listOf(
    "content",
    "msgContent",
    "messageContent",
    "noticeContent",
    "text",
    "summary",
    "desc",
    "description",
    "body",
    "message",
    "title",
    "msgTitle",
    "subTitle",
)

private fun decodeHtmlEntitiesOnce(input: String): String {
    if (!input.contains('&')) return input
    val withNumeric = HTML_NUMERIC_ENTITY_REGEX.replace(input) { match ->
        val raw = match.groupValues[1]
        val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
            raw.substring(1).toIntOrNull(16)
        } else {
            raw.toIntOrNull(10)
        } ?: return@replace ""
        when {
            codePoint == 0xA0 -> " "
            codePoint == 0x09 || codePoint == 0x0A || codePoint == 0x0D -> codePoint.toChar().toString()
            codePoint in 0x20..0xFFFF -> codePoint.toChar().toString()
            else -> ""
        }
    }
    return withNumeric
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&ensp;", " ", ignoreCase = true)
        .replace("&emsp;", " ", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&apos;", "'", ignoreCase = true)
        .replace("&ldquo;", "“", ignoreCase = true)
        .replace("&rdquo;", "”", ignoreCase = true)
        .replace("&lsquo;", "‘", ignoreCase = true)
        .replace("&rsquo;", "’", ignoreCase = true)
        .replace("&mdash;", "—", ignoreCase = true)
        .replace("&ndash;", "–", ignoreCase = true)
        .replace("&hellip;", "…", ignoreCase = true)
        .replace("&middot;", "·", ignoreCase = true)
        .replace("&copy;", "©", ignoreCase = true)
        .replace("&times;", "×", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
}

private fun extractReadableTextFromJsonString(raw: String): String? {
    val trimmed = raw.trim()
    val looksLikeJson = (trimmed.startsWith('{') && trimmed.endsWith('}')) ||
        (trimmed.startsWith('[') && trimmed.endsWith(']'))
    if (!looksLikeJson) return null
    val parsed = runCatching { StrictJson.parse(trimmed) }.getOrNull() ?: return null
    val chunks = LinkedHashSet<String>()
    fun walk(node: Any?, depth: Int) {
        if (node == null || depth > 5) return
        when (node) {
            is Map<*, *> -> {
                for (key in JSON_READABLE_TEXT_KEYS) {
                    val v = node[key] ?: continue
                    if (v is String) {
                        val t = v.trim()
                        if (t.isNotEmpty() && !t.equals("null", ignoreCase = true) && !t.startsWith("http://") && !t.startsWith("https://")) {
                            chunks += t
                        }
                    } else if (v is Map<*, *> || v is Iterable<*>) {
                        walk(v, depth + 1)
                    }
                }
                if (chunks.isEmpty()) {
                    for ((k, v) in node) {
                        val kl = k?.toString()?.lowercase(Locale.ROOT).orEmpty()
                        if (kl in setOf("data", "detail", "item", "items", "list", "children", "nodes", "blocks")) {
                            walk(v, depth + 1)
                        }
                    }
                }
            }
            is Iterable<*> -> {
                for (entry in node) {
                    walk(entry, depth + 1)
                }
            }
        }
    }
    walk(parsed, 0)
    return chunks.takeIf { it.isNotEmpty() }?.joinToString("\n")
}

/**
 * 清洗奇瑞官方消息中的富文本 HTML、CSS `<style>`、脚本 `<script>`、转义实体与 JSON 封装代码，
 * 输出干净可读的纯文本，并继续做手机号与 17 位 VIN 脱敏。
 */
internal fun sanitizeNotificationText(
    raw: String,
    preserveLineBreaks: Boolean = true,
): String {
    if (raw.isBlank()) return ""
    var text = extractReadableTextFromJsonString(raw) ?: raw
    // 两轮实体解码兼容 CMS 双重转义（如 &amp;lt;p&amp;gt; / &amp;nbsp;）
    text = decodeHtmlEntitiesOnce(decodeHtmlEntitiesOnce(text))
    text = HTML_DOCTYPE_REGEX.replace(text, "")
    text = HTML_COMMENT_REGEX.replace(text, "")
    text = HTML_NON_TEXT_BLOCK_REGEX.replace(text, "")
    text = HTML_BR_REGEX.replace(text, "\n")
    text = HTML_LI_OPEN_REGEX.replace(text, "\n• ")
    text = HTML_BLOCK_TAG_REGEX.replace(text, "\n")
    text = HTML_TABLE_CELL_END_REGEX.replace(text, " ")
    text = HTML_ANY_TAG_REGEX.replace(text, "")
    text = HTML_TRUNCATED_TAG_REGEX.replace(text, "")
    text = decodeHtmlEntitiesOnce(text)
    text = ZERO_WIDTH_REGEX.replace(text, "")
        .replace('\u00A0', ' ')
        .replace("\r\n", "\n")
        .replace('\r', '\n')
    text = SURROGATE_EMOJI_REGEX.replace(text, "")

    text = if (preserveLineBreaks) {
        val cleanedLines = text.split('\n').map { line ->
            HORIZONTAL_SPACES_REGEX.replace(line, " ").trim()
        }
        MULTI_NEWLINES_REGEX.replace(cleanedLines.joinToString("\n"), "\n\n").trim()
    } else {
        text.replace('\n', ' ')
            .let { HORIZONTAL_SPACES_REGEX.replace(it, " ") }
            .trim()
    }
    return redactNotificationPii(text)
}

internal fun cleanNotificationBody(
    rawContent: String?,
    fallbackTitle: String,
): String {
    if (rawContent.isNullOrBlank()) return redactNotificationPii(fallbackTitle)
    val cleaned = sanitizeNotificationText(rawContent, preserveLineBreaks = true)
    if (cleaned.isNotBlank()) return cleaned
    if (HTML_IMG_TAG_REGEX.containsMatchIn(rawContent)) {
        return "图文通知（含图片排版内容）"
    }
    return redactNotificationPii(fallbackTitle)
}

internal fun redactNotificationPii(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace(MASK_PHONE_REGEX, "$1****$2")
        .replace(MASK_VIN_REGEX, "$1*********$2")
        .trim()
}

/**
 * 兼容奇瑞多个未读数接口返回形态（布尔值 `tsp-message/getUnread`、整数、数字字符串、
 * 或官方 `UnreadCountModel` `{ totalUnreadCount / unreadCount / ... / data }` 嵌套结构）。
 */
fun parseNotificationUnreadCount(payload: Any?): Int {
    if (payload == null) return 0
    when (payload) {
        is Boolean -> return if (payload) 1 else 0
        is Number -> return payload.toInt().coerceAtLeast(0)
        is String -> {
            val trimmed = payload.trim()
            if (trimmed.equals("true", ignoreCase = true)) return 1
            if (trimmed.equals("false", ignoreCase = true)) return 0
            return trimmed.toIntOrNull()?.coerceAtLeast(0) ?: 0
        }
        is Map<*, *> -> {
            val priorityKeys = listOf(
                "totalUnreadCount",
                "unreadCount",
                "unReadCount",
                "unreadNum",
                "unReadNum",
                "noReadCount",
                "notReadCount",
                "count",
                "total",
                "num",
                "data",
                "result",
            )
            for (k in priorityKeys) {
                val v = payload[k] ?: continue
                val parsed = parseNotificationUnreadCount(v)
                val isScalar = v is Boolean || v is Number || (
                    v is String && (
                        v.trim().toIntOrNull() != null ||
                            v.trim().equals("true", ignoreCase = true) ||
                            v.trim().equals("false", ignoreCase = true)
                        )
                    )
                if (parsed > 0 || isScalar) {
                    return parsed
                }
            }
            // 若是多分类计数对象（如 { vehicleUnread: 1, systemUnread: 2 }），累加所有非负整型子项
            var sum = 0
            var foundNumeric = false
            for ((k, v) in payload) {
                val key = k?.toString()?.lowercase(Locale.ROOT).orEmpty()
                if (key in setOf("code", "status", "page", "pageno", "pagesize", "pagenum", "size")) continue
                val n = when (v) {
                    is Boolean -> if (v) 1 else 0
                    is Number -> v.toInt()
                    is String -> v.trim().toIntOrNull()
                    else -> null
                }
                if (n != null && n >= 0) {
                    sum += n
                    foundNumeric = true
                }
            }
            if (foundNumeric) return sum
        }
    }
    return 0
}

private fun extractMapList(payload: Any?, depth: Int = 0): List<Map<*, *>> {
    if (payload == null || depth > 5) return emptyList()
    return when (payload) {
        is Iterable<*> -> {
            val maps = payload.filterIsInstance<Map<*, *>>()
            if (maps.isNotEmpty()) maps else emptyList()
        }
        is Map<*, *> -> {
            val listKeys = listOf(
                "list",
                "records",
                "rows",
                "items",
                "messages",
                "messageList",
                "msgList",
                "operateRecordList",
                "recordList",
                "content",
                "data",
                "result",
            )
            for (k in listKeys) {
                val v = payload[k] ?: continue
                val found = extractMapList(v, depth + 1)
                if (found.isNotEmpty()) return found
            }
            for ((_, v) in payload) {
                if (v is Iterable<*> || v is Map<*, *>) {
                    val found = extractMapList(v, depth + 1)
                    if (found.isNotEmpty()) return found
                }
            }
            emptyList()
        }
        else -> emptyList()
    }
}

private fun firstString(map: Map<*, *>, vararg keys: String): String? {
    for (k in keys) {
        val raw = map[k] ?: continue
        val text = raw.toString().trim()
        if (text.isNotEmpty() && !text.equals("null", ignoreCase = true)) {
            return text
        }
    }
    return null
}

private fun parseReadFlag(map: Map<*, *>, defaultRead: Boolean): Boolean {
    for (k in listOf("isRead", "readFlag", "readStatus", "readState", "hasRead", "read")) {
        val raw = map[k] ?: continue
        when (raw) {
            is Boolean -> return raw
            is Number -> return raw.toInt() == 1
            is String -> {
                val low = raw.trim().lowercase(Locale.ROOT)
                if (low in setOf("1", "true", "yes", "read", "已读")) return true
                if (low in setOf("0", "false", "no", "unread", "未读")) return false
            }
        }
    }
    // 奇瑞官方 `MessageDetailsBean` / `MessageListBean` 反向字段 `unread`（1/true 表示未读，0/false 表示已读）
    val unreadRaw = map["unread"] ?: map["unRead"]
    if (unreadRaw != null) {
        when (unreadRaw) {
            is Boolean -> return !unreadRaw
            is Number -> return unreadRaw.toInt() == 0
            is String -> {
                val low = unreadRaw.trim().lowercase(Locale.ROOT)
                if (low in setOf("0", "false", "no")) return true
                if (low in setOf("1", "true", "yes")) return false
            }
        }
    }
    return defaultRead
}

internal fun formatNotificationTime(raw: Any?): String {
    if (raw == null) return ""
    val num = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull()
        else -> null
    }
    if (num != null && num > 1_000_000_000L) {
        val epochMs = if (num < 10_000_000_000L) num * 1000L else num
        return runCatching {
            val zdt = Instant.ofEpochMilli(epochMs).atZone(NOTIFICATION_ZONE)
            val nowYear = Instant.now().atZone(NOTIFICATION_ZONE).year
            if (zdt.year == nowYear) NOTIFICATION_TIME_FMT.format(zdt) else NOTIFICATION_FULL_FMT.format(zdt)
        }.getOrDefault("")
    }
    val text = raw.toString().trim()
    if (text.isEmpty() || text.equals("null", ignoreCase = true)) return ""
    val match = Regex("(\\d{4})[-/](\\d{2})[-/](\\d{2})[T\\s](\\d{2}:\\d{2})").find(text)
    if (match != null) {
        val year = match.groupValues[1].toIntOrNull()
        val mmDd = "${match.groupValues[2]}-${match.groupValues[3]}"
        val hhMm = match.groupValues[4]
        val nowYear = Instant.now().atZone(NOTIFICATION_ZONE).year
        return if (year == nowYear) "$mmDd $hhMm" else "${match.groupValues[1]}-$mmDd $hhMm"
    }
    return text.take(16)
}

/**
 * 解析车辆告警与 TSP 车控推送消息（`getTspMessages`）。
 */
fun parseTspMessages(payload: Any?): List<RuiNotificationItem> {
    val rows = extractMapList(payload)
    return rows.mapIndexedNotNull { idx, row ->
        val rawTitle = firstString(
            row,
            "title",
            "msgTitle",
            "messageTitle",
            "alarmName",
            "warnName",
            "typeName",
            "msgTypeName",
            "businessName",
        )
        val rawContent = firstString(
            row,
            "content",
            "msgContent",
            "messageContent",
            "message",
            "alarmDesc",
            "warnDesc",
            "desc",
            "remark",
            "body",
        )
        if (rawTitle == null && rawContent == null) return@mapIndexedNotNull null
        val id = firstString(row, "id", "msgId", "messageId", "tspMsgId", "recordId") ?: "tsp_$idx"
        val title = sanitizeNotificationText(rawTitle ?: "车辆提醒", preserveLineBreaks = false).ifBlank { "车辆提醒" }
        val content = cleanNotificationBody(rawContent, fallbackTitle = title)
        val time = formatNotificationTime(
            row["createTime"] ?: row["sendTime"] ?: row["pushTime"] ?: row["alarmTime"] ?: row["time"] ?: row["gmtCreate"],
        )
        val isRead = parseReadFlag(row, defaultRead = true)
        val tag = firstString(row, "typeName", "msgTypeName", "levelName", "alarmTypeName")
            ?.let { sanitizeNotificationText(it, preserveLineBreaks = false) }
            ?.takeIf { it.isNotBlank() && it != title && it.length <= 10 }
        RuiNotificationItem(
            id = id,
            category = NotificationCategory.VehicleAlert,
            title = title,
            content = content,
            timeText = time,
            isRead = isRead,
            statusTag = tag,
            canMarkRead = false,
        )
    }
}

/**
 * 从官方 `web/message/getMessage`（`List<MessageListBean>`）中提取当前账号活跃的 `messageTypeCode` 列表。
 */
fun parseInboxMessageTypeCodes(payload: Any?): List<String> {
    val rows = extractMapList(payload)
    val codes = LinkedHashSet<String>()
    for (row in rows) {
        val code = firstString(row, "messageTypeCode", "msgTypeCode", "typeCode") ?: continue
        if (code.isNotBlank()) codes += code
    }
    return codes.toList()
}

/**
 * 解析奇瑞官方 App 收件箱消息（`web/message/inbox/pagingToC` 与 `web/message/getMessage` 摘要兜底）。
 */
fun parseInboxMessages(payload: Any?): List<RuiNotificationItem> {
    val rows = extractMapList(payload)
    return rows.mapIndexedNotNull { idx, row ->
        val rawTitle = firstString(
            row,
            "title",
            "msgTitle",
            "messageTitle",
            "noticeTitle",
            "subject",
            "messageTypeName",
            "typeName",
        )
        val rawContent = firstString(
            row,
            "content",
            "msgContent",
            "messageContent",
            "summary",
            "noticeContent",
            "desc",
            "body",
            "title",
        )
        if (rawTitle == null && rawContent == null) return@mapIndexedNotNull null
        val id = firstString(row, "id", "messageId", "msgId", "noticeId", "userMessageId", "messageTypeCode") ?: "inbox_$idx"
        val title = sanitizeNotificationText(rawTitle ?: "官方通知", preserveLineBreaks = false).ifBlank { "官方通知" }
        val content = cleanNotificationBody(rawContent, fallbackTitle = title)
        val time = formatNotificationTime(
            row["createTime"] ?: row["sendTime"] ?: row["publishTime"] ?: row["pushTime"] ?: row["time"] ?: row["gmtCreate"],
        )
        val isRead = parseReadFlag(row, defaultRead = true)
        val tag = firstString(row, "messageTypeName", "categoryName", "msgTypeName", "typeName", "senderName", "tag")
            ?.let { sanitizeNotificationText(it, preserveLineBreaks = false) }
            ?.takeIf { it.isNotBlank() && it != title && it.length <= 10 }
        RuiNotificationItem(
            id = id,
            category = NotificationCategory.Inbox,
            title = title,
            content = content,
            timeText = time,
            isRead = isRead,
            statusTag = tag,
            canMarkRead = id.isNotBlank() && !id.startsWith("inbox_"),
        )
    }
}

/**
 * 解析云端控车操作审计记录（`getCarOperateRecords`）。
 */
fun parseCarOperateRecords(payload: Any?): List<RuiNotificationItem> {
    val rows = extractMapList(payload)
    return rows.mapIndexedNotNull { idx, row ->
        val opName = firstString(
            row,
            "operateName",
            "commandName",
            "controlName",
            "funcName",
            "actionName",
            "operationName",
            "operateTypeName",
            "title",
            "content",
        )
        val rawResult = firstString(
            row,
            "operateResult",
            "resultDesc",
            "statusDesc",
            "result",
            "status",
            "operateStatus",
            "execStatus",
        )
        if (opName == null && rawResult == null) return@mapIndexedNotNull null
        val id = firstString(row, "id", "recordId", "operateId", "commandId") ?: "op_$idx"
        val statusTag = when (rawResult?.trim()?.lowercase(Locale.ROOT)) {
            null, "" -> null
            "1", "0", "success", "ok", "true", "成功", "执行成功" -> if (rawResult == "0" && row["statusDesc"] == null) "已执行" else "成功"
            "2", "fail", "failed", "error", "false", "失败", "执行失败" -> "失败"
            "timeout", "超时" -> "超时"
            else -> redactNotificationPii(rawResult).take(10)
        }
        val operator = firstString(row, "operator", "userName", "nickName", "mobile", "phone", "operateUser")
            ?.let { sanitizeNotificationText(it, preserveLineBreaks = false) }
        val detailDesc = firstString(row, "operateDesc", "desc", "remark", "failReason", "message")
            ?.let { sanitizeNotificationText(it, preserveLineBreaks = true) }
            ?.takeIf { it.isNotBlank() && it != opName }
        val content = buildString {
            if (!detailDesc.isNullOrBlank()) append(detailDesc)
            if (!operator.isNullOrBlank()) {
                if (isNotEmpty()) append(" · ")
                append("操作人 ")
                append(operator)
            }
            if (isEmpty()) {
                append(statusTag?.let { "远程控车指令$it" } ?: "云端控车操作记录")
            }
        }
        val time = formatNotificationTime(
            row["operateTime"] ?: row["createTime"] ?: row["execTime"] ?: row["commandTime"] ?: row["time"],
        )
        RuiNotificationItem(
            id = id,
            category = NotificationCategory.OperateLog,
            title = redactNotificationPii(opName ?: "远程控车"),
            content = content,
            timeText = time,
            isRead = true,
            statusTag = statusTag,
            canMarkRead = false,
        )
    }
}

/**
 * 解析 `/asd/v1/vehicle/air` 载荷中的座椅加热/通风、方向盘加热、前后除霜与空气净化能力及当前状态，
 * 自动过滤 CAN 哨兵值（null / 255 / 65535 / 0xFF / -1）。
 */
fun parseAirStatusCabinSnapshot(
    payload: Any?,
    fetchedAtMs: Long = System.currentTimeMillis(),
): AirStatusCabinHints {
    if (payload == null) return AirStatusCabinHints()
    val flat = LinkedHashMap<String, Any?>()
    fun collect(node: Any?, depth: Int) {
        if (node == null || depth > 5) return
        when (node) {
            is Map<*, *> -> {
                for ((k, v) in node) {
                    val key = k?.toString()?.trim().orEmpty()
                    if (key.isEmpty()) continue
                    if (v is Map<*, *> || v is Iterable<*>) {
                        collect(v, depth + 1)
                    } else if (!flat.containsKey(key)) {
                        flat[key] = v
                    }
                }
            }
            is Iterable<*> -> {
                for (item in node) collect(item, depth + 1)
            }
        }
    }
    collect(payload, 0)
    if (flat.isEmpty()) return AirStatusCabinHints()

    fun parseValidLevel(raw: Any?): Int? {
        if (raw == null) return null
        val text = raw.toString().trim().lowercase(Locale.ROOT)
        if (text.isEmpty() || text in setOf("null", "none", "ff", "0xff", "ffff", "0xffff", "255", "65535", "-1")) {
            return null
        }
        if (text == "true" || text == "on" || text == "low") return 1
        if (text == "mid" || text == "medium") return 2
        if (text == "high") return 3
        if (text == "false" || text == "off") return 0
        val n = when (raw) {
            is Number -> raw.toInt()
            else -> text.toIntOrNull() ?: text.toDoubleOrNull()?.let { d ->
                if (d.isFinite() && d == kotlin.math.floor(d)) d.toInt() else null
            }
        } ?: return null
        return if (n in 0..3) n else null
    }

    fun parseValidBool(raw: Any?): Boolean? {
        if (raw == null) return null
        val text = raw.toString().trim().lowercase(Locale.ROOT)
        if (text.isEmpty() || text in setOf("null", "none", "ff", "0xff", "ffff", "255", "65535", "-1")) return null
        return when (text) {
            "true", "1", "on", "open" -> true
            "false", "0", "off", "close", "closed" -> false
            else -> null
        }
    }

    val heatPresent = linkedSetOf<SeatPosition>()
    val ventPresent = linkedSetOf<SeatPosition>()
    val heatLevels = linkedMapOf<SeatPosition, Int>()
    val ventLevels = linkedMapOf<SeatPosition, Int>()
    var steerPresent = false
    var steerOn: Boolean? = null
    var frontDefrostPresent = false
    var frontDefrostOn: Boolean? = null
    var rearDefrostPresent = false
    var rearDefrostOn: Boolean? = null
    var airPurifyPresent = false
    var airPurifyOn: Boolean? = null

    // 优先匹配三排/二排带排号后缀键（如 mSeatHeatingState2 / lSeatVentilateState2），防止被前排 mSeat* 前缀误吞
    val seatHeatKeyMap = linkedMapOf(
        SeatPosition.ThirdLeft to listOf("thrleftseatheating", "thrleftseatheat", "lseatheatingstate3", "lseatheat3", "thirdleftseatheat"),
        SeatPosition.ThirdRight to listOf("thrrightseatheating", "thrrightseatheat", "rseatheatingstate3", "rseatheat3", "thirdrightseatheat"),
        SeatPosition.RearCenter to listOf("mseatheatingstate2", "mseatheatstate2", "bmseatheating", "bmseatheat", "rmseatheat", "rearmidseatheat", "rearcenterseatheat"),
        SeatPosition.RearLeft to listOf("lseatheatingstate2", "lseatheatstate2", "blseatheating", "blseatheat", "rlseatheat", "rearleftseatheat", "secondleftseatheat"),
        SeatPosition.RearRight to listOf("rseatheatingstate2", "rseatheatstate2", "brseatheating", "brseatheat", "rrseatheat", "rearrightseatheat", "secondrightseatheat"),
        SeatPosition.Passenger to listOf("pseatheating", "pseatheat", "fseatheating", "fseatheat", "passengerseatheat", "passengerheating", "frseatheat", "copilotsseatheat", "copilotseatheat", "rightfrontseatheat"),
        SeatPosition.Driver to listOf("dseatheating", "dseatheat", "mseatheating", "mseatheat", "driverseatheat", "driverheating", "flseatheat", "mainseatheat", "leftfrontseatheat"),
    )
    val seatVentKeyMap = linkedMapOf(
        SeatPosition.ThirdLeft to listOf("thrleftseatairy", "thrleftseatvent", "lseatventilatestate3", "lseatventilationstate3", "lseatvent3", "thirdleftseatvent"),
        SeatPosition.ThirdRight to listOf("thrrightseatairy", "thrrightseatvent", "rseatventilatestate3", "rseatventilationstate3", "rseatvent3", "thirdrightseatvent"),
        SeatPosition.RearCenter to listOf("mseatventilatestate2", "mseatventilationstate2", "mseatventstate2", "bmseatairy", "bmseatvent", "rmseatvent", "rearmidseatvent", "rearcenterseatvent"),
        SeatPosition.RearLeft to listOf("lseatventilatestate2", "lseatventilationstate2", "lseatventstate2", "blseatairy", "blseatvent", "rlseatvent", "rearleftseatvent", "secondleftseatvent"),
        SeatPosition.RearRight to listOf("rseatventilatestate2", "rseatventilationstate2", "rseatventstate2", "brseatairy", "brseatvent", "rrseatvent", "rearrightseatvent", "secondrightseatvent"),
        SeatPosition.Passenger to listOf("pseatairy", "fseatairy", "pseatvent", "fseatvent", "pseatcool", "passengerseatvent", "passengervent", "frseatvent", "copilotseatvent", "copilotsseatvent", "rightfrontseatvent"),
        SeatPosition.Driver to listOf("dseatairy", "mseatairy", "dseatvent", "mseatvent", "dseatcool", "mseatcool", "driverseatvent", "drivervent", "flseatvent", "mainseatvent", "leftfrontseatvent"),
    )
    val genericDriverHeatExact = setOf("seatheatingstate", "seatheatstate", "seatheating")
    val genericDriverVentExact = setOf("seatventilatestate", "seatventilationstate", "seatventstate", "seatairystate", "seatairy", "seatvent")

    fun recordSeat(map: MutableMap<SeatPosition, Int>, present: MutableSet<SeatPosition>, pos: SeatPosition, lv: Int) {
        present += pos
        val prev = map[pos]
        if (prev == null || (prev == 0 && lv > 0)) {
            map[pos] = lv
        }
    }

    for ((rawKey, rawVal) in flat) {
        val normKey = rawKey.lowercase(Locale.ROOT).replace("_", "").replace("-", "")
        var matchedSeat = false
        for ((pos, aliases) in seatHeatKeyMap) {
            if (aliases.any { normKey == it || normKey.startsWith(it) }) {
                val lv = parseValidLevel(rawVal)
                if (lv != null) recordSeat(heatLevels, heatPresent, pos, lv)
                matchedSeat = true
                break
            }
        }
        if (!matchedSeat && normKey in genericDriverHeatExact) {
            parseValidLevel(rawVal)?.let { recordSeat(heatLevels, heatPresent, SeatPosition.Driver, it) }
            matchedSeat = true
        }
        if (matchedSeat) continue
        for ((pos, aliases) in seatVentKeyMap) {
            if (aliases.any { normKey == it || normKey.startsWith(it) }) {
                val lv = parseValidLevel(rawVal)
                if (lv != null) recordSeat(ventLevels, ventPresent, pos, lv)
                matchedSeat = true
                break
            }
        }
        if (!matchedSeat && normKey in genericDriverVentExact) {
            parseValidLevel(rawVal)?.let { recordSeat(ventLevels, ventPresent, SeatPosition.Driver, it) }
            matchedSeat = true
        }
        if (matchedSeat) continue

        when {
            normKey.contains("steeringwheelheat") || normKey.contains("steeringheat") || normKey == "swheat" -> {
                parseValidBool(rawVal)?.let {
                    steerPresent = true
                    steerOn = it
                }
            }
            normKey.contains("frontdefrost") || normKey.contains("frontwindshield") -> {
                parseValidBool(rawVal)?.let {
                    frontDefrostPresent = true
                    frontDefrostOn = it
                }
            }
            normKey.contains("backdefrost") || normKey.contains("reardefrost") || normKey.contains("rearwindowdefrost") -> {
                parseValidBool(rawVal)?.let {
                    rearDefrostPresent = true
                    rearDefrostOn = it
                }
            }
            normKey.contains("airpurif") || normKey.contains("ionizer") || normKey.contains("anion") -> {
                parseValidBool(rawVal)?.let {
                    airPurifyPresent = true
                    airPurifyOn = it
                }
            }
        }
    }

    return AirStatusCabinHints(
        seatHeatPresent = heatPresent,
        seatVentPresent = ventPresent,
        seatHeatLevels = heatLevels,
        seatVentLevels = ventLevels,
        steeringHeatPresent = steerPresent,
        steeringHeatOn = steerOn,
        frontDefrostPresent = frontDefrostPresent,
        frontDefrostOn = frontDefrostOn,
        rearDefrostPresent = rearDefrostPresent,
        rearDefrostOn = rearDefrostOn,
        airPurifyPresent = airPurifyPresent,
        airPurifyOn = airPurifyOn,
        fetchedAtMs = fetchedAtMs,
    )
}

fun demoNotificationCenterState(vehicleName: String = "风云 A9L"): NotificationCenterState {
    val alerts = listOf(
        RuiNotificationItem(
            id = "demo_alert_1",
            category = NotificationCategory.VehicleAlert,
            title = "车辆充电即将完成",
            content = "$vehicleName 当前电量 84%，预计 18 分钟后充满，拔枪前请先解锁车辆。",
            timeText = "10 分钟前",
            isRead = false,
            statusTag = "充电提醒",
            canMarkRead = false,
        ),
        RuiNotificationItem(
            id = "demo_alert_2",
            category = NotificationCategory.VehicleAlert,
            title = "四门车窗已确认关闭",
            content = "离车锁车后系统已完成全车门锁与四窗闭合状态核验。",
            timeText = "今天 08:42",
            isRead = true,
            statusTag = "安防",
            canMarkRead = false,
        ),
    )
    val inbox = listOf(
        RuiNotificationItem(
            id = "demo_inbox_1",
            category = NotificationCategory.Inbox,
            title = "演示模式消息预览",
            content = "登录奇瑞账号后，这里会自动同步车辆告警、奇瑞官方收件箱与云端控车记录。",
            timeText = "刚刚",
            isRead = false,
            statusTag = "系统",
            canMarkRead = true,
        ),
    )
    val ops = listOf(
        RuiNotificationItem(
            id = "demo_op_1",
            category = NotificationCategory.OperateLog,
            title = "远程锁车",
            content = "云端回执已确认四门闭锁 · 演示预览",
            timeText = "今天 08:40",
            isRead = true,
            statusTag = "成功",
            canMarkRead = false,
        ),
        RuiNotificationItem(
            id = "demo_op_2",
            category = NotificationCategory.OperateLog,
            title = "开启空调 24.0°C",
            content = "远程座舱预温 15 分钟 · 演示预览",
            timeText = "昨天 18:15",
            isRead = true,
            statusTag = "成功",
            canMarkRead = false,
        ),
    )
    return NotificationCenterState(
        unreadCount = 2,
        tspUnreadCount = 1,
        inboxUnreadCount = 1,
        isLoading = false,
        lastLoadedAtMs = System.currentTimeMillis(),
        vehicleAlerts = alerts,
        inboxMessages = inbox,
        operateRecords = ops,
    )
}
