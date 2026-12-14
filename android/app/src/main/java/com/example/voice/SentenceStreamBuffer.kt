package com.example.voice

/**
 * Buffers streamed SSE text deltas and yields natural, speech-friendly sentences
 * for low-latency TextToSpeech playback while stripping markdown noise.
 */
class SentenceStreamBuffer {

    private val buffer = StringBuilder()
    private var insideCodeFence = false

    fun append(chunk: String): List<String> {
        if (chunk.isEmpty()) return emptyList()
        buffer.append(chunk)
        return extractReadySentences(flushAll = false)
    }

    fun flush(): List<String> = extractReadySentences(flushAll = true)

    fun reset() {
        buffer.clear()
        insideCodeFence = false
    }

    private fun extractReadySentences(flushAll: Boolean): List<String> {
        val ready = mutableListOf<String>()
        while (true) {
            val content = buffer.toString()
            if (content.isBlank()) {
                if (flushAll) buffer.clear()
                break
            }

            // Detect fenced code blocks so TTS does not read raw syntax verbatim
            val fenceIdx = content.indexOf("```")
            if (fenceIdx >= 0) {
                val beforeFence = content.substring(0, fenceIdx)
                buffer.delete(0, fenceIdx + 3)
                if (!insideCodeFence) {
                    val cleaned = sanitizeForSpeech(beforeFence)
                    if (cleaned.isNotEmpty()) ready.add(cleaned)
                    insideCodeFence = true
                } else {
                    insideCodeFence = false
                }
                continue
            }

            if (insideCodeFence) {
                if (flushAll) {
                    buffer.clear()
                    insideCodeFence = false
                }
                break
            }

            val splitIndex = findSentenceBoundary(content)
            if (splitIndex > 0) {
                val rawSentence = content.substring(0, splitIndex)
                buffer.delete(0, splitIndex)
                val cleaned = sanitizeForSpeech(rawSentence)
                if (cleaned.isNotEmpty()) {
                    ready.add(cleaned)
                }
            } else if (flushAll) {
                buffer.clear()
                val cleaned = sanitizeForSpeech(content)
                if (cleaned.isNotEmpty()) {
                    ready.add(cleaned)
                }
                break
            } else {
                break
            }
        }
        return ready
    }

    private fun findSentenceBoundary(text: String): Int {
        // Prefer paragraph break
        val paragraphBreak = text.indexOf("\n\n")
        if (paragraphBreak >= 0) return paragraphBreak + 2

        // Match sentence-ending punctuation followed by whitespace (avoiding decimals/list numbers)
        for (i in 0 until text.length - 1) {
            val ch = text[i]
            val next = text[i + 1]
            if ((ch == '.' || ch == '!' || ch == '?') && (next == ' ' || next == '\n')) {
                val prev = if (i > 0) text[i - 1] else ' '
                // Skip decimals like "3.14" or numbered list markers like "1. "
                if (ch == '.' && prev.isDigit()) continue
                if (ch != '.' || i >= 8) return i + 2
            }
        }
        return -1
    }

    companion object {
        private val markdownLinkRegex = Regex("\\[([^\\]]+)]\\([^)]+\\)")
        private val inlineCodeRegex = Regex("`([^`]+)`")
        private val emphasisRegex = Regex("[*_~#]+")
        private val whitespaceRegex = Regex("\\s+")

        fun sanitizeForSpeech(raw: String): String {
            return raw
                .replace(markdownLinkRegex, "$1")
                .replace(inlineCodeRegex, "$1")
                .replace(emphasisRegex, "")
                .replace(whitespaceRegex, " ")
                .trim()
        }
    }
}
