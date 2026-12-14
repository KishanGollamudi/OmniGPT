package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ImageEncoder
import com.example.data.OmniGptApiClient
import com.example.data.SessionStore
import com.example.data.model.ApiResult
import com.example.data.model.AuthSession
import com.example.data.model.ChatMessage
import com.example.data.model.DEFAULT_SERVER_URL
import com.example.data.model.ImageAttachment
import com.example.data.model.MessageRole
import com.example.data.model.ProviderOption
import com.example.data.model.StreamEvent
import com.example.ui.components.ArthurOrbState
import com.example.voice.ArthurVoiceController
import com.example.voice.SentenceStreamBuffer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WorkspaceMode {
    ORB,
    CHAT
}

sealed interface AuthPhase {
    data object CheckingSession : AuthPhase
    data object Unauthenticated : AuthPhase
    data class Authenticated(val session: AuthSession) : AuthPhase
}

data class OmniGptUiState(
    val authPhase: AuthPhase = AuthPhase.CheckingSession,
    val workspaceMode: WorkspaceMode = WorkspaceMode.ORB,
    // Admin login form state
    val username: String = "",
    val password: String = "",
    val serverUrl: String = DEFAULT_SERVER_URL,
    val isAuthenticating: Boolean = false,
    val loginError: String? = null,
    // Shared chat & provider state
    val providers: List<ProviderOption> = listOf(ProviderOption.AutoFailover),
    val selectedProviderId: String = ProviderOption.AutoFailover.id,
    val isLoadingProviders: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    val composerText: String = "",
    val pendingAttachment: ImageAttachment? = null,
    val isEncodingImage: Boolean = false,
    val isStreaming: Boolean = false,
    // Voice & Arthur Orb state
    val isVoiceOutputEnabled: Boolean = true,
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val micAmplitude: Float = 0f,
    val partialTranscript: String = "",
    val snackbarMessage: String? = null
) {
    val selectedProvider: ProviderOption
        get() = providers.firstOrNull { it.id == selectedProviderId }
            ?: ProviderOption.AutoFailover

    val orbState: ArthurOrbState
        get() = when {
            isListening -> ArthurOrbState.LISTENING
            isSpeaking -> ArthurOrbState.SPEAKING
            isStreaming -> ArthurOrbState.THINKING
            else -> ArthurOrbState.IDLE
        }

    val latestAssistantMessage: ChatMessage?
        get() = messages.lastOrNull { it.role == MessageRole.ASSISTANT }
}

class OmniGptViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionStore = SessionStore(application.applicationContext)
    private val apiClient = OmniGptApiClient()
    private val sentenceBuffer = SentenceStreamBuffer()

    private val _uiState = MutableStateFlow(OmniGptUiState())
    val uiState: StateFlow<OmniGptUiState> = _uiState.asStateFlow()

    private var activeStreamJob: Job? = null

    private val voiceController = ArthurVoiceController(
        context = application.applicationContext,
        onFinalTranscript = { transcript ->
            val clean = transcript.trim()
            if (clean.isNotEmpty()) {
                sendPromptText(clean)
            }
        },
        onVoiceError = { message ->
            _uiState.update { it.copy(snackbarMessage = message) }
        }
    )

    init {
        observeVoiceState()
        bootstrapSession()
    }

    private fun observeVoiceState() {
        viewModelScope.launch {
            voiceController.isListening.collect { listening ->
                _uiState.update { it.copy(isListening = listening) }
            }
        }
        viewModelScope.launch {
            voiceController.isSpeaking.collect { speaking ->
                _uiState.update { it.copy(isSpeaking = speaking) }
            }
        }
        viewModelScope.launch {
            voiceController.micAmplitude.collect { amp ->
                _uiState.update { it.copy(micAmplitude = amp) }
            }
        }
        viewModelScope.launch {
            voiceController.partialTranscript.collect { partial ->
                _uiState.update { it.copy(partialTranscript = partial) }
            }
        }
    }

    private fun bootstrapSession() {
        viewModelScope.launch {
            val rawSavedUrl = sessionStore.getSavedServerUrl()
            val savedServerUrl = apiClient.normalizeAndValidateServerUrl(rawSavedUrl)
                ?: DEFAULT_SERVER_URL
            if (savedServerUrl != rawSavedUrl) {
                sessionStore.saveServerUrl(savedServerUrl)
            }
            val savedProvider = sessionStore.selectedProviderFlow.first()
            _uiState.update {
                it.copy(
                    serverUrl = savedServerUrl,
                    selectedProviderId = savedProvider
                )
            }

            val savedSession = sessionStore.getSavedSession()?.let { existing ->
                val cleanUrl = apiClient.normalizeAndValidateServerUrl(existing.serverUrl)
                    ?: DEFAULT_SERVER_URL
                existing.copy(serverUrl = cleanUrl)
            }
            if (savedSession == null) {
                _uiState.update { it.copy(authPhase = AuthPhase.Unauthenticated) }
                return@launch
            }

            // Stay signed in automatically across app restarts
            _uiState.update {
                it.copy(
                    authPhase = AuthPhase.Authenticated(savedSession),
                    loginError = null
                )
            }

            // Validate saved session via GET /api/auth/me and load providers via GET /api/models
            when (val check = apiClient.validateSession(savedSession.serverUrl, savedSession.token)) {
                is ApiResult.Success -> {
                    val (label, role) = check.data
                    val verifiedSession = savedSession.copy(
                        userLabel = label.ifBlank { savedSession.userLabel },
                        role = role.ifBlank { savedSession.role }
                    )
                    sessionStore.updateUserInfo(verifiedSession.userLabel, verifiedSession.role)
                    _uiState.update { current ->
                        if (current.authPhase is AuthPhase.Authenticated) {
                            current.copy(authPhase = AuthPhase.Authenticated(verifiedSession))
                        } else {
                            current
                        }
                    }
                    loadProviders(verifiedSession)
                }

                is ApiResult.Unauthorized -> {
                    handleSessionExpired()
                }

                is ApiResult.Failure -> {
                    loadProviders(savedSession)
                }
            }
        }
    }

    // --- Workspace Mode & Voice Controls ---

    fun selectWorkspaceMode(mode: WorkspaceMode) {
        _uiState.update { it.copy(workspaceMode = mode) }
    }

    fun toggleVoiceOutput() {
        val nextEnabled = !_uiState.value.isVoiceOutputEnabled
        if (!nextEnabled) {
            voiceController.stopSpeaking()
        }
        _uiState.update { it.copy(isVoiceOutputEnabled = nextEnabled) }
    }

    fun toggleVoiceListening() {
        val state = _uiState.value
        if (state.isListening) {
            voiceController.stopListening()
        } else {
            voiceController.stopSpeaking()
            voiceController.startListening()
        }
    }

    fun interruptSpeech() {
        voiceController.stopSpeaking()
        if (_uiState.value.isListening) {
            voiceController.cancelListening()
        }
        if (_uiState.value.isStreaming) {
            stopStreaming()
        }
    }

    // --- Admin Authentication Actions ---

    fun onUsernameChanged(value: String) {
        _uiState.update { it.copy(username = value, loginError = null) }
    }

    fun onPasswordChanged(value: String) {
        _uiState.update { it.copy(password = value, loginError = null) }
    }

    fun onServerUrlChanged(value: String) {
        _uiState.update { it.copy(serverUrl = value, loginError = null) }
    }

    fun resetServerUrlToDefault() {
        _uiState.update { it.copy(serverUrl = DEFAULT_SERVER_URL, loginError = null) }
    }

    fun submitLogin() {
        val state = _uiState.value
        if (state.isAuthenticating) return

        val normalizedUrl = apiClient.normalizeAndValidateServerUrl(state.serverUrl)
        if (normalizedUrl == null) {
            _uiState.update {
                it.copy(loginError = "Enter a valid HTTPS server URL (e.g. $DEFAULT_SERVER_URL).")
            }
            return
        }

        val enteredUsername = state.username.trim()
        val enteredPassword = state.password
        if (enteredUsername.isEmpty() || enteredPassword.isEmpty()) {
            _uiState.update {
                it.copy(loginError = "Please enter both Admin Username and Password.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isAuthenticating = true, loginError = null) }
            sessionStore.saveServerUrl(normalizedUrl)

            when (val result = apiClient.loginWithAdmin(normalizedUrl, enteredUsername, enteredPassword)) {
                is ApiResult.Success -> {
                    val session = result.data
                    sessionStore.saveSession(session)
                    // Clear entered password from UI memory immediately after sign-in
                    _uiState.update {
                        it.copy(
                            authPhase = AuthPhase.Authenticated(session),
                            isAuthenticating = false,
                            loginError = null,
                            password = "",
                            serverUrl = normalizedUrl
                        )
                    }
                    loadProviders(session)
                }

                is ApiResult.Unauthorized -> {
                    _uiState.update {
                        it.copy(isAuthenticating = false, loginError = result.message)
                    }
                }

                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(isAuthenticating = false, loginError = result.message)
                    }
                }
            }
        }
    }

    fun logout() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        voiceController.stopSpeaking()
        voiceController.cancelListening()
        sentenceBuffer.reset()

        viewModelScope.launch {
            sessionStore.clearToken()
            _uiState.update {
                it.copy(
                    authPhase = AuthPhase.Unauthenticated,
                    messages = emptyList(),
                    providers = listOf(ProviderOption.AutoFailover),
                    selectedProviderId = ProviderOption.AutoFailover.id,
                    composerText = "",
                    pendingAttachment = null,
                    isStreaming = false,
                    password = "",
                    loginError = null,
                    snackbarMessage = null
                )
            }
        }
    }

    // --- Providers ---

    fun refreshProviders() {
        val session = (_uiState.value.authPhase as? AuthPhase.Authenticated)?.session ?: return
        loadProviders(session)
    }

    private fun loadProviders(session: AuthSession) {
        if (session.token.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingProviders = true) }
            when (val result = apiClient.fetchProviders(session.serverUrl, session.token)) {
                is ApiResult.Success -> {
                    val fetched = result.data.ifEmpty { listOf(ProviderOption.AutoFailover) }
                    _uiState.update { current ->
                        val stillValid = fetched.any { it.id == current.selectedProviderId }
                        current.copy(
                            providers = fetched,
                            selectedProviderId = if (stillValid) current.selectedProviderId else ProviderOption.AutoFailover.id,
                            isLoadingProviders = false
                        )
                    }
                }

                is ApiResult.Unauthorized -> {
                    handleSessionExpired()
                }

                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingProviders = false,
                            snackbarMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun selectProvider(providerId: String) {
        _uiState.update { it.copy(selectedProviderId = providerId) }
        viewModelScope.launch {
            sessionStore.saveSelectedProvider(providerId)
        }
    }

    // --- Chat & Attachments ---

    fun onComposerTextChanged(text: String) {
        _uiState.update { it.copy(composerText = text) }
    }

    fun onImageSelected(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isEncodingImage = true) }
            val result = ImageEncoder.encodeUriToAttachment(getApplication(), uri)
            result.fold(
                onSuccess = { attachment ->
                    _uiState.update {
                        it.copy(pendingAttachment = attachment, isEncodingImage = false)
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isEncodingImage = false,
                            snackbarMessage = err.localizedMessage ?: "Could not attach image."
                        )
                    }
                }
            )
        }
    }

    fun removeAttachment() {
        _uiState.update { it.copy(pendingAttachment = null) }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun dismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun startNewChat() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        voiceController.stopSpeaking()
        voiceController.cancelListening()
        sentenceBuffer.reset()
        _uiState.update {
            it.copy(
                messages = emptyList(),
                composerText = "",
                pendingAttachment = null,
                isStreaming = false
            )
        }
    }

    fun stopStreaming() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        sentenceBuffer.reset()
        _uiState.update { current ->
            current.copy(
                isStreaming = false,
                messages = current.messages.map { msg ->
                    if (msg.isStreaming) msg.copy(isStreaming = false) else msg
                }
            )
        }
    }

    fun sendQuickPrompt(prompt: String) {
        sendPromptText(prompt)
    }

    fun sendMessage() {
        sendPromptText(_uiState.value.composerText.trim())
    }

    private fun sendPromptText(rawPrompt: String) {
        val state = _uiState.value
        val session = (state.authPhase as? AuthPhase.Authenticated)?.session ?: return
        if (state.isStreaming || state.isEncodingImage) return

        val promptText = rawPrompt.trim()
        val attachment = state.pendingAttachment
        if (promptText.isEmpty() && attachment == null) return

        voiceController.stopSpeaking()
        sentenceBuffer.reset()

        val effectivePrompt = promptText.ifEmpty { "Describe this image in detail." }
        val userMessage = ChatMessage(
            role = MessageRole.USER,
            content = effectivePrompt,
            imageUri = attachment?.uri
        )
        val assistantMessage = ChatMessage(
            role = MessageRole.ASSISTANT,
            content = "",
            provider = state.selectedProvider.takeUnless { it.isAuto }?.displayName,
            isStreaming = true
        )

        val historyToSend = state.messages
            .filter { it.errorMessage == null && it.content.isNotBlank() } + userMessage

        _uiState.update {
            it.copy(
                messages = it.messages + userMessage + assistantMessage,
                composerText = "",
                pendingAttachment = null,
                isStreaming = true
            )
        }

        val assistantId = assistantMessage.id
        activeStreamJob?.cancel()
        activeStreamJob = viewModelScope.launch {
            apiClient.streamChat(
                serverUrl = session.serverUrl,
                token = session.token,
                history = historyToSend,
                providerId = state.selectedProviderId,
                imageDataUrl = attachment?.dataUrl
            ).collect { event ->
                when (event) {
                    is StreamEvent.Metadata -> {
                        updateAssistantMessage(assistantId) { msg ->
                            msg.copy(
                                provider = event.provider ?: msg.provider,
                                model = event.model ?: msg.model
                            )
                        }
                    }

                    is StreamEvent.Delta -> {
                        updateAssistantMessage(assistantId) { msg ->
                            msg.copy(content = msg.content + event.text)
                        }
                        if (_uiState.value.isVoiceOutputEnabled) {
                            val readySentences = sentenceBuffer.append(event.text)
                            readySentences.forEach { sentence ->
                                voiceController.speakSentence(sentence)
                            }
                        }
                    }

                    is StreamEvent.Error -> {
                        sentenceBuffer.reset()
                        if (event.message == "UNAUTHORIZED") {
                            handleSessionExpired()
                        } else {
                            updateAssistantMessage(assistantId) { msg ->
                                msg.copy(
                                    isStreaming = false,
                                    errorMessage = event.message
                                )
                            }
                            _uiState.update { it.copy(isStreaming = false) }
                        }
                    }

                    StreamEvent.Done -> {
                        if (_uiState.value.isVoiceOutputEnabled) {
                            sentenceBuffer.flush().forEach { tail ->
                                voiceController.speakSentence(tail)
                            }
                        } else {
                            sentenceBuffer.reset()
                        }
                        updateAssistantMessage(assistantId) { msg ->
                            msg.copy(isStreaming = false)
                        }
                        _uiState.update { it.copy(isStreaming = false) }
                    }
                }
            }

            if (_uiState.value.isVoiceOutputEnabled) {
                sentenceBuffer.flush().forEach { tail ->
                    voiceController.speakSentence(tail)
                }
            } else {
                sentenceBuffer.reset()
            }

            updateAssistantMessage(assistantId) { msg ->
                if (msg.isStreaming) msg.copy(isStreaming = false) else msg
            }
            _uiState.update { it.copy(isStreaming = false) }
        }
    }

    private fun updateAssistantMessage(
        messageId: String,
        transform: (ChatMessage) -> ChatMessage
    ) {
        _uiState.update { current ->
            current.copy(
                messages = current.messages.map { msg ->
                    if (msg.id == messageId) transform(msg) else msg
                }
            )
        }
    }

    private suspend fun handleSessionExpired() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        voiceController.stopSpeaking()
        voiceController.cancelListening()
        sentenceBuffer.reset()
        sessionStore.clearToken()
        _uiState.update {
            it.copy(
                authPhase = AuthPhase.Unauthenticated,
                isStreaming = false,
                isLoadingProviders = false,
                loginError = "Session expired. Please sign in again."
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeStreamJob?.cancel()
        voiceController.release()
    }
}
