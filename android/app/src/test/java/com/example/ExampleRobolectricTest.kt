package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.OmniGptApiClient
import com.example.data.model.ChatMessage
import com.example.data.model.MessageRole
import com.example.data.model.SERVER_URL
import com.example.data.model.StreamEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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
            "https://omnigpt-flqo.onrender.com",
            client.normalizeAndValidateServerUrl("https://omnigpt-flqo.onrender.com/")
        )
        assertEquals(
            "https://omnigpt-flqo.onrender.com",
            client.normalizeAndValidateServerUrl("https://omnigpt-flqo.onrender.com/api")
        )
        assertEquals(
            "https://omnigpt-flqo.onrender.com",
            client.normalizeAndValidateServerUrl("omnigpt-flqo.onrender.com")
        )
        assertNull(client.normalizeAndValidateServerUrl("http://omnigpt-flqo.onrender.com"))
        assertNull(client.normalizeAndValidateServerUrl("not a url"))
    }

    @Test
    fun `buildEndpointUrl resolves all four backend routes cleanly`() {
        val client = OmniGptApiClient()
        val messyBases = listOf(
            SERVER_URL,
            "$SERVER_URL/",
            "$SERVER_URL/api",
            "$SERVER_URL/login"
        )
        for (base in messyBases) {
            assertEquals(
                "https://omnigpt-flqo.onrender.com/api/auth/login",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_LOGIN)?.toString()
            )
            assertEquals(
                "https://omnigpt-flqo.onrender.com/api/auth/me",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_ME)?.toString()
            )
            assertEquals(
                "https://omnigpt-flqo.onrender.com/api/models",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_MODELS)?.toString()
            )
            assertEquals(
                "https://omnigpt-flqo.onrender.com/api/chat",
                client.buildEndpointUrl(base, OmniGptApiClient.ENDPOINT_CHAT_STREAM)?.toString()
            )
        }
    }

    @Test
    fun `chat request matches backend message and provider schema including images`() {
        val client = OmniGptApiClient()
        val history = listOf(
            ChatMessage(role = MessageRole.USER, content = "Earlier"),
            ChatMessage(role = MessageRole.ASSISTANT, content = "Reply"),
            ChatMessage(role = MessageRole.USER, content = "Describe this")
        )
        val payload = client.buildChatRequestPayload(
            history,
            "auto",
            "data:image/png;base64,AAAA"
        )

        assertEquals(setOf("messages", "provider"), payload.keys().asSequence().toSet())
        assertEquals("auto", payload.getString("provider"))
        val messages = payload.getJSONArray("messages")
        assertEquals("user", messages.getJSONObject(0).getString("role"))
        assertEquals("Earlier", messages.getJSONObject(0).getString("content"))
        val finalContent = messages.getJSONObject(2).getJSONArray("content")
        assertEquals("text", finalContent.getJSONObject(0).getString("type"))
        assertEquals("Describe this", finalContent.getJSONObject(0).getString("text"))
        assertEquals(
            "data:image/png;base64,AAAA",
            finalContent.getJSONObject(1).getJSONObject("image_url").getString("url")
        )
    }

    @Test
    fun `models and chat stream responses match backend contract`() {
        val client = OmniGptApiClient()
        val providers = client.parseProvidersResponse(
            """{"models":[{"provider":"auto","label":"Auto · failover","model":null},{"provider":"groq","label":"Groq · test-model","model":"test-model"}]}"""
        )
        assertEquals(listOf("auto", "groq"), providers.map { it.id })
        assertEquals("Groq · test-model", providers[1].displayName)

        assertEquals(
            listOf(StreamEvent.Metadata("groq", "test-model")),
            client.parseChatStreamEvent("""{"meta":{"provider":"groq","model":"test-model"}}""")
        )
        assertEquals(
            listOf(StreamEvent.Delta("hello")),
            client.parseChatStreamEvent("""{"token":"hello"}""")
        )
        assertEquals(
            listOf(StreamEvent.Error("POST /api/chat: provider returned HTTP 503")),
            client.parseChatStreamEvent("""{"error":"POST /api/chat: provider returned HTTP 503"}""")
        )
        assertEquals(
            listOf(StreamEvent.Done),
            client.parseChatStreamEvent("""{"done":true,"summary":"","meta":{"prompt_tokens":1}}""")
        )
    }
}
