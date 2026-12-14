package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.OmniGptUiState
import com.example.ui.theme.OmniGptThemeTokens

/**
 * Immersive full-presence Arthur Orb screen with live voice captions, provider badge,
 * and a bottom mic/provider/keyboard dock.
 */
@Composable
fun ArthurOrbModeContent(
    uiState: OmniGptUiState,
    onOrbTap: () -> Unit,
    onOrbLongPress: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onComposerTextChange: (String) -> Unit,
    onSendText: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = OmniGptThemeTokens.extended
    var showKeyboardBar by rememberSaveable { mutableStateOf(false) }

    val stateLabel = when (uiState.orbState) {
        ArthurOrbState.IDLE -> stringResource(R.string.orb_state_idle)
        ArthurOrbState.LISTENING -> stringResource(R.string.orb_state_listening)
        ArthurOrbState.THINKING -> stringResource(R.string.orb_state_thinking)
        ArthurOrbState.SPEAKING -> stringResource(R.string.orb_state_speaking)
    }

    val stateAccentColor = when (uiState.orbState) {
        ArthurOrbState.IDLE -> extended.orbCyan
        ArthurOrbState.LISTENING -> extended.orbNeonMagenta
        ArthurOrbState.THINKING -> extended.orbGold
        ArthurOrbState.SPEAKING -> extended.orbCoral
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(extended.orbBackdrop)
            .navigationBarsPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Main full-presence Orb & Captions canvas
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Subtle floating state pill
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.testTag("orb_state_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(stateAccentColor)
                    )
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Transparent 3D dotted particle-mesh wave sphere (zero bounding card or solid backdrop)
            ArthurOrbView(
                state = uiState.orbState,
                micAmplitude = uiState.micAmplitude,
                onTap = onOrbTap,
                onLongPress = onOrbLongPress,
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .sizeIn(minWidth = 240.dp, maxWidth = 340.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Live partial speech transcript OR latest Arthur AI response caption
            OrbCaptionRegion(
                uiState = uiState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp, max = 148.dp)
            )
        }

        // Expandable inline keyboard prompt bar inside Orb Mode
        AnimatedVisibility(
            visible = showKeyboardBar,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (uiState.composerText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.composer_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = extended.dimText
                            )
                        }
                        BasicTextField(
                            value = uiState.composerText,
                            onValueChange = onComposerTextChange,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onBackground
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Send
                            ),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (uiState.composerText.isNotBlank()) {
                                        onSendText()
                                        showKeyboardBar = false
                                    }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("orb_keyboard_input")
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    val canSend = uiState.composerText.isNotBlank() && !uiState.isStreaming
                    Surface(
                        onClick = {
                            onSendText()
                            showKeyboardBar = false
                        },
                        enabled = canSend,
                        shape = CircleShape,
                        color = if (canSend) MaterialTheme.colorScheme.primary else extended.elevatedSurface,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("orb_keyboard_send")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.action_send),
                                tint = if (canSend) MaterialTheme.colorScheme.onPrimary else extended.dimText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Floating Bottom Voice / Provider / Keyboard Dock
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(modifier = Modifier.weight(1f)) {
                ProviderPillDropdown(
                    providers = uiState.providers,
                    selectedProvider = uiState.selectedProvider,
                    isLoading = uiState.isLoadingProviders,
                    onSelectProvider = onSelectProvider
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Central Mic / Stop Trigger
            val isActiveVoice = uiState.isListening || uiState.isSpeaking || uiState.isStreaming
            val micContainerColor = when {
                uiState.isListening -> extended.orbCyan
                uiState.isSpeaking || uiState.isStreaming -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }

            Surface(
                onClick = {
                    if (uiState.isSpeaking || uiState.isStreaming) {
                        onOrbLongPress()
                    } else {
                        onOrbTap()
                    }
                },
                shape = CircleShape,
                color = micContainerColor,
                modifier = Modifier
                    .size(56.dp)
                    .testTag("orb_mic_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isActiveVoice) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = stringResource(
                            if (uiState.isListening) R.string.action_stop_listening
                            else R.string.action_start_listening
                        ),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Right-side Keyboard Toggle matching left spacing
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd
            ) {
                Surface(
                    onClick = { showKeyboardBar = !showKeyboardBar },
                    shape = CircleShape,
                    color = if (showKeyboardBar) MaterialTheme.colorScheme.primaryContainer else extended.elevatedSurface,
                    border = BorderStroke(
                        1.dp,
                        if (showKeyboardBar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("orb_keyboard_toggle")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (showKeyboardBar) Icons.Outlined.KeyboardHide else Icons.Outlined.Keyboard,
                            contentDescription = stringResource(R.string.action_toggle_keyboard),
                            tint = if (showKeyboardBar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrbCaptionRegion(
    uiState: OmniGptUiState,
    modifier: Modifier = Modifier
) {
    val extended = OmniGptThemeTokens.extended
    val latestReply = uiState.latestAssistantMessage
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AnimatedContent(
            targetState = when {
                uiState.partialTranscript.isNotBlank() -> "live_transcript"
                latestReply != null && (latestReply.content.isNotBlank() || latestReply.errorMessage != null) -> "assistant_reply"
                else -> "idle_hint"
            },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "orb_caption_transition"
        ) { captionMode ->
            when (captionMode) {
                "live_transcript" -> {
                    Text(
                        text = "“${uiState.partialTranscript}”",
                        style = MaterialTheme.typography.titleMedium,
                        color = extended.orbCyan,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .testTag("orb_live_transcript")
                    )
                }

                "assistant_reply" -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val replyText = latestReply?.content?.takeIf { it.isNotBlank() }
                            ?: latestReply?.errorMessage.orEmpty()
                        Text(
                            text = replyText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (latestReply?.errorMessage != null && latestReply.content.isBlank()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                                .testTag("orb_assistant_caption")
                        )

                        val badgeText = listOfNotNull(
                            latestReply?.provider?.trim()?.takeIf { it.isNotBlank() },
                            latestReply?.model?.trim()?.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")

                        if (badgeText.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = extended.recessedSurface,
                                border = BorderStroke(1.dp, extended.hairlineBorder),
                                modifier = Modifier.testTag("orb_provider_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(extended.statusLive)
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
                        }
                    }
                }

                else -> {
                    Text(
                        text = stringResource(R.string.orb_idle_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }
        }
    }
}
