package com.github.opencode.intellij.ui

import com.github.opencode.intellij.client.*
import com.github.opencode.intellij.server.ServerManager
import com.intellij.openapi.project.Project
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import javax.swing.*
import javax.swing.text.DefaultCaret

class ChatPanel(
    private val project: Project,
    private val client: OpenCodeClient,
    private val scope: CoroutineScope,
) : JPanel(BorderLayout()) {

    private val messageArea = JTextPane().apply {
        isEditable = false
        contentType = "text/html"
        putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true)
        font = Font("SansSerif", Font.PLAIN, 13)
    }

    private val scrollPane = JBScrollPane(messageArea).apply {
        verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS
        preferredSize = Dimension(400, 300)
        (messageArea.caret as DefaultCaret).updatePolicy = DefaultCaret.ALWAYS_UPDATE
    }

    private val inputArea = JPanel(BorderLayout()).apply {
        border = BorderFactory.createEmptyBorder(8, 8, 8, 8)
    }

    private val inputField = JBTextArea(3, 40).apply {
        lineWrap = true
        wrapStyleWord = true
        font = Font("SansSerif", Font.PLAIN, 13)
        addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                if (e.keyCode == KeyEvent.VK_ENTER && e.isShiftDown) {
                    e.consume()
                    sendMessage()
                }
            }
        })
    }

    private val sendButton = JButton("Send").apply {
        addActionListener { sendMessage() }
    }

    private val agentCombo = JComboBox<String>().apply {
        addItem("build")
        addItem("plan")
        addItem("general")
        addItem("explore")
        selectedItem = "build"
    }

    private var currentSessionId: String? = null
    private var agent: String = "build"

    private val htmlBuffer = StringBuilder()

    init {
        layout = BorderLayout()

        val topBar = JPanel(BorderLayout()).apply {
            border = BorderFactory.createEmptyBorder(4, 8, 4, 8)
            add(JLabel("Agent:"), BorderLayout.WEST)
            add(agentCombo, BorderLayout.CENTER)
            agentCombo.addActionListener {
                agent = agentCombo.selectedItem as String
            }
        }

        val inputPanel = JPanel(BorderLayout()).apply {
            val inputScroll = JBScrollPane(inputField).apply {
                preferredSize = Dimension(400, 60)
            }
            add(inputScroll, BorderLayout.CENTER)
            add(sendButton, BorderLayout.EAST)
        }

        add(topBar, BorderLayout.NORTH)
        add(scrollPane, BorderLayout.CENTER)
        add(inputPanel, BorderLayout.SOUTH)

        appendHtml("<p style='color:gray;font-style:italic;'>Type your message and press Shift+Enter to send.</p>")
    }

    private fun sendMessage() {
        val text = inputField.text.trim()
        if (text.isEmpty()) return

        appendHtml("<p><b>You:</b> ${escapeHtml(text)}</p>")
        inputField.text = ""
        sendButton.isEnabled = false

        scope.launch {
            try {
                ensureSession()

                val sessionId = currentSessionId!!
                val request = SendMessageRequest(
                    agent = agent,
                    parts = listOf(Part(type = "text", text = text)),
                )

                val response = client.sendMessage(sessionId, request)

                swingContext {
                    renderResponse(response)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    appendHtml("<p style='color:red;'><b>Error:</b> ${escapeHtml(e.message ?: "Unknown")}</p>")
                }
            } finally {
                withContext(Dispatchers.Main) {
                    sendButton.isEnabled = true
                    inputField.requestFocus()
                }
            }
        }
    }

    private suspend fun ensureSession() {
        if (currentSessionId == null) {
            val session = client.createSession(CreateSessionRequest(title = project.name))
            currentSessionId = session.id
            SwingUtilities.invokeLater {
                appendHtml("<p style='color:gray;font-style:italic;'>Session started: ${session.id.take(8)}...</p>")
            }
        }
    }

    private fun renderResponse(response: MessageParts) {
        val parts = response.parts
        for (part in parts) {
            when (part.type) {
                "text" -> appendHtml(renderMarkdown(part.text ?: ""))
                "reasoning" -> appendHtml(
                    "<details><summary style='color:#888;cursor:pointer;'>Reasoning</summary>" +
                    "<p style='color:#666;font-style:italic;'>${escapeHtml(part.text ?: "")}</p></details>"
                )
                "tool" -> {
                    val toolName = part.tool ?: "unknown"
                    val status = part.state?.status
                    when {
                        status == "completed" -> {
                            val resultText = part.state?.output?.take(500) ?: ""
                            appendHtml(
                                "<details><summary style='color:#888;cursor:pointer;font-size:11px;'>Tool: $toolName</summary>" +
                                "<pre style='font-size:10px;color:#888;'>${escapeHtml(resultText)}</pre></details>"
                            )
                        }
                        status == "error" -> appendHtml(
                            "<p style='color:#E06C75;font-size:11px;'>[Tool: $toolName failed: ${escapeHtml(part.state?.error ?: "unknown")}]</p>"
                        )
                        else -> appendHtml(
                            "<p style='color:#6C63FF;font-size:11px;'>[Tool: $toolName]</p>"
                        )
                    }
                }
            }
        }
    }

    private fun renderMarkdown(text: String): String {
        // Basic markdown → HTML conversion (will be replaced by JCEF renderer in P1)
        var html = escapeHtml(text)
        // Code blocks: ```...```
        html = html.replace(Regex("```(\\w*)\\n([\\s\\S]*?)```")) { match ->
            val lang = match.groupValues[1]
            val code = match.groupValues[2]
            "<pre style='background:#2d2d2d;color:#f8f8f2;padding:8px;border-radius:4px;overflow-x:auto;'>" +
            "<code>${code.trim()}</code></pre>"
        }
        // Inline code: `...`
        html = html.replace(Regex("`([^`]+)`")) {
            "<code style='background:#eee;padding:1px 4px;border-radius:2px;'>${it.groupValues[1]}</code>"
        }
        // Bold: **...**
        html = html.replace(Regex("\\*\\*(.+?)\\*\\*")) { "<b>${it.groupValues[1]}</b>" }
        // Italic: *...*
        html = html.replace(Regex("\\*(.+?)\\*")) { "<i>${it.groupValues[1]}</i>" }
        // Newlines → <br>
        html = html.replace("\n", "<br>")
        return "<p>$html</p>"
    }

    private fun appendHtml(html: String) {
        synchronized(htmlBuffer) {
            htmlBuffer.append(html)
            messageArea.text = "<html><body style='font-family:SansSerif;font-size:13px;padding:8px;'>${htmlBuffer}</body></html>"
        }
    }

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }
}
