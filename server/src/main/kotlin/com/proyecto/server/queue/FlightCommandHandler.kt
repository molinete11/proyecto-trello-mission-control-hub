package com.proyecto.server.queue

import com.proyecto.server.udp.DroneUdp

/**
 * Validacion de ordenes de vuelo con token UUID (RA2/RA5).
 *
 * Cada comando de vuelo llega con el formato COMMAND:<cmd>;TOKEN:<token>.
 * El token debe corresponder al turno activo y no haber expirado; si no,
 * la orden se rechaza.
 */
class FlightCommandHandler(
    private val queue: PilotQueue,
    private val drone: DroneUdp,
) {

    sealed interface Result {
        data class Accepted(val droneResponse: String) : Result
        data class Rejected(val code: String, val message: String) : Result
        data class Timeout(val message: String) : Result
    }

    /** Ejecuta un comando de vuelo validando su token. */
    suspend fun execute(command: String, token: String): Result {
        queue.validateToken(token) ?: return Result.Rejected("BAD_TOKEN", "token invalido o expirado")
        val response = drone.sendCommand(command)
        return when {
            response == null -> Result.Timeout("el dron no respondio a tiempo")
            response.equals("ok", ignoreCase = true) -> Result.Accepted(response)
            else -> Result.Rejected("DRONE_ERROR", "el dron respondio: $response")
        }
    }
}