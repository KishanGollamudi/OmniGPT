package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.ImageEncoder
import com.example.data.model.AuthSession
import com.example.ui.OmniGptUiState
import com.example.ui.WorkspaceMode
import com.example.ui.components.ArthurOrbModeContent
import com.example.ui.components.ChatComposerBar
import com.example.ui.components.ChatMessageItem
import com.example.ui.components.PolarisMark
import com.example.ui.theme.OmniGptThemeTokens
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    session: AuthSession,
    uiState: OmniGptUiState,
    onSelectWorkspaceMode: (WorkspaceMode) -> Unit,
    onToggleVoiceOutput: () -> Unit,
    onToggleListening: () -> Unit,
    onInterruptSpeech: () -> Unit,
    onComposerTextChange: (String) -> Unit,
    onSelectProvider: (String) -> Unit,
    onImageSelected: (Uri) -> Unit,
    onRemoveAttachment: () -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit,
    onQuickPromptClick: (String) -> Unit,
    onNewChatClick: () -> Unit,
    onRefreshProviders: () -> Unit,
    onLogoutClick: () -> Unit,
    onShowMessage: (String) -> Unit,
    onDismissSnackbar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val cameraDeniedMessage = stringResource(R.string.error_camera_permission_denied)
    val micDeniedMessage = stringResource(R.string.error_mic_permission_denied)
    val shareChooserTitle = stringResource(R.string.share_chooser_title)

    // Zero-permission Android Photo Picker (Google Play compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onImageSelected(uri)
        }
    }

    // Camera capture into FileProvider cache URI
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { captured ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (captured && uri != null) {
            onImageSelected(uri)
        }
    }

    val launchCameraCapture = {
        val uri = ImageEncoder.createCameraImageUri(context)
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            onShowMessage(cameraDeniedMessage)
        }
    }

    // Runtime RECORD_AUDIO permission request for Arthur Orb SpeechRecognizer
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleListening()
        } else {
            onShowMessage(micDeniedMessage)
        }
    }

    val requestOrToggleListening = {
        if (uiState.isListening) {
            onToggleListening()
        } else {
            val hasMicPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMicPermission) {
                onToggleListening()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // Show transient snackbars
    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onDismissSnackbar()
        }
    }

    // Smooth auto-scroll in Chat Mode when new messages arrive or live tokens stream
    val lastContentLength = uiState.messages.lastOrNull()?.content?.length ?: 0
    LaunchedEffect(uiState.workspaceMode, uiState.messages.size, lastContentLength) {
        if (uiState.workspaceMode == WorkspaceMode.CHAT && uiState.messages.isNotEmpty()) {
            val lastIndex = uiState.messages.lastIndex
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: lastIndex
            if (lastIndex - lastVisible <= 2 || !listState.isScrollInProgress) {
                listState.scrollToItem(lastIndex)
            }
        }
    }

    val serverHost = remember(session.serverUrl) {
        session.serverUrl.toHttpUrlOrNull()?.host ?: session.serverUrl
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.statusBars,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    actionColor = MaterialTheme.colorScheme.primary
                )
            }
        },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    navigationIcon = {
                        Box(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            PolarisMark(size = 26.dp, showGlow = false)
                        }
                    },
                    title = {
                        // Prominent segmented toggle: Orb | Chat
                        WorkspaceModeToggle(
                            selectedMode = uiState.workspaceMode,
                            onSelectMode = onSelectWorkspaceMode
                        )
                    },
                    actions = {
                        // Mute / Unmute British English TTS reply toggle
                        IconButton(
                            onClick = onToggleVoiceOutput,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("voice_mute_toggle")
                        ) {
                            Icon(
                                imageVector = if (uiState.isVoiceOutputEnabled) {
                                    Icons.AutoMirrored.Outlined.VolumeUp
                                } else {
                                    Icons.AutoMirrored.Outlined.VolumeOff
                                },
                                contentDescription = stringResource(
                                    if (uiState.isVoiceOutputEnabled) R.string.action_toggle_voice_on
                                    else R.string.action_toggle_voice_off
                                ),
                                tint = if (uiState.isVoiceOutputEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        // New Chat button in top bar
                        IconButton(
                            onClick = onNewChatClick,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("new_chat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AddComment,
                                contentDescription = stringResource(R.string.action_new_chat),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Overflow Menu (Server/Account Info, Refresh Providers, Sign In / Logout)
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("top_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.action_menu),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = session.userLabel.ifBlank {
                                                    stringResource(R.string.app_name)
                                                },
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                            Text(
                                                text = serverHost,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    },
                                    onClick = {},
                                    enabled = false
                                )
                                HorizontalDivider(color = OmniGptThemeTokens.extended.hairlineBorder)

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.action_refresh_models),
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onRefreshProviders()
                                    },
                                    modifier = Modifier.testTag("refresh_providers_menu_item")
                                )

                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.action_logout),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onLogoutClick()
                                    },
                                    modifier = Modifier.testTag("logout_menu_item")
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = OmniGptThemeTokens.extended.hairlineBorder)
            }
        },
        bottomBar = {
            if (uiState.workspaceMode == WorkspaceMode.CHAT) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HorizontalDivider(color = OmniGptThemeTokens.extended.hairlineBorder)
                    ChatComposerBar(
                        text = uiState.composerText,
                        onTextChange = onComposerTextChange,
                        providers = uiState.providers,
                        selectedProvider = uiState.selectedProvider,
                        isLoadingProviders = uiState.isLoadingProviders,
                        onSelectProvider = onSelectProvider,
                        attachment = uiState.pendingAttachment,
                        isEncodingImage = uiState.isEncodingImage,
                        onAttachClick = { showAttachSheet = true },
                        onRemoveAttachment = onRemoveAttachment,
                        isStreaming = uiState.isStreaming,
                        onSendClick = onSendClick,
                        onStopClick = onStopClick
                    )
                }
            }
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = uiState.workspaceMode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "workspace_mode_transition",
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { mode ->
            when (mode) {
                WorkspaceMode.ORB -> {
                    ArthurOrbModeContent(
                        uiState = uiState,
                        onOrbTap = requestOrToggleListening,
                        onOrbLongPress = onInterruptSpeech,
                        onSelectProvider = onSelectProvider,
                        onComposerTextChange = onComposerTextChange,
                        onSendText = onSendClick
                    )
                }

                WorkspaceMode.CHAT -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        if (uiState.messages.isEmpty()) {
                            EmptyChatHero(
                                onPromptClick = onQuickPromptClick,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 600.dp)
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 720.dp)
                                    .testTag("chat_message_list")
                            ) {
                                items(
                                    items = uiState.messages,
                                    key = { it.id }
                                ) { message ->
                                    ChatMessageItem(
                                        message = message,
                                        onCopy = { text ->
                                            copyTextToClipboard(context, text)
                                        },
                                        onShare = { text ->
                                            shareResponseText(context, text, shareChooserTitle)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.attach_sheet_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AttachmentSourceTile(
                        title = stringResource(R.string.action_choose_gallery),
                        icon = Icons.Outlined.PhotoLibrary,
                        onClick = {
                            showAttachSheet = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("attach_gallery_option")
                    )

                    AttachmentSourceTile(
                        title = stringResource(R.string.action_take_photo),
                        icon = Icons.Outlined.CameraAlt,
                        onClick = {
                            showAttachSheet = false
                            val hasCameraPermission = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCameraPermission) {
                                launchCameraCapture()
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("attach_camera_option")
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceModeToggle(
    selectedMode: WorkspaceMode,
    onSelectMode: (WorkspaceMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModeSegmentPill(
                label = stringResource(R.string.mode_orb),
                selected = selectedMode == WorkspaceMode.ORB,
                onClick = { onSelectMode(WorkspaceMode.ORB) },
                modifier = Modifier.testTag("mode_toggle_orb")
            )
            ModeSegmentPill(
                label = stringResource(R.string.mode_chat),
                selected = selectedMode == WorkspaceMode.CHAT,
                onClick = { onSelectMode(WorkspaceMode.CHAT) },
                modifier = Modifier.testTag("mode_toggle_chat")
            )
        }
    }
}

@Composable
private fun ModeSegmentPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        } else {
            null
        },
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun EmptyChatHero(
    onPromptClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val starterPrompts = listOf(
        stringResource(R.string.prompt_chip_summarize),
        stringResource(R.string.prompt_chip_code),
        stringResource(R.string.prompt_chip_compare)
    )

    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        PolarisMark(size = 52.dp, showGlow = true)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.empty_chat_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.empty_chat_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(28.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            starterPrompts.forEachIndexed { index, prompt ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onPromptClick(prompt) }
                        .testTag("starter_prompt_$index")
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentSourceTile(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = OmniGptThemeTokens.extended
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = extended.recessedSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .height(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

private fun copyTextToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("Arthur AI response", text))
}

private fun shareResponseText(context: Context, text: String, chooserTitle: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(sendIntent, chooserTitle))
}
