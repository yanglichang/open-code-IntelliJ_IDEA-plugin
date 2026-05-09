package com.github.opencode.intellij.ui

import com.github.opencode.intellij.client.OpenCodeClientHolder
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.table.JBTable
import kotlinx.coroutines.*
import javax.swing.SwingUtilities
import javax.swing.table.DefaultTableModel

class ShowTodoPanelAction : AnAction() {
    private val logger = Logger.getInstance(ShowTodoPanelAction::class.java)

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val sessions = client.listSessions()
                val todoEntries = mutableListOf<TodoEntry>()
                sessions.forEach { session ->
                    try {
                        val msgs = client.getMessages(session.id)
                        msgs.forEach { msg ->
                            msg.parts.forEach { part ->
                                if (part.type == "tool" && part.tool == "todowrite") {
                                    val args = part.state?.input?.toString() ?: ""
                                    if (args.contains("todos")) {
                                        todoEntries.add(TodoEntry(session.id.take(8), args.take(100), "active", "-"))
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
                SwingUtilities.invokeLater {
                    TodoDialog(project, todoEntries).show()
                }
            } catch (ex: Exception) {
                logger.error("Failed to load todos", ex)
            }
        }
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let {
            OpenCodeClientHolder.instance(it).client != null
        } == true
    }
}

private data class TodoEntry(
    val session: String,
    val content: String,
    val status: String,
    val priority: String,
)

private class TodoDialog(
    project: Project,
    entries: List<TodoEntry>,
) : DialogWrapper(project) {

    private val data = entries.toList()

    init {
        title = "OpenCode Todos"
        init()
    }

    override fun createCenterPanel() = panel {
        if (data.isEmpty()) {
            row { label("No active todos") }
        } else {
            group("Tasks") {
                val model = DefaultTableModel(arrayOf("Session", "Task", "Status", "Priority"), 0)
                data.forEach { e ->
                    model.addRow(arrayOf(e.session, e.content, e.status, e.priority))
                }
                val table = JBTable(model)
                row { cell(JBScrollPane(table)).focused() }
            }
        }
    }
}
