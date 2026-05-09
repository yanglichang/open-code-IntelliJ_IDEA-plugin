package com.github.opencode.intellij.ui.jcef

import com.github.opencode.intellij.client.Agent
import com.github.opencode.intellij.client.OpenCodeClient
import com.github.opencode.intellij.client.SendMessageRequest
import com.github.opencode.intellij.client.Part
import com.github.opencode.intellij.client.CreateSessionRequest
import com.intellij.openapi.diagnostic.Logger
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefJSQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter
import java.util.concurrent.ConcurrentHashMap
import javax.swing.SwingUtilities

class ChatBridge(
    private val client: OpenCodeClient,
    private val scope: CoroutineScope,
    private val browser: JBCefBrowser,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val logger = Logger.getInstance(ChatBridge::class.java)

    private val callbacks = ConcurrentHashMap<String, ChatCallback>()

    private var sessionId: String? = null
    private var agentName: String = "build"
    private var jsQuery: JBCefJSQuery? = null

    interface ChatCallback {
        fun onSendMessage(text: String)
        fun onSwitchSession(sessionId: String)
        fun onSwitchAgent(agent: String)
        fun onPermissionResponse(permissionId: String, response: String)
        fun onCreateSession()
    }

    fun init(callback: ChatCallback) {
        callbacks["main"] = callback

        jsQuery = JBCefJSQuery.create(browser)
        jsQuery!!.addHandler { payload ->
            try {
                val data = unwrapPayload(payload)
                val obj = json.parseToJsonElement(data).jsonObject
                val method = obj["method"]?.jsonPrimitive?.content ?: return@addHandler null
                val args = obj["args"]?.jsonArray
                handleJsCall(method, args)
            } catch (e: Exception) {
                logger.error("[ChatBridge] Failed to handle JS call", e)
            }
            null
        }

        val html = javaClass.getResource("/opencode-chat/chat.html")?.readText()
            ?: "<html><body>Chat UI not found</body></html>"
        browser.loadHTML(html)

        browser.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadEnd(cefBrowser: CefBrowser?, frame: CefFrame?, httpStatusCode: Int) {
                if (frame != null && frame.isMain) {
                    injectBridge()
                }
            }
        }, browser.cefBrowser)
    }

    private fun injectBridge() {
        val callbackJs = jsQuery?.inject("payload") ?: return
        logger.warn("[ChatBridge] Injecting bridge, callback JS: $callbackJs")
        val js = "window.javaBridge = function(payload) { $callbackJs };"
        SwingUtilities.invokeLater {
            browser.cefBrowser.executeJavaScript(js, browser.cefBrowser.url, 0)
        }
    }

    private fun unwrapPayload(payload: String): String {
        return try {
            val wrapper = json.parseToJsonElement(payload).jsonObject
            wrapper["payload"]?.jsonPrimitive?.content ?: payload
        } catch (_: Exception) {
            payload
        }
    }

    fun dispose() {
        jsQuery?.dispose()
    }

    private fun handleJsCall(method: String, args: kotlinx.serialization.json.JsonArray?) {
        logger.warn("[ChatBridge] JS → Java: method=$method, args=$args")
        val cb = callbacks["main"] ?: run {
            logger.warn("[ChatBridge] No callback registered!")
            return
        }
        when (method) {
            "sendMessage" -> {
                val text = args?.getOrNull(0)?.jsonPrimitive?.content ?: return
                cb.onSendMessage(text)
            }
            "switchSession" -> {
                val id = args?.getOrNull(0)?.jsonPrimitive?.content ?: return
                cb.onSwitchSession(id)
            }
            "switchAgent" -> {
                val agent = args?.getOrNull(0)?.jsonPrimitive?.content ?: return
                cb.onSwitchAgent(agent)
            }
            "permissionResponse" -> {
                val permId = args?.getOrNull(0)?.jsonPrimitive?.content ?: return
                val response = args?.getOrNull(1)?.jsonPrimitive?.content ?: return
                cb.onPermissionResponse(permId, response)
            }
            "createSession" -> {
                cb.onCreateSession()
            }
        }
    }

    // ─── JS Call Methods (Kotlin → JS) ──────────

    fun addMessageJs(role: String, content: String) {
        execJs("window.addMessage('$role', '${escapeJs(content)}')")
    }

    fun addSystemMessageJs(text: String) {
        execJs("window.addSystemMessage('${escapeJs(text)}')")
    }

    fun startStreamingJs() {
        execJs("window.startStreaming()")
    }

    fun appendStreamChunkJs(chunk: String) {
        execJs("window.appendStreamChunk('${escapeJs(chunk)}')")
    }

    fun endStreamingJs() {
        execJs("window.endStreaming()")
    }

    fun showPermissionJs(id: String, tool: String, description: String) {
        execJs("window.showPermission('${escapeJs(id)}', '${escapeJs(tool)}', '${escapeJs(description)}')")
    }

    fun setLoadingJs(loading: Boolean) {
        execJs("window.setLoading($loading)")
    }

    fun clearInputJs() {
        execJs("window.clearInput()")
    }

    fun clearMessagesJs() {
        execJs("window.clearMessages()")
    }

    fun addSessionTabJs(id: String, title: String, indent: Boolean) {
        execJs("window.addSessionTab('${escapeJs(id)}', '${escapeJs(title)}', $indent)")
    }

    fun removeSessionTabJs(id: String) {
        execJs("window.removeSessionTab('${escapeJs(id)}')")
    }

    fun setActiveSessionTabJs(id: String) {
        execJs("window.setActiveSessionTab('${escapeJs(id)}')")
    }

fun setAgentsJs(agents: List<Agent>) {
        val agentsJson = agents.joinToString(",", "[", "]") {
            """{"name":"${escapeJs(it.name)}","description":"${escapeJs(it.description ?: "")}"}"""
        }
        execJs("window.setAgents($agentsJson)")
    }

    fun addHtmlMessageJs(role: String, html: String) {
        execJs("window.addHtmlMessage('$role', '${escapeJs(html)}')")
    }

    fun setFilesAutocomplete(files: List<String>) {
        val json = files.joinToString(",", "[", "]") { "\"${escapeJs(it)}\"" }
        execJs("window.setFilesForAutocomplete($json)")
    }

    fun setCommandsAutocomplete(commands: List<String>) {
        val json = commands.joinToString(",", "[", "]") { "\"${escapeJs(it)}\"" }
        execJs("window.setCommandsForAutocomplete($json)")
    }

    private fun execJs(code: String) {
        SwingUtilities.invokeLater {
            browser.cefBrowser.executeJavaScript(code, browser.cefBrowser.url, 0)
        }
    }

    private fun escapeJs(s: String): String = s
        .replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
}
