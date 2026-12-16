package com.proyecto.server.queue

import com.proyecto.common.config.Config
import com.proyecto.server.udp.DroneUdp

/**
 * Validacion de ordenes de vuelo con token UUID.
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
        // Antes de despegar se comprueba la bateria: por debajo del minimo el
        // Tello suele rehuir el despegue o los movimientos.
        if (command.trim() == "takeoff") {
            val battery = drone.sendCommand("battery?")?.trim()?.toIntOrNull()
            if (battery != null && battery < Config.MIN_TAKEOFF_BATTERY) {
                return Result.Rejected("LOW_BATTERY", "bateria insuficiente para despegar: $battery%")
            }
        }
        var response = drone.sendCommand(command)
        // El Tello puede rechazar un movimiento con "No valid imu" justo tras el
        // despegue: se espera un poco y se reintenta una vez.
        if (response != null && response.startsWith("error") && response.contains("No valid imu")) {
            kotlinx.coroutines.delay(1_500)
            response = drone.sendCommand(command)
        }
        return when {
            response == null -> Result.Timeout("el dron no respondio a tiempo")
            response.equals("ok", ignoreCase = true) -> Result.Accepted(response)
            else -> Result.Rejected("DRONE_ERROR", "el dron respondio: $response")
        }
    }
}