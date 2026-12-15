package com.proyecto.server.udp

import com.proyecto.common.config.Config
import com.proyecto.common.model.ConnectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Comunicacion UDP con el dron: envia comandos al puerto 8889 y espera
 * la respuesta "ok"/"error".
 *
 * IMPORTANTE (Tello real): el dron solo atiende y responde al PRIMER puerto
 * local que le habla, hasta que se reinicia. Por eso se usa UN UNICO socket
 * persistente con puerto local fijo (Config.LOCAL_COMMAND_PORT) para todas
 * las ordenes, serializadas con Mutex (como en el repo de referencia
 * DPlilCoDeR/TelloMissionControlHub). Un socket nuevo por comando hace que
 * solo el primer comando funcione.
 */
class DroneUdp(private val mode: ConnectionMode) {

    /** Direccion del dron: real (192.168.10.1) o simulador local. */
    private val droneAddress: InetAddress by lazy {
        InetAddress.getByName(if (mode == ConnectionMode.REAL) Config.TELLO_IP else "127.0.0.1")
    }

    /** Socket unico y persistente con puerto local fijo. */
    private val socket = DatagramSocket(Config.LOCAL_COMMAND_PORT)
    private val mutex = Mutex()

    /** true mientras el dron este en el aire (se confirma con takeoff/land). */
    @Volatile
    var isFlying = false
        private set

    /** Momento del ultimo comando enviado (para el keep-alive del Tello). */
    @Volatile
    var lastCommandNanos = System.nanoTime()
        private set

    /**
     * Envia un comando de vuelo y devuelve la respuesta del dron ("ok"/"error").
     * Devuelve null si no hay respuesta dentro del timeout.
     */
    suspend fun sendCommand(command: String): String? = mutex.withLock {
        val response = withContext(Dispatchers.IO) { exchange(command) }
        when {
            response == null -> null
            command == "takeoff" && !response.startsWith("error") -> isFlying = true
            command == "land" && response == "ok" -> isFlying = false
            else -> {}
        }
        response
    }

    /** Envia el comando "command" para entrar en modo SDK del dron. */
    suspend fun enterSdkMode(): String? = sendCommand("command")

    /** Aterra si el dron esta volando (se usa al cerrar y en el watchdog). */
    suspend fun landIfFlying(): Boolean = mutex.withLock {
        if (!isFlying) return true
        repeat(LAND_ATTEMPTS) {
            if (withContext(Dispatchers.IO) { exchange("land") } == "ok") {
                isFlying = false
                return true
            }
        }
        !isFlying
    }

    private fun exchange(command: String): String? {
        try {
            discardLateResponses()
            val bytes = command.toByteArray()
            socket.send(DatagramPacket(bytes, bytes.size, droneAddress, Config.TELLO_COMMAND_PORT))
            lastCommandNanos = System.nanoTime()
            val isQuick = command.endsWith("?") || command == "command"
            val timeout = if (isQuick) Config.UDP_QUICK_TIMEOUT_MS else Config.UDP_ACTION_TIMEOUT_MS
            socket.soTimeout = timeout.toInt()
            val buffer = ByteArray(1024)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            return String(response.data, 0, response.length).trim()
        } catch (_: SocketTimeoutException) {
            return null
        } catch (e: Exception) {
            println("[udp] error enviando '$command': ${e.message}")
            return null
        }
    }

    /** Descarta respuestas tardias de comandos anteriores (quedan en el socket). */
    private fun discardLateResponses() {
        socket.soTimeout = 1
        try {
            while (true) {
                val buffer = ByteArray(1024)
                socket.receive(DatagramPacket(buffer, buffer.size))
            }
        } catch (_: SocketTimeoutException) {
            // ya no queda ninguna
        }
    }

    fun close() {
        socket.close()
    }

    private companion object {
        const val LAND_ATTEMPTS = 3
    }
}