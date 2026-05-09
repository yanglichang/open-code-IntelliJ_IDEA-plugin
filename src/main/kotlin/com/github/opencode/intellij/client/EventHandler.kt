package com.github.opencode.intellij.client

import com.intellij.openapi.diagnostic.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class EventHandler(
    private val client: OpenCodeClient,
    private val scope: CoroutineScope,
) {
    private val logger = Logger.getInstance(EventHandler::class.java)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val listeners = mutableListOf<EventListener>()
    private var listenJob: Job? = null
    private var consecutiveErrors = 0
    private val maxQuickRetries = 5

    interface EventListener {
        fun onMessageUpdated(sessionId: String, info: MessageInfo) {}
        fun onMessagePartUpdated(sessionId: String, part: Part) {}
        fun onMessagePartDelta(sessionId: String, messageId: String, partId: String, field: String, delta: String) {}
        fun onSessionUpdated(sessionId: String, session: Session) {}
        fun onSessionCreated(sessionId: String, session: Session) {}
        fun onSessionStatus(sessionId: String, status: String) {}
        fun onSessionCompacted(sessionId: String) {}
        fun onPermissionAsked(permissionId: String, sessionId: String, tool: String, description: String) {}
        fun onPermissionReplied(sessionId: String, requestID: String) {}
    }

    fun addListener(listener: EventListener) {
        logger.warn("[EventHandler] addListener: ${listener::class.simpleName}, total=${listeners.size + 1}")
        listeners.add(listener)
    }

    fun removeListener(listener: EventListener) {
        logger.warn("[EventHandler] removeListener: ${listener::class.simpleName}, total=${listeners.size - 1}")
        listeners.remove(listener)
    }

    fun startListening() {
        logger.warn("[EventHandler] startListening (consecutiveErrors=$consecutiveErrors)")
        listenJob?.cancel()
        listenJob = scope.launch {
            logger.warn("[EventHandler] subscribing to SSE event stream")
            client.eventStream()
                .onEach { raw -> handleRawEvent(raw) }
                .catch { e ->
                    val isTimeout = e.message?.contains("timeout", ignoreCase = true) == true
                    logger.warn("[EventHandler] SSE stream error: ${e.message}, isTimeout=$isTimeout")
                    if (isTimeout) {
                        // Timeouts are expected for long-lived SSE streams; reconnect immediately
                        delay(1000L)
                        startListening()
                    } else if (consecutiveErrors < maxQuickRetries) {
                        consecutiveErrors++
                        delay(2000L * consecutiveErrors)
                        startListening()
                    } else {
                        logger.error("[EventHandler] SSE reconnect failed $consecutiveErrors times, giving up")
                    }
                }
                .launchIn(scope)
        }
    }

    fun stopListening() {
        logger.warn("[EventHandler] stopListening")
        listenJob?.cancel()
        listenJob = null
    }

    private fun handleRawEvent(raw: String) {
        consecutiveErrors = 0
        try {
            val obj = json.parseToJsonElement(raw).jsonObject
            val type = obj["type"]?.jsonPrimitive?.content ?: return
            val properties = obj["properties"]?.jsonObject ?: return
            logger.warn("[EventHandler] event: type=$type")

            when (type) {
                "message.updated" -> handleMessageUpdated(properties)
                "message.part.updated" -> handleMessagePartUpdated(properties)
                "message.part.delta" -> handleMessagePartDelta(properties)
                "session.created" -> handleSessionCreated(properties)
                "session.updated" -> handleSessionUpdated(properties)
                "session.status" -> handleSessionStatus(properties)
                "session.compacted" -> handleSessionCompacted(properties)
                "permission.asked" -> handlePermissionAsked(properties)
                "permission.replied" -> handlePermissionReplied(properties)
            }
        } catch (e: Exception) {
            logger.warn("[EventHandler] Failed to parse event: ${e.message}")
        }
    }

    private fun handleMessageUpdated(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val infoObj = props["info"]?.jsonObject ?: return
        val info = try { json.decodeFromJsonElement(MessageInfo.serializer(), infoObj) } catch (_: Exception) { return }
        logger.warn("[EventHandler] message.updated: sid=$sessionId role=${info.role}")
        listeners.forEach { it.onMessageUpdated(sessionId, info) }
    }

    private fun handleMessagePartUpdated(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val partObj = props["part"]?.jsonObject ?: return
        val part = try { json.decodeFromJsonElement(Part.serializer(), partObj) } catch (_: Exception) { return }
        logger.warn("[EventHandler] message.part.updated: sid=$sessionId partType=${part.type}")
        listeners.forEach { it.onMessagePartUpdated(sessionId, part) }
    }

    private fun handleMessagePartDelta(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val messageId = props["messageID"]?.jsonPrimitive?.content ?: return
        val partId = props["partID"]?.jsonPrimitive?.content ?: return
        val field = props["field"]?.jsonPrimitive?.content ?: return
        val delta = props["delta"]?.jsonPrimitive?.content ?: return
        listeners.forEach { it.onMessagePartDelta(sessionId, messageId, partId, field, delta) }
    }

    private fun handleSessionCreated(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val infoObj = props["info"]?.jsonObject ?: return
        val session = try { json.decodeFromJsonElement(Session.serializer(), infoObj) } catch (_: Exception) { return }
        logger.warn("[EventHandler] session.created: sid=$sessionId title=${session.title}")
        listeners.forEach { it.onSessionCreated(sessionId, session) }
    }

    private fun handleSessionUpdated(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val infoObj = props["info"]?.jsonObject ?: return
        val session = try { json.decodeFromJsonElement(Session.serializer(), infoObj) } catch (_: Exception) { return }
        listeners.forEach { it.onSessionUpdated(sessionId, session) }
    }

    private fun handleSessionStatus(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val statusObj = props["status"]?.jsonObject ?: return
        val status = statusObj["status"]?.jsonPrimitive?.content ?: return
        logger.warn("[EventHandler] session.status: sid=$sessionId status=$status")
        listeners.forEach { it.onSessionStatus(sessionId, status) }
    }

    private fun handleSessionCompacted(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        logger.warn("[EventHandler] session.compacted: sid=$sessionId")
        listeners.forEach { it.onSessionCompacted(sessionId) }
    }

    private fun handlePermissionAsked(props: JsonObject) {
        val permissionId = props["permissionID"]?.jsonPrimitive?.content ?: return
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val tool = props["tool"]?.jsonPrimitive?.content ?: "unknown"
        val description = props["description"]?.jsonPrimitive?.content ?: tool
        logger.warn("[EventHandler] permission.asked: permId=$permissionId tool=$tool sid=$sessionId")
        listeners.forEach { it.onPermissionAsked(permissionId, sessionId, tool, description) }
    }

    private fun handlePermissionReplied(props: JsonObject) {
        val sessionId = props["sessionID"]?.jsonPrimitive?.content ?: return
        val requestID = props["requestID"]?.jsonPrimitive?.content ?: return
        logger.warn("[EventHandler] permission.replied: sid=$sessionId reqId=$requestID")
        listeners.forEach { it.onPermissionReplied(sessionId, requestID) }
    }
}