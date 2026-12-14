package com.example

import com.example.data.OmniGptApiClient
import com.example.data.model.DEFAULT_SERVER_URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiEndpointTest {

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
