package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ChatMessage
import com.example.data.model.MessageRole
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OmniGptThemeTokens
import kotlinx.coroutines.delay

@Composable
fun ChatMessageItem(
    message: ChatMessage,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (message.role == MessageRole.USER) {
        UserMessageBubble(message = message, modifier = modifier)
    } else {
        AssistantMessageCard(
            message = message,
            onCopy = onCopy,
            onShare = onShare,
            modifier = modifier
        )
    }
}

@Composable
private fun UserMessageBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier
) {
    val extended = OmniGptThemeTokens.extended
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 6.dp,
                bottomStart = 20.dp,
                bottomEnd = 20.dp
            ),
            color = extended.userBubbleContainer,
            border = BorderStroke(1.dp, extended.userBubbleBorder.copy(alpha = 0.42f)),
            modifier = Modifier
                .widthIn(max = 310.dp)
                .testTag("user_message_bubble")
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (message.imageUri != null) {
                    AsyncImage(
                        model = message.imageUri,
                        contentDescription = stringResource(R.string.message_image_description),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                SelectionContainer {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantMessageCard(
    message: ChatMessage,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = OmniGptThemeTokens.extended
    var copiedRecently by remember(message.id) { mutableStateOf(false) }

    LaunchedEffect(copiedRecently) {
        if (copiedRecently) {
            delay(1800)
            copiedRecently = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("assistant_message_card")
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 6.dp,
                topEnd = 20.dp,
                bottomStart = 20.dp,
                bottomEnd = 20.dp
            ),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Header with Polaris indicator
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PolarisMark(size = 18.dp, showGlow = false)
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (message.isStreaming) {
                        StreamingPulseIndicator()
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (message.content.isNotEmpty()) {
                    SelectionContainer {
                        FormattedMarkdownContent(
                            text = message.content,
                            isStreaming = message.isStreaming
                        )
                    }
                } else if (message.isStreaming) {
                    Text(
                        text = stringResource(R.string.streaming_indicator),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (message.errorMessage != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = message.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        // Subtle status badge + Copy & Share actions beneath each assistant reply
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val badgeText = remember(message.provider, message.model) {
                buildProviderBadgeText(message.provider, message.model)
            }
            if (badgeText != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = extended.recessedSurface,
                    border = BorderStroke(1.dp, extended.hairlineBorder),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag("assistant_provider_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (message.errorMessage != null) MaterialTheme.colorScheme.error
                                    else extended.statusLive
                                )
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(4.dp))
            }

            if (message.content.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    TextButton(
                        onClick = {
                            onCopy(message.content)
                            copiedRecently = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("copy_response_button")
                    ) {
                        Icon(
                            imageVector = if (copiedRecently) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy),
                            tint = if (copiedRecently) extended.statusLive else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (copiedRecently) R.string.action_copied else R.string.action_copy
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copiedRecently) extended.statusLive else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    TextButton(
                        onClick = { onShare(message.content) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("share_response_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.action_share),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_share),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun buildProviderBadgeText(provider: String?, model: String?): String? {
    val cleanProvider = provider?.trim()?.takeIf { it.isNotBlank() }
    val cleanModel = model?.trim()?.takeIf { it.isNotBlank() }
    return when {
        cleanProvider != null && cleanModel != null -> "$cleanProvider · $cleanModel"
        cleanProvider != null -> cleanProvider
        cleanModel != null -> cleanModel
        else -> null
    }
}

@Composable
private fun StreamingPulseIndicator() {
    val transition = rememberInfiniteTransition(label = "stream_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    Box(
        modifier = Modifier
            .size(7.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
    )
}

/**
 * Lightweight markdown renderer tailored for Kimbie Dark:
 * renders fenced code blocks in recessed monospace cards and styles inline code & bold spans.
 */
@Composable
private fun FormattedMarkdownContent(
    text: String,
    isStreaming: Boolean
) {
    val segments = remember(text) { parseMarkdownSegments(text) }
    val extended = OmniGptThemeTokens.extended
    val inlineCodeBg = extended.recessedSurface
    val primaryAccent = MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onBackground

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        segments.forEachIndexed { idx, segment ->
            val isLast = idx == segments.lastIndex
            when (segment) {
                is ContentSegment.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = extended.recessedSurface,
                        border = BorderStroke(1.dp, extended.hairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            if (segment.language.isNotBlank()) {
                                Text(
                                    text = segment.language.lowercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = primaryAccent,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                            Text(
                                text = if (isStreaming && isLast) "${segment.code}▍" else segment.code,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = MonoFontFamily,
                                    lineHeight = 19.sp
                                ),
                                color = textColor,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                }

                is ContentSegment.Prose -> {
                    val styled = remember(segment.text, isStreaming, isLast) {
                        buildInlineStyledText(
                            raw = if (isStreaming && isLast) "${segment.text} ▍" else segment.text,
                            codeBgColor = inlineCodeBg,
                            codeTextColor = primaryAccent
                        )
                    }
                    Text(
                        text = styled,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }
            }
        }
    }
}

private sealed interface ContentSegment {
    data class Prose(val text: String) : ContentSegment
    data class CodeBlock(val language: String, val code: String) : ContentSegment
}

private fun parseMarkdownSegments(input: String): List<ContentSegment> {
    val result = mutableListOf<ContentSegment>()
    val fenceRegex = Regex("```([a-zA-Z0-9_+-]*)\\n?([\\s\\S]*?)(?:```|$)")
    var cursor = 0
    for (match in fenceRegex.findAll(input)) {
        if (match.range.first > cursor) {
            val prose = input.substring(cursor, match.range.first).trimEnd('\n')
            if (prose.isNotEmpty()) {
                result.add(ContentSegment.Prose(prose))
            }
        }
        val lang = match.groupValues[1].trim()
        val code = match.groupValues[2].trimEnd('\n')
        result.add(ContentSegment.CodeBlock(lang, code))
        cursor = match.range.last + 1
    }
    if (cursor < input.length) {
        val trailing = input.substring(cursor).trimStart('\n')
        if (trailing.isNotEmpty()) {
            result.add(ContentSegment.Prose(trailing))
        }
    }
    if (result.isEmpty()) {
        result.add(ContentSegment.Prose(input))
    }
    return result
}

private fun buildInlineStyledText(
    raw: String,
    codeBgColor: androidx.compose.ui.graphics.Color,
    codeTextColor: androidx.compose.ui.graphics.Color
) = buildAnnotatedString {
    val tokenRegex = Regex("(`[^`]+`|\\*\\*[^*]+\\*\\*)")
    var index = 0
    for (match in tokenRegex.findAll(raw)) {
        if (match.range.first > index) {
            append(raw.substring(index, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("`") && token.endsWith("`") && token.length > 2 -> {
                withStyle(
                    SpanStyle(
                        fontFamily = MonoFontFamily,
                        background = codeBgColor,
                        color = codeTextColor,
                        fontSize = 13.5.sp
                    )
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            token.startsWith("**") && token.endsWith("**") && token.length > 4 -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            else -> append(token)
        }
        index = match.range.last + 1
    }
    if (index < raw.length) {
        append(raw.substring(index))
    }
}
