package com.proyecto.simulator

import com.proyecto.common.config.Config
import java.net.DatagramPacket
import java.net.DatagramSocket

/**
 * Simulador UDP basico del Tello (RA1/RA3).
 *
 * Escucha comandos en el puerto 8889 (como el dron real) y responde:
 *  - "ok"    a comandos validos (command, takeoff, land y movimientos basicos).
 *  - "error" a cualquier otro comando.
 */
fun main() {
    val socket = DatagramSocket(Config.TELLO_COMMAND_PORT)
    println("[simulator] escuchando comandos en UDP ${Config.TELLO_COMMAND_PORT}")
    try {
        while (true) {
            val buffer = ByteArray(2048)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            val command = String(packet.data, 0, packet.length).trim()
            val response = handleCommand(command)
            val bytes = response.toByteArray()
            socket.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
            println("[simulator] '$command' -> '$response'")
        }
    } finally {
        socket.close()
    }
}

/** Procesa un comando y devuelve la respuesta al estilo Tello. */
internal fun handleCommand(command: String): String =
    if (command.lowercase() in VALID_COMMANDS) "ok" else "error"

private val VALID_COMMANDS = setOf(
    "command", // entrar en modo SDK
    "takeoff",
    "land",
    "up",
    "down",
    "left",
    "right",
    "forward",
    "backward",
    "cw",
    "ccw",
)