package com.github.opencode.intellij.ui.jcef

import com.github.opencode.intellij.client.*
import com.github.opencode.intellij.ui.swingContext
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBList
import com.intellij.ui.jcef.JBCefBrowser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import javax.swing.*
import javax.swing.border.EmptyBorder

class JcefChatPanel(
    private val project: Project,
    private val client: OpenCodeClient,
    private val scope: CoroutineScope,
    private val eventHandler: EventHandler,
) : JPanel(BorderLayout()), EventHandler.EventListener {

    private val logger = Logger.getInstance(JcefChatPanel::class.java)

    private val browser = JBCefBrowser()
    private lateinit var bridge: ChatBridge
    val bridgeOrNull: ChatBridge? get() = if (::bridge.isInitialized) bridge else null

    private var currentSessionId: String? = null
    private var currentAgent: String = "build"
    private var isStreaming = false

    init {
        add(browser.component, BorderLayout.CENTER)
        initializeBridge()
        eventHandler.addListener(this)
    }

    private fun initializeBridge() {
        bridge = ChatBridge(client, scope, browser)

        bridge.init(object : ChatBridge.ChatCallback {
            override fun onSendMessage(text: String) {
                scope.launch { handleSendMessage(text) }
            }

            override fun onSwitchSession(sessionId: String) {
                scope.launch { handleSwitchSession(sessionId) }
            }

            override fun onSwitchAgent(agent: String) {
                currentAgent = agent
            }

            override fun onPermissionResponse(permissionId: String, response: String) {
                scope.launch { handlePermissionResponse(permissionId, response) }
            }

            override fun onCreateSession() {
                scope.launch { handleCreateSession() }
            }
        })

        scope.launch {
            try {
                val agents = client.listAgents().filter { !it.hidden && it.name !in setOf("general", "explore") }
                swingContext { bridge.setAgentsJs(agents) }

                val files = loadProjectFiles()
                swingContext { bridge.setFilesAutocomplete(files) }

                val commands = client.listCommands()
                swingContext { bridge.setCommandsAutocomplete(commands.map { it.name }) }

                ensureSession()
            } catch (e: Exception) {
                logger.error("Failed to initialize chat", e)
            }
        }
    }

    private suspend fun ensureSession() {
        if (currentSessionId == null) {
            val session = client.createSession(CreateSessionRequest(title = project.name))
            currentSessionId = session.id
            swingContext {
                bridge.addSessionTabJs(session.id, session.title ?: project.name, false)
                bridge.setActiveSessionTabJs(session.id)
            }
        }
    }

    private suspend fun handleSendMessage(text: String) {
        logger.warn("[JcefChatPanel] handleSendMessage: '$text'")
        ensureSession()
        val sid = currentSessionId ?: run {
            logger.warn("[JcefChatPanel] No session ID")
            return
        }

        val isCommand = text.startsWith("/")
        val cmdRegex = Regex("""^/(\S+)\s*(.*)""")
        val cmdMatch = cmdRegex.find(text)

        if (isCommand && cmdMatch != null) {
            val (command, arguments) = cmdMatch.destructured
            swingContext {
                bridge.addMessageJs("user", text)
                bridge.setLoadingJs(true)
                bridge.clearInputJs()
            }
            try {
                handleCommand(sid, command, arguments)
            } catch (e: Exception) {
                logger.error("Failed to execute command", e)
                swingContext {
                    bridge.addMessageJs("error", e.message ?: "Unknown error")
                    bridge.setLoadingJs(false)
                }
            }
        } else {
            swingContext {
                bridge.addMessageJs("user", text)
                bridge.startStreamingJs()
                bridge.clearInputJs()
            }
            try {
                withContext(Dispatchers.IO) {
                    client.promptAsync(
                        sessionId = sid,
                        request = SendMessageRequest(
                            agent = currentAgent.ifBlank { null },
                            parts = listOf(Part(type = "text", text = text)),
                        ),
                    )
                }
            } catch (e: Exception) {
                logger.error("Failed to send message", e)
                swingContext {
                    bridge.endStreamingJs()
                    isStreaming = false
                    bridge.addMessageJs("error", e.message ?: "Unknown error")
                    bridge.setLoadingJs(false)
                }
            }
        }
    }

    private suspend fun handleCommand(sid: String, command: String, arguments: String) {
        when (command) {
            "model" -> handleModelCommand(sid, arguments)
            "share" -> handleShareCommand(sid)
            "unshare" -> handleUnshareCommand(sid)
            "clear" -> handleClearCommand(sid)
            "undo" -> handleUndoCommand(sid)
            "redo" -> handleRedoCommand(sid)
            "compact" -> handleCompactCommand(sid)
            "fork" -> handleForkCommand(sid)
            "abort" -> handleAbortCommand(sid)
            "help" -> handleHelpCommand()
            else -> handleGenericCommand(sid, command, arguments)
        }
    }

    private suspend fun handleGenericCommand(sid: String, command: String, arguments: String) {
        logger.warn("[handleGenericCommand] /$command sid=$sid args='$arguments'")
        swingContext { bridge.startStreamingJs() }
        try {
            val response = withContext(Dispatchers.IO) {
                client.sendCommand(sid, command, arguments)
            }
            logger.warn("[handleGenericCommand] /$command response: parts=${response.parts.size}, info=${response.info}")
            if (response.parts.isNotEmpty() || response.info != null) {
                swingContext {
                    bridge.endStreamingJs()
                    isStreaming = false
                    renderResponseParts(response)
                    bridge.setLoadingJs(false)
                }
        } else {
            // HTTP response empty — rely on SSE stream events for rendering.
            isStreaming = true
            // Fallback: if no SSE events arrive within 15s, end streaming.
            scope.launch {
                    delay(15_000)
                    if (isStreaming) {
                        logger.warn("[handleGenericCommand] /$command SSE fallback timeout, ending stream")
                        swingContext {
                            bridge.endStreamingJs()
                            isStreaming = false
                            bridge.addMessageJs("assistant", "/$command completed (no stream response received)")
                            bridge.setLoadingJs(false)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            logger.error("[handleGenericCommand] /$command failed", e)
            swingContext {
                bridge.endStreamingJs()
                isStreaming = false
                bridge.addMessageJs("error", "/$command failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleShareCommand(sid: String) {
        try {
            val session = withContext(Dispatchers.IO) { client.shareSession(sid) }
            val shareUrl = session.share?.url ?: session.id
            withContext(Dispatchers.Main) {
                ShareLinkDialog(project, shareUrl).show()
            }
            swingContext {
                bridge.addSystemMessageJs("Session shared")
                bridge.setLoadingJs(false)
            }
        } catch (e: Exception) {
            logger.error("[handleShareCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/share failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleUnshareCommand(sid: String) {
        try {
            withContext(Dispatchers.IO) { client.unshareSession(sid) }
            swingContext {
                bridge.addSystemMessageJs("Share link removed")
                bridge.setLoadingJs(false)
            }
        } catch (e: Exception) {
            logger.error("[handleUnshareCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/unshare failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleClearCommand(sid: String) {
        swingContext { bridge.setLoadingJs(false) }
        try {
            val session = withContext(Dispatchers.IO) { client.createSession(CreateSessionRequest(title = project.name)) }
            currentSessionId = session.id
            swingContext {
                bridge.addSessionTabJs(session.id, session.title ?: project.name, false)
                bridge.setActiveSessionTabJs(session.id)
                bridge.clearMessagesJs()
                bridge.addSystemMessageJs("New session started")
            }
        } catch (e: Exception) {
            logger.error("[handleClearCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/clear failed: ${e.message ?: "Unknown error"}")
            }
        }
    }

    private suspend fun handleUndoCommand(sid: String) {
        val confirmed = withContext(Dispatchers.Main) {
            Messages.showOkCancelDialog(
                project,
                "Undo the last AI change? Any modifications from the last message will be reverted.",
                "OpenCode: /undo",
                "Undo", "Cancel",
                Messages.getWarningIcon(),
            ) == Messages.OK
        }
        if (!confirmed) {
            swingContext { bridge.setLoadingJs(false) }
            return
        }
        try {
            val messages = withContext(Dispatchers.IO) { client.getMessages(sid) }
            val lastAssistantMsg = messages.lastOrNull { it.info?.role == "assistant" }
            if (lastAssistantMsg?.info?.id != null) {
                withContext(Dispatchers.IO) { client.revertMessage(sid, lastAssistantMsg.info!!.id) }
                swingContext {
                    bridge.addSystemMessageJs("Last AI message reverted")
                    bridge.setLoadingJs(false)
                }
            } else {
                swingContext {
                    bridge.addSystemMessageJs("No assistant message to undo")
                    bridge.setLoadingJs(false)
                }
            }
        } catch (e: Exception) {
            logger.error("[handleUndoCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/undo failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleRedoCommand(sid: String) {
        try {
            withContext(Dispatchers.IO) { client.unrevertMessages(sid) }
            swingContext {
                bridge.addSystemMessageJs("Redone")
                bridge.setLoadingJs(false)
            }
        } catch (e: Exception) {
            logger.error("[handleRedoCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/redo failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleCompactCommand(sid: String) {
        try {
            withContext(Dispatchers.IO) { client.summarizeSession(sid) }
            swingContext {
                bridge.addSystemMessageJs("Conversation compacted")
                bridge.setLoadingJs(false)
            }
        } catch (e: Exception) {
            logger.error("[handleCompactCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/compact failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleForkCommand(sid: String) {
        try {
            val forked = withContext(Dispatchers.IO) { client.forkSession(sid) }
            currentSessionId = forked.id
            swingContext {
                bridge.addSessionTabJs(forked.id, forked.title ?: "Fork", true)
                bridge.setActiveSessionTabJs(forked.id)
                bridge.clearMessagesJs()
                bridge.addSystemMessageJs("Forked session")
                bridge.setLoadingJs(false)
            }
        } catch (e: Exception) {
            logger.error("[handleForkCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/fork failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleAbortCommand(sid: String) {
        try {
            withContext(Dispatchers.IO) { client.abortSession(sid) }
            swingContext {
                bridge.addSystemMessageJs("Generation aborted")
                bridge.setLoadingJs(false)
            }
        } catch (e: Exception) {
            logger.error("[handleAbortCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/abort failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private suspend fun handleHelpCommand() {
        var helpText = "Available commands:\n" +
            "/model [provider/model] — Show or change the current model\n" +
            "/share — Share the current session\n" +
            "/unshare — Remove shared link\n" +
            "/clear — Start a new session\n" +
            "/undo — Undo the last AI message\n" +
            "/redo — Redo the last undone message\n" +
            "/compact — Compact conversation history\n" +
            "/fork — Fork the current session\n" +
            "/abort — Abort current generation\n" +
            "/help — Show this help"
        try {
            val commands = withContext(Dispatchers.IO) { client.listCommands() }
            if (commands.isNotEmpty()) {
                helpText += "\n\nServer commands:\n" +
                    commands.joinToString("\n") { c ->
                        "/${c.name}${c.description?.let { " — $it" } ?: ""}"
                    }
            }
        } catch (_: Exception) { }
        swingContext {
            bridge.addMessageJs("assistant", helpText)
            bridge.setLoadingJs(false)
        }
    }

    private suspend fun handleModelCommand(sid: String, arguments: String) {
        logger.warn("[handleModelCommand] sid=$sid args='$arguments'")
        try {
            if (arguments.isNotBlank()) {
                val response = withContext(Dispatchers.IO) { client.sendCommand(sid, "model", arguments) }
                swingContext { renderResponseParts(response); bridge.setLoadingJs(false) }
                return
            }

            val providers = withContext(Dispatchers.IO) { client.getProviders() }
            val models = providers
                .flatMap { p -> p.models.values.filter { it.id != "default" }.map { m -> "${p.id}/${m.id} — ${m.name}" } }

            if (models.isEmpty()) {
                swingContext {
                    bridge.addSystemMessageJs("No models available")
                    bridge.setLoadingJs(false)
                }
                return
            }

            val selected: String? = withContext(Dispatchers.Main) {
                val dialog = ModelPickerDialog(project, models)
                if (!dialog.showAndGet()) null else dialog.selectedModel
            }

            if (selected != null) {
                val modelRef = selected.substringBefore(" —").trim()
                val response = withContext(Dispatchers.IO) { client.sendCommand(sid, "model", modelRef) }
                swingContext { renderResponseParts(response); bridge.setLoadingJs(false) }
            } else {
                swingContext { bridge.setLoadingJs(false) }
            }
        } catch (e: Exception) {
            logger.error("[handleModelCommand] failed", e)
            swingContext {
                bridge.addMessageJs("error", "/model failed: ${e.message ?: "Unknown error"}")
                bridge.setLoadingJs(false)
            }
        }
    }

    private fun renderResponseParts(response: MessageParts) {
        if (response.parts.isEmpty()) {
            bridge.addSystemMessageJs("Command completed")
            return
        }
        for (part in response.parts) {
            when (part.type) {
                "text" -> bridge.addMessageJs("assistant", part.text ?: "")
                "reasoning" -> bridge.addHtmlMessageJs("assistant",
                    "<div class='reasoning'>${escapeHtml(part.text ?: "")}</div>"
                )
                "tool" -> {
                    val toolName = part.tool ?: "?"
                    when (part.state?.status) {
                        "pending", "running" -> bridge.addHtmlMessageJs("assistant",
                            "<span class='tool-call'>[Tool: $toolName — running...]</span>"
                        )
                        "completed" -> {
                            val rs = part.state?.output?.take(500) ?: ""
                            bridge.addHtmlMessageJs("assistant",
                                "<details class='tool-result'><summary>Tool: $toolName</summary><pre>${escapeHtml(rs)}</pre></details>"
                            )
                        }
                        "error" -> bridge.addHtmlMessageJs("assistant",
                            "<span class='tool-error'>[Tool: $toolName failed: ${escapeHtml(part.state?.error ?: "unknown")}]</span>"
                        )
                        else -> bridge.addHtmlMessageJs("assistant",
                            "<span class='tool-call'>[Tool: $toolName]</span>"
                        )
                    }
                }
            }
        }
    }

    private suspend fun handleSwitchSession(id: String) {
        currentSessionId = id
        swingContext {
            bridge.clearMessagesJs()
            bridge.addSystemMessageJs("Switched to session")
        }
    }

    private suspend fun handlePermissionResponse(permissionId: String, response: String) {
        val sid = currentSessionId ?: return
        try {
            client.respondPermission(sid, permissionId, PermissionResponse(response = response))
        } catch (e: Exception) {
            logger.error("Failed to respond to permission", e)
        }
    }

    private suspend fun handleCreateSession() {
        try {
            val session = client.createSession(CreateSessionRequest())
            currentSessionId = session.id
            swingContext {
                bridge.addSessionTabJs(session.id, "Chat ${session.id.take(6)}", false)
                bridge.setActiveSessionTabJs(session.id)
                bridge.clearMessagesJs()
                bridge.addSystemMessageJs("New session created")
            }
        } catch (e: Exception) {
            logger.error("Failed to create session", e)
        }
    }

    fun showPermission(permissionId: String, tool: String, description: String) {
        bridge.showPermissionJs(permissionId, tool, description)
    }

    private fun loadProjectFiles(): List<String> {
        val base = project.basePath ?: return emptyList()
        val root = File(base)
        val files = mutableListOf<String>()
        collectFiles(root, root, files, depth = 3, maxDepth = 3, maxFiles = 200)
        return files
    }

    private fun collectFiles(base: File, dir: File, result: MutableList<String>, depth: Int, maxDepth: Int, maxFiles: Int) {
        if (depth <= 0 || result.size >= maxFiles) return
        val children = dir.listFiles() ?: return
        for (child in children.sortedBy { it.name }) {
            if (child.name.startsWith(".") || child.name == "node_modules" || child.name == "build" || child.name == "target" || child.name == "__pycache__") continue
            if (result.size >= maxFiles) return
            val rel = child.relativeTo(base).path.replace(File.separatorChar, '/')
            if (child.isFile) {
                result.add(rel)
            } else if (child.isDirectory) {
                result.add("$rel/")
                collectFiles(base, child, result, depth - 1, maxDepth, maxFiles)
            }
        }
    }

    override fun removeNotify() {
        super.removeNotify()
        eventHandler.removeListener(this)
        bridge.dispose()
        browser.dispose()
    }

    // ─── EventHandler.EventListener ────────────────

    override fun onMessagePartDelta(sessionId: String, messageId: String, partId: String, field: String, delta: String) {
        if (sessionId != currentSessionId) return
        SwingUtilities.invokeLater {
            if (!isStreaming) {
                logger.warn("[JcefChatPanel] SSE stream starting: sid=$sessionId mid=$messageId")
                bridge.startStreamingJs()
                isStreaming = true
            }
            if (field == "text") {
                bridge.appendStreamChunkJs(delta)
            }
        }
    }

    override fun onMessageUpdated(sessionId: String, info: MessageInfo) {
        if (sessionId != currentSessionId) return
        logger.warn("[JcefChatPanel] message.updated: sid=$sessionId role=${info.role} streaming=$isStreaming")
        if (info.role == "assistant" && isStreaming) {
            SwingUtilities.invokeLater {
                bridge.endStreamingJs()
                isStreaming = false
                bridge.setLoadingJs(false)
            }
        }
    }

    override fun onSessionStatus(sessionId: String, status: String) {
        if (sessionId != currentSessionId) return
        logger.warn("[JcefChatPanel] session.status: sid=$sessionId status=$status")
        SwingUtilities.invokeLater {
            when (status) {
                "busy" -> bridge.setLoadingJs(true)
                "idle" -> {
                    if (isStreaming) {
                        bridge.endStreamingJs()
                        isStreaming = false
                    }
                    bridge.setLoadingJs(false)
                }
            }
        }
    }

    override fun onPermissionAsked(permissionId: String, sessionId: String, tool: String, description: String) {
        if (sessionId != currentSessionId) return
        logger.warn("[JcefChatPanel] permission.asked: permId=$permissionId tool=$tool")
        SwingUtilities.invokeLater { bridge.showPermissionJs(permissionId, tool, description) }
    }

    companion object {
        private fun escapeHtml(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }
}

class ModelPickerDialog(
    project: Project,
    private val models: List<String>,
) : DialogWrapper(project, true) {

    private val list = JBList(models)
    private val scrollPane = JScrollPane(list)

    init {
        title = "Select Model"
        init()
    }

    override fun createCenterPanel(): JComponent {
        list.addListSelectionListener {
            isOKActionEnabled = list.selectedValue != null
        }
        if (models.isNotEmpty()) list.selectedIndex = 0
        scrollPane.preferredSize = Dimension(400, 280)
        return scrollPane
    }

    val selectedModel: String? get() =
        if (isOK) list.selectedValue else null
}

class ShareLinkDialog(
    project: Project,
    private val url: String,
) : DialogWrapper(project, true) {

    private val urlField = JTextField(url).apply {
        isEditable = false
        caretPosition = 0
    }
    private val copyBtn = JButton("Copy to Clipboard")

    init {
        title = "Share Session"
        init()
    }

    override fun createCenterPanel(): JComponent {
        val panel = JPanel(BorderLayout(8, 8))
        panel.add(JLabel("Share URL:"), BorderLayout.NORTH)
        panel.add(urlField, BorderLayout.CENTER)

        copyBtn.addActionListener {
            val sel = StringSelection(url)
            Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
            copyBtn.text = "Copied!"
        }
        val btnPanel = JPanel()
        btnPanel.add(copyBtn)
        panel.add(btnPanel, BorderLayout.SOUTH)

        panel.preferredSize = Dimension(500, 120)
        return panel
    }
}
