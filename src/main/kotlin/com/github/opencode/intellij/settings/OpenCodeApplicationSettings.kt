package com.github.opencode.intellij.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.*

@Service(Service.Level.APP)
@State(name = "OpenCodeApplicationSettings", storages = [Storage("opencode-plugin.xml")])
class OpenCodeApplicationSettings : PersistentStateComponent<OpenCodeApplicationSettings.State> {

    data class State(
        var cliPath: String = "",
        var defaultPort: Int = 4096,
        var hostname: String = "127.0.0.1",
        var defaultModel: String = "anthropic/claude-sonnet-4-20250514",
        var autoStart: Boolean = true,
    )

    private var _state = State()

    override fun getState(): State = _state

    override fun loadState(state: State) {
        _state = state
    }

    val cliPath: String get() = _state.cliPath
    val defaultPort: Int get() = _state.defaultPort
    val hostname: String get() = _state.hostname
    val defaultModel: String get() = _state.defaultModel

    fun update(block: State.() -> Unit) {
        block(_state)
    }

    companion object {
        fun getInstance(): OpenCodeApplicationSettings =
            ApplicationManager.getApplication().getService(OpenCodeApplicationSettings::class.java)
    }
}
