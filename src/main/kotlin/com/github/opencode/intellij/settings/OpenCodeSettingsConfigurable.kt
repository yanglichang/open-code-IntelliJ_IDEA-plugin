package com.github.opencode.intellij.settings

import com.github.opencode.intellij.cli.CliDetector
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.*
import javax.swing.JComponent
import javax.swing.JLabel

class OpenCodeSettingsConfigurable(private val project: Project?) : Configurable {

    private var cliPathField = JBTextField()
    private var portField = JBTextField()
    private var modelField = JBTextField()
    private var autoStart = true
    private var cliStatusLabel = JLabel("Not detected")

    override fun getDisplayName(): String = "OpenCode"

    override fun createComponent(): JComponent {
        val settings = OpenCodeApplicationSettings.getInstance()
        val s = settings.getState()
        autoStart = s.autoStart

        return panel {
            group("CLI Path") {
                row("OpenCode binary:") {
                    cliPathField = textField()
                        .text(s.cliPath)
                        .columns(40)
                        .component
                    button("Detect") {
                        val detector = project?.getService(CliDetector::class.java)
                        val info = detector?.detect()
                        if (info != null) {
                            cliPathField.text = info.path
                            cliStatusLabel.text = "Detected: ${info.version}"
                        } else {
                            cliStatusLabel.text = "Not found"
                        }
                    }
                }
                row("Status:") {
                    cliStatusLabel = label(cliStatusLabel.text).component
                }
            }

            group("Server") {
                row("Port:") {
                    portField = textField()
                        .text(s.defaultPort.toString())
                        .columns(6)
                        .component
                }
            }

            group("Model") {
                row("Default model:") {
                    modelField = textField()
                        .text(s.defaultModel)
                        .columns(45)
                        .component
                }
            }

            group("Startup") {
                row {
                    checkBox("Auto-start OpenCode when project opens")
                        .selected(s.autoStart)
                        .onChanged { autoStart = it.isSelected }
                }
            }
        }
    }

    override fun isModified(): Boolean {
        val s = OpenCodeApplicationSettings.getInstance().getState()
        return cliPathField.text != s.cliPath ||
            portField.text != s.defaultPort.toString() ||
            modelField.text != s.defaultModel ||
            autoStart != s.autoStart
    }

    override fun apply() {
        OpenCodeApplicationSettings.getInstance().update {
            cliPath = cliPathField.text
            defaultPort = portField.text.toIntOrNull() ?: 4096
            defaultModel = modelField.text
            this.autoStart = this@OpenCodeSettingsConfigurable.autoStart
        }
    }

    override fun reset() {
        val s = OpenCodeApplicationSettings.getInstance().getState()
        cliPathField.text = s.cliPath
        portField.text = s.defaultPort.toString()
        modelField.text = s.defaultModel
        autoStart = s.autoStart
    }
}
