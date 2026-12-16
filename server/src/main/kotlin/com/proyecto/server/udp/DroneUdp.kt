package com.proyecto.server.udp

import com.proyecto.common.config.Config
import com.proyecto.common.model.ConnectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Comunicacion UDP con el dron (RA3): envia comandos al puerto 8889 y espera
 * la respuesta "ok"/"error" con timeout. Funciona igual con el Tello real
 * (192.168.10.1) que con el simulador local (127.0.0.1).
 */
class DroneUdp(private val mode: ConnectionMode) {

    /** Direccion del dron: real (192.168.10.1) o simulador local. */
    private val droneAddress: InetAddress by lazy {
        InetAddress.getByName(if (mode == ConnectionMode.REAL) Config.TELLO_IP else "127.0.0.1")
    }

    /** true cuando el dron ya está en modo SDK (se envía "command" una vez). */
    private val sdkMode = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Envia un comando de vuelo y devuelve la respuesta del dron ("ok"/"error").
     * Antes del primer comando de vuelo entra en modo SDK con "command".
     * Devuelve null si no hay respuesta dentro del timeout.
     */
    suspend fun sendCommand(command: String): String? {
        val trimmed = command.trim()
        if (!sdkMode.get() && !trimmed.equals("command", ignoreCase = true)) {
            val handshake = exchangeWithTimeout("command") ?: return null
            if (!handshake.equals("ok", ignoreCase = true)) return handshake
            sdkMode.set(true)
        }
        return exchangeWithTimeout(trimmed)
    }

    /** Envia el comando "command" para entrar en modo SDK del dron. */
    suspend fun enterSdkMode(): String? {
        val response = exchangeWithTimeout("command")
        if (response.equals("ok", ignoreCase = true)) sdkMode.set(true)
        return response
    }

    private suspend fun exchangeWithTimeout(command: String): String? =
        withTimeoutOrNull(Config.UDP_REQUEST_TIMEOUT_MS) {
            withContext(Dispatchers.IO) { exchange(command) }
        }

    private fun exchange(command: String): String? {
        DatagramSocket().use { socket ->
            socket.soTimeout = Config.UDP_REQUEST_TIMEOUT_MS.toInt()
            val bytes = command.toByteArray()
            socket.send(DatagramPacket(bytes, bytes.size, droneAddress, Config.TELLO_COMMAND_PORT))
            val buffer = ByteArray(512)
            val response = DatagramPacket(buffer, buffer.size)
            return runCatching {
                socket.receive(response)
                String(response.data, 0, response.length).trim()
            }.getOrNull()
        }
    }
}