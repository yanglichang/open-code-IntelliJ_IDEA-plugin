package com.github.opencode.intellij

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.wm.ToolWindowManager

class OpenCodeStartupActivity : ProjectActivity {

    override suspend fun execute(project: Project) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("OpenCode")
            .createNotification(
                "OpenCode plugin loaded. Click 'OpenCode' in the bottom toolbar to start.",
                NotificationType.INFORMATION
            )
            .notify(project)

        // Ensure tool window is registered and visible
        val tw = ToolWindowManager.getInstance(project).getToolWindow("OpenCode")
        tw?.show()
    }
}
