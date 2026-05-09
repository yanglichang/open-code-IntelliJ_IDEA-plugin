package com.github.opencode.intellij.actions

import com.github.opencode.intellij.client.OpenCodeClientHolder
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import kotlinx.coroutines.runBlocking

class OpenCodeSearchAction : AnAction() {

    private val logger = Logger.getInstance(OpenCodeSearchAction::class.java)

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val client = OpenCodeClientHolder.instance(project).client ?: return

        val dialog = SearchDialog(project) { query ->
            ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Searching...", true) {
                override fun run(indicator: ProgressIndicator) {
                    indicator.text = "Searching for: $query"
                    try {
                        val results = runBlocking { client.searchText(query) }
                        results.forEach { match ->
                            val vf = project.basePath?.let { base ->
                                java.io.File(base, match.path ?: "").takeIf { it.exists() }
                                    ?.let { com.intellij.openapi.vfs.LocalFileSystem.getInstance().refreshAndFindFileByIoFile(it) }
                            }
                            val line = (match.lineNumber ?: 1) - 1
                            if (vf != null) {
                                com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                                    OpenFileDescriptor(project, vf, line, 0).navigate(true)
                                }
                            }
                        }
                    } catch (ex: Exception) {
                        logger.error("Search failed", ex)
                    }
                }
            })
        }
        dialog.show()
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        e.presentation.isEnabled = project != null &&
            OpenCodeClientHolder.instance(project).client != null
    }
}

private class SearchDialog(
    private val project: Project,
    private val onSearch: (String) -> Unit,
) : com.intellij.openapi.ui.DialogWrapper(project) {

    private val inputField = javax.swing.JTextField(40)

    init {
        title = "OpenCode Search"
        init()
    }

    override fun createCenterPanel() = com.intellij.ui.dsl.builder.panel {
        row("Search pattern:") {
            cell(inputField)
                .focused()
        }
    }

    override fun doOKAction() {
        val query = inputField.text.trim()
        if (query.isNotEmpty()) {
            onSearch(query)
        }
        super.doOKAction()
    }

    override fun getPreferredFocusedComponent() = inputField
}
