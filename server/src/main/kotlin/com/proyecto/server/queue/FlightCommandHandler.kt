package com.proyecto.server.queue

import com.proyecto.common.model.DroneState
import com.proyecto.server.udp.DroneUdp

/**
 * Validación de órdenes de vuelo con token UUID (RA2/RA5).
 *
 * Cada comando de vuelo llega con el formato COMMAND:<cmd>;TOKEN:<token>.
 * El token debe corresponder al turno activo del usuario que envía el
 * comando y no haber expirado; si no, la orden se rechaza.
 */
class FlightCommandHandler(
    private val queue: PilotQueue,
    private val drone: DroneUdp,
    private val droneState: DroneState,
) {

    sealed interface Result {
        data class Accepted(val droneResponse: String) : Result
        data class Rejected(val code: String, val message: String) : Result
        data class Timeout(val message: String) : Result
    }

    /** Ejecuta un comando de vuelo validando su token y su formato. */
    suspend fun execute(username: String, command: String, token: String): Result {
        val turn = queue.validateToken(token)
            ?: return Result.Rejected("BAD_TOKEN", "token inválido o expirado")
        if (turn.username != username) {
            return Result.Rejected("BAD_TOKEN", "el token no pertenece a este usuario")
        }
        val trimmed = command.trim()
        if (!VALID_COMMAND.matches(trimmed)) {
            return Result.Rejected("BAD_COMMAND", "comando inválido: '$trimmed'")
        }
        val response = drone.sendCommand(trimmed)
        return when {
            response == null -> Result.Timeout("el dron no respondió a tiempo")
            response.equals("ok", ignoreCase = true) -> {
                updateFlightState(trimmed)
                Result.Accepted(response)
            }
            else -> Result.Rejected("DRONE_ERROR", "el dron respondió: $response")
        }
    }

    /** Mantiene DroneState.flying sincronizado para el watchdog y la API. */
    private fun updateFlightState(command: String) {
        when (command.substringBefore(' ').lowercase()) {
            "takeoff" -> droneState.flying = true
            "land", "emergency" -> droneState.flying = false
        }
    }

    companion object {
        /**
         * Comandos Tello: nombre y, opcionalmente, argumentos numéricos
         * (`up 50`, `cw 90`, `go 10 0 -10 30`). Se rechazan `;` y `:` para
         * evitar inyección en el protocolo.
         */
        private val VALID_COMMAND = Regex("^[a-zA-Z]+(?: [a-zA-Z0-9.\\-]+)*$")
    }
}
