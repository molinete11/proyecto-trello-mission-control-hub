package com.proyecto.server.bootstrap

import com.proyecto.common.config.Config
import com.proyecto.common.model.ConnectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Deteccion automatica del dron.
 *
 * En el arranque se envia la sonda UDP "command" a 192.168.10.1:8889 desde el
 * PUERTO LOCAL FIJO (Config.LOCAL_COMMAND_PORT, el mismo que usara DroneUdp):
 * el Tello real solo atiende y responde al primer puerto local que le habla,
 * hasta que se reinicia. Se reintenta hasta DETECTION_ATTEMPTS veces porque
 * el primer paquete UDP puede perderse (dron encendiendo, WiFi conectando).
 * Si responde -> modo REAL; si no -> modo SIMULACION.
 */
object DroneDetector {

    /** Resultado de la deteccion: modo de funcionamiento y dron real disponible. */
    data class DetectionResult(val mode: ConnectionMode, val realDrone: Boolean)

    private const val DETECTION_ATTEMPTS = 3

    /** Envua la sonda al Tello y determina el modo de funcionamiento. */
    suspend fun detect(): DetectionResult = withContext(Dispatchers.IO) {
        var realDrone = false
        var attempt = 0
        while (attempt < DETECTION_ATTEMPTS && !realDrone) {
            attempt++
            val reply = runCatching { probeRealTello() }.getOrNull()
            if (reply != null) {
                realDrone = true
                println("[bootstrap] sonda respondio '$reply' (intento $attempt)")
            } else {
                println("[bootstrap] sonda sin respuesta (intento $attempt/$DETECTION_ATTEMPTS)")
                kotlinx.coroutines.delay(500) // el primer paquete UDP puede perderse
            }
        }

        val mode = if (realDrone) ConnectionMode.REAL else ConnectionMode.SIMULATION
        if (realDrone) {
            println("[bootstrap] Tello real detectado en ${Config.TELLO_IP}:${Config.TELLO_COMMAND_PORT} -> modo REAL")
        } else {
            println("[bootstrap] sin Tello real (timeout) -> modo SIMULACION")
        }
        DetectionResult(mode, realDrone)
    }

    /** Envia "command" desde el puerto local fijo y espera respuesta; lanza excepcion si no hay dron. */
    private fun probeRealTello(): String {
        DatagramSocket(Config.LOCAL_COMMAND_PORT).use { socket ->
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
            return text
        }
    }
}