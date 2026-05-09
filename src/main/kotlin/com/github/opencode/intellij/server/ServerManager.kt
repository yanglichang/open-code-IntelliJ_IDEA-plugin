package com.github.opencode.intellij.server

import com.github.opencode.intellij.cli.CliDetector
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.KillableProcessHandler
import com.intellij.execution.process.ProcessAdapter
import com.intellij.execution.process.ProcessEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.security.SecureRandom

@Service(Service.Level.PROJECT)
class ServerManager(private val project: Project) {

    private val logger = Logger.getInstance(ServerManager::class.java)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    enum class State { STOPPED, STARTING, HEALTHY, UNHEALTHY, STOPPING }

    private val _state = MutableStateFlow(State.STOPPED)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    @Volatile private var processHandler: KillableProcessHandler? = null
    private var port: Int = -1
    private var password: String? = null
    private var restartCount = 0
    private val maxRestarts = 3

    val baseUrl: String get() = _serverUrl.value ?: "http://127.0.0.1:${port}"

    fun getPassword(): String? = password

    suspend fun start(cliPath: String): Result<String> = withContext(Dispatchers.IO) {
        logger.warn("[ServerManager] start: cliPath=$cliPath, currentState=${_state.value}")
        if (_state.value == State.HEALTHY) return@withContext Result.success(baseUrl)

        _state.value = State.STARTING
        port = findAvailablePort()
        password = generatePassword()
        logger.warn("[ServerManager] starting on port=$port")

        val cmd = GeneralCommandLine(cliPath, "serve", "--port", port.toString(), "--hostname", "127.0.0.1")
        cmd.withEnvironment("OPENCODE_SERVER_PASSWORD", password ?: "")
        // Ensure npm/bun global bin dirs are on PATH for the subprocess
        val currentPath = System.getenv("PATH") ?: ""
        val npmPrefix = System.getenv("APPDATA")?.let { "$it\\npm" } ?: ""
        val extraPath = listOfNotNull(
            npmPrefix.takeIf { it.isNotBlank() },
            System.getenv("USERPROFILE")?.let { "$it\\.bun\\bin" },
        ).joinToString(";")
        if (extraPath.isNotBlank()) {
            cmd.withEnvironment("PATH", "$extraPath;$currentPath")
        }
        val handler = KillableProcessHandler(cmd)

        handler.addProcessListener(object : ProcessAdapter() {
            override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                logger.warn("[opencode] ${event.text.trim()}")
            }

            override fun processTerminated(event: ProcessEvent) {
                if (_state.value == State.STOPPING) {
                    _state.value = State.STOPPED
                    return
                }
                logger.warn("[ServerManager] opencode process terminated unexpectedly, exitCode=${event.exitCode}")
                _state.value = State.UNHEALTHY
                attemptRestart(cliPath)
            }
        })

        handler.startNotify()
        processHandler = handler

        val url = "http://127.0.0.1:${port}"
        _serverUrl.value = url

        val healthy = awaitHealth(port, maxRetries = 20, delayMs = 500)
        logger.warn("[ServerManager] health check result: $healthy, port=$port")
        if (healthy) {
            _state.value = State.HEALTHY
            restartCount = 0
            Result.success(url)
        } else {
            _state.value = State.UNHEALTHY
            stop()
            Result.failure(IOException("Server health check failed"))
        }
    }

    suspend fun stop() {
        _state.value = State.STOPPING
        processHandler?.let {
            if (!it.isProcessTerminating && !it.isProcessTerminated) {
                it.killProcess()
            }
        }
        processHandler = null
        _state.value = State.STOPPED
        _serverUrl.value = null
    }

    suspend fun restart(cliPath: String): Result<String> {
        stop()
        delay(500)
        return start(cliPath)
    }

    private fun attemptRestart(cliPath: String) {
        if (restartCount >= maxRestarts) {
            logger.error("[ServerManager] max restart attempts ($maxRestarts) reached, giving up")
            return
        }
        restartCount++
        logger.warn("[ServerManager] attempting restart $restartCount/$maxRestarts")
        scope.launch {
            delay(1000 * restartCount.toLong())
            start(cliPath)
        }
    }

    private fun awaitHealth(port: Int, maxRetries: Int, delayMs: Long): Boolean {
        repeat(maxRetries) {
            if (checkHealth(port)) return true
            Thread.sleep(delayMs)
        }
        return false
    }

    private fun checkHealth(port: Int): Boolean {
        return try {
            val conn = URI("http://127.0.0.1:$port/global/health").toURL().openConnection() as HttpURLConnection
            conn.connectTimeout = 2000
            conn.readTimeout = 2000
            password?.let {
                val encoded = java.util.Base64.getEncoder().encodeToString("opencode:$it".toByteArray())
                conn.setRequestProperty("Authorization", "Basic $encoded")
            }
            val code = conn.responseCode
            logger.warn("[ServerManager] health check port=$port response=$code")
            code == 200
        } catch (e: Exception) {
            logger.warn("[ServerManager] health check port=$port failed: ${e.message}")
            false
        }
    }

    private fun findAvailablePort(): Int {
        for (p in 4096..4116) {
            try {
                ServerSocket(p).use { return p }
            } catch (_: IOException) {
                // port in use, try next
            }
        }
        return 4096
    }

    private fun generatePassword(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun getInstance(project: Project): ServerManager =
            project.getService(ServerManager::class.java)
    }
}
