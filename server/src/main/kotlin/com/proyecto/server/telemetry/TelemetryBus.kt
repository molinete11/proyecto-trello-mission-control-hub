package com.proyecto.server.telemetry

import com.proyecto.common.protocol.ServerMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Difusion de telemetria y estado con SharedFlow (RA2): cualquier numero de
 * clientes puede estar suscrito sin bloqueos ni perdida de mensajes para los
 * suscriptores lentos (replay de los ultimos mensajes y buffer acotado).
 */
object TelemetryBus {

    /** Flujo compartido de mensajes de estado/telemetria hacia los clientes. */
    private val flow = MutableSharedFlow<ServerMessage>(
        replay = 10,
        extraBufferCapacity = 64,
    )

    /** Flujo de lectura para los clientes y la API HTTP. */
    val messages: SharedFlow<ServerMessage> = flow.asSharedFlow()

    /** Emite un mensaje a todos los suscritos (nunca bloquea). */
    fun emit(message: ServerMessage) {
        flow.tryEmit(message)
    }
}