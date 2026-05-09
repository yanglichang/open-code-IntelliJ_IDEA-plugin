package com.github.opencode.intellij.client

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project

@Service(Service.Level.PROJECT)
class OpenCodeClientHolder {
    var client: OpenCodeClient? = null

    companion object {
        fun instance(project: Project): OpenCodeClientHolder =
            project.getService(OpenCodeClientHolder::class.java)
    }
}
