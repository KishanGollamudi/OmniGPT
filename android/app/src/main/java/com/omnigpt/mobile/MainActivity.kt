package com.omnigpt.mobile

import android.animation.ValueAnimator
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

private data class ChatMessage(val role: String, var content: Any)

private data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "New Chat",
    val messages: MutableList<ChatMessage> = mutableListOf(),
    var summary: String = ""
)

class MainActivity : Activity() {
    private val preferences by lazy { getSharedPreferences("omnigpt", Context.MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessions = mutableListOf<ChatSession>()
    private var activeSessionIndex = 0
    private var serverUrl = ""
    private var bearerToken = ""
    private var role = ""
    private var busy = false
    private var pendingMarkdownExport: String? = null
    private var statusView: TextView? = null
    private var responseOrbView: OmniOrbView? = null
    private var promptInput: EditText? = null
    private var sendButton: Button? = null
    private var micButton: Button? = null
    private var attachmentStatusView: TextView? = null
    private var voiceStatusView: TextView? = null
    private var attachedImageDataUrl: String? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var listeningForSpeech = false
    private var voiceStatusMessage = ""
    private var sessionSpinner: Spinner? = null
    private var newSessionButton: Button? = null
    private var conversationContent: LinearLayout? = null
    private var conversationScroll: ScrollView? = null
    private var renderedSessionId: String? = null
    private val renderedMessageBodies = mutableListOf<TextView>()
    private val renderedMessageStatuses = mutableListOf<TextView?>()
    private val renderedMessageStatusDetails = mutableListOf<TextView?>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(20, 20, 19)
        window.navigationBarColor = Color.rgb(20, 20, 19)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        serverUrl = DEFAULT_SERVER
        applyTheme(preferences.getString(KEY_THEME, "Midnight").orEmpty())
        bearerToken = preferences.getString(KEY_TOKEN, "").orEmpty()
        role = preferences.getString(KEY_ROLE, "").orEmpty()
        loadSessions()

        if (bearerToken.isBlank()) {
            showLogin()
        } else {
            verifySavedSession()
        }
    }

    private fun showLogin(message: String? = null) {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(COLOR_BACKGROUND)
        }
        applySystemInsets(scroll, includeIme = true)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(28), dp(22), dp(28))
        }
        page.addView(text("✦ OMNIGPT WORKSPACE", 10, COLOR_MUTED).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            setPadding(0, 0, 0, dp(14))
        }, matchWidth())
        page.addView(text("Welcome back,", 30, COLOR_TEXT).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }, matchWidth())
        page.addView(text("Kishan Gollamudi", 34, COLOR_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create("serif", Typeface.NORMAL)
            setPadding(0, 0, 0, dp(8))
        }, matchWidth())
        page.addView(text("Sign in below to enter your personal AI command center.", 14, COLOR_MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), dp(14))
        }, matchWidth())
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(22))
            background = rounded(COLOR_GLASS, COLOR_GLASS_BORDER, 22)
        }
        card.addView(createBrand(44, 22))
        card.addView(text("Sign in to your AI assistant.", 14, COLOR_MUTED).apply {
            setPadding(0, dp(8), 0, dp(14))
        })

        card.addView(text("Username (optional for access key)", 12, COLOR_MUTED).apply {
            setPadding(0, dp(10), 0, 0)
        })
        val usernameInput = editField("Username", false)
        card.addView(usernameInput, matchWidth())

        card.addView(text("Password or user access key", 12, COLOR_MUTED).apply {
            setPadding(0, dp(10), 0, 0)
        })
        val passwordInput = editField("Password or access key", true)
        card.addView(passwordInput, matchWidth())

        val status = text(message.orEmpty(), 13, COLOR_ERROR).apply {
            setPadding(0, dp(8), 0, dp(4))
        }
        card.addView(status, matchWidth())
        val signIn = actionButton("Sign in")
        card.addView(signIn, matchWidth())
        page.addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        scroll.addView(page)
        setContentView(scroll)

        signIn.setOnClickListener {
            val username = usernameInput.text.toString().trim()
            val password = passwordInput.text.toString()
            if (password.isBlank()) {
                status.text = "Enter your password or user access key."
                return@setOnClickListener
            }
            signIn.isEnabled = false
            status.setTextColor(COLOR_MUTED)
            status.text = "Signing in…"
            worker.execute {
                try {
                    val response = requestJson(
                        path = "/api/auth/login",
                        method = "POST",
                        body = JSONObject()
                            .put("username", username)
                            .put("password", password)
                            .put("access_key", password)
                    )
                    val token = response.getString("access_token")
                    val accountRole = response.optString("role", "user")
                    mainHandler.post {
                        bearerToken = token
                        role = accountRole
                        preferences.edit()
                            .putString(KEY_TOKEN, token)
                            .putString(KEY_ROLE, accountRole)
                            .apply()
                        syncSessionsFromBackend(showAfterSync = true)
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        signIn.isEnabled = true
                        status.setTextColor(COLOR_ERROR)
                        status.text = error.message ?: "Sign in failed."
                    }
                }
            }
        }
    }

    private fun verifySavedSession() {
        worker.execute {
            try {
                val response = requestJson("/api/auth/me", "GET", token = bearerToken)
                role = response.optString("role", role)
                preferences.edit().putString(KEY_ROLE, role).apply()
                syncSessionsFromBackend(showAfterSync = true)
            } catch (error: Exception) {
                mainHandler.post {
                    if (error is UnauthorizedException) {
                        clearAuthentication()
                        showLogin("Your sign-in expired. Please sign in again.")
                    } else {
                        showLogin("Could not verify sign-in: ${error.message ?: "connection failed"}")
                    }
                }
            }
        }
    }

    private fun showWorkspace() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(COLOR_BACKGROUND)
        }
        applySystemInsets(root)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(View(this), LinearLayout.LayoutParams(dp(78), dp(44)))
        header.addView(text("ASK OMNI", 17, COLOR_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        header.addView(actionButton("≡").apply {
            minHeight = dp(34)
            minimumHeight = dp(34)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener {
                val menu = PopupMenu(this@MainActivity, this)
                menu.menu.add(0, 100, 0, "Themes")
                menu.menu.add(0, 101, 1, "Sign out")
                menu.setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        100 -> showThemeDialog()
                        101 -> {
                            clearAuthentication()
                            showLogin()
                        }
                    }
                    true
                }
                menu.show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
            marginStart = dp(4)
        })
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(48)
        ))

        val historyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
            background = rounded(COLOR_GLASS, COLOR_GLASS_BORDER, 24)
        }
        val spinner = Spinner(this).apply {
            background = null
            setPadding(dp(10), 0, dp(10), 0)
        }
        sessionSpinner = spinner
        historyRow.addView(spinner, LinearLayout.LayoutParams(0, dp(44), 1f))
        val newSession = actionButton("+ New").apply {
            setOnClickListener { createSession() }
        }
        newSessionButton = newSession
        historyRow.addView(newSession, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)).apply {
            marginStart = dp(8)
        })
        root.addView(historyRow, matchWidth())

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
        }
        val chatContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(14))
        }
        conversationContent = chatContent
        renderedSessionId = null
        renderedMessageBodies.clear()
        scroll.addView(chatContent, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        conversationScroll = scroll
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ).apply {
            bottomMargin = dp(8)
        })

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val responseOrb = OmniOrbView(this).apply {
            visibility = View.GONE
            contentDescription = "Omni is responding"
        }
        responseOrbView = responseOrb
        statusRow.addView(responseOrb, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
            marginEnd = dp(4)
        })
        val status = text(if (role.isBlank()) "Ready" else "Signed in · $role", 12, COLOR_MUTED).apply {
            setPadding(dp(2), dp(6), dp(2), dp(4))
        }
        statusView = status
        statusRow.addView(status, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f
        ))
        root.addView(statusRow, matchWidth())

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = rounded(COLOR_GLASS, COLOR_GLASS_BORDER, 22)
            elevation = dp(7).toFloat()
        }
        applyImeInsets(composer)
        val composerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val attach = actionButton("+").apply {
            minWidth = dp(40)
            setPadding(0, 0, 0, 0)
            contentDescription = "Attach an image"
            setOnClickListener { launchImagePicker() }
        }
        composerRow.addView(attach, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            marginEnd = dp(4)
        })
        val microphone = actionButton("🎙").apply {
            minWidth = dp(40)
            setPadding(0, 0, 0, 0)
            contentDescription = "Start voice input"
            setOnClickListener { toggleVoiceInput() }
        }
        micButton = microphone
        updateMicButton(listeningForSpeech)
        composerRow.addView(microphone, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            marginEnd = dp(6)
        })
        val input = EditText(this).apply {
            hint = "Ask anything—write, learn, plan, or solve…"
            setHintTextColor(COLOR_MUTED)
            setTextColor(COLOR_TEXT)
            textSize = 15f
            minLines = 1
            maxLines = 4
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = null
            setPadding(dp(6), dp(8), dp(4), dp(8))
        }
        promptInput = input
        composerRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val send = actionButton("Send", primary = true)
        sendButton = send
        composerRow.addView(send, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        composer.addView(composerRow, matchWidth())
        attachmentStatusView = text("", 10, COLOR_MUTED).apply {
            visibility = View.GONE
            setPadding(dp(8), dp(4), dp(8), 0)
        }
        composer.addView(attachmentStatusView, matchWidth())
        voiceStatusView = text("", 10, COLOR_MUTED).apply {
            visibility = View.GONE
            setPadding(dp(8), dp(4), dp(8), 0)
        }
        composer.addView(voiceStatusView, matchWidth())
        showVoiceStatus(voiceStatusMessage)
        root.addView(composer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(6)
        })

        setContentView(root)
        populateSessionPicker()
        renderMessages()
        send.setOnClickListener { sendPrompt() }
    }

    private fun populateSessionPicker() {
        val spinner = sessionSpinner ?: return
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            sessions.map { it.title }
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinner.adapter = adapter
        spinner.setSelection(activeSessionIndex.coerceIn(sessions.indices), false)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                if (position != activeSessionIndex && position in sessions.indices) {
                    activeSessionIndex = position
                    persistSessions()
                    renderMessages()
                }
            }
        }
    }

    private fun createSession() {
        sessions.add(0, ChatSession())
        activeSessionIndex = 0
        persistSessions()
        showWorkspace()
    }

    private fun sendPrompt() {
        if (busy) return
        val prompt = promptInput?.text?.toString()?.trim().orEmpty()
        val imageDataUrl = attachedImageDataUrl
        if (prompt.isEmpty() && imageDataUrl.isNullOrBlank()) return

        val session = sessions[activeSessionIndex]
        if (session.messages.isEmpty() && session.title == "New Chat") {
            session.title = prompt.lineSequence().first().take(60).ifBlank { "Image analysis" }
            populateSessionPicker()
        }
        val userContent: Any = if (imageDataUrl.isNullOrBlank()) {
            prompt
        } else {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", prompt))
                .put(JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", imageDataUrl)))
        }
        val requestMessages = (session.messages + ChatMessage("user", userContent)).map {
            ChatMessage(it.role, it.content)
        }
        session.messages.add(ChatMessage("user", userContent))
        val assistantMessage = ChatMessage("assistant", "")
        session.messages.add(assistantMessage)
        promptInput?.setText("")
        attachedImageDataUrl = null
        attachmentStatusView?.visibility = View.GONE
        busy = true
        responseOrbView?.setResponding(true)
        responseOrbView?.visibility = View.VISIBLE
        sendButton?.isEnabled = false
        sessionSpinner?.isEnabled = false
        newSessionButton?.isEnabled = false
        statusView?.text = "Streaming…"
        persistSessions()
        renderMessages()

        val body = JSONObject()
            .put("session_id", session.id)
            .put("summary", session.summary)
            .put("stream", true)
            .put("max_tokens", 450)
        val messagesJson = JSONArray()
        requestMessages.forEach { message ->
            messagesJson.put(JSONObject().put("role", message.role).put("content", message.content))
        }
        body.put("messages", messagesJson)

        worker.execute {
            val responseText = StringBuilder()
            var updatedSummary: String? = null
            var failure: String? = null
            var unauthorized = false
            try {
                streamChat(body) { event ->
                    if (event.has("error")) {
                        throw IOException(event.optString("error", "The server returned an error."))
                    }
                    if (event.has("token")) {
                        responseText.append(event.optString("token"))
                        val currentText = responseText.toString()
                        mainHandler.post {
                            assistantMessage.content = currentText
                            renderMessages()
                        }
                    }
                    if (event.has("done")) {
                        updatedSummary = event.optString("summary").takeIf { it.isNotBlank() }
                    }
                }
            } catch (error: Exception) {
                failure = error.message ?: "The request failed."
                unauthorized = error is UnauthorizedException
            }

            mainHandler.post {
                val finalResponse = responseText.toString()
                if (failure != null) {
                    assistantMessage.content = "$finalResponse\n\n**Error:** $failure"
                    statusView?.text = failure
                } else {
                    assistantMessage.content = finalResponse
                    statusView?.text = "Ready"
                }
                updatedSummary?.let { session.summary = it }
                busy = false
                responseOrbView?.setResponding(false)
                responseOrbView?.visibility = View.GONE
                sessionSpinner?.isEnabled = true
                newSessionButton?.isEnabled = true
                persistSessions()
                if (unauthorized) {
                    clearAuthentication()
                    showLogin("Your sign-in expired. Please sign in again.")
                    return@post
                }
                sendButton?.isEnabled = true
                renderMessages()
            }
        }
    }

    private fun streamChat(body: JSONObject, onEvent: (JSONObject) -> Unit) {
        val connection = openConnection(
            path = "/api/chat",
            method = "POST",
            body = body,
            token = bearerToken,
            accept = "text/event-stream"
        )
        try {
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val errorBody = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (statusCode == 401) throw UnauthorizedException("Your sign-in expired.")
                throw IOException(errorMessage(errorBody, "Chat failed (HTTP $statusCode)."))
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    val data = SseEventParser.dataFromLine(line) ?: return@forEach
                    onEvent(JSONObject(data))
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun requestJson(
        path: String,
        method: String,
        body: JSONObject? = null,
        token: String? = null
    ): JSONObject {
        val connection = openConnection(path, method, body, token)
        try {
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (statusCode !in 200..299) {
                if (statusCode == 401) throw UnauthorizedException(errorMessage(responseBody, "Sign in expired."))
                throw IOException(errorMessage(responseBody, "Request failed (HTTP $statusCode)."))
            }
            return JSONObject(responseBody)
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(
        path: String,
        method: String,
        body: JSONObject? = null,
        token: String? = null,
        accept: String = "application/json"
    ): HttpURLConnection {
        val connection = URL("${serverUrl.trimEnd('/')}$path").openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 20_000
        connection.readTimeout = 180_000
        connection.setRequestProperty("Accept", accept)
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        if (!token.isNullOrBlank()) {
            connection.setRequestProperty("Authorization", "Bearer $token")
        }
        if (body != null) {
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body.toString()) }
        }
        return connection
    }

    private fun errorMessage(body: String, fallback: String): String {
        if (body.isBlank()) return fallback
        return try {
            val detail = JSONObject(body).opt("detail")
            when (detail) {
                is JSONObject -> detail.optString("message", fallback)
                is String -> detail
                else -> fallback
            }
        } catch (_: JSONException) {
            body.take(300)
        }
    }

    private fun renderMessages() {
        val session = sessions.getOrNull(activeSessionIndex) ?: return
        val content = conversationContent ?: return
        val sessionChanged = renderedSessionId != session.id
        val needsRebuild = sessionChanged || renderedMessageBodies.size != session.messages.size

        if (session.messages.isEmpty()) {
            if (sessionChanged || content.childCount == 0) {
                content.removeAllViews()
                renderedMessageBodies.clear()
                renderedMessageStatuses.clear()
                renderedMessageStatusDetails.clear()
                content.gravity = Gravity.CENTER
                val hero = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                }
                hero.addView(OmniOrbView(this), LinearLayout.LayoutParams(dp(184), dp(184)))
                hero.addView(text("YOUR AI ASSISTANT", 20, COLOR_TEXT, bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, 0)
                }, matchWidth())
                val suggestions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                }
                listOf(
                    "Explain a complex topic simply",
                    "Brainstorm ideas for a project",
                    "Summarize or improve some writing"
                ).forEach { label ->
                    suggestions.addView(suggestionCard(label), LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(8) })
                }
                val suggestionScroll = android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    clipToPadding = false
                    addView(suggestions)
                }
                hero.addView(suggestionScroll, matchWidth())
                content.addView(hero, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ))
                renderedSessionId = session.id
            }
        } else {
            if (needsRebuild) {
                content.removeAllViews()
                renderedMessageBodies.clear()
                renderedMessageStatuses.clear()
                renderedMessageStatusDetails.clear()
                content.gravity = Gravity.TOP
                session.messages.forEachIndexed { index, message ->
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(12), dp(16), dp(14))
                        background = rounded(
                            if (message.role == "user") COLOR_GLASS_USER else COLOR_GLASS,
                            COLOR_GLASS_BORDER,
                            20
                        )
                    }
                    card.addView(text(
                        if (message.role == "user") "You" else "Omni",
                        12,
                        COLOR_ORB_ACCENT,
                        bold = true
                    ), matchWidth())
                    val isAssistant = message.role == "assistant"
                    val isCurrentResponse = busy && index == session.messages.lastIndex && isAssistant
                    val status = if (isAssistant) text(
                        if (isCurrentResponse) "Thinking · generating response" else "Response status",
                        10,
                        COLOR_MUTED
                    ).apply {
                        setPadding(dp(10), dp(6), dp(10), dp(6))
                        background = rounded(COLOR_INPUT, COLOR_GLASS_BORDER, 16)
                        isClickable = true
                    } else null
                    val statusDetails = if (isAssistant) text(
                        if (isCurrentResponse) "Omni is generating a response."
                        else "Generation status only; internal reasoning is not exposed.",
                        11,
                        COLOR_MUTED
                    ).apply {
                        visibility = View.GONE
                        setPadding(dp(4), dp(4), dp(4), 0)
                    } else null
                    if (status != null && statusDetails != null) {
                        status.setOnClickListener {
                            statusDetails.visibility =
                                if (statusDetails.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                        }
                        card.addView(status, LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(6) })
                        card.addView(statusDetails, matchWidth())
                    }
                    renderedMessageStatuses.add(status)
                    renderedMessageStatusDetails.add(statusDetails)
                    val body = text(messageDisplayText(message.content), 15, COLOR_TEXT).apply {
                        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                        setLineSpacing(dp(3).toFloat(), 1f)
                        setTextIsSelectable(true)
                        setPadding(0, dp(5), 0, 0)
                    }
                    if (isAssistant && message.content is String && isArtifactContent(message.content as String)) {
                        body.setOnClickListener { showArtifactViewer(message.content as String) }
                    }
                    renderedMessageBodies.add(body)
                    card.addView(body, matchWidth())
                    if (isAssistant && message.content is String && isArtifactContent(message.content as String)) {
                        card.addView(text("Open artifact ↗", 11, COLOR_ORB_ACCENT).apply {
                            setPadding(0, dp(8), 0, 0)
                            setOnClickListener { showArtifactViewer(message.content as String) }
                        }, matchWidth())
                    }
                    content.addView(card, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(10)
                    })
                }
                renderedSessionId = session.id
            }
            session.messages.forEachIndexed { index, message ->
                renderedMessageBodies[index].text = messageDisplayText(message.content)
                val isCurrentResponse = busy && index == session.messages.lastIndex && message.role == "assistant"
                renderedMessageStatuses.getOrNull(index)?.text =
                    if (isCurrentResponse) "Thinking · generating response" else "Response status"
                renderedMessageStatusDetails.getOrNull(index)?.text =
                    if (isCurrentResponse) "Omni is generating a response."
                    else "Generation status only; internal reasoning is not exposed."
            }
        }
        conversationScroll?.post { conversationScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun messageDisplayText(content: Any): String {
        if (content is String) return content
        if (content is JSONArray) {
            val textParts = mutableListOf<String>()
            var images = 0
            for (index in 0 until content.length()) {
                val part = content.optJSONObject(index) ?: continue
                if (part.optString("type") == "text") {
                    part.optString("text").takeIf { it.isNotBlank() }?.let(textParts::add)
                } else if (part.optString("type") == "image_url") {
                    images++
                }
            }
            if (images > 0) textParts.add("[$images image${if (images == 1) "" else "s"} attached]")
            return textParts.joinToString("\n")
        }
        return content.toString()
    }

    private fun isArtifactContent(content: String): Boolean =
        content.length >= 700 || Regex("(?s)```(?:html|svg|markdown|md|mermaid)\\s*\\n.*?```", RegexOption.IGNORE_CASE)
            .containsMatchIn(content)

    private fun showArtifactViewer(content: String) {
        val block = Regex("(?s)```([\\w+-]*)\\s*\\n(.*?)```").find(content)
        val language = block?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
        val source = block?.groupValues?.getOrNull(2)?.trim() ?: content
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(COLOR_BACKGROUND, COLOR_GLASS_BORDER, 22)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("Artifact", 17, COLOR_TEXT, bold = true), LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f
        ))
        header.addView(actionButton("Close").apply {
            setOnClickListener { dialog.dismiss() }
        })
        panel.addView(header, matchWidth())

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(10))
        }
        val previewButton = actionButton("Preview")
        val codeButton = actionButton("Code")
        controls.addView(previewButton, LinearLayout.LayoutParams(0, dp(40), 1f))
        controls.addView(codeButton, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
            marginStart = dp(8)
        })
        panel.addView(controls, matchWidth())
        val contentView = FrameLayout(this)
        panel.addView(contentView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        fun showSource() {
            contentView.removeAllViews()
            val sourceView = text(source, 12, COLOR_TEXT).apply {
                typeface = Typeface.create("monospace", Typeface.NORMAL)
                setTextIsSelectable(true)
                setPadding(dp(14), dp(14), dp(14), dp(14))
            }
            contentView.addView(ScrollView(this).apply { addView(sourceView) })
        }

        fun showPreview() {
            contentView.removeAllViews()
            if (language in setOf("html", "htm", "svg") ||
                source.trimStart().startsWith("<!doctype html", ignoreCase = true) ||
                source.trimStart().startsWith("<html", ignoreCase = true) ||
                source.trimStart().startsWith("<svg", ignoreCase = true)) {
                val webView = WebView(this).apply {
                    settings.javaScriptEnabled = false
                    settings.domStorageEnabled = false
                    settings.allowContentAccess = false
                    settings.allowFileAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = WebViewClient()
                    val html = if (source.trimStart().startsWith("<svg", ignoreCase = true)) {
                        "<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0;background:#141413;color:#f2f0eb'>$source</body>"
                    } else source
                    loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null)
                }
                contentView.addView(webView)
            } else {
                val previewText = if (language in setOf("md", "markdown")) source else
                    "Preview isn't available for ${language.ifBlank { "this format" }}. Switch to Code to inspect the source."
                contentView.addView(ScrollView(this).apply {
                    addView(text(previewText, 14, COLOR_TEXT).apply {
                        setTextIsSelectable(true)
                        setPadding(dp(14), dp(14), dp(14), dp(14))
                    })
                })
            }
        }
        previewButton.setOnClickListener { showPreview() }
        codeButton.setOnClickListener { showSource() }
        dialog.setContentView(panel)
        dialog.show()
        val sheetHeight = minOf(dp(620), (resources.displayMetrics.heightPixels * 0.84f).toInt())
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, sheetHeight)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.48f)
        }
        showPreview()
    }

    private fun buildMarkdown(session: ChatSession): String = buildString {
        append("# ${session.title}\n\n")
        session.messages.forEach { message ->
            append(if (message.role == "user") "## You\n\n" else "## OmniGPT\n\n")
            append(messageDisplayText(message.content))
            append("\n\n")
        }
    }.trim() + "\n"

    private fun copyMarkdown() {
        val markdown = buildMarkdown(sessions[activeSessionIndex])
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("OmniGPT Markdown", markdown))
        Toast.makeText(this, "Markdown copied", Toast.LENGTH_SHORT).show()
    }

    private fun exportMarkdown() {
        val session = sessions[activeSessionIndex]
        pendingMarkdownExport = buildMarkdown(session)
        val filename = session.title.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-')
            .ifBlank { "omnigpt-runbook" } + ".md"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/markdown"
            putExtra(Intent.EXTRA_TITLE, filename)
        }
        startActivityForResult(intent, REQUEST_EXPORT)
    }

    private fun launchImagePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        startActivityForResult(intent, REQUEST_IMAGE)
    }

    private fun toggleVoiceInput() {
        val activeRecognizer = speechRecognizer
        if (activeRecognizer != null) {
            if (listeningForSpeech) {
                listeningForSpeech = false
                updateMicButton(false)
                showVoiceStatus("Finishing voice input…")
                activeRecognizer.stopListening()
            } else {
                activeRecognizer.cancel()
                finishVoiceRecognition("Voice input cancelled.")
            }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showVoiceStatus("Voice input is unavailable on this device.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showVoiceStatus("Allow microphone access to use voice input.")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_RECORD_AUDIO)
            return
        }
        startVoiceRecognition()
    }

    private fun startVoiceRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showVoiceStatus("Voice input is unavailable on this device.")
            return
        }
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    showVoiceStatus("Listening…")
                }

                override fun onBeginningOfSpeech() {
                    showVoiceStatus("Listening…")
                }

                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    listeningForSpeech = false
                    updateMicButton(false)
                    showVoiceStatus("Transcribing…")
                }

                override fun onError(error: Int) {
                    finishVoiceRecognition(voiceRecognitionError(error))
                }

                override fun onResults(results: Bundle?) {
                    val transcript = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!transcript.isNullOrBlank()) {
                        val input = promptInput
                        if (input != null) {
                            val currentText = input.text.toString().trimEnd()
                            input.setText(if (currentText.isBlank()) transcript else "$currentText $transcript")
                            input.setSelection(input.text.length)
                        }
                        finishVoiceRecognition("Voice input added.")
                    } else {
                        finishVoiceRecognition("No speech detected. Try again.")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    showVoiceStatus(if (partial.isNullOrBlank()) "Listening…" else "Listening · $partial")
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
            listeningForSpeech = true
            updateMicButton(true)
            showVoiceStatus("Listening…")
        } catch (error: Exception) {
            finishVoiceRecognition(error.message?.let { "Voice input failed: $it" } ?: "Voice input failed. Try again.")
        }
    }

    private fun voiceRecognitionError(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio could not be captured."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice recognition needs a network connection."
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Try again."
        else -> "Voice input failed. Try again."
    }

    private fun finishVoiceRecognition(message: String) {
        listeningForSpeech = false
        speechRecognizer?.destroy()
        speechRecognizer = null
        updateMicButton(false)
        showVoiceStatus(message)
    }

    private fun updateMicButton(active: Boolean) {
        micButton?.apply {
            isSelected = active
            contentDescription = if (active) "Stop voice input" else "Start voice input"
            val fill = if (active) Color.argb(42, Color.red(COLOR_PRIMARY), Color.green(COLOR_PRIMARY), Color.blue(COLOR_PRIMARY))
                else COLOR_BUTTON
            val stroke = if (active) COLOR_PRIMARY else COLOR_GLASS_BORDER
            background = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(Color.argb(32, 255, 255, 255)),
                rounded(fill, stroke, 24),
                rounded(Color.WHITE, Color.WHITE, 24)
            )
            backgroundTintList = null
            setTextColor(if (active) COLOR_PRIMARY else COLOR_TEXT)
        }
    }

    private fun showVoiceStatus(message: String) {
        voiceStatusMessage = message
        voiceStatusView?.apply {
            text = message
            visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        }
    }

    @Deprecated("Use the activity result API for runtime permission handling.")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_RECORD_AUDIO) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startVoiceRecognition()
        } else {
            showVoiceStatus("Microphone permission denied. Enable it in Settings to use voice input.")
        }
    }

    @Deprecated("Use the document picker result for Markdown export.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMAGE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            attachmentStatusView?.text = "Preparing image…"
            attachmentStatusView?.visibility = View.VISIBLE
            worker.execute {
                try {
                    val image = compressImage(uri)
                    mainHandler.post {
                        attachedImageDataUrl = image
                        attachmentStatusView?.text = "Image attached · tap + to replace"
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        attachedImageDataUrl = null
                        attachmentStatusView?.visibility = View.GONE
                        Toast.makeText(
                            this,
                            error.message ?: "Could not attach the selected image.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            return
        }
        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val markdown = pendingMarkdownExport ?: return
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(markdown)
            } ?: throw IOException("Could not open the selected document.")
            Toast.makeText(this, "Markdown exported", Toast.LENGTH_SHORT).show()
        } catch (error: IOException) {
            Toast.makeText(this, error.message ?: "Markdown export failed.", Toast.LENGTH_LONG).show()
        } finally {
            pendingMarkdownExport = null
        }
    }

    private fun compressImage(uri: Uri): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = contentResolver.openInputStream(uri)
            ?: throw IOException("Could not read the selected image.")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("The selected file is not a supported image.")
        }
        var sampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1280) sampleSize *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IOException("Could not decode the selected image.")
        val output = ByteArrayOutputStream()
        var quality = 82
        do {
            output.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
            quality -= 12
        } while (output.size() > 2_000_000 && quality >= 46)
        bitmap.recycle()
        if (output.size() > 2_000_000) {
            throw IOException("Choose a smaller image (maximum 2 MB after compression).")
        }
        return "data:image/jpeg;base64,${Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)}"
    }

    private fun clearAuthentication() {
        bearerToken = ""
        role = ""
        preferences.edit().remove(KEY_TOKEN).remove(KEY_ROLE).apply()
    }

    private fun showThemeDialog() {
        val themes = arrayOf("Midnight", "Cobalt", "Violet")
        AlertDialog.Builder(this)
            .setTitle("Themes")
            .setItems(themes) { _, position ->
                val theme = themes[position]
                val draft = promptInput?.text?.toString().orEmpty()
                applyTheme(theme)
                preferences.edit().putString(KEY_THEME, theme).apply()
                showWorkspace()
                promptInput?.setText(draft)
            }
            .show()
    }

    private fun applyTheme(theme: String) {
        when (theme) {
            "Cobalt" -> {
                COLOR_BACKGROUND = Color.rgb(5, 12, 28)
                COLOR_INPUT = Color.rgb(12, 27, 52)
                COLOR_BUTTON = Color.rgb(24, 48, 82)
                COLOR_BORDER = Color.rgb(50, 101, 155)
                COLOR_GLASS = Color.argb(175, 12, 28, 52)
                COLOR_GLASS_USER = Color.argb(168, 18, 58, 92)
                COLOR_GLASS_BORDER = Color.argb(55, 125, 211, 252)
                COLOR_TEXT = Color.rgb(235, 246, 255)
                COLOR_MUTED = Color.rgb(154, 183, 211)
                COLOR_PRIMARY = Color.rgb(56, 189, 248)
            }
            "Violet" -> {
                COLOR_BACKGROUND = Color.rgb(13, 8, 24)
                COLOR_INPUT = Color.rgb(30, 20, 48)
                COLOR_BUTTON = Color.rgb(48, 34, 74)
                COLOR_BORDER = Color.rgb(103, 78, 145)
                COLOR_GLASS = Color.argb(175, 29, 21, 48)
                COLOR_GLASS_USER = Color.argb(168, 58, 35, 82)
                COLOR_GLASS_BORDER = Color.argb(55, 216, 180, 254)
                COLOR_TEXT = Color.rgb(246, 239, 255)
                COLOR_MUTED = Color.rgb(188, 170, 211)
                COLOR_PRIMARY = Color.rgb(192, 132, 252)
            }
            else -> {
                COLOR_BACKGROUND = Color.rgb(20, 20, 19)
                COLOR_INPUT = Color.rgb(36, 35, 32)
                COLOR_BUTTON = Color.rgb(36, 35, 32)
                COLOR_BORDER = Color.rgb(61, 59, 54)
                COLOR_GLASS = Color.rgb(28, 27, 25)
                COLOR_GLASS_USER = Color.rgb(36, 35, 32)
                COLOR_GLASS_BORDER = Color.argb(20, 255, 255, 255)
                COLOR_TEXT = Color.rgb(242, 240, 235)
                COLOR_MUTED = Color.rgb(167, 164, 155)
                COLOR_PRIMARY = Color.rgb(126, 201, 209)
            }
        }
        COLOR_ORB_ACCENT = COLOR_PRIMARY
        window.statusBarColor = COLOR_BACKGROUND
        window.navigationBarColor = COLOR_BACKGROUND
    }

    private fun loadSessions() {
        val stored = preferences.getString(KEY_SESSIONS, null)
        if (stored != null) {
            try {
                val array = JSONArray(stored)
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val messages = mutableListOf<ChatMessage>()
                    val storedMessages = item.optJSONArray("messages") ?: JSONArray()
                    for (messageIndex in 0 until storedMessages.length()) {
                        val message = storedMessages.getJSONObject(messageIndex)
                        val messageRole = message.optString("role")
                        if (messageRole == "user" || messageRole == "assistant") {
                            val messageContent = message.opt("content")
                            if (messageContent is String || messageContent is JSONArray) {
                                messages.add(ChatMessage(messageRole, messageContent))
                            }
                        }
                    }
                    sessions.add(
                        ChatSession(
                            id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = item.optString("title").ifBlank { "New Chat" },
                            messages = messages,
                            summary = item.optString("summary")
                        )
                    )
                }
            } catch (_: JSONException) {
                sessions.clear()
            }
        }
        if (sessions.isEmpty()) sessions.add(ChatSession())
        val storedActiveId = preferences.getString(KEY_ACTIVE_SESSION, null)
        activeSessionIndex = sessions.indexOfFirst { it.id == storedActiveId }.takeIf { it >= 0 } ?: 0
    }

    private fun persistSessions() {
        val array = JSONArray()
        sessions.forEach { session ->
            val messages = JSONArray()
            session.messages.forEach { message ->
                messages.put(JSONObject().put("role", message.role).put("content", message.content))
            }
            array.put(
                JSONObject()
                    .put("id", session.id)
                    .put("title", session.title)
                    .put("summary", session.summary)
                    .put("messages", messages)
            )
        }
        preferences.edit()
            .putString(KEY_SESSIONS, array.toString())
            .putString(KEY_ACTIVE_SESSION, sessions.getOrNull(activeSessionIndex)?.id)
            .apply()
        worker.execute {
            try {
                requestJson(
                    path = "/api/sessions",
                    method = "PUT",
                    body = JSONObject()
                        .put("active_session_id", sessions.getOrNull(activeSessionIndex)?.id.orEmpty())
                        .put("sessions", array),
                    token = bearerToken
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun syncSessionsFromBackend(showAfterSync: Boolean) {
        worker.execute {
            try {
                val remote = requestJson("/api/sessions", "GET", token = bearerToken)
                val remoteSessions = remote.optJSONArray("sessions") ?: JSONArray()
                if (remoteSessions.length() > 0) {
                    sessions.clear()
                    activeSessionIndex = 0
                    for (index in 0 until remoteSessions.length()) {
                        val item = remoteSessions.getJSONObject(index)
                        val messages = mutableListOf<ChatMessage>()
                        val storedMessages = item.optJSONArray("messages") ?: JSONArray()
                        for (messageIndex in 0 until storedMessages.length()) {
                            val message = storedMessages.getJSONObject(messageIndex)
                            val role = message.optString("role")
                            if (role == "user" || role == "assistant") {
                                val messageContent = message.opt("content")
                                if (messageContent is String || messageContent is JSONArray) {
                                    messages.add(ChatMessage(role, messageContent))
                                }
                            }
                        }
                        sessions.add(
                            ChatSession(
                                id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                                title = item.optString("title").ifBlank { "New Chat" },
                                messages = messages,
                                summary = item.optString("summary")
                            )
                        )
                    }
                    val activeId = remote.optString("active_session_id")
                    activeSessionIndex = sessions.indexOfFirst { it.id == activeId }.takeIf { it >= 0 } ?: 0
                    persistSessionsLocalOnly()
                } else {
                    persistSessionsToBackend()
                }
            } catch (_: Exception) {
            }
            if (showAfterSync) {
                mainHandler.post { showWorkspace() }
            }
        }
    }

    private fun persistSessionsLocalOnly() {
        val array = JSONArray()
        sessions.forEach { session ->
            val messages = JSONArray()
            session.messages.forEach { message ->
                messages.put(JSONObject().put("role", message.role).put("content", message.content))
            }
            array.put(
                JSONObject()
                    .put("id", session.id)
                    .put("title", session.title)
                    .put("summary", session.summary)
                    .put("messages", messages)
            )
        }
        preferences.edit()
            .putString(KEY_SESSIONS, array.toString())
            .putString(KEY_ACTIVE_SESSION, sessions.getOrNull(activeSessionIndex)?.id)
            .apply()
    }

    private fun persistSessionsToBackend() {
        val array = JSONArray()
        sessions.forEach { session ->
            val messages = JSONArray()
            session.messages.forEach { message ->
                messages.put(JSONObject().put("role", message.role).put("content", message.content))
            }
            array.put(
                JSONObject()
                    .put("id", session.id)
                    .put("title", session.title)
                    .put("summary", session.summary)
                    .put("messages", messages)
            )
        }
        try {
            requestJson(
                path = "/api/sessions",
                method = "PUT",
                body = JSONObject()
                    .put("active_session_id", sessions.getOrNull(activeSessionIndex)?.id.orEmpty())
                    .put("sessions", array),
                token = bearerToken
            )
        } catch (_: Exception) {
        }
    }

    private fun createBrand(sizeDp: Int, titleSizeSp: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val logo = ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.logo_north_star)
                contentDescription = "Omni North Pole Star"
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            addView(logo, LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)))
            addView(text("Omni", titleSizeSp, COLOR_TEXT, bold = true), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(10)
            })
        }

    private inner class OmniOrbView(context: Context) : View(context) {
        private val meshRows = 42
        private val meshColumns = 72
        private val palette = intArrayOf(
            Color.rgb(174, 101, 255),
            Color.rgb(91, 139, 255),
            Color.rgb(65, 204, 255),
            Color.rgb(91, 161, 255),
            Color.rgb(187, 105, 255)
        )
        private val meshPaints = Array(palette.size * 3) { index ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                color = palette[index / 3]
                alpha = when (index % 3) {
                    0 -> 96
                    1 -> 170
                    else -> 238
                }
                strokeWidth = dp(if (index % 3 == 2) 0.85f else if (index % 3 == 1) 0.7f else 0.55f)
            }
        }
        private val meshPoints = Array(meshPaints.size) {
            FloatArray((meshRows + 1) * (meshColumns + 1) * 2)
        }
        private val meshCounts = IntArray(meshPaints.size)
        private val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbClipPath = Path()
        private var cx = 0f
        private var cy = 0f
        private var radius = 0f
        private var clipRadius = 0f
        private var phase = 0f
        private var touchBoost = 0f
        private var responseBlend = 0f
        private var responding = false

        private val phaseAnimator = ValueAnimator.ofFloat(0f, (2.0 * Math.PI).toFloat()).apply {
            duration = 12_000
            repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        }
        private val responseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                responseBlend = it.animatedValue as Float
                invalidate()
            }
        }
        private val touchAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260; interpolator = DecelerateInterpolator()
            addUpdateListener { touchBoost = it.animatedValue as Float; invalidate() }
        }

        init {
            contentDescription = "OmniGPT animated plasma mesh"
            isClickable = true
            setBackgroundColor(Color.TRANSPARENT)
        }

        fun setResponding(active: Boolean) {
            if (responding == active) return
            responding = active
            responseAnimator.cancel()
            responseAnimator.setFloatValues(responseBlend, if (active) 1f else 0f)
            responseAnimator.start()
            contentDescription = if (active) "OmniGPT plasma mesh is active" else "OmniGPT animated plasma mesh"
        }

        override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
            super.onSizeChanged(w, h, oldW, oldH)
            cx = w / 2f
            cy = h / 2f
            radius = minOf(w, h) * 0.29f
            clipRadius = minOf(w, h) * 0.49f
            orbClipPath.reset()
            orbClipPath.addCircle(cx, cy, clipRadius, Path.Direction.CW)
            ambientPaint.shader = RadialGradient(
                cx,
                cy,
                clipRadius,
                intArrayOf(Color.argb(26, 49, 166, 255), Color.argb(12, 118, 89, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val breath = 0.5f + Math.sin(phase.toDouble()).toFloat() * 0.5f
            val scale = 0.97f + breath * 0.025f + touchBoost * 0.025f +
                responseBlend * 0.035f
            val waveStrength = 1f + responseBlend * 0.25f
            meshCounts.fill(0)
            canvas.save()
            canvas.clipPath(orbClipPath)
            canvas.scale(scale, scale, cx, cy)
            canvas.drawCircle(cx, cy, clipRadius, ambientPaint)

            val time = phase
            val touchWave = touchBoost * 0.08f
            for (row in 0..meshRows) {
                val latitude = -1.42 + row * (2.84 / meshRows)
                val cosLatitude = Math.cos(latitude).toFloat()
                val sinLatitude = Math.sin(latitude).toFloat()
                for (column in 0..meshColumns) {
                    val longitude = -Math.PI / 2.0 + column * (Math.PI / meshColumns)
                    val sinLongitude = Math.sin(longitude).toFloat()
                    val cosLongitude = Math.cos(longitude).toFloat()
                    val depth = cosLatitude * cosLongitude
                    if (depth < -0.025f) continue

                    val waveA = Math.sin(longitude * 2.15 + time) *
                        Math.cos(latitude * 1.55 - time)
                    val waveB = Math.sin(latitude * 3.2 - time * 2.0) *
                        Math.cos(longitude * 1.3 + time * 2.0)
                    val waveC = Math.sin((longitude + latitude) * 2.55 + time * 3.0) * 0.42
                    val displacement = ((waveA * 0.12 + waveB * 0.095 + waveC * 0.045) *
                        waveStrength + touchWave).toFloat()
                    val surfaceScale = 1f + displacement
                    val surfaceX = cosLatitude * sinLongitude * surfaceScale
                    val surfaceY = sinLatitude * surfaceScale + displacement * 0.42f + depth * 0.1f
                    val x = cx + surfaceX * radius * 1.08f
                    val y = cy + surfaceY * radius * 0.95f
                    val horizontalHue = ((surfaceX + 1f) * 2f).toInt().coerceIn(0, palette.lastIndex)
                    val hue = when {
                        surfaceY > 0.38f -> if (surfaceX < 0f) 0 else palette.lastIndex
                        surfaceY < -0.34f -> 2
                        else -> horizontalHue
                    }
                    val brightness = if (depth > 0.58f) 2 else if (depth > 0.18f) 1 else 0
                    val bucket = hue * 3 + brightness
                    val offset = meshCounts[bucket]
                    meshPoints[bucket][offset] = x
                    meshPoints[bucket][offset + 1] = y
                    meshCounts[bucket] = offset + 2
                }
            }

            for (index in meshPoints.indices) {
                val pointCount = meshCounts[index]
                if (pointCount > 0) {
                    canvas.drawPoints(meshPoints[index], 0, pointCount, meshPaints[index])
                }
            }
            canvas.restore()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    touchAnimator.cancel(); touchAnimator.start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchAnimator.reverse()
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
            }
            return true
        }

        override fun performClick(): Boolean { super.performClick(); return true }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (visibility == View.VISIBLE && !phaseAnimator.isStarted) phaseAnimator.start()
        }

        override fun onDetachedFromWindow() {
            phaseAnimator.cancel()
            responseAnimator.cancel()
            touchAnimator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            if (visibility == View.VISIBLE && isAttachedToWindow) {
                if (!phaseAnimator.isStarted) phaseAnimator.start()
            } else {
                phaseAnimator.cancel()
            }
        }
    }

    private fun text(
        value: String,
        sizeSp: Int,
        color: Int,
        bold: Boolean = false
    ): TextView = TextView(this).apply {
        text = value
        textSize = sizeSp.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun suggestionCard(label: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = rounded(COLOR_GLASS, Color.argb(12, 255, 255, 255), 24)
            addView(text(label, 13, COLOR_TEXT).apply {
                maxWidth = dp(230)
                maxLines = 2
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            setOnClickListener {
                promptInput?.setText(label)
                promptInput?.requestFocus()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

    private fun editField(hintText: String, password: Boolean): EditText =
        EditText(this).apply {
            hint = hintText
            setHintTextColor(COLOR_MUTED)
            setTextColor(COLOR_TEXT)
            textSize = 15f
            isSingleLine = !password
            if (password) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            background = rounded(COLOR_INPUT, COLOR_BORDER, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

    private fun actionButton(label: String, primary: Boolean = false): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTextColor(if (primary) Color.rgb(7, 15, 28) else COLOR_TEXT)
            val fill = if (primary) COLOR_PRIMARY else COLOR_BUTTON
            val stroke = if (primary) fill else COLOR_GLASS_BORDER
            background = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(Color.argb(28, 255, 255, 255)),
                rounded(fill, stroke, 24),
                rounded(Color.WHITE, Color.WHITE, 24)
            )
            backgroundTintList = null
            stateListAnimator = null
            minHeight = dp(40)
            minimumHeight = dp(40)
            setPadding(dp(12), 0, dp(12), 0)
        }

    private fun rounded(fill: Int, stroke: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            setCornerRadius(dp(radiusDp).toFloat())
            setStroke(dp(1), stroke)
        }

    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun applySystemInsets(view: View, includeIme: Boolean = false) {
        val initialLeft = view.paddingLeft
        val initialTop = view.paddingTop
        val initialRight = view.paddingRight
        val initialBottom = view.paddingBottom
        view.setOnApplyWindowInsetsListener { target, insets ->
            val statusTop: Int
            val navigationBottom: Int
            val imeBottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                statusTop = insets.getInsets(WindowInsets.Type.statusBars()).top
                navigationBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                statusTop = insets.systemWindowInsetTop
                navigationBottom = insets.systemWindowInsetBottom
                imeBottom = 0
            }
            target.setPadding(
                initialLeft,
                initialTop + statusTop,
                initialRight,
                initialBottom + if (includeIme) maxOf(navigationBottom, imeBottom) else navigationBottom
            )
            insets
        }
    }

    private fun applyImeInsets(view: View) {
        val initialBottom = view.paddingBottom
        view.setOnApplyWindowInsetsListener { target, insets ->
            val navigationBottom: Int
            val imeBottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                navigationBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                navigationBottom = insets.systemWindowInsetBottom
                imeBottom = 0
            }
            target.setPadding(
                target.paddingLeft,
                target.paddingTop,
                target.paddingRight,
                initialBottom + (imeBottom - navigationBottom).coerceAtLeast(0)
            )
            insets
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onDestroy() {
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private class UnauthorizedException(message: String) : IOException(message)

    companion object {
        private const val DEFAULT_SERVER = "https://omnigpt-flqo.onrender.com"
        private const val KEY_TOKEN = "access_token"
        private const val KEY_ROLE = "role"
        private const val KEY_THEME = "theme"
        private const val KEY_SESSIONS = "chat_sessions"
        private const val KEY_ACTIVE_SESSION = "active_session_id"
        private const val REQUEST_EXPORT = 101
        private const val REQUEST_IMAGE = 102
        private const val REQUEST_RECORD_AUDIO = 103
        private var COLOR_BACKGROUND = Color.rgb(20, 20, 19)
        private var COLOR_INPUT = Color.rgb(36, 35, 32)
        private var COLOR_BUTTON = Color.rgb(36, 35, 32)
        private var COLOR_BORDER = Color.rgb(61, 59, 54)
        private var COLOR_GLASS = Color.rgb(28, 27, 25)
        private var COLOR_GLASS_USER = Color.rgb(36, 35, 32)
        private var COLOR_GLASS_BORDER = Color.argb(20, 255, 255, 255)
        private var COLOR_ORB_ACCENT = Color.rgb(122, 206, 255)
        private var COLOR_TEXT = Color.rgb(242, 240, 235)
        private var COLOR_MUTED = Color.rgb(167, 164, 155)
        private var COLOR_PRIMARY = Color.rgb(126, 201, 209)
        private var COLOR_ERROR = Color.rgb(255, 151, 137)
    }
}
