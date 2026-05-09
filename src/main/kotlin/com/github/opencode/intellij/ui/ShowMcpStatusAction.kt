package com.github.opencode.intellij.ui

import com.github.opencode.intellij.client.OpenCodeClientHolder
import com.github.opencode.intellij.client.McpStatus
import com.github.opencode.intellij.client.LspStatus
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.table.JBTable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.swing.SwingUtilities
import javax.swing.table.DefaultTableModel

class ShowMcpStatusAction : AnAction() {
    private val logger = Logger.getInstance(ShowMcpStatusAction::class.java)

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val mcpResult = client.mcpStatus()
                val lspResult = client.lspStatus()
                SwingUtilities.invokeLater {
                    StatusDialog(project, mcpResult, lspResult).show()
                }
            } catch (ex: Exception) {
                logger.error("Failed to load status", ex)
            }
        }
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let {
            OpenCodeClientHolder.instance(it).client != null
        } == true
    }
}

private class StatusDialog(
    project: Project,
    mcp: Map<String, McpStatus>,
    lsp: List<LspStatus>,
) : DialogWrapper(project) {

    private val mcpData = mcp.entries.toList()
    private val lspData = lsp.toList()

    init {
        title = "OpenCode Services"
        init()
    }

    override fun createCenterPanel() = panel {
        group("MCP Servers") {
            val model = DefaultTableModel(arrayOf("Name", "Status"), 0)
            mcpData.forEach { entry ->
                model.addRow(arrayOf(entry.key, entry.value.status))
            }
            val table = JBTable(model)
            row { cell(JBScrollPane(table)).focused() }
        }
        group("LSP Servers") {
            val model = DefaultTableModel(arrayOf("Name", "Language", "Status"), 0)
            lspData.forEach { s ->
                model.addRow(arrayOf(s.name, s.language ?: "", s.status))
            }
            val table = JBTable(model)
            row { cell(JBScrollPane(table)) }
        }
    }
}
