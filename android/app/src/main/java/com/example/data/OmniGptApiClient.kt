package com.example.data

import com.example.data.model.ApiResult
import com.example.data.model.AuthSession
import com.example.data.model.ChatMessage
import com.example.data.model.MessageRole
import com.example.data.model.ProviderOption
import com.example.data.model.StreamEvent
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class OmniGptApiClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val standardClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    // Dedicated client with extended read timeout for live SSE streaming and cold starts
    private val streamingClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    companion object {
        const val ENDPOINT_LOGIN = "/api/auth/login"
        const val ENDPOINT_ME = "/api/auth/me"
        const val ENDPOINT_MODELS = "/api/models"
        const val ENDPOINT_CHAT_STREAM = "/api/chat/stream"
    }

    fun normalizeAndValidateServerUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val candidate = if (!trimmed.contains("://")) "https://$trimmed" else trimmed
        val parsed = candidate.toHttpUrlOrNull() ?: return null
        // Enforce HTTPS to protect Bearer tokens and credentials in transit
        if (!parsed.isHttps || parsed.host.isBlank()) return null
        // Strip any accidental path (e.g. /api or /login), query, or fragment to the clean origin
        return parsed.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
    }

    internal fun buildEndpointUrl(serverUrl: String, endpointPath: String): HttpUrl? {
        val normalizedBase = normalizeAndValidateServerUrl(serverUrl) ?: return null
        val base = normalizedBase.toHttpUrlOrNull() ?: return null
        val cleanPath = if (endpointPath.startsWith("/")) endpointPath else "/$endpointPath"
        return base.newBuilder()
            .encodedPath(cleanPath)
            .query(null)
            .fragment(null)
            .build()
    }

    internal fun buildAdminLoginPayloadMap(username: String, password: String): Map<String, String> = mapOf(
        "username" to username,
        "password" to password
    )

    suspend fun loginWithAdmin(
        serverUrl: String,
        username: String,
        password: String
    ): ApiResult<AuthSession> {
        val payload = JSONObject(buildAdminLoginPayloadMap(username, password))
        return executeLogin(serverUrl, payload, fallbackLabel = username)
    }

    private suspend fun executeLogin(
        serverUrl: String,
        payload: JSONObject,
        fallbackLabel: String
    ): ApiResult<AuthSession> = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeAndValidateServerUrl(serverUrl)
            ?: return@withContext ApiResult.Failure("Server URL must be a valid HTTPS address.")
        val url = buildEndpointUrl(normalizedUrl, ENDPOINT_LOGIN)
            ?: return@withContext ApiResult.Failure("Invalid Server URL.")

        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()

        try {
            standardClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverDetail = extractErrorMessage(bodyString)
                        ?: response.message.takeIf { it.isNotBlank() }
                        ?: "Request failed"
                    val formattedError = "HTTP ${response.code}: $serverDetail"
                    return@withContext if (response.code == 401 || response.code == 403) {
                        ApiResult.Unauthorized(formattedError)
                    } else {
                        ApiResult.Failure(formattedError)
                    }
                }

                val json = parseJsonObjectOrNull(bodyString)
                val token = json?.optNonBlankString("access_token")
                    ?: json?.optNonBlankString("token")
                    ?: json?.optJSONObject("data")?.optNonBlankString("access_token")
                    ?: json?.optJSONObject("data")?.optNonBlankString("token")

                if (token.isNullOrBlank()) {
                    return@withContext ApiResult.Failure(
                        "Server responded without a Bearer token."
                    )
                }

                val userObj = json?.optJSONObject("user")
                val userLabel = userObj?.optNonBlankString("username")
                    ?: userObj?.optNonBlankString("name")
                    ?: json?.optNonBlankString("username")
                    ?: json?.optNonBlankString("name")
                    ?: fallbackLabel
                val role = userObj?.optNonBlankString("role")
                    ?: json?.optNonBlankString("role")
                    ?: if (json?.optBoolean("is_admin", false) == true) "admin" else "user"

                ApiResult.Success(
                    AuthSession(
                        token = token,
                        serverUrl = normalizedUrl,
                        userLabel = userLabel,
                        role = role
                    )
                )
            }
        } catch (e: IOException) {
            ApiResult.Failure("Unable to reach server: ${e.localizedMessage ?: "network error"}")
        } catch (e: Exception) {
            ApiResult.Failure(e.localizedMessage ?: "Unexpected error during sign in.")
        }
    }

    suspend fun validateSession(
        serverUrl: String,
        token: String
    ): ApiResult<Pair<String, String>> = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeAndValidateServerUrl(serverUrl)
            ?: return@withContext ApiResult.Failure("Invalid Server URL.")
        val url = buildEndpointUrl(normalizedUrl, ENDPOINT_ME)
            ?: return@withContext ApiResult.Failure("Invalid Server URL.")

        val request = Request.Builder()
            .url(url)
            .get()
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()

        try {
            standardClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.code == 401 || response.code == 403) {
                    return@withContext ApiResult.Unauthorized(
                        extractErrorMessage(bodyString) ?: "Session expired."
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext ApiResult.Failure(
                        extractErrorMessage(bodyString)
                            ?: "Could not verify session (HTTP ${response.code})."
                    )
                }

                val json = parseJsonObjectOrNull(bodyString)
                val userObj = json?.optJSONObject("user") ?: json
                val label = userObj?.optNonBlankString("username")
                    ?: userObj?.optNonBlankString("name")
                    ?: userObj?.optNonBlankString("label")
                    ?: userObj?.optNonBlankString("sub")
                    ?: "Authenticated"
                val role = userObj?.optNonBlankString("role")
                    ?: if (userObj?.optBoolean("is_admin", false) == true) "admin" else "user"

                ApiResult.Success(label to role)
            }
        } catch (e: IOException) {
            ApiResult.Failure("Server unreachable: ${e.localizedMessage ?: "connection failed"}")
        } catch (e: Exception) {
            ApiResult.Failure(e.localizedMessage ?: "Session verification failed.")
        }
    }

    suspend fun fetchProviders(
        serverUrl: String,
        token: String
    ): ApiResult<List<ProviderOption>> = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeAndValidateServerUrl(serverUrl)
            ?: return@withContext ApiResult.Failure("Invalid Server URL.")
        val url = buildEndpointUrl(normalizedUrl, ENDPOINT_MODELS)
            ?: return@withContext ApiResult.Failure("Invalid Server URL.")

        val request = Request.Builder()
            .url(url)
            .get()
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()

        try {
            standardClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.code == 401 || response.code == 403) {
                    return@withContext ApiResult.Unauthorized("Session expired.")
                }
                if (!response.isSuccessful) {
                    return@withContext ApiResult.Failure(
                        extractErrorMessage(bodyString)
                            ?: "Failed to load providers (HTTP ${response.code})."
                    )
                }

                val providers = parseProvidersResponse(bodyString)
                ApiResult.Success(providers)
            }
        } catch (e: IOException) {
            ApiResult.Failure("Could not load providers: ${e.localizedMessage ?: "network error"}")
        } catch (e: Exception) {
            ApiResult.Failure(e.localizedMessage ?: "Failed to parse providers.")
        }
    }

    fun streamChat(
        serverUrl: String,
        token: String,
        history: List<ChatMessage>,
        providerId: String,
        imageDataUrl: String?
    ): Flow<StreamEvent> = callbackFlow {
        val normalizedUrl = normalizeAndValidateServerUrl(serverUrl)
        val url = normalizedUrl?.let { buildEndpointUrl(it, ENDPOINT_CHAT_STREAM) }
        if (url == null) {
            trySend(StreamEvent.Error("Invalid HTTPS Server URL."))
            close()
            return@callbackFlow
        }

        val messagesArray = JSONArray()
        for (msg in history) {
            val roleStr = if (msg.role == MessageRole.USER) "user" else "assistant"
            val item = JSONObject().apply {
                put("role", roleStr)
                put("content", msg.content)
            }
            messagesArray.put(item)
        }

        val requestPayload = JSONObject().apply {
            put("messages", messagesArray)
            put("provider", providerId.ifBlank { "auto" })
            if (!imageDataUrl.isNullOrBlank()) {
                put("image", imageDataUrl)
            }
        }

        val request = Request.Builder()
            .url(url)
            .post(requestPayload.toString().toRequestBody(jsonMediaType))
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .build()

        val call: Call = streamingClient.newCall(request)
        coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion {
            if (!call.isCanceled()) {
                call.cancel()
            }
        }

        try {
            call.execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    trySend(StreamEvent.Error("UNAUTHORIZED"))
                    close()
                    return@callbackFlow
                }
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    val msg = extractErrorMessage(errBody)
                        ?: "Request failed (HTTP ${response.code})."
                    trySend(StreamEvent.Error(msg))
                    close()
                    return@callbackFlow
                }

                val body = response.body
                if (body == null) {
                    trySend(StreamEvent.Error("Empty response stream from server."))
                    close()
                    return@callbackFlow
                }

                val source = body.source()
                var currentEventType: String? = null
                val dataBuffer = StringBuilder()

                fun flushEvent() {
                    if (dataBuffer.isEmpty()) {
                        currentEventType = null
                        return
                    }
                    val payload = dataBuffer.toString().trimEnd('\n')
                    dataBuffer.clear()
                    val eventType = currentEventType?.lowercase()
                    currentEventType = null

                    if (payload == "[DONE]") {
                        trySend(StreamEvent.Done)
                        return
                    }

                    val json = parseJsonObjectOrNull(payload)
                    if (json != null) {
                        val jsonType = json.optNonBlankString("type")?.lowercase()
                            ?: json.optNonBlankString("event")?.lowercase()

                        // Check error event
                        val errMsg = json.optNonBlankString("error")
                            ?: if (eventType == "error" || jsonType == "error") {
                                json.optNonBlankString("message")
                                    ?: json.optNonBlankString("detail")
                                    ?: "Provider returned an error."
                            } else null
                        if (errMsg != null) {
                            trySend(StreamEvent.Error(errMsg))
                            return
                        }

                        // Check metadata event or embedded provider/model fields
                        val metaProvider = json.optNonBlankString("provider")
                            ?: json.optNonBlankString("provider_name")
                            ?: json.optJSONObject("meta")?.optNonBlankString("provider")
                            ?: json.optJSONObject("metadata")?.optNonBlankString("provider")
                        val metaModel = json.optNonBlankString("model")
                            ?: json.optNonBlankString("model_name")
                            ?: json.optJSONObject("meta")?.optNonBlankString("model")
                            ?: json.optJSONObject("metadata")?.optNonBlankString("model")

                        if (metaProvider != null || metaModel != null) {
                            trySend(StreamEvent.Metadata(metaProvider, metaModel))
                        }

                        if (eventType == "done" || jsonType == "done" || json.optBoolean("done", false)) {
                            trySend(StreamEvent.Done)
                            return
                        }

                        // Extract text chunk from standard FastAPI or OpenAI SSE shapes
                        val chunk = extractDeltaText(json)
                        if (!chunk.isNullOrEmpty()) {
                            trySend(StreamEvent.Delta(chunk))
                        }
                    } else {
                        // Raw non-JSON SSE text payload
                        if (eventType == "error") {
                            trySend(StreamEvent.Error(payload))
                        } else if (eventType != "meta" && eventType != "metadata" && eventType != "ping") {
                            trySend(StreamEvent.Delta(payload))
                        }
                    }
                }

                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.isEmpty() -> flushEvent()
                        line.startsWith(":") -> { /* SSE comment / keep-alive */ }
                        line.startsWith("event:") -> {
                            currentEventType = line.removePrefix("event:").trim()
                        }
                        line.startsWith("data:") -> {
                            val dataPart = line.removePrefix("data:").let {
                                if (it.startsWith(" ")) it.substring(1) else it
                            }
                            if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                            dataBuffer.append(dataPart)
                        }
                    }
                }
                flushEvent()
                trySend(StreamEvent.Done)
            }
        } catch (e: IOException) {
            if (!call.isCanceled()) {
                trySend(
                    StreamEvent.Error(
                        "Stream interrupted: ${e.localizedMessage ?: "connection lost"}"
                    )
                )
            }
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                trySend(StreamEvent.Error(e.localizedMessage ?: "Streaming error occurred."))
            }
        }

        close()
        awaitClose {
            if (!call.isCanceled()) {
                call.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun parseProvidersResponse(body: String): List<ProviderOption> {
        val result = mutableListOf(ProviderOption.AutoFailover)
        val seenIds = mutableSetOf("auto")
        val trimmed = body.trim()

        fun addCandidate(idRaw: String?, nameRaw: String?, modelRaw: String?, active: Boolean) {
            if (!active) return
            val id = idRaw?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return
            if (!seenIds.add(id)) return
            val label = nameRaw?.trim()?.takeIf { it.isNotBlank() }
                ?: id.replaceFirstChar { it.uppercase() }
            result.add(
                ProviderOption(
                    id = id,
                    displayName = label,
                    modelHint = modelRaw?.trim()?.takeIf { it.isNotBlank() },
                    isAuto = false
                )
            )
        }

        fun parseArray(array: JSONArray) {
            for (i in 0 until array.length()) {
                val item = array.opt(i)
                when (item) {
                    is JSONObject -> {
                        val isActive = item.optBoolean("active", true) &&
                            item.optBoolean("enabled", true) &&
                            item.optBoolean("available", true) &&
                            item.optBoolean("configured", true)
                        val id = item.optNonBlankString("id")
                            ?: item.optNonBlankString("provider")
                            ?: item.optNonBlankString("key")
                            ?: item.optNonBlankString("name")
                        val name = item.optNonBlankString("display_name")
                            ?: item.optNonBlankString("label")
                            ?: item.optNonBlankString("name")
                            ?: item.optNonBlankString("provider")
                        val model = item.optNonBlankString("model")
                            ?: item.optNonBlankString("default_model")
                            ?: item.optNonBlankString("model_id")
                        addCandidate(id, name, model, isActive)
                    }
                    is String -> {
                        addCandidate(item, item.replaceFirstChar { it.uppercase() }, null, true)
                    }
                }
            }
        }

        fun parseObjectMap(obj: JSONObject) {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.opt(key)
                when (value) {
                    is JSONObject -> {
                        val isActive = value.optBoolean("active", true) &&
                            value.optBoolean("enabled", true) &&
                            value.optBoolean("available", true) &&
                            value.optBoolean("configured", true)
                        val id = value.optNonBlankString("id") ?: key
                        val name = value.optNonBlankString("display_name")
                            ?: value.optNonBlankString("name")
                            ?: key.replaceFirstChar { it.uppercase() }
                        val model = value.optNonBlankString("model")
                            ?: value.optNonBlankString("default_model")
                        addCandidate(id, name, model, isActive)
                    }
                    is Boolean -> {
                        if (value) {
                            addCandidate(key, key.replaceFirstChar { it.uppercase() }, null, true)
                        }
                    }
                    is String -> {
                        addCandidate(key, key.replaceFirstChar { it.uppercase() }, value, true)
                    }
                }
            }
        }

        try {
            if (trimmed.startsWith("[")) {
                parseArray(JSONArray(trimmed))
            } else if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                when {
                    root.optJSONArray("providers") != null ->
                        parseArray(root.getJSONArray("providers"))
                    root.optJSONArray("models") != null ->
                        parseArray(root.getJSONArray("models"))
                    root.optJSONArray("data") != null ->
                        parseArray(root.getJSONArray("data"))
                    root.optJSONObject("providers") != null ->
                        parseObjectMap(root.getJSONObject("providers"))
                    root.optJSONObject("models") != null ->
                        parseObjectMap(root.getJSONObject("models"))
                    else -> parseObjectMap(root)
                }
            }
        } catch (_: Exception) {
            // Gracefully fall back to Auto · Failover if response is malformed
        }

        return result
    }

    private fun extractDeltaText(json: JSONObject): String? {
        // Direct string fields common in FastAPI SSE implementations
        val directKeys = listOf("content", "token", "text", "chunk", "delta")
        for (key in directKeys) {
            val value = json.opt(key)
            if (value is String && value.isNotEmpty()) {
                return value
            }
        }
        // Nested delta object: { "delta": { "content": "..." } }
        val deltaObj = json.optJSONObject("delta")
        if (deltaObj != null) {
            val nested = deltaObj.optString("content", "")
                .ifEmpty { deltaObj.optString("text", "") }
            if (nested.isNotEmpty()) return nested
        }
        // OpenAI-compatible choices array
        val choices = json.optJSONArray("choices")
        if (choices != null && choices.length() > 0) {
            val first = choices.optJSONObject(0)
            val choiceDelta = first?.optJSONObject("delta")
            val choiceContent = choiceDelta?.optString("content", "")
                ?.ifEmpty { first.optJSONObject("message")?.optString("content", "").orEmpty() }
                ?.ifEmpty { first.optString("text", "") }
            if (!choiceContent.isNullOrEmpty()) return choiceContent
        }
        return null
    }

    private fun extractErrorMessage(body: String): String? {
        val json = parseJsonObjectOrNull(body) ?: return body.trim().take(180).takeIf { it.isNotBlank() }
        val detail = json.opt("detail")
        if (detail is String && detail.isNotBlank()) return detail
        if (detail is JSONArray && detail.length() > 0) {
            val first = detail.optJSONObject(0)
            val msg = first?.optNonBlankString("msg")
            if (msg != null) return msg
        }
        return json.optNonBlankString("error")
            ?: json.optNonBlankString("message")
    }

    private fun parseJsonObjectOrNull(raw: String): JSONObject? {
        val t = raw.trim()
        if (!t.startsWith("{")) return null
        return try {
            JSONObject(t)
        } catch (_: Exception) {
            null
        }
    }

    private fun JSONObject.optNonBlankString(key: String): String? {
        if (isNull(key)) return null
        val value = opt(key)
        return (value as? String)?.trim()?.takeIf { it.isNotBlank() }
    }
}
