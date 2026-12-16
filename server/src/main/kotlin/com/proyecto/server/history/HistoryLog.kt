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
class HistoryLog(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    private val entries = ArrayDeque<HistoryEntry>()

    /** Registra una orden ejecutada (el historial en memoria tiene un tope). */
    @Synchronized fun record(username: String, command: String, result: String) {
        entries.addLast(
            HistoryEntry(
                timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now()),
                username = username,
                command = command,
                result = result,
            ),
        )
        while (entries.size > maxEntries) entries.removeFirst()
    }

    /** Devuelve los últimos `limit` registros (del más reciente al más antiguo). */
    @Synchronized fun recent(limit: Int): List<HistoryEntry> =
        entries.asReversed().take(limit)

    companion object {
        /** Tope de memoria del historial: 1000 órdenes. */
        const val DEFAULT_MAX_ENTRIES = 1_000
    }
}
