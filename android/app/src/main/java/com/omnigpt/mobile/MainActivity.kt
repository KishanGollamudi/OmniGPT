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
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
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
import android.view.animation.DecelerateInterpolator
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

        // Pre-allocated paints — never recreated in onDraw
        private val haloPaint    = Paint(Paint.ANTI_ALIAS_FLAG)
        private val midGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val corePaint    = Paint(Paint.ANTI_ALIAS_FLAG)
        private val boltPaint    = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private val boltGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private val shellPaint   = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        }
        private val clipPaint    = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }

        // Geometry
        private var cx = 0f; private var cy = 0f; private var R = 0f
        private var lastTheme = 0

        // Pre-allocated Path pool — reused each frame
        private val boltPaths = Array(18) { Path() }
        private val shellPath = Path()

        // Seeded RNG for stable bolt shapes that only reseed on phase tick
        private val rng = java.util.Random(42L)
        private var lastSeed = 0L

        // Animation state
        private var phase = 0f          // 0..2π breath cycle
        private var sparkPhase = 0f     // faster spark flicker
        private var touchBoost = 0f
        private var responding = false

        private val breathAnimator = ValueAnimator.ofFloat(0f, (2.0 * Math.PI).toFloat()).apply {
            duration = 3600
            repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.RESTART
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        }
        private val sparkAnimator = ValueAnimator.ofFloat(0f, (2.0 * Math.PI).toFloat()).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.RESTART
            addUpdateListener { sparkPhase = it.animatedValue as Float }
        }
        private val touchAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260; interpolator = DecelerateInterpolator()
            addUpdateListener { touchBoost = it.animatedValue as Float; invalidate() }
        }

        init {
            contentDescription = "Omni AI energy core"
            isClickable = true
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        fun setResponding(active: Boolean) {
            if (responding == active) return
            responding = active
            contentDescription = if (active) "Omni is generating a response" else "Omni AI energy core"
            invalidate()
        }

        private fun rebuildShaders() {
            val p = COLOR_PRIMARY
            val r = Color.red(p); val g = Color.green(p); val b = Color.blue(p)
            // Deep blue outer halo — fades fully to transparent
            haloPaint.shader = RadialGradient(
                cx, cy, R * 2.8f,
                intArrayOf(
                    Color.argb(130, r, g, b),
                    Color.argb(70,  r / 3, g / 3, minOf(255, b + 40)),
                    Color.argb(28,  r / 4, g / 4, b / 2),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.35f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
            // Tighter plasma mid-glow
            midGlowPaint.shader = RadialGradient(
                cx, cy, R * 1.6f,
                intArrayOf(
                    Color.argb(180, minOf(255, r + 60), minOf(255, g + 60), 255),
                    Color.argb(90,  r, g, b),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            // White-hot core → cyan → transparent (no hard edge)
            corePaint.shader = RadialGradient(
                cx, cy, R * 1.05f,
                intArrayOf(
                    Color.argb(255, 255, 255, 255),
                    Color.argb(255, 220, 248, 255),
                    Color.argb(230, minOf(255, r + 80), minOf(255, g + 80), 255),
                    Color.argb(140, r, g, b),
                    Color.argb(0,   0, 0, 0)
                ),
                floatArrayOf(0f, 0.12f, 0.38f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            // Bolt glow (wide, soft)
            boltGlowPaint.color = Color.argb(55, minOf(255, r + 80), minOf(255, g + 80), 255)
            boltGlowPaint.strokeWidth = R * 0.11f
            // Bolt core (sharp, bright)
            boltPaint.color = Color.argb(230, 200, 240, 255)
            boltPaint.strokeWidth = R * 0.028f
            // Shell stroke
            shellPaint.color = Color.argb(80, minOf(255, r + 60), minOf(255, g + 60), 255)
            shellPaint.strokeWidth = R * 0.022f
            // Circular DST_IN clip — keeps all drawing inside orb bounds
            clipPaint.shader = RadialGradient(
                cx, cy, R * 2.8f,
                intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                floatArrayOf(0f, 0.82f, 1f),
                Shader.TileMode.CLAMP
            )
            lastTheme = p
        }

        override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
            super.onSizeChanged(w, h, oldW, oldH)
            cx = w / 2f; cy = h / 2f; R = minOf(w, h) * 0.32f
            rebuildShaders()
        }

        /**
         * Build a jagged lightning bolt from (x0,y0) toward (tx,ty) with [segs] recursive
         * midpoint-displacement segments. Uses [rng] — caller must seed before use.
         */
        private fun buildBolt(path: Path, x0: Float, y0: Float, tx: Float, ty: Float, segs: Int) {
            path.rewind()
            // Flatten into a point list via midpoint displacement
            val pts = mutableListOf(x0, y0, tx, ty)
            repeat(segs) {
                val next = mutableListOf<Float>()
                var i = 0
                while (i < pts.size - 2) {
                    val mx = (pts[i] + pts[i + 2]) / 2f + (rng.nextFloat() - 0.5f) * R * 0.38f
                    val my = (pts[i + 1] + pts[i + 3]) / 2f + (rng.nextFloat() - 0.5f) * R * 0.38f
                    next.add(pts[i]); next.add(pts[i + 1])
                    next.add(mx);     next.add(my)
                    i += 2
                }
                next.add(pts.last() - 1); next.add(pts.last())
                pts.clear(); pts.addAll(next)
            }
            path.moveTo(pts[0], pts[1])
            var i = 2
            while (i < pts.size - 1) { path.lineTo(pts[i], pts[i + 1]); i += 2 }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (lastTheme != COLOR_PRIMARY) rebuildShaders()

            val breath = 0.5f + Math.sin(phase.toDouble()).toFloat() * 0.5f
            val activeMod = if (responding) 0.07f else 0f
            val scale = 0.95f + breath * 0.05f + touchBoost * 0.08f + activeMod

            canvas.save()
            canvas.scale(scale, scale, cx, cy)

            // Layer 1 — deep blue outer halo
            canvas.drawCircle(cx, cy, R * 2.8f, haloPaint)
            // Layer 1b — tighter plasma mid-glow
            canvas.drawCircle(cx, cy, R * 1.6f, midGlowPaint)

            // Layer 2 — irregular plasma shell (wobbly circle of short line segments)
            shellPath.rewind()
            val shellSegs = 64
            val shellSeed = (phase * 3f).toLong()
            if (shellSeed != lastSeed) { rng.setSeed(shellSeed); lastSeed = shellSeed }
            for (i in 0..shellSegs) {
                val a = i.toDouble() / shellSegs * 2.0 * Math.PI
                val wobble = 1f + (rng.nextFloat() - 0.5f) * 0.22f +
                    Math.sin(a * 5.0 + sparkPhase.toDouble()).toFloat() * 0.08f
                val rad = R * wobble
                val x = cx + Math.cos(a).toFloat() * rad
                val y = cy + Math.sin(a).toFloat() * rad
                if (i == 0) shellPath.moveTo(x, y) else shellPath.lineTo(x, y)
            }
            shellPath.close()
            canvas.drawPath(shellPath, shellPaint)

            // Layer 3 — lightning bolts radiating from core outward
            val boltCount = if (responding) 18 else 12
            val boltSeed = (sparkPhase * 2.5f).toLong()
            rng.setSeed(boltSeed)
            val speedMod = if (responding) 1.6f else 1f
            for (i in 0 until boltCount) {
                val baseAngle = i.toDouble() * 2.0 * Math.PI / boltCount
                val jitter = (rng.nextFloat() - 0.5f) * 0.55f
                val angle = baseAngle + jitter + sparkPhase * 0.18f * speedMod
                // Start near core centre with small random offset
                val startR = R * (0.08f + rng.nextFloat() * 0.18f)
                val x0 = cx + Math.cos(angle).toFloat() * startR
                val y0 = cy + Math.sin(angle).toFloat() * startR
                // End at shell surface with length variation
                val endR = R * (0.72f + rng.nextFloat() * 0.52f)
                val tx = cx + Math.cos(angle).toFloat() * endR
                val ty = cy + Math.sin(angle).toFloat() * endR
                val path = boltPaths[i % boltPaths.size]
                buildBolt(path, x0, y0, tx, ty, 3)
                // Glow pass then sharp pass
                val alpha = (140 + breath * 90 + touchBoost * 50).toInt().coerceAtMost(255)
                boltGlowPaint.alpha = (alpha * 0.45f).toInt()
                canvas.drawPath(path, boltGlowPaint)
                boltPaint.alpha = alpha
                canvas.drawPath(path, boltPaint)
            }

            // Layer 4 — white-hot luminous core (drawn on top so bolts appear to emanate from it)
            canvas.drawCircle(cx, cy, R, corePaint)

            // Clip mask — DST_IN erases anything outside the orb's circular boundary
            canvas.drawCircle(cx, cy, R * 2.8f, clipPaint)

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
            if (visibility == View.VISIBLE) { breathAnimator.start(); sparkAnimator.start() }
        }

        override fun onDetachedFromWindow() {
            breathAnimator.cancel(); sparkAnimator.cancel(); touchAnimator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            if (visibility == View.VISIBLE && isAttachedToWindow) {
                if (!breathAnimator.isStarted) { breathAnimator.start(); sparkAnimator.start() }
            } else {
                breathAnimator.cancel(); sparkAnimator.cancel()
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
