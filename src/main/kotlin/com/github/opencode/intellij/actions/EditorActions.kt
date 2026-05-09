package com.github.opencode.intellij.actions

class ExplainCodeAction : OpenCodeEditorAction(
    promptTemplate = "Explain this code in detail:\n{context}"
)

class ReviewCodeAction : OpenCodeEditorAction(
    promptTemplate = "Review this code for bugs, security issues, and improvements:\n{context}"
)

class AddTestsAction : OpenCodeEditorAction(
    promptTemplate = "Write unit tests for this code:\n{context}"
)

class RefactorAction : OpenCodeEditorAction(
    promptTemplate = "Suggest refactoring improvements for this code:\n{context}"
)
