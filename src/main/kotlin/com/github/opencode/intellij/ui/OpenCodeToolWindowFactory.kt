package com.github.opencode.intellij.ui

import com.github.opencode.intellij.client.EventHandler
import com.github.opencode.intellij.client.OpenCodeClient
import com.github.opencode.intellij.client.OpenCodeClientHolder
import com.github.opencode.intellij.cli.CliDetector
import com.github.opencode.intellij.cli.CliInstaller
import com.github.opencode.intellij.server.ServerManager
import com.github.opencode.intellij.ui.jcef.JcefChatPanel

import com.github.opencode.intellij.ui.session.SessionManager
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JProgressBar
import javax.swing.SwingConstants
import javax.swing.SwingUtilities

class OpenCodeToolWindowFactory : ToolWindowFactory {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = JBPanel<JBPanel<*>>(BorderLayout())
        val content = OpenCodeToolWindowContent(project, toolWindow)
        panel.add(content, BorderLayout.CENTER)
        val contentManager = toolWindow.contentManager
        contentManager.addContent(
            contentManager.factory.createContent(panel, "Chat", false)
        )
    }

    override fun shouldBeAvailable(project: Project): Boolean = true
}

class OpenCodeToolWindowContent(
    private val project: Project,
    private val toolWindow: ToolWindow,
) : JBPanel<JBPanel<*>>(BorderLayout()) {

    private val logger = Logger.getInstance(OpenCodeToolWindowContent::class.java)
    private val scope = CoroutineScope(Dispatchers.Default)

    private val statusPanel = JPanel(FlowLayout(FlowLayout.LEFT))
    private val statusLabel = JBLabel("OpenCode: initializing...")

    init {
        layout = BorderLayout()
        statusPanel.add(statusLabel)
        add(statusPanel, BorderLayout.SOUTH)
        add(createWelcomePanel(), BorderLayout.CENTER)
        scope.launch { initializeOpenCode() }
    }

    private fun createWelcomePanel(): JComponent {
        val panel = JBPanel<JBPanel<*>>(BorderLayout())

        val title = JBLabel("<html><h2 style='text-align:center;'>OpenCode</h2></html>").apply {
            horizontalAlignment = SwingConstants.CENTER
        }
        val subtitle = JBLabel("<html><p style='text-align:center;color:gray;'>AI coding agent</p></html>").apply {
            horizontalAlignment = SwingConstants.CENTER
        }

        val progressBar = JProgressBar().apply {
            isIndeterminate = true
            isVisible = false
        }

        val startBtn = JButton("Start OpenCode").apply {
            addActionListener {
                isEnabled = false
                progressBar.isVisible = true
                scope.launch { initializeOpenCode() }
            }
        }

        val innerPanel = JBPanel<JBPanel<*>>()
        innerPanel.layout = BoxLayout(innerPanel, BoxLayout.Y_AXIS)
        title.alignmentX = java.awt.Component.CENTER_ALIGNMENT
        subtitle.alignmentX = java.awt.Component.CENTER_ALIGNMENT
        startBtn.alignmentX = java.awt.Component.CENTER_ALIGNMENT
        progressBar.alignmentX = java.awt.Component.CENTER_ALIGNMENT
        innerPanel.add(javax.swing.Box.createVerticalGlue())
        innerPanel.add(title)
        innerPanel.add(subtitle)
        innerPanel.add(javax.swing.Box.createVerticalStrut(16))
        innerPanel.add(startBtn)
        innerPanel.add(javax.swing.Box.createVerticalStrut(8))
        innerPanel.add(progressBar)
        innerPanel.add(javax.swing.Box.createVerticalGlue())

        panel.add(innerPanel, BorderLayout.CENTER)
        return panel
    }

    private suspend fun initializeOpenCode() {
        SwingUtilities.invokeLater { statusLabel.text = "OpenCode: detecting CLI..." }
        logger.warn("[OpenCodeToolWindowContent] initializeOpenCode: detecting CLI")

        val cliDetector = project.service<CliDetector>()
        var cliInfo = cliDetector.detect()
        logger.warn("[OpenCodeToolWindowContent] detect result: installed=${cliInfo?.installed} path=${cliInfo?.path}")

        if (cliInfo == null || !cliInfo.installed) {
            SwingUtilities.invokeLater { statusLabel.text = "OpenCode CLI not found, installing..." }
            val installer = project.service<CliInstaller>()
            var installed = false
            installer.install { progress ->
                SwingUtilities.invokeLater { statusLabel.text = "OpenCode: ${progress.message}" }
                if (progress.step == CliInstaller.Step.DONE) installed = true
            }
            kotlinx.coroutines.delay(3000)
            if (!installed) cliInfo = cliDetector.detect()
            logger.warn("[OpenCodeToolWindowContent] after install: installed=${cliInfo?.installed} path=${cliInfo?.path}")
        }

        if (cliInfo == null || !cliInfo.installed) {
            SwingUtilities.invokeLater { statusLabel.text = "OpenCode: CLI not available." }
            logger.error("[OpenCodeToolWindowContent] CLI not available, aborting")
            return
        }

        SwingUtilities.invokeLater { statusLabel.text = "OpenCode: starting server..." }
        logger.warn("[OpenCodeToolWindowContent] starting server with cliPath=${cliInfo.path}")

        val serverManager = project.service<ServerManager>()
        val result = serverManager.start(cliInfo.path)

        result.onSuccess { url ->
            val pwd = serverManager.getPassword()
            logger.warn("[OpenCodeToolWindowContent] server started at $url")
            val client = OpenCodeClient(url, pwd)
            OpenCodeClientHolder.instance(project).client = client

            val health = client.health()
            logger.warn("[OpenCodeToolWindowContent] health check: version=${health.version}")
            SwingUtilities.invokeLater {
                statusLabel.text = "OpenCode v${health.version} — ready"
                showJcefChat(client)
            }
        }.onFailure { error ->
            logger.error("[OpenCodeToolWindowContent] failed to start server", error)
            SwingUtilities.invokeLater { statusLabel.text = "OpenCode: failed to start server" }
        }
    }

    private fun showJcefChat(client: OpenCodeClient) {
        SwingUtilities.invokeLater {
            logger.warn("[OpenCodeToolWindowContent] showJcefChat: creating EventHandler and JcefChatPanel")
            removeAll()
            val eventHandler = EventHandler(client, scope)
            eventHandler.startListening()
            val chatPanel = JcefChatPanel(project, client, scope, eventHandler)
            add(chatPanel, BorderLayout.CENTER)
            add(statusPanel, BorderLayout.SOUTH)

            revalidate()
            repaint()
        }
    }
}
