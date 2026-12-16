package com.proyecto.server.queue

import com.proyecto.common.model.QueueEntry
import com.proyecto.common.model.QueueState
import com.proyecto.common.model.SessionToken
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.UUID

/**
 * Cola FIFO de pilotos: gestiona los turnos con un Mutex para el acceso
 * concurrente y un Channel de eventos para la difusión de cambios.
 *
 * El Mutex no es reentrante: las funciones publicas toman el lock y las
 * versiones "...Locked" asumen que ya se tiene tomado, para poder encadenar
 * operaciones (liberar un turno y conceder el siguiente) sin deadlock.
 */
class PilotQueue {

    private val mutex = Mutex()

    /** Canal de eventos de la cola: lo consumen la API y el difusión de estado. */
    val events = Channel<QueueState>(Channel.BUFFERED)

    /** Orden FIFO de usernames en espera. */
    private val waiting = ArrayDeque<String>()

    /** Usuario con el turno activo (si lo hay). */
    private var activeUser: String? = null

    /** Token UUID del turno activo. */
    private var activeToken: SessionToken? = null

    /** Expiracion del turno actual (60s maximo). */
    private var activeExpiresAt: Instant? = null

    /** Entra en la cola y devuelve la posicion asignada. */
    suspend fun join(username: String): Int = mutex.withLock {
        require(activeUser != username) { "ya tienes el turno activo" }
        require(waiting.none { it == username }) { "ya estas en la cola" }
        waiting.addLast(username)
        val position = waiting.size
        publish()
        position
    }

    /** Sale de la cola. Devuelve true si estaba en ella. */
    suspend fun leave(username: String): Boolean = mutex.withLock {
        val removed = waiting.remove(username)
        if (removed) publish()
        removed
    }

    /** Concede el turno al primero de la cola y genera su token UUID. */
    suspend fun grantNextTurn(): SessionToken? = mutex.withLock { grantNextTurnLocked() }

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
        publish()
        return token
    }

    /** Valida un token de vuelo: existe, coincide con el activo y no ha expirado. */
    suspend fun validateToken(token: String): SessionToken? = mutex.withLock {
        val current = activeToken ?: return null
        val now = Instant.now()
        return if (current.token == token && current.isValidAt(now)) current else null
    }

    /** Libera el turno actual y concede el siguiente si hay mas pilotos. */
    suspend fun release(username: String): Boolean = mutex.withLock {
        if (activeUser != username) return false
        clearActive()
        publish()
        grantNextTurnLocked()
        true
    }

    /** Revoca el turno (timeout, perdida de comunicacion, etc.). */
    suspend fun revokeActive(reason: String): String? = mutex.withLock {
        val user = activeUser ?: return null
        clearActive()
        publish()
        user
    }

    /** Libera el turno activo si ha superado la fecha de expiracion (60s max)
     *  y concede el siguiente. Devuelve el usuario liberado o null. */
    suspend fun releaseIfExpired(): String? = mutex.withLock {
        val expiresAt = activeExpiresAt ?: return null
        val user = activeUser ?: return null
        if (Instant.now() < expiresAt) return null
        clearActive()
        publish()
        grantNextTurnLocked()
        user
    }

    /** Estado actual de la cola. */
    suspend fun state(): QueueState = mutex.withLock { snapshot() }

    /** true si hay algun piloto con el turno activo. */
    suspend fun hasPilot(): Boolean = mutex.withLock { activeUser != null }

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
        events.trySend(snapshot())
    }

    companion object {
        const val TURN_TIMEOUT_SECONDS = 60L // duracion maxima del turno
    }
}