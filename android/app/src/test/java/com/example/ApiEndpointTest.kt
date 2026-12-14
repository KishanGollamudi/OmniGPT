package com.example

import com.example.data.OmniGptApiClient
import com.example.data.model.SERVER_URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiEndpointTest {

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
            com.example.data.model.ChatMessage(
                role = com.example.data.model.MessageRole.USER,
                content = "Earlier"
            ),
            com.example.data.model.ChatMessage(
                role = com.example.data.model.MessageRole.ASSISTANT,
                content = "Reply"
            ),
            com.example.data.model.ChatMessage(
                role = com.example.data.model.MessageRole.USER,
                content = "Describe this"
            )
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
    fun `http errors include method route status and backend detail`() {
        val client = OmniGptApiClient()
        assertEquals(
            "POST /api/chat (HTTP 404): Not Found",
            client.formatHttpError("POST", OmniGptApiClient.ENDPOINT_CHAT_STREAM, 404, "Not Found")
        )
    }

    @Test
    fun `buildAdminLoginPayloadMap sends exact username and password fields`() {
        val client = OmniGptApiClient()
        val payload = client.buildAdminLoginPayloadMap("admin", "my-secret-pass")
        assertEquals(2, payload.size)
        assertEquals("admin", payload["username"])
        assertEquals("my-secret-pass", payload["password"])
    }

    @Test
    fun `sentence stream buffer yields clean spoken sentences and skips code fences`() {
        val buffer = com.example.voice.SentenceStreamBuffer()
        val first = buffer.append("Hello **Arthur**! Here is ")
        assertEquals(listOf("Hello Arthur!"), first)
        val second = buffer.append("a `quick` example.\n```kotlin\nval x = 1\n```\nAll done.")
        assertEquals(listOf("Here is a quick example."), second)
        val tail = buffer.flush()
        assertEquals(listOf("All done."), tail)
    }

    @Test
    fun `particle sphere mesh builds 7200 normalized 3d meridian dots`() {
        val mesh = com.example.ui.components.ParticleSphereMesh.create()
        assertEquals(7200, mesh.count)
        for (i in 0 until mesh.count) {
            val lenSq = mesh.ux[i] * mesh.ux[i] + mesh.uy[i] * mesh.uy[i] + mesh.uz[i] * mesh.uz[i]
            assertEquals(1f, lenSq, 0.001f)
        }
    }
}
