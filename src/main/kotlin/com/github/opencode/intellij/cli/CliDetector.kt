package com.github.opencode.intellij.cli

import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import java.io.File

@Service(Service.Level.PROJECT)
class CliDetector(private val project: Project) {

    private val logger = Logger.getInstance(CliDetector::class.java)

    data class CliInfo(
        val path: String,
        val version: String,
        val installed: Boolean,
    ) {
        val isValid: Boolean get() = installed
    }

    fun detect(): CliInfo? {
        return resolveEnvVar()
            ?: detectFromPath()
            ?: detectFromFixedPaths()
    }

    fun detectVersion(path: String): String? {
        return try {
            val proc = ProcessBuilder(path, "--version")
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
            output.trim().lines().firstOrNull { it.contains(Regex("\\d+\\.\\d+\\.\\d+")) }
                ?.let { Regex("\\d+\\.\\d+\\.\\d+").find(it)?.value }
        } catch (e: Exception) {
            logger.warn("Failed to detect opencode version at $path", e)
            null
        }
    }

    private fun resolveEnvVar(): CliInfo? {
        val envPath = System.getenv("OPENCODE_PATH") ?: return null
        val file = File(envPath)
        return if (file.exists() && file.canExecute()) {
            val version = detectVersion(envPath)
            if (version != null) CliInfo(envPath, version, true) else null
        } else null
    }

    private fun detectFromPath(): CliInfo? {
        val name = binaryName()
        val pathEnv = System.getenv("PATH") ?: return null
        for (dir in pathEnv.split(File.pathSeparator)) {
            val candidate = File(dir, name)
            if (candidate.exists() && candidate.canExecute()) {
                val version = detectVersion(candidate.absolutePath)
                if (version != null) return CliInfo(candidate.absolutePath, version, true)
            }
            // also try without extension on Windows
            val candidateExe = File(dir, "$name.cmd")
            if (candidateExe.exists()) {
                val version = detectVersion(candidateExe.absolutePath)
                if (version != null) return CliInfo(candidateExe.absolutePath, version, true)
            }
        }
        return null
    }

    private fun detectFromFixedPaths(): CliInfo? {
        val candidates = buildList {
            val home = System.getProperty("user.home")
            add("$home/.bun/bin/opencode")
            add("/opt/homebrew/bin/opencode")
            add("/usr/local/bin/opencode")
            add("$home/.local/bin/opencode")
            // Windows
            val localAppData = System.getenv("LOCALAPPDATA")
            if (localAppData != null) {
                add("$localAppData\\npm\\opencode.cmd")
            }
            val appData = System.getenv("APPDATA")
            if (appData != null) {
                add("$appData\\npm\\opencode.cmd")
            }
            // Chocolatey
            add("C:\\ProgramData\\chocolatey\\bin\\opencode.exe")
            // Scoop
            add("$home\\scoop\\shims\\opencode.exe")
        }

        for (candidate in candidates) {
            val file = File(candidate)
            if (file.exists()) {
                val version = detectVersion(file.absolutePath)
                if (version != null) return CliInfo(file.absolutePath, version, true)
            }
        }
        return null
    }

    companion object {
        private fun binaryName(): String {
            val os = System.getProperty("os.name").lowercase()
            return if (os.contains("win")) "opencode.exe" else "opencode"
        }
    }
}
