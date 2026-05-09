package com.github.opencode.intellij.ui.permission

import com.github.opencode.intellij.client.OpenCodeClient
import com.github.opencode.intellij.client.PermissionResponse
import com.intellij.openapi.diagnostic.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PermissionHandler(
    private val client: OpenCodeClient,
    private val scope: CoroutineScope,
) {
    private val logger = Logger.getInstance(PermissionHandler::class.java)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    interface Listener {
        fun onPermissionRequest(
            permissionId: String,
            sessionId: String,
            tool: String,
            description: String,
        )
    }

    private val listeners = mutableListOf<Listener>()

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun startListening() {
        client.eventStream()
            .onEach { raw ->
                try {
                    val obj = json.parseToJsonElement(raw).jsonObject
                    val type = obj["type"]?.jsonPrimitive?.content ?: return@onEach
                    val properties = obj["properties"]?.jsonObject ?: return@onEach

                    if (type == "permission.asked") {
                        val permissionId = properties["permissionID"]?.jsonPrimitive?.content ?: return@onEach
                        val sessionId = properties["sessionID"]?.jsonPrimitive?.content ?: return@onEach
                        val tool = properties["tool"]?.jsonPrimitive?.content ?: "unknown"
                        val description = properties["description"]?.jsonPrimitive?.content ?: tool

                        listeners.forEach {
                            it.onPermissionRequest(permissionId, sessionId, tool, description)
                        }
                    }
                } catch (_: Exception) {
                    // skip unparseable events
                }
            }
            .catch { logger.warn("SSE stream error", it) }
            .launchIn(scope)
    }

    fun respond(sessionId: String, permissionId: String, allow: Boolean) {
        scope.launch {
            try {
                client.respondPermission(
                    sessionId,
                    permissionId,
                    PermissionResponse(response = if (allow) "allow" else "deny")
                )
            } catch (e: Exception) {
                logger.error("Failed to respond to permission", e)
            }
        }
    }
}
