package com.github.opencode.intellij.ui

import kotlinx.coroutines.suspendCancellableCoroutine
import java.awt.EventQueue
import javax.swing.SwingUtilities
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <T> swingContext(block: () -> T): T = suspendCancellableCoroutine { cont ->
    SwingUtilities.invokeLater {
        try {
            cont.resume(block())
        } catch (e: Exception) {
            cont.resumeWithException(e)
        }
    }
}
