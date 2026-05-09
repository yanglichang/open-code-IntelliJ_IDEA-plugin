package com.github.opencode.intellij.cli

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.execution.process.ProcessIOExecutorService
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import java.util.concurrent.TimeUnit

@Service(Service.Level.PROJECT)
class CliInstaller(private val project: Project) {

    private val logger = Logger.getInstance(CliInstaller::class.java)

    enum class Step { DETECTING, INSTALLING, VERIFYING, DONE, FAILED }

    data class Progress(val step: Step, val message: String)

    fun install(onProgress: (Progress) -> Unit) {
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Installing OpenCode CLI", true) {
            override fun run(indicator: ProgressIndicator) {
                executeInstall(indicator, onProgress)
            }
        })
    }

    private fun executeInstall(indicator: ProgressIndicator, onProgress: (Progress) -> Unit) {
        indicator.isIndeterminate = true

        val pkgMgr = detectPackageManager() ?: run {
            onProgress(Progress(Step.FAILED, "No package manager found"))
            showManualInstallNotification()
            return
        }

        onProgress(Progress(Step.INSTALLING, "Installing via ${pkgMgr.name}..."))
        indicator.text = "Installing OpenCode CLI via ${pkgMgr.name}..."

        val result = executeInstallCommand(pkgMgr, indicator)
        if (!result) {
            onProgress(Progress(Step.FAILED, "Installation failed"))
            showManualInstallNotification()
            return
        }

        onProgress(Progress(Step.VERIFYING, "Verifying installation..."))
        indicator.text = "Verifying installation..."
        val cliDetector = project.getService(CliDetector::class.java)
        val info = cliDetector.detect()

        if (info != null && info.installed) {
            onProgress(Progress(Step.DONE, "OpenCode CLI ${info.version} installed"))
            ApplicationManager.getApplication().invokeLater {
                NotificationGroupManager.getInstance()
                    .getNotificationGroup("OpenCode")
                    .createNotification(
                        "OpenCode CLI ${info.version} installed successfully",
                        NotificationType.INFORMATION
                    )
                    .notify(project)
            }
        } else {
            onProgress(Progress(Step.FAILED, "Verification failed"))
            showManualInstallNotification()
        }
    }

    private fun detectPackageManager(): PackageManager? = candidates.firstOrNull {
        try {
            val proc = ProcessBuilder(it.detectCommand, it.detectFlag)
                .redirectErrorStream(true)
                .start()
            val exitCode = proc.waitFor()
            exitCode == 0
        } catch (_: Exception) {
            false
        }
    }

    private fun executeInstallCommand(pm: PackageManager, indicator: ProgressIndicator): Boolean {
        return try {
            val parts = pm.installCommand.split(" ")
            val cmd = GeneralCommandLine(parts)
            cmd.setWorkDirectory(project.basePath ?: System.getProperty("user.home"))

            val handler = CapturingProcessHandler(cmd)
            val output = handler.runProcess(TimeUnit.MINUTES.toMillis(3).toInt())
            output.exitCode == 0
        } catch (e: Exception) {
            logger.warn("Installation command failed", e)
            false
        }
    }

    private fun showManualInstallNotification() {
        ApplicationManager.getApplication().invokeLater {
            NotificationGroupManager.getInstance()
                .getNotificationGroup("OpenCode")
                .createNotification(
                    "OpenCode CLI could not be installed automatically",
                    "Please install manually: <a href=\"https://opencode.ai/download\">Download OpenCode</a>",
                    NotificationType.WARNING
                )
                .notify(project)
        }
    }

    private data class PackageManager(
        val name: String,
        val detectCommand: String,
        val detectFlag: String,
        val installCommand: String,
    )

    companion object {
        private val candidates = listOf(
            PackageManager("npm", "npm", "--version", "npm install -g opencode-ai"),
            PackageManager("bun", "bun", "--version", "bun install -g opencode-ai"),
            PackageManager("brew", "brew", "--version", "brew install anomalyco/tap/opencode"),
            PackageManager("choco", "choco", "--version", "choco install opencode -y"),
            PackageManager("scoop", "scoop", "--version", "scoop install opencode"),
        )
    }
}
