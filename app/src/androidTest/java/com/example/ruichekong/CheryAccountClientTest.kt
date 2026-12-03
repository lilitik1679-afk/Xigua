package com.example.ruichekong

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ruichekong.data.AccountDetailsException
import com.example.ruichekong.data.CheryAccountClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CheryAccountClientTest {
    private fun clientReturning(json: String): CheryAccountClient {
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/web/user/current/details", request.url.encodedPath)
            assertEquals("3", request.url.queryParameter("terminal"))
            assertEquals("fixture", request.url.queryParameter("access_token"))
            assertEquals("Bearer fixture", request.header("Authorization"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(json.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return CheryAccountClient("https://account.example.test", transport)
    }

    @Test fun displaysTheProfileImageAndMasksPhoneNicknames() {
        val client = clientReturning("""{"status":"200","data":{"nickName":"13800001234","avatar":null,"headImgUrl":"//images.example.test/me.png"}}""")
        val profile = client.fetch("fixture")
        assertEquals("138****1234", profile.displayName)
        assertEquals("https://images.example.test/me.png", profile.avatarUrl)
        val formatted = clientReturning("""{"status":200,"data":{"displayName":"车友 +86 138-0000-1234"}}""")
        assertEquals("车友 138****1234", formatted.fetch("fixture").displayName)
    }

    @Test fun emptyOrInvalidPhotoDoesNotReplaceTheAccountIcon() {
        val client = clientReturning("""{"status":200,"data":{"displayName":"车友","avatarUrl":"file:///local/photo.jpg"}}""")
        val profile = client.fetch("fixture")
        assertNull(profile.avatarUrl)
        assertEquals("车友", profile.displayName)
        assertNull(clientReturning("""{"status":200,"data":{}}""").fetch("fixture").avatarUrl)
    }

    @Test fun rateLimitedResponseIsNotAnEmptyProfile() {
        val client = clientReturning("""{"status":429,"data":{}}""")
        val error = assertThrows(AccountDetailsException::class.java) { client.fetch("fixture") }
        assertEquals(429, error.status)
    }
}
