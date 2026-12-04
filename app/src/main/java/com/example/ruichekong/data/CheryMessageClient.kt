package com.example.ruichekong.data

import com.chery.sdk.AuthExpiredException
import com.chery.sdk.RateLimitException
import com.chery.sdk.crypto.CheryCrypto
import com.chery.sdk.json.StrictJson
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

internal const val OFFICIAL_CONSUMER_BFF_BASE = "https://mobile-consumer.chery.cn"

internal class BffMessageHttpException(
    val httpCode: Int,
    val bizCode: String,
    val serverMessage: String,
) : IOException("BFF message error http=$httpCode code=$bizCode msg=$serverMessage")

/**
 * 奇瑞消费者 BFF 消息中心兼容客户端。
 * 完整对齐奇瑞官方 App `https://mobile-consumer.chery.cn`（`BFF_SERVICE`）加密通信协议：
 * - `encryptFlag: true` 时将 `access_token=<token>&terminal=3&...` 经 AES-CBC 加密后放入 `?encryptParam=...`；
 * - POST 载荷经同一密钥加密后以 UTF-8 字符串发出；
 * - 兼容 `status == 200` / `code == 200|0|"000000"` / `success == true` 多微服务信封格式，
 *   并在 `status == 802` / `401` 时映射为 [AuthExpiredException]，`429` 时映射为 [RateLimitException]。
 */
internal class CheryMessageClient(
    baseUrl: String,
    private val bodyKeyBytes: ByteArray? = null,
    private val appVersion: String = DEFAULT_APP_VERSION,
    private val appVersionCode: String = DEFAULT_APP_VERSION_CODE,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(8, 1, TimeUnit.MINUTES))
        .build(),
) {
    private val rootUrl = baseUrl.trimEnd('/').toHttpUrl().also { require(it.isHttps) }
    private val http1FallbackClient by lazy {
        client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    fun request(
        path: String,
        method: String,
        accessToken: String,
        query: Map<String, String> = emptyMap(),
        body: Map<String, Any?>? = null,
        encrypted: Boolean = bodyKeyBytes != null,
    ): Any? {
        val cleanPath = path.trimStart('/')
        val effectiveQuery = LinkedHashMap<String, String>()
        if (accessToken.isNotBlank()) {
            effectiveQuery["access_token"] = accessToken
        }
        effectiveQuery["terminal"] = "3"
        query.forEach { (k, v) ->
            if (k != "access_token" && k != "terminal") {
                effectiveQuery[k] = v
            }
        }

        val keyBytes = if (encrypted) bodyKeyBytes else null
        val urlBuilder = rootUrl.newBuilder().addPathSegments(cleanPath)
        if (keyBytes != null) {
            val rawQuery = effectiveQuery.entries.joinToString("&") { "${it.key}=${it.value}" }
            val cipherQuery = CheryCrypto.appEncrypt(rawQuery, keyBytes)
            urlBuilder.addQueryParameter("encryptParam", cipherQuery)
        } else {
            effectiveQuery.forEach { (k, v) ->
                urlBuilder.addQueryParameter(k, v)
            }
        }

        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("agent", "android")
            .header("request-channel", "app")
            .header("appVersion", appVersion)
            .header("appVersionCode", appVersionCode)
            .header("Cache-Control", "no-store")

        if (keyBytes != null) {
            reqBuilder.header("encryptFlag", "true")
        } else if (accessToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $accessToken")
        }

        val isPost = method.equals("POST", ignoreCase = true)
        if (isPost) {
            val rawPayload = StrictJson.compact(body.orEmpty())
            val wirePayload = if (keyBytes != null) {
                CheryCrypto.appEncrypt(rawPayload, keyBytes)
            } else {
                rawPayload
            }
            reqBuilder.post(wirePayload.toRequestBody(JSON_MEDIA_TYPE))
        } else {
            reqBuilder.get()
        }

        val builtRequest = reqBuilder.build()
        val response = try {
            client.newCall(builtRequest).execute()
        } catch (firstErr: IOException) {
            if (isPost) throw firstErr
            // 与 SDK v1.5.1 对齐：只读 GET 遇到失效长连接或弱网闪断时，清空连接池并降级 HTTP/1.1 自愈重试 1 次
            client.connectionPool.evictAll()
            http1FallbackClient.newCall(builtRequest).execute()
        }

        return response.use { res ->
            val rawText = res.body?.string().orEmpty()
            if (res.code == 401) {
                throw AuthExpiredException("BFF HTTP 401")
            }
            if (res.code == 429) {
                throw RateLimitException("BFF HTTP 429", 30_000L)
            }
            if (!res.isSuccessful) {
                throw BffMessageHttpException(
                    httpCode = res.code,
                    bizCode = res.code.toString(),
                    serverMessage = rawText.take(120),
                )
            }
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) return@use emptyMap<String, Any?>()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
                throw BffMessageHttpException(res.code, "non_json", trimmed.take(80))
            }
            val parsed = runCatching { StrictJson.parse(trimmed) }.getOrElse {
                throw BffMessageHttpException(res.code, "invalid_json", trimmed.take(80))
            }
            if (parsed is List<*>) {
                return@use parsed
            }
            val envelope = parsed as? Map<*, *>
                ?: throw BffMessageHttpException(res.code, "non_object", trimmed.take(80))

            val statusStr = envelope["status"]?.toString()?.trim().orEmpty()
            val codeStr = envelope["code"]?.toString()?.trim().orEmpty()
            val successVal = envelope["success"] as? Boolean
            val msgStr = (
                envelope["message"]
                    ?: envelope["msg"]
                    ?: envelope["errorMsg"]
                    ?: envelope["errMsg"]
                )?.toString()?.trim().orEmpty()

            val effectiveCode = statusStr.ifEmpty { codeStr }
            if (effectiveCode in AUTH_EXPIRED_CODES) {
                throw AuthExpiredException(msgStr.ifEmpty { "BFF session expired ($effectiveCode)" })
            }
            if (effectiveCode == "429") {
                throw RateLimitException(msgStr.ifEmpty { "BFF rate limited" }, 30_000L)
            }
            val isOk = when {
                statusStr.isNotEmpty() -> statusStr in OK_CODES
                codeStr.isNotEmpty() -> codeStr in OK_CODES
                successVal != null -> successVal
                else -> true
            }
            if (!isOk) {
                throw BffMessageHttpException(
                    httpCode = res.code,
                    bizCode = effectiveCode.ifEmpty { "unknown" },
                    serverMessage = msgStr.take(120),
                )
            }
            when {
                envelope.containsKey("data") -> envelope["data"]
                envelope.containsKey("result") -> envelope["result"]
                envelope.containsKey("body") -> envelope["body"]
                else -> envelope
            }
        }
    }

    private companion object {
        const val DEFAULT_USER_AGENT = "okhttp/4.12.0"
        const val DEFAULT_APP_VERSION = "3.7.4"
        const val DEFAULT_APP_VERSION_CODE = "26052101"
        val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
        val OK_CODES = setOf("200", "200.0", "0", "0.0", "000000", "ok", "OK", "success", "SUCCESS")
        val AUTH_EXPIRED_CODES = setOf("401", "802", "802.0", "40100", "40101")
    }
}

internal fun isBffEnvelopeOrMethodMismatch(err: Throwable): Boolean {
    val name = err.javaClass.simpleName
    val msg = err.message?.lowercase(Locale.ROOT).orEmpty()
    return name == "BusinessRejectedException" ||
        name == "ProtocolFormatException" ||
        (err is BffMessageHttpException && (err.httpCode == 200 || err.httpCode in setOf(400, 404, 405, 415, 500))) ||
        msg.contains("405") ||
        msg.contains("400") ||
        msg.contains("method not allowed") ||
        msg.contains("unknown")
}
