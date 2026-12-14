package com.example.data.model

import android.net.Uri
import java.util.UUID

const val SERVER_URL = "https://omnigpt-flqo.onrender.com"

data class AuthSession(
    val token: String,
    val serverUrl: String,
    val userLabel: String = "",
    val role: String = ""
)

data class ProviderOption(
    val id: String,
    val displayName: String,
    val modelHint: String? = null,
    val isAuto: Boolean = false
) {
    companion object {
        val AutoFailover = ProviderOption(
            id = "auto",
            displayName = "Auto · Failover",
            modelHint = "Automatic failover",
            isAuto = true
        )
    }
}

enum class MessageRole {
    USER,
    ASSISTANT
}

data class ImageAttachment(
    val uri: Uri,
    val dataUrl: String,
    val displayName: String = "Image"
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val imageUri: Uri? = null,
    val provider: String? = null,
    val model: String? = null,
    val isStreaming: Boolean = false,
    val errorMessage: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

sealed interface StreamEvent {
    data class Metadata(val provider: String?, val model: String?) : StreamEvent
    data class Delta(val text: String) : StreamEvent
    data class Error(val message: String, val unauthorized: Boolean = false) : StreamEvent
    data object Done : StreamEvent
}

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Unauthorized(val message: String) : ApiResult<Nothing>
    data class Failure(val message: String) : ApiResult<Nothing>
}
