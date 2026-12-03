package com.omnigpt.mobile

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

private data class ChatMessage(val role: String, var content: String)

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
    private var sessionSpinner: Spinner? = null
    private var newSessionButton: Button? = null
    private var conversationContent: LinearLayout? = null
    private var conversationScroll: ScrollView? = null
    private var renderedSessionId: String? = null
    private val renderedMessageBodies = mutableListOf<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 10, 19)
        window.navigationBarColor = Color.rgb(7, 10, 19)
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
        page.addView(text(
            "Welcome !!!, Mr Kishan Gollamudi -- Please Sign in the below to access Omni GPT",
            18,
            COLOR_TEXT,
            bold = true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(18))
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
            background = rounded(COLOR_GLASS, COLOR_GLASS_BORDER, 18)
        }
        val spinner = Spinner(this)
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
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(10), dp(6), dp(6), dp(6))
            background = rounded(COLOR_GLASS, COLOR_GLASS_BORDER, 22)
        }
        applyImeInsets(composer)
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
        composer.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val send = actionButton("Send", primary = true)
        sendButton = send
        composer.addView(send, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        root.addView(composer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(2)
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
        if (prompt.isEmpty()) return

        val session = sessions[activeSessionIndex]
        if (session.messages.isEmpty() && session.title == "New Chat") {
            session.title = prompt.lineSequence().first().take(60).ifBlank { "New Chat" }
            populateSessionPicker()
        }
        val requestMessages = (session.messages + ChatMessage("user", prompt)).map {
            ChatMessage(it.role, it.content)
        }
        session.messages.add(ChatMessage("user", prompt))
        val assistantMessage = ChatMessage("assistant", "")
        session.messages.add(assistantMessage)
        promptInput?.setText("")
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
                assistantMessage.content = responseText.toString()
                if (failure != null) {
                    assistantMessage.content += "\n\n**Error:** $failure"
                    statusView?.text = failure
                } else {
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
                hero.addView(suggestionCard("Explain a complex topic simply"), matchWidth())
                hero.addView(suggestionCard("Brainstorm ideas for a project"), matchWidth())
                hero.addView(suggestionCard("Summarize or improve some writing"), matchWidth())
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
                content.gravity = Gravity.TOP
                session.messages.forEach { message ->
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
                    val body = text(message.content, 15, COLOR_TEXT).apply {
                        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                        setLineSpacing(dp(3).toFloat(), 1f)
                        setTextIsSelectable(true)
                        setPadding(0, dp(5), 0, 0)
                    }
                    renderedMessageBodies.add(body)
                    card.addView(body, matchWidth())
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
                renderedMessageBodies[index].text = message.content
            }
        }
        conversationScroll?.post { conversationScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun buildMarkdown(session: ChatSession): String = buildString {
        append("# ${session.title}\n\n")
        session.messages.forEach { message ->
            append(if (message.role == "user") "## You\n\n" else "## OmniGPT\n\n")
            append(message.content)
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

    @Deprecated("Use the document picker result for Markdown export.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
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
                COLOR_BACKGROUND = Color.rgb(7, 10, 19)
                COLOR_INPUT = Color.rgb(15, 21, 37)
                COLOR_BUTTON = Color.rgb(31, 40, 59)
                COLOR_BORDER = Color.rgb(54, 68, 96)
                COLOR_GLASS = Color.argb(175, 18, 24, 38)
                COLOR_GLASS_USER = Color.argb(168, 24, 42, 64)
                COLOR_GLASS_BORDER = Color.argb(48, 255, 255, 255)
                COLOR_TEXT = Color.rgb(239, 244, 255)
                COLOR_MUTED = Color.rgb(157, 171, 198)
                COLOR_PRIMARY = Color.rgb(137, 200, 255)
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
                            messages.add(ChatMessage(messageRole, message.optString("content")))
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
                                messages.add(ChatMessage(role, message.optString("content")))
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
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val telemetryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(0.6f).toFloat()
        }
        private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(0.65f).toFloat()
        }
        private var centerX = 0f
        private var centerY = 0f
        private var coreRadius = 0f
        private var pulse = 0.5f
        private var rotation = 0f
        private var dragX = 0f
        private var dragY = 0f
        private var touchBoost = 0f
        private var responding = false
        private val telemetryBounds = RectF()
        private val innerTelemetryBounds = RectF()
        private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 5200
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            addUpdateListener {
                rotation = it.animatedValue as Float
                pulse = 0.5f + Math.sin(Math.toRadians(rotation.toDouble())).toFloat() * 0.5f
                invalidate()
            }
        }

        init {
            contentDescription = "Omni AI energy core"
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
        }

        fun setResponding(active: Boolean) {
            if (responding == active) return
            responding = active
            contentDescription = if (active) "Omni is generating a response" else "Omni AI energy core"
            invalidate()
        }

        override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
            super.onSizeChanged(width, height, oldWidth, oldHeight)
            centerX = width / 2f
            centerY = height / 2f
            coreRadius = minOf(width, height) * 0.22f
            telemetryBounds.set(
                centerX - coreRadius * 1.72f,
                centerY - coreRadius * 1.72f,
                centerX + coreRadius * 1.72f,
                centerY + coreRadius * 1.72f
            )
            innerTelemetryBounds.set(
                centerX - coreRadius * 1.48f,
                centerY - coreRadius * 1.48f,
                centerX + coreRadius * 1.48f,
                centerY + coreRadius * 1.48f
            )
            haloPaint.shader = RadialGradient(
                centerX,
                centerY,
                coreRadius * 2.25f,
                intArrayOf(
                    Color.argb(160, 34, 211, 238),
                    Color.argb(112, 59, 130, 246),
                    Color.argb(62, 239, 68, 68),
                    Color.argb(18, 30, 64, 175),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.36f, 0.63f, 0.86f, 1f),
                Shader.TileMode.CLAMP
            )
            corePaint.shader = RadialGradient(
                centerX - coreRadius * 0.22f,
                centerY - coreRadius * 0.28f,
                coreRadius * 1.35f,
                intArrayOf(
                    Color.WHITE,
                    Color.rgb(165, 243, 252),
                    Color.rgb(34, 211, 238),
                    Color.rgb(37, 99, 235),
                    Color.rgb(239, 68, 68),
                    Color.rgb(69, 10, 10)
                ),
                floatArrayOf(0f, 0.2f, 0.43f, 0.68f, 0.86f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val activity = if (responding) 1f else 0f
            val scale = 0.97f + pulse * 0.035f + touchBoost * 0.05f + activity * 0.025f
            canvas.save()
            canvas.translate(dragX * 0.28f, dragY * 0.28f)
            canvas.scale(scale, scale, centerX, centerY)

            val glowRadius = coreRadius * 2.25f
            canvas.drawCircle(centerX, centerY, glowRadius, haloPaint)

            val rotationSpeed = if (responding) 1.8f else 1f
            val tickRadius = coreRadius * 1.98f
            for (index in 0 until 60) {
                val angle = Math.toRadians((rotation * rotationSpeed + index * 6f).toDouble())
                val major = index % 5 == 0
                val inner = tickRadius - dp(if (major) 5f else 2.6f).toFloat()
                val outer = tickRadius + dp(if (major) 1.2f else 0.5f).toFloat()
                val alpha = if (major) 175 else 72
                tickPaint.color = Color.argb(
                    (alpha + activity * 65 + touchBoost * 25).toInt().coerceAtMost(255),
                    if (index % 10 == 0) 251 else 103,
                    if (index % 10 == 0) 191 else 232,
                    if (index % 10 == 0) 36 else 249
                )
                tickPaint.strokeWidth = dp(if (major) 1.15f else 0.7f).toFloat()
                canvas.drawLine(
                    centerX + Math.cos(angle).toFloat() * inner,
                    centerY + Math.sin(angle).toFloat() * inner,
                    centerX + Math.cos(angle).toFloat() * outer,
                    centerY + Math.sin(angle).toFloat() * outer,
                    tickPaint
                )
            }

            ringPaint.strokeWidth = dp(0.8f).toFloat()
            ringPaint.color = Color.argb(105, 125, 211, 252)
            canvas.drawCircle(centerX, centerY, coreRadius * 1.88f, ringPaint)
            ringPaint.color = Color.argb(150, 34, 211, 238)
            canvas.drawCircle(centerX, centerY, coreRadius * 1.52f, ringPaint)

            val segmentCount = 24
            val litSegments = if (responding) {
                7 + ((rotation / 15f).toInt() % 18)
            } else {
                15
            }
            telemetryPaint.strokeWidth = dp(2.1f + activity * 0.6f).toFloat()
            for (index in 0 until segmentCount) {
                val active = index < litSegments
                telemetryPaint.color = when {
                    active && responding -> Color.argb(220, 251, 191, 36)
                    active -> Color.argb(190, 34, 211, 238)
                    else -> Color.argb(55, 125, 211, 252)
                }
                canvas.drawArc(
                    telemetryBounds,
                    rotation * (if (responding) -1.6f else 0.32f) + index * 15f,
                    9f,
                    false,
                    telemetryPaint
                )
                if (index % 2 == 0) {
                    telemetryPaint.color = Color.argb(75, 96, 165, 250)
                    canvas.drawArc(
                        innerTelemetryBounds,
                        -rotation * 0.42f + index * 15f,
                        5f,
                        false,
                        telemetryPaint
                    )
                }
            }

            canvas.drawCircle(centerX, centerY, coreRadius * 1.12f, haloPaint)
            canvas.drawCircle(centerX, centerY, coreRadius, corePaint)
            ringPaint.strokeWidth = dp(0.75f).toFloat()
            ringPaint.color = Color.argb(165, 165, 243, 252)
            canvas.drawCircle(centerX, centerY, coreRadius * 0.91f, ringPaint)

            crosshairPaint.color = Color.argb(95, 224, 242, 254)
            canvas.drawLine(centerX - coreRadius * 0.56f, centerY, centerX + coreRadius * 0.56f, centerY, crosshairPaint)
            canvas.drawLine(centerX, centerY - coreRadius * 0.56f, centerX, centerY + coreRadius * 0.56f, crosshairPaint)
            nodePaint.color = if (responding) Color.rgb(251, 191, 36) else Color.rgb(165, 243, 252)
            canvas.drawCircle(centerX, centerY, dp(2.1f + touchBoost * 1.2f).toFloat(), nodePaint)

            meshPaint.color = Color.argb((34 + activity * 60 + touchBoost * 35).toInt(), 103, 232, 249)
            val orbitRadius = coreRadius * 1.66f
            for (index in 0 until 8) {
                val angle = Math.toRadians((rotation * 0.38f + index * 45f).toDouble())
                val nextAngle = Math.toRadians((rotation * 0.38f + (index + 1) * 45f).toDouble())
                val x = centerX + Math.cos(angle).toFloat() * orbitRadius
                val y = centerY + Math.sin(angle).toFloat() * orbitRadius
                val nextX = centerX + Math.cos(nextAngle).toFloat() * orbitRadius
                val nextY = centerY + Math.sin(nextAngle).toFloat() * orbitRadius
                canvas.drawLine(x, y, nextX, nextY, meshPaint)
                nodePaint.color = if (index % 3 == 0) Color.rgb(251, 191, 36) else Color.rgb(34, 211, 238)
                canvas.drawCircle(x, y, dp(if (index % 2 == 0) 1.6f else 1.1f).toFloat(), nodePaint)
            }
            canvas.restore()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragX = (event.x - width / 2f).coerceIn(-width * 0.16f, width * 0.16f)
                    dragY = (event.y - height / 2f).coerceIn(-height * 0.16f, height * 0.16f)
                    touchBoost = 1f
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    dragX = (event.x - width / 2f).coerceIn(-width * 0.16f, width * 0.16f)
                    dragY = (event.y - height / 2f).coerceIn(-height * 0.16f, height * 0.16f)
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchBoost = 0f
                    dragX = 0f
                    dragY = 0f
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (visibility == View.VISIBLE) animator.start()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            if (visibility == View.VISIBLE && isAttachedToWindow) {
                if (!animator.isStarted) animator.start()
            } else {
                animator.cancel()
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
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(COLOR_GLASS, COLOR_GLASS_BORDER, 18)
            addView(text(label, 14, COLOR_TEXT), matchWidth())
            setOnClickListener {
                promptInput?.setText(label)
                promptInput?.requestFocus()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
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
            backgroundTintList = ColorStateList.valueOf(
                if (primary) COLOR_PRIMARY else COLOR_BUTTON
            )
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
        private var COLOR_BACKGROUND = Color.rgb(7, 10, 19)
        private var COLOR_INPUT = Color.rgb(15, 21, 37)
        private var COLOR_BUTTON = Color.rgb(31, 40, 59)
        private var COLOR_BORDER = Color.rgb(54, 68, 96)
        private var COLOR_GLASS = Color.argb(175, 18, 24, 38)
        private var COLOR_GLASS_USER = Color.argb(168, 24, 42, 64)
        private var COLOR_GLASS_BORDER = Color.argb(48, 255, 255, 255)
        private var COLOR_ORB_ACCENT = Color.rgb(122, 206, 255)
        private var COLOR_TEXT = Color.rgb(239, 244, 255)
        private var COLOR_MUTED = Color.rgb(157, 171, 198)
        private var COLOR_PRIMARY = Color.rgb(137, 200, 255)
        private var COLOR_ERROR = Color.rgb(255, 151, 137)
    }
}
