package com.github.opencode.intellij.actions

import com.github.opencode.intellij.client.OpenCodeClientHolder
import com.github.opencode.intellij.ui.OpenCodeToolWindowFactory
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.wm.ToolWindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class InitProjectAction : AnAction() {
    private val logger = Logger.getInstance(InitProjectAction::class.java)
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val sessions = client.listSessions()
                val activeId = sessions.firstOrNull()?.id ?: return@launch
                client.initSession(activeId)
            } catch (ex: Exception) {
                logger.error("Init failed", ex)
            }
        }
    }
    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let {
            OpenCodeClientHolder.instance(it).client != null
        } == true
    }
}

class UndoAction : AnAction() {
    private val logger = Logger.getInstance(UndoAction::class.java)
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val sessions = client.listSessions()
                val activeId = sessions.firstOrNull()?.id ?: return@launch
                val msgs = client.getMessages(activeId)
                val lastAssistant = msgs.lastOrNull { it.info?.role == "assistant" } ?: return@launch
                client.revertMessage(activeId, lastAssistant.info!!.id)
            } catch (ex: Exception) {
                logger.error("Undo failed", ex)
            }
        }
    }
    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let {
            OpenCodeClientHolder.instance(it).client != null
        } == true
    }
}

class RedoAction : AnAction() {
    private val logger = Logger.getInstance(RedoAction::class.java)
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val sessions = client.listSessions()
                val activeId = sessions.firstOrNull()?.id ?: return@launch
                client.unrevertMessages(activeId)
            } catch (ex: Exception) {
                logger.error("Redo failed", ex)
            }
        }
    }
    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let {
            OpenCodeClientHolder.instance(it).client != null
        } == true
    }
}

class ShareSessionAction : AnAction() {
    private val logger = Logger.getInstance(ShareSessionAction::class.java)
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val sessions = client.listSessions()
                val activeId = sessions.firstOrNull()?.id ?: return@launch
                val session = client.shareSession(activeId)
                // Copy share URL to clipboard
                com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                    val url = "https://opencode.ai/s/${session.id}"
                    com.intellij.openapi.ide.CopyPasteManager.getInstance()
                        .setContents(java.awt.datatransfer.StringSelection(url))
                    com.intellij.notification.NotificationGroupManager.getInstance()
                        .getNotificationGroup("OpenCode")
                        .createNotification("Session shared! Link copied: $url", com.intellij.notification.NotificationType.INFORMATION)
                        .notify(project)
                }
            } catch (ex: Exception) {
                logger.error("Share failed", ex)
            }
        }
    }
    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let {
            OpenCodeClientHolder.instance(it).client != null
        } == true
    }
}

class NewChatAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow("OpenCode")
        toolWindow?.activate {
            // The JCEF panel will handle new session creation
        }
    }
    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let {
            OpenCodeClientHolder.instance(it).client != null
        } == true
    }
}
