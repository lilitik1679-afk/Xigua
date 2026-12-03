package com.example.ruichekong.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class RuiAccountProfile(val displayName: String?, val avatarUrl: String?)

internal class AccountDetailsException(val status: Int) : IOException("Account details status $status")

/** Android SDK 1.1.0 负责登录；账号资料使用同一账号服务的当前用户接口。 */
internal class CheryAccountClient(
    baseUrl: String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS)
        .build(),
) {
    private val endpoint = baseUrl.toHttpUrl().also { require(it.isHttps) }.newBuilder()
        .addPathSegments("web/user/current/details").build()

    fun fetch(accessToken: String): RuiAccountProfile {
        val url = endpoint.newBuilder()
            .addQueryParameter("access_token", accessToken)
            .addQueryParameter("terminal", "3")
            .build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AccountDetailsException(response.code)
            val source = response.body?.source() ?: throw IOException("Empty account details")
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
