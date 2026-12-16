package com.proyecto.server.queue

import com.proyecto.common.model.QueueEntry
import com.proyecto.common.model.QueueState
import com.proyecto.common.model.SessionToken
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.UUID

/** Eventos que produce la cola de turnos (RA2). */
sealed interface QueueEvent {
    /** El estado de la cola ha cambiado. */
    data class Updated(val state: QueueState) : QueueEvent

    /** Un piloto ha recibido el turno con su token UUID. */
    data class TurnGranted(val username: String, val token: SessionToken) : QueueEvent

    /** Un turno se ha revocado (timeout, desconexión, watchdog...). */
    data class TurnRevoked(val username: String, val reason: String) : QueueEvent
}

/**
 * Cola FIFO de pilotos (RA2): gestiona los turnos con Mutex para el acceso
 * concurrente y un Channel de eventos para la difusión de cambios.
 *
 * Todas las transiciones (conceder, liberar, revocar, expirar) se hacen con el
 * Mutex tomado una sola vez; los métodos privados `*Locked` asumen que ya se
 * tiene el lock (el Mutex de kotlinx no es reentrante).
 */
class PilotQueue {

    private val mutex = Mutex()

    /** Canal de eventos de la cola: lo consumen el servidor TCP y la API. */
    val events = Channel<QueueEvent>(Channel.UNLIMITED)

    /** Orden FIFO de usernames en espera. */
    private val waiting = ArrayDeque<String>()

    /** Usuario con el turno activo (si lo hay). */
    private var activeUser: String? = null

    /** Token UUID del turno activo (RA2/RA5). */
    private var activeToken: SessionToken? = null

    /** Expiración del turno actual (60s máximo, RA2). */
    private var activeExpiresAt: Instant? = null

    /** Entra en la cola y devuelve la posición asignada. */
    suspend fun join(username: String): Int = mutex.withLock {
        require(activeUser != username) { "ya tienes el turno activo" }
        require(waiting.none { it == username }) { "ya estás en la cola" }
        waiting.addLast(username)
        val position = waiting.size
        if (activeUser == null) {
            grantNextTurnLocked()
            publish()
        }
        position
    }

    /** Sale de la cola. Devuelve true si estaba en ella o tenía el turno. */
    suspend fun leave(username: String): Boolean = mutex.withLock {
        val removed = waiting.remove(username)
        val wasActive = activeUser == username
        if (wasActive) {
            clearActive()
            publish()
            grantNextTurnLocked()
            publish()
        } else if (removed) {
            publish()
        }
        removed || wasActive
    }

    /** Concede el turno al primero de la cola y genera su token UUID. */
    suspend fun grantNextTurn(): SessionToken? = mutex.withLock {
        val token = grantNextTurnLocked()
        if (token != null) publish()
        token
    }

    /** Valida un token de vuelo (RA5): existe, coincide y no ha expirado. */
    suspend fun validateToken(token: String): SessionToken? = mutex.withLock {
        val current = activeToken ?: return null
        val now = Instant.now()
        return if (current.token == token && current.isValidAt(now)) current else null
    }

    /** Libera el turno actual y concede el siguiente si hay más pilotos. */
    suspend fun release(username: String): Boolean = mutex.withLock {
        if (activeUser != username) return false
        clearActive()
        publish()
        grantNextTurnLocked()
        publish()
        true
    }

    /** Revoca el turno activo (timeout, pérdida de comunicación, etc.). */
    suspend fun revokeActive(reason: String): String? = mutex.withLock {
        val user = activeUser ?: return null
        revokeLocked(user, reason)
        user
    }

    /** Revoca el turno solo si pertenece a [username]. */
    suspend fun revokeIfActive(username: String, reason: String): Boolean = mutex.withLock {
        if (activeUser != username) return false
        revokeLocked(username, reason)
        true
    }

    /**
     * Libera el turno activo si ha superado la fecha de expiración (60s máx,
     * RA2) y concede el siguiente. Devuelve el usuario liberado o null.
     */
    suspend fun releaseIfExpired(): String? = mutex.withLock {
        val expiresAt = activeExpiresAt ?: return null
        val user = activeUser ?: return null
        if (Instant.now() < expiresAt) return null
        revokeLocked(user, "timeout de turno (${TURN_TIMEOUT_SECONDS}s)")
        user
    }

    /** Estado actual de la cola. */
    suspend fun state(): QueueState = mutex.withLock { snapshot() }

    /** true si [username] tiene el turno activo. */
    suspend fun isActive(username: String): Boolean = mutex.withLock { activeUser == username }

    // --- Helpers que requieren el mutex tomado ---

    private fun grantNextTurnLocked(): SessionToken? {
        if (activeUser != null || waiting.isEmpty()) return null
        val username = waiting.removeFirst()
        val now = Instant.now()
        val token = SessionToken(
            token = UUID.randomUUID().toString(),
            username = username,
            issuedAt = now,
            expiresAt = now.plusSeconds(TURN_TIMEOUT_SECONDS),
        )
        activeUser = username
        activeToken = token
        activeExpiresAt = token.expiresAt
        events.trySend(QueueEvent.TurnGranted(username, token))
        return token
    }

    private fun revokeLocked(username: String, reason: String) {
        clearActive()
        events.trySend(QueueEvent.TurnRevoked(username, reason))
        publish()
        grantNextTurnLocked()
        publish()
    }

    private fun clearActive() {
        activeUser = null
        activeToken = null
        activeExpiresAt = null
    }

    private fun snapshot(): QueueState = QueueState(
        entries = waiting.mapIndexed { index, username ->
            QueueEntry(username, index + 1, active = false)
        },
        activeUser = activeUser,
    )

    /** Publica el estado actual en el canal de eventos. */
    private fun publish() {
        events.trySend(QueueEvent.Updated(snapshot()))
    }

    companion object {
        const val TURN_TIMEOUT_SECONDS = 60L // duración máxima del turno (RA2)
    }
}
