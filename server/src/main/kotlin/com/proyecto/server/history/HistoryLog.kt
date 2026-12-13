package com.proyecto.server.history

import kotlin.jvm.Synchronized
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Una orden de vuelo registrada en el historial del broker. */
data class HistoryEntry(
    val timestamp: String,
    val username: String,
    val command: String,
    val result: String,
)

/**
 * Registro de ordenes/vuelos del broker (RA4): historial en memoria que
 * expone la API REST /api/v1/history.
 */
class HistoryLog {

    private val entries = ArrayDeque<HistoryEntry>()

    /** Registra una orden ejecutada. */
    @Synchronized fun record(username: String, command: String, result: String) {
        entries.addLast(
            HistoryEntry(
                timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now()),
                username = username,
                command = command,
                result = result,
            ),
        )
    }

    /** Devuelve los ultimos `limit` registros (del mas reciente al mas antiguo). */
    @Synchronized fun recent(limit: Int): List<HistoryEntry> =
        entries.asReversed().take(limit)
}