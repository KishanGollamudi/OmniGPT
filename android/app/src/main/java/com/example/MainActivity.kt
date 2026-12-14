package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AuthPhase
import com.example.ui.OmniGptViewModel
import com.example.ui.components.PolarisMark
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.theme.OmniGptTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            OmniGptTheme {
                OmniGptApp()
            }
        }
    }
}

@Composable
fun OmniGptApp(
    viewModel: OmniGptViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    AnimatedContent(
        targetState = uiState.authPhase,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "auth_phase_transition"
    ) { phase ->
        when (phase) {
            AuthPhase.CheckingSession -> {
                SessionCheckSplash()
            }

            AuthPhase.Unauthenticated -> {
                LoginScreen(
                    uiState = uiState,
                    onUsernameChange = viewModel::onUsernameChanged,
                    onPasswordChange = viewModel::onPasswordChanged,
                    onServerUrlChange = viewModel::onServerUrlChanged,
                    onResetServerUrl = viewModel::resetServerUrlToDefault,
                    onSignInClick = viewModel::submitLogin
                )
            }

            is AuthPhase.Authenticated -> {
                ChatScreen(
                    session = phase.session,
                    uiState = uiState,
                    onSelectWorkspaceMode = viewModel::selectWorkspaceMode,
                    onToggleVoiceOutput = viewModel::toggleVoiceOutput,
                    onToggleListening = viewModel::toggleVoiceListening,
                    onInterruptSpeech = viewModel::interruptSpeech,
                    onComposerTextChange = viewModel::onComposerTextChanged,
                    onSelectProvider = viewModel::selectProvider,
                    onImageSelected = viewModel::onImageSelected,
                    onRemoveAttachment = viewModel::removeAttachment,
                    onSendClick = viewModel::sendMessage,
                    onStopClick = viewModel::stopStreaming,
                    onQuickPromptClick = viewModel::sendQuickPrompt,
                    onNewChatClick = viewModel::startNewChat,
                    onRefreshProviders = viewModel::refreshProviders,
                    onLogoutClick = viewModel::logout,
                    onShowMessage = viewModel::showMessage,
                    onDismissSnackbar = viewModel::dismissSnackbar
                )
            }
        }
    }
}

@Composable
private fun SessionCheckSplash() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        PolarisMark(size = 56.dp, showGlow = true)
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(20.dp))
        CircularProgressIndicator(
            modifier = Modifier.size(26.dp),
            strokeWidth = 2.4.dp,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.verifying_session),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
