package com.github.opencode.intellij.settings

import com.intellij.openapi.components.*
import com.intellij.openapi.project.Project
import com.intellij.util.xmlb.XmlSerializerUtil

@Service(Service.Level.PROJECT)
@State(name = "OpenCodeProjectSettings", storages = [Storage("opencode-plugin.xml")])
class OpenCodeProjectSettings : PersistentStateComponent<OpenCodeProjectSettings.State> {

    data class State(
        var projectClonedCliPath: String = "",
    )

    private var myState = State()

    override fun getState(): State = myState

    override fun loadState(state: State) {
        myState = state
    }

    companion object {
        fun getInstance(project: Project): OpenCodeProjectSettings =
            project.getService(OpenCodeProjectSettings::class.java)
    }
}
