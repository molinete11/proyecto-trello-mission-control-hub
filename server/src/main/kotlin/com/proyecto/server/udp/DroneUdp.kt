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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Comunicacion UDP con el dron (RA3): envia comandos al puerto 8889 y espera
 * la respuesta "ok"/"error" con timeout. Funciona igual con el Tello real
 * (192.168.10.1) que con el simulador local (127.0.0.1).
 *
 * Usa un único socket persistente (como los ejemplos del SDK oficial) y
 * serializa los intercambios: un Tello real puede asociar la sesión SDK al
 * puerto de origen, así que no conviene abrir un socket por comando.
 */
class DroneUdp(private val mode: ConnectionMode) {

    /** Direccion del dron: real (192.168.10.1) o simulador local. */
    private val droneAddress: InetAddress by lazy {
        InetAddress.getByName(if (mode == ConnectionMode.REAL) Config.TELLO_IP else "127.0.0.1")
    }

    /** true cuando el dron ya está en modo SDK (se envía "command" una vez). */
    private val sdkMode = AtomicBoolean(false)

    /** Un solo socket para todos los comandos, con acceso serializado. */
    private val exchangeMutex = Mutex()
    private val socket: DatagramSocket by lazy { DatagramSocket() }

    /**
     * Envia un comando de vuelo y devuelve la respuesta del dron ("ok"/"error").
     * Antes del primer comando de vuelo entra en modo SDK con "command".
     * Devuelve null si no hay respuesta dentro del timeout.
     */
    suspend fun sendCommand(command: String): String? {
        val trimmed = command.trim()
        if (!sdkMode.get() && !trimmed.equals("command", ignoreCase = true)) {
            val handshake = exchange(trimmed = "command", timeoutMs = Config.UDP_REQUEST_TIMEOUT_MS)
                ?: return null
            if (!handshake.equals("ok", ignoreCase = true)) return handshake
            sdkMode.set(true)
        }
        return exchange(trimmed, timeoutFor(trimmed))
    }

    /** Envia el comando "command" para entrar en modo SDK del dron. */
    suspend fun enterSdkMode(): String? {
        val response = exchange("command", Config.UDP_REQUEST_TIMEOUT_MS)
        if (response.equals("ok", ignoreCase = true)) sdkMode.set(true)
        return response
    }

    /** takeoff/land tardan más: se les da un margen mayor. */
    private fun timeoutFor(command: String): Long =
        when (command.substringBefore(' ').lowercase()) {
            "takeoff", "land", "emergency" -> SLOW_COMMAND_TIMEOUT_MS
            else -> Config.UDP_REQUEST_TIMEOUT_MS
        }

    /**
     * Intercambio UDP completo: descarta respuestas tardías, envía el comando
     * y espera la respuesta hasta [timeoutMs] (null si no llega).
     */
    private suspend fun exchange(trimmed: String, timeoutMs: Long): String? =
        withContext(Dispatchers.IO) {
            exchangeMutex.withLock {
                val udp = socket
                discardPending(udp)
                val bytes = trimmed.toByteArray()
                udp.send(DatagramPacket(bytes, bytes.size, droneAddress, Config.TELLO_COMMAND_PORT))
                udp.soTimeout = timeoutMs.toInt()
                val buffer = ByteArray(512)
                val response = DatagramPacket(buffer, buffer.size)
                val reply = runCatching {
                    udp.receive(response)
                    String(response.data, 0, response.length).trim()
                }.getOrNull()
                if (reply == null) println("[udp] sin respuesta a '$trimmed' (${mode.name.lowercase()}, ${timeoutMs}ms)")
                reply
            }
        }

    /** Vacía paquetes pendientes de un comando anterior para no confundirlos. */
    private fun discardPending(udp: DatagramSocket) {
        udp.soTimeout = 1
        val buffer = ByteArray(512)
        while (true) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                udp.receive(packet)
            } catch (_: SocketTimeoutException) {
                return
            } catch (_: Exception) {
                return
            }
        }
    }

    companion object {
        /** Margen para takeoff/land/emergency (ms): el dron tarda en responder. */
        private const val SLOW_COMMAND_TIMEOUT_MS = 10_000L
    }
}
