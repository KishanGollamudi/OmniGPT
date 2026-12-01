package com.omnigpt.mobile

internal object SseEventParser {
    fun dataFromLine(line: String): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        val data = trimmed.substringAfter(':').trim()
        return data.takeUnless { it.isEmpty() || it == "[DONE]" }
    }
}
