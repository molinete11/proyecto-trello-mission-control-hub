package com.proyecto.client.state

import com.proyecto.common.model.ClientRole
import com.proyecto.common.model.Telemetry

/**
 * Estado local de la sesión del cliente (rol, token, cola).
 * Lo escribe el hilo lector de mensajes y lo lee el menú, por eso los campos
 * son @Volatile.
 */
class ClientState {
    @Volatile var username: String? = null
    @Volatile var role: ClientRole? = null
    @Volatile var token: String? = null // token del turno activo (piloto)
    @Volatile var queuePosition: Int? = null // posición en la cola (piloto)
    @Volatile var connected: Boolean = false
    @Volatile var lastTelemetry: Telemetry? = null // última telemetría recibida
}
