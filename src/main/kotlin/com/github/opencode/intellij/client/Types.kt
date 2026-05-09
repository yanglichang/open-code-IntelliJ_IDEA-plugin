package com.github.opencode.intellij.client

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class HealthResponse(
    val healthy: Boolean,
    val version: String,
)

@Serializable
data class Session(
    val id: String,
    val title: String? = null,
    @SerialName("parentID")
    val parentId: String? = null,
    @SerialName("createdAt")
    val createdAt: String? = null,
    @SerialName("updatedAt")
    val updatedAt: String? = null,
    val share: SessionShare? = null,
)

@Serializable
data class SessionShare(
    val url: String,
)

@Serializable
data class Project(
    val id: String,
    val name: String,
    val path: String,
)

@Serializable
data class PathInfo(
    val path: String,
    val worktree: String? = null,
    val directory: String? = null,
)

@Serializable
data class Agent(
    val name: String,
    val description: String? = null,
    val mode: String? = null,
    val hidden: Boolean = false,
)

@Serializable
data class ProvidersResponse(
    val providers: List<Provider> = emptyList(),
)

@Serializable
data class Provider(
    val id: String,
    val name: String,
    val models: Map<String, ModelInfo> = emptyMap(),
    val configured: Boolean = false,
)

@Serializable
data class ModelInfo(
    val id: String,
    val name: String,
)

@Serializable
data class Part(
    val type: String,
    val text: String? = null,
    val tool: String? = null,
    @SerialName("callID")
    val callID: String? = null,
    val state: ToolState? = null,
)

@Serializable
data class ToolState(
    val status: String,
    val input: JsonElement? = null,
    val output: String? = null,
    val error: String? = null,
    val raw: String? = null,
)

@Serializable
data class MessageInfo(
    val id: String,
    val role: String,
    @SerialName("sessionID")
    val sessionId: String,
    @SerialName("createdAt")
    val createdAt: String? = null,
    val agent: String? = null,
    val model: ModelRef? = null,
)

@Serializable
data class MessageParts(
    val info: MessageInfo? = null,
    val parts: List<Part> = emptyList(),
)

@Serializable
data class ModelRef(
    @SerialName("providerID")
    val providerId: String,
    @SerialName("modelID")
    val modelId: String,
)

@Serializable
data class SendMessageRequest(
    val agent: String? = null,
    val model: ModelRef? = null,
    val parts: List<Part>,
    val noReply: Boolean = false,
    @SerialName("messageID")
    val messageId: String? = null,
)

@Serializable
data class CreateSessionRequest(
    val title: String? = null,
    @SerialName("parentID")
    val parentId: String? = null,
)

@Serializable
data class ExecuteCommandRequest(
    val command: String,
    val arguments: String = "",
    val agent: String? = null,
    val model: String? = null,
)

@Serializable
data class PermissionResponse(
    val response: String,
    val remember: Boolean = false,
)

@Serializable
data class FileMatch(
    val path: String,
    val lines: String? = null,
    @SerialName("line_number")
    val lineNumber: Int? = null,
    @SerialName("absolute_offset")
    val absoluteOffset: Int? = null,
    val submatches: List<JsonElement> = emptyList(),
)

@Serializable
data class FileContent(
    val type: String? = null,
    val content: String? = null,
    val path: String? = null,
)

@Serializable
data class FileNode(
    val name: String,
    val path: String,
    val type: String,
    val children: List<FileNode> = emptyList(),
)

@Serializable
data class Symbol(
    val name: String,
    val kind: String,
    val path: String,
    val line: Int? = null,
)

@Serializable
data class VcsInfo(
    val name: String,
    val rootDir: String? = null,
    val branch: String? = null,
    val status: String? = null,
)

@Serializable
data class Todo(
    val id: String,
    val content: String,
    val status: String,
    val priority: String? = null,
)

@Serializable
data class CommandInfo(
    val name: String,
    val description: String? = null,
)

@Serializable
data class ConfigInfo(
    val model: ModelRef? = null,
    val permissions: JsonObject? = null,
)

@Serializable
data class LspStatus(
    val name: String,
    val status: String,
    val language: String? = null,
)

@Serializable
data class McpStatus(
    val name: String,
    val status: String,
)

@Serializable
data class SessionStatus(
    val status: String,
    val error: String? = null,
)

@Serializable
data class FileDiff(
    val path: String,
    val type: String? = null,
    val content: String? = null,
)
