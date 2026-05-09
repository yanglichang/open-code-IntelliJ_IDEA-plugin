package com.github.opencode.intellij.ui.session

import com.github.opencode.intellij.client.OpenCodeClient
import com.github.opencode.intellij.client.Session
import com.intellij.openapi.diagnostic.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SessionManager(
    private val client: OpenCodeClient,
    private val scope: CoroutineScope,
) {
    private val logger = Logger.getInstance(SessionManager::class.java)
    private val mutex = Mutex()
    private val sessions = mutableMapOf<String, Session>()
    private var activeId: String? = null

    interface Listener {
        fun onSessionCreated(session: Session)
        fun onSessionDeleted(id: String)
        fun onSessionActivated(id: String)
        fun onSessionsLoaded(sessions: List<Session>)
    }

    private val listeners = mutableListOf<Listener>()

    val activeSessionId: String? get() = activeId
    val activeSession: Session? get() = activeId?.let { sessions[it] }

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    suspend fun loadSessions() {
        try {
            val list = client.listSessions()
            mutex.withLock {
                sessions.clear()
                list.forEach { sessions[it.id] = it }
            }
            listeners.forEach { it.onSessionsLoaded(list) }
            if (activeId == null && list.isNotEmpty()) {
                activateSession(list.first().id)
            }
        } catch (e: Exception) {
            logger.error("Failed to load sessions", e)
        }
    }

    suspend fun createSession(title: String? = null): Session? {
        return try {
            val session = client.createSession(
                com.github.opencode.intellij.client.CreateSessionRequest(title = title)
            )
            mutex.withLock { sessions[session.id] = session }
            listeners.forEach { it.onSessionCreated(session) }
            activateSession(session.id)
            session
        } catch (e: Exception) {
            logger.error("Failed to create session", e)
            null
        }
    }

    suspend fun deleteSession(id: String) {
        try {
            client.deleteSession(id)
            mutex.withLock { sessions.remove(id) }
            listeners.forEach { it.onSessionDeleted(id) }
            if (activeId == id) {
                val next = sessions.values.firstOrNull()
                if (next != null) activateSession(next.id)
            }
        } catch (e: Exception) {
            logger.error("Failed to delete session", e)
        }
    }

    fun activateSession(id: String) {
        activeId = id
        listeners.forEach { it.onSessionActivated(id) }
    }

    fun getSession(id: String): Session? = sessions[id]

    fun getAllSessions(): List<Session> = sessions.values.toList()
}
