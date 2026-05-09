package com.github.opencode.intellij.actions

import com.github.opencode.intellij.client.FileDiff
import com.github.opencode.intellij.client.OpenCodeClientHolder
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.diff.DiffContentFactory
import com.intellij.openapi.fileEditor.FileDocumentManager
import kotlinx.coroutines.runBlocking
import java.io.File

class ShowDiffAction : AnAction() {

    private val logger = Logger.getInstance(ShowDiffAction::class.java)

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return

        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Loading diff...", true) {
            override fun run(indicator: ProgressIndicator) {
                try {
                    val sessions = runBlocking { client.listSessions() }
                    val activeSession = sessions.firstOrNull() ?: return
                    val diffs = runBlocking { client.getSessionDiff(activeSession.id) }

                    if (diffs.isEmpty()) {
                        com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                            com.intellij.notification.NotificationGroupManager.getInstance()
                                .getNotificationGroup("OpenCode")
                                .createNotification("No changes to display", com.intellij.notification.NotificationType.INFORMATION)
                                .notify(project)
                        }
                        return
                    }

                    diffs.forEach { diff -> showSingleDiff(project, diff) }
                } catch (ex: Exception) {
                    logger.error("Failed to load diff", ex)
                }
            }
        })
    }

    private fun showSingleDiff(project: Project, diff: FileDiff) {
        val path = diff.path ?: return
        val file = File(project.basePath, path)
        if (!file.exists()) return

        val vf = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file) ?: return

        com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
            val document = FileDocumentManager.getInstance().getDocument(vf) ?: return@invokeLater
            val before = document.text
            val after = applyDiffPatch(before, diff.content ?: "")

            val beforeContent = DiffContentFactory.getInstance().create(project, before)
            val afterContent = DiffContentFactory.getInstance().create(project, after)
            val req = SimpleDiffRequest("Diff: $path", beforeContent, afterContent, "$path (original)", "$path (changed)")
            DiffManager.getInstance().showDiff(project, req)
        }
    }

    private fun applyDiffPatch(original: String, patch: String): String {
        val result = StringBuilder()
        val origLines = original.lines()
        val patchLines = patch.lines()
        var origIdx = 0
        var patchIdx = 0

        while (patchIdx < patchLines.size) {
            val line = patchLines[patchIdx]
            when {
                line.startsWith("@@") -> {
                    while (origIdx < origLines.size) {
                        result.appendLine(origLines[origIdx])
                        origIdx++
                    }
                    patchIdx++
                }
                line.startsWith("+") -> {
                    result.appendLine(line.removePrefix("+"))
                    patchIdx++
                }
                line.startsWith("-") -> {
                    origIdx++
                    patchIdx++
                }
                line.startsWith(" ") -> {
                    result.appendLine(origLines.getOrElse(origIdx) { "" })
                    origIdx++
                    patchIdx++
                }
                else -> {
                    patchIdx++
                }
            }
        }
        return result.toString()
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        e.presentation.isEnabled = project != null &&
            OpenCodeClientHolder.instance(project).client != null
    }
}
