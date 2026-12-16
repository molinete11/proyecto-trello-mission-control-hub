package com.proyecto.server.bootstrap

import com.proyecto.common.model.ConnectionMode
import com.proyecto.server.udp.DroneUdp

/**
 * Detección automática del dron (RA1).
 *
 * En el arranque se envía una sonda UDP a 192.168.10.1:8889 con un timeout
 * corto: si el Tello real responde, se funciona en modo REAL; si no, en modo
 * SIMULACIÓN (el servidor lanza entonces el simulador UDP local).
 *
 * La sonda se hace sobre el mismo socket que luego usan los comandos
 * ([DroneUdp]): el Tello real asocia la sesión SDK al puerto de origen, así
 * que detectar con un socket distinto hacía que los comandos posteriores
 * se quedaran sin respuesta.
 */
object DroneDetector {

    /** Resultado de la detección: modo de funcionamiento y dron real disponible. */
    data class DetectionResult(val mode: ConnectionMode, val realDrone: Boolean)

    /** Sondea el Tello y determina el modo de funcionamiento. */
    suspend fun detect(drone: DroneUdp): DetectionResult {
        val realDrone = drone.probeRealTello()
        val result = if (realDrone) {
            DetectionResult(ConnectionMode.REAL, true)
        } else {
            DetectionResult(ConnectionMode.SIMULATION, false)
        }
        if (result.realDrone) {
            println("[bootstrap] Tello real detectado en ${com.proyecto.common.config.Config.TELLO_IP}:8889 -> modo REAL")
        } else {
            println("[bootstrap] sin Tello real (timeout) -> modo SIMULACION")
        }
        return result
    }
}
