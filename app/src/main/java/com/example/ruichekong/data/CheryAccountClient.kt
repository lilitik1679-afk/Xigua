package com.example.ruichekong.data

import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class RuiAccountProfile(val displayName: String?, val avatarUrl: String?)

internal class AccountDetailsException(val status: Int) : IOException("Account details status $status")

/** 账号资料只读客户端（与 SDK v1.5.1 同标准抗弱网超时、连接池保鲜及 HTTP/1.1 断连自愈）。 */
internal class CheryAccountClient(
    baseUrl: String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(4, 1, TimeUnit.MINUTES))
        .build(),
) {
    private val endpoint = baseUrl.toHttpUrl().also { require(it.isHttps) }.newBuilder()
        .addPathSegments("web/user/current/details").build()
    private val http1FallbackClient by lazy {
        client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    fun fetch(accessToken: String): RuiAccountProfile {
        val url = endpoint.newBuilder()
            .addQueryParameter("access_token", accessToken)
            .addQueryParameter("terminal", "3")
            .build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "okhttp/4.12.0")
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
            .build()
        val response = try {
            client.newCall(request).execute()
        } catch (_: IOException) {
            client.connectionPool.evictAll()
            http1FallbackClient.newCall(request).execute()
        }
        return response.use { res ->
            if (!res.isSuccessful) throw AccountDetailsException(res.code)
            val source = res.body?.source() ?: throw IOException("Empty account details")
            if (source.request(256 * 1024L + 1)) throw IOException("Account details too large")
            val envelope = JSONObject(source.readUtf8())
            val status = envelope.optInt("status", -1)
            if (status != 200) throw AccountDetailsException(status)
            parseProfile(envelope.getJSONObject("data"))
        }
    }

    private fun parseProfile(data: JSONObject): RuiAccountProfile {
        fun text(key: String) = (data.opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        val name = text("displayName") ?: text("nickName")
        val avatar = avatarFields.firstNotNullOfOrNull { key -> text(key)?.let(::imageUrl) }
        return RuiAccountProfile(name?.let { phoneNumber.replace(it, "$1****$2") }, avatar)
    }

    private fun imageUrl(value: String): String? {
        val resolved: HttpUrl = when {
            value.startsWith("/") || value.startsWith("https://", true) || value.startsWith("http://", true) ->
                endpoint.resolve(value)
            else -> null
        } ?: return null
        if (resolved.username.isNotEmpty() || resolved.password.isNotEmpty()) return null
        return resolved.newBuilder().scheme("https").build().toString()
    }

    private companion object {
        val avatarFields = listOf("avatar", "avatarUrl", "headImgUrl", "headImg", "headUrl", "headImage", "headPortrait", "portrait")
        val phoneNumber = Regex("(?<!\\d)(?:\\+?86[ -]?)?(1[3-9]\\d)[ -]?\\d{4}[ -]?(\\d{4})(?!\\d)")
    }
}
