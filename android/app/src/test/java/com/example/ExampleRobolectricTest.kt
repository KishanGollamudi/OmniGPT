package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.OmniGptApiClient
import com.example.data.model.DEFAULT_SERVER_URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Arthur AI", appName)
    }

    @Test
    fun `validate server url enforces https and strips stray paths`() {
        val client = OmniGptApiClient()
        assertEquals(
            "https://omnigpt-flgo.onrender.com",
            client.normalizeAndValidateServerUrl("https://omnigpt-flgo.onrender.com/")
        )
        assertEquals(
            "https://omnigpt-flgo.onrender.com",
            client.normalizeAndValidateServerUrl("https://omnigpt-flgo.onrender.com/api")
        )
        assertEquals(
            "https://omnigpt-flgo.onrender.com",
            client.normalizeAndValidateServerUrl("omnigpt-flgo.onrender.com")
        )
        assertNull(client.normalizeAndValidateServerUrl("http://omnigpt-flgo.onrender.com"))
        assertNull(client.normalizeAndValidateServerUrl("not a url"))
    }

    @Test
    fun `buildEndpointUrl resolves all four backend routes cleanly`() {
        val client = OmniGptApiClient()
        val messyBases = listOf(
            DEFAULT_SERVER_URL,
            "$DEFAULT_SERVER_URL/",
            "$DEFAULT_SERVER_URL/api",
            "$DEFAULT_SERVER_URL/login"
        )
        for (base in messyBases) {
            assertEquals(
                "https://omnigpt-flgo.onrender.com/api/auth/login",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_LOGIN)?.toString()
            )
            assertEquals(
                "https://omnigpt-flgo.onrender.com/api/auth/me",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_ME)?.toString()
            )
            assertEquals(
                "https://omnigpt-flgo.onrender.com/api/models",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_MODELS)?.toString()
            )
            assertEquals(
                "https://omnigpt-flgo.onrender.com/api/chat/stream",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_CHAT_STREAM)?.toString()
            )
        }
    }
}
