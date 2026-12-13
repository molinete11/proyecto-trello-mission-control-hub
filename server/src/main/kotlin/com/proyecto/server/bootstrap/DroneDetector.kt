package com.proyecto.server.bootstrap

import com.proyecto.common.config.Config
import com.proyecto.common.model.ConnectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Deteccion automatica del dron (RA1).
 *
 * En el arranque se envia una sonda UDP a 192.168.10.1:8889 con un timeout
 * corto: si el Tello real responde, se funciona en modo REAL; si no, en modo
 * SIMULACION (el servidor lanza entonces el simulador UDP local).
 */
object DroneDetector {

    /** Resultado de la deteccion: modo de funcionamiento y dron real disponible. */
    data class DetectionResult(val mode: ConnectionMode, val realDrone: Boolean)

    /** Envua la sonda al Tello y determina el modo de funcionamiento. */
    suspend fun detect(): DetectionResult {
        val result = withTimeoutOrNull(Config.DETECTION_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                runCatching { probeRealTello() }
                    .map { DetectionResult(ConnectionMode.REAL, true) }
                    .getOrElse { DetectionResult(ConnectionMode.SIMULATION, false) }
            }
        } ?: DetectionResult(ConnectionMode.SIMULATION, false)

        if (result.realDrone) {
            println("[bootstrap] Tello real detectado en ${Config.TELLO_IP}:${Config.TELLO_COMMAND_PORT} -> modo REAL")
        } else {
            println("[bootstrap] sin Tello real (timeout) -> modo SIMULACION")
        }
        return result
    }

    /** Envia "command" al Tello y espera respuesta; lanza excepcion si no hay dron. */
    private fun probeRealTello() {
        DatagramSocket().use { socket ->
            socket.soTimeout = Config.DETECTION_TIMEOUT_MS.toInt()
            val command = "command".toByteArray()
            socket.send(
                DatagramPacket(command, command.size, InetAddress.getByName(Config.TELLO_IP), Config.TELLO_COMMAND_PORT),
            )
            val buffer = ByteArray(256)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response) // lanza SocketTimeoutException si no hay dron
            val text = String(response.data, 0, response.length).trim()
            require(text.isNotEmpty()) { "respuesta vacia del dron" }
        }
    }
}