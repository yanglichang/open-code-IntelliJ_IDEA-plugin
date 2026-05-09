package com.github.opencode.intellij.client

import com.intellij.openapi.diagnostic.Logger
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.utils.io.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class OpenCodeClient(private val baseUrl: String, private val password: String? = null) {

    private val logger = Logger.getInstance(OpenCodeClient::class.java)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val client = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(json)
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 300_000
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 300_000
        }
        defaultRequest {
            contentType(ContentType.Application.Json)
            password?.let {
                header(HttpHeaders.Authorization, "Basic " +
                    java.util.Base64.getEncoder().encodeToString("opencode:$it".toByteArray()))
            }
        }
    }

    fun close() {
        client.close()
    }

    // ─── Global ────────────────────────────────────────────

    suspend fun health(): HealthResponse =
        client.get("$baseUrl/global/health").body()

    // ─── Sessions ──────────────────────────────────────────

    suspend fun listSessions(): List<Session> =
        client.get("$baseUrl/session").body()

    suspend fun getSession(id: String): Session =
        client.get("$baseUrl/session/$id").body()

    suspend fun createSession(request: CreateSessionRequest): Session =
        client.post("$baseUrl/session") {
            setBody(request)
        }.body()

    suspend fun deleteSession(id: String): Boolean =
        client.delete("$baseUrl/session/$id").body()

    suspend fun updateSession(id: String, title: String): Session =
        client.patch("$baseUrl/session/$id") {
            setBody(mapOf("title" to title))
        }.body()

    suspend fun getSessionChildren(id: String): List<Session> =
        client.get("$baseUrl/session/$id/children").body()

    suspend fun forkSession(id: String, messageId: String? = null): Session =
        client.post("$baseUrl/session/$id/fork") {
            setBody(buildJsonObject {
                messageId?.let { put("messageID", JsonPrimitive(it)) }
            })
        }.body()

    suspend fun abortSession(id: String): Boolean =
        client.post("$baseUrl/session/$id/abort").body()

    suspend fun shareSession(id: String): Session =
        client.post("$baseUrl/session/$id/share").body()

    suspend fun unshareSession(id: String): Session =
        client.delete("$baseUrl/session/$id/share").body()

    suspend fun initSession(id: String, model: ModelRef? = null): Boolean =
        client.post("$baseUrl/session/$id/init") {
            setBody(buildJsonObject {
                model?.let {
                    put("providerID", JsonPrimitive(it.providerId))
                    put("modelID", JsonPrimitive(it.modelId))
                }
            })
        }.body()

    suspend fun revertMessage(sessionId: String, messageId: String): Boolean =
        client.post("$baseUrl/session/$sessionId/revert") {
            setBody(mapOf("messageID" to messageId))
        }.body()

    suspend fun unrevertMessages(sessionId: String): Boolean =
        client.post("$baseUrl/session/$sessionId/unrevert").body()

    suspend fun summarizeSession(sessionId: String, providerId: String? = null, modelId: String? = null): Boolean =
        client.post("$baseUrl/session/$sessionId/summarize") {
            val body = mutableMapOf<String, String>()
            providerId?.let { body["providerID"] = it }
            modelId?.let { body["modelID"] = it }
            if (body.isNotEmpty()) setBody(body) else setBody(emptyMap<String, String>())
        }.body()

    suspend fun getSessionDiff(sessionId: String, messageId: String? = null): List<FileDiff> =
        client.get("$baseUrl/session/$sessionId/diff") {
            messageId?.let { parameter("messageID", it) }
        }.body()

    suspend fun respondPermission(sessionId: String, permissionId: String, response: PermissionResponse): Boolean =
        client.post("$baseUrl/session/$sessionId/permissions/$permissionId") {
            setBody(response)
        }.body()

    // ─── Messages ──────────────────────────────────────────

    suspend fun getMessages(sessionId: String): List<MessageParts> =
        client.get("$baseUrl/session/$sessionId/message").body()

    suspend fun getMessage(sessionId: String, messageId: String): MessageParts =
        client.get("$baseUrl/session/$sessionId/message/$messageId").body()

    suspend fun sendMessage(sessionId: String, request: SendMessageRequest): MessageParts =
        client.post("$baseUrl/session/$sessionId/message") {
            setBody(request)
        }.body()

    suspend fun promptAsync(sessionId: String, request: SendMessageRequest) {
        client.post("$baseUrl/session/$sessionId/prompt_async") {
            setBody(request)
        }
    }

    suspend fun sendCommand(sessionId: String, command: String, args: String = ""): MessageParts {
        val response = client.post("$baseUrl/session/$sessionId/command") {
            setBody(ExecuteCommandRequest(command = command, arguments = args))
        }
        logger.warn("[OpenCodeClient] sendCommand /$command: status=${response.status.value}")
        return response.body()
    }

    suspend fun runShell(sessionId: String, command: String): MessageParts =
        client.post("$baseUrl/session/$sessionId/shell") {
            setBody(mapOf("command" to command))
        }.body()

    // ─── Files ─────────────────────────────────────────────

    suspend fun searchText(pattern: String): List<FileMatch> =
        client.get("$baseUrl/find") {
            parameter("pattern", pattern)
        }.body()

    suspend fun searchFiles(
        query: String,
        type: String? = null,
        directory: String? = null,
        limit: Int? = null,
    ): List<String> =
        client.get("$baseUrl/find/file") {
            parameter("query", query)
            type?.let { parameter("type", it) }
            directory?.let { parameter("directory", it) }
            limit?.let { parameter("limit", it) }
        }.body()

    suspend fun searchSymbols(query: String): List<Symbol> =
        client.get("$baseUrl/find/symbol") {
            parameter("query", query)
        }.body()

    suspend fun readFile(path: String): FileContent =
        client.get("$baseUrl/file/content") {
            parameter("path", path)
        }.body()

    suspend fun listFiles(path: String): List<FileNode> =
        client.get("$baseUrl/file") {
            parameter("path", path)
        }.body()

    suspend fun fileStatus(): List<com.github.opencode.intellij.client.FileNode> =
        client.get("$baseUrl/file/status").body()

    // ─── Project ───────────────────────────────────────────

    suspend fun listProjects(): List<Project> =
        client.get("$baseUrl/project").body()

    suspend fun currentProject(): Project =
        client.get("$baseUrl/project/current").body()

    suspend fun currentPath(): PathInfo =
        client.get("$baseUrl/path").body()

    suspend fun vcsInfo(): VcsInfo =
        client.get("$baseUrl/vcs").body()

    // ─── Config ────────────────────────────────────────────

    suspend fun getConfig(): ConfigInfo =
        client.get("$baseUrl/config").body()

    suspend fun getProviders(): List<Provider> =
        client.get("$baseUrl/config/providers").body<ProvidersResponse>().providers

    // ─── Agents ────────────────────────────────────────────

    suspend fun listAgents(): List<Agent> =
        client.get("$baseUrl/agent").body()

    // ─── Commands ──────────────────────────────────────────

    suspend fun listCommands(): List<CommandInfo> =
        client.get("$baseUrl/command").body()

    // ─── LSP / MCP ─────────────────────────────────────────

    suspend fun lspStatus(): List<LspStatus> =
        client.get("$baseUrl/lsp").body()

    suspend fun mcpStatus(): Map<String, McpStatus> =
        client.get("$baseUrl/mcp").body()

    // ─── Events (SSE) ──────────────────────────────────────

    fun eventStream(): Flow<String> = flow {
        client.prepareGet("$baseUrl/event") {
            headers { append(HttpHeaders.Accept, "text/event-stream") }
        }.execute { response ->
            val channel: ByteReadChannel = response.bodyAsChannel()
            val buffer = StringBuilder()
            while (!channel.isClosedForRead) {
                val line = channel.readUTF8Line() ?: break
                if (line.startsWith("data: ")) {
                    val data = line.removePrefix("data: ")
                    if (data.isNotEmpty()) {
                        emit(data)
                        buffer.clear()
                    }
                } else if (line.isEmpty() && buffer.isNotEmpty()) {
                    buffer.clear()
                } else if (line.startsWith("event: ")) {
                    // track event type if needed
                }
            }
        }
    }
}
