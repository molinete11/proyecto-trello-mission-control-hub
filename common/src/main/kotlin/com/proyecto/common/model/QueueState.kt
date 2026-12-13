package com.proyecto.common.model

/** Posición en la cola FIFO de pilotos (RA2). */
data class QueueEntry(
    val username: String,
    val position: Int,
    val active: Boolean = false, // true si tiene el turno en curso
)

/** Instantánea de la cola, expuesta por la API y los clientes. */
data class QueueState(
    val entries: List<QueueEntry> = emptyList(),
    val activeUser: String? = null,
)