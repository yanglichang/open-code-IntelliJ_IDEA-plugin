package com.github.opencode.intellij.actions

import com.github.opencode.intellij.client.OpenCodeClient
import com.github.opencode.intellij.client.OpenCodeClientHolder
import com.github.opencode.intellij.client.Part
import com.github.opencode.intellij.client.SendMessageRequest
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.wm.ToolWindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

abstract class OpenCodeEditorAction(
    private val promptTemplate: String,
) : AnAction() {

    protected val logger = Logger.getInstance(this::class.java)

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR)
        val file = e.getData(CommonDataKeys.PSI_FILE)

        val filePath = file?.virtualFile?.path ?: ""
        val selectedText = editor?.selectionModel?.selectedText
        val context = buildString {
            if (!filePath.isBlank()) append("File: $filePath\n")
            if (!selectedText.isNullOrBlank()) append("```\n$selectedText\n```\n")
        }

        val prompt = promptTemplate.replace("{context}", context)
            .replace("{file}", filePath)

        val client = OpenCodeClientHolder.instance(project).client
        if (client == null) {
            logger.warn("OpenCode client not available")
            return
        }

        ensureToolWindowOpen(project)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val sessions = client.listSessions()
                val activeId = sessions.firstOrNull()?.id
                    ?: client.createSession(
                        com.github.opencode.intellij.client.CreateSessionRequest(title = project.name)
                    ).id

                client.sendMessage(
                    activeId,
                    SendMessageRequest(parts = listOf(Part(type = "text", text = prompt)))
                )
            } catch (ex: Exception) {
                logger.error("Failed to send prompt", ex)
            }
        }
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        val client = project?.let { OpenCodeClientHolder.instance(it).client }
        val editor = e.getData(CommonDataKeys.EDITOR)
        val hasSelection = editor?.selectionModel?.hasSelection() == true
        e.presentation.isEnabled = client != null && hasSelection
    }

    private fun ensureToolWindowOpen(project: com.intellij.openapi.project.Project) {
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow("OpenCode")
        toolWindow?.activate(null)
    }
}
