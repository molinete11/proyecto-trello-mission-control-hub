package com.proyecto.simulator

import com.proyecto.common.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Simulador UDP del Tello (RA1/RA3).
 *
 * - Escucha comandos en el puerto 8889 y responde "ok"/"error" como el dron real.
 * - Emite telemetria simulada de forma periodica por UDP 8890 (TelemetryEmitter).
 *
 * Uso:
 *   gradlew :simulator:run                  el destino de telemetria se aprende del primer comando
 *   gradlew :simulator:run --args="<ip>"    destino de telemetria fijo
 */
fun main(args: Array<String>) = runBlocking {
    val argTarget = args.getOrNull(0)?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }
    val socket = DatagramSocket(Config.TELLO_COMMAND_PORT)
    val state = SimulatorState()
    val emitter = TelemetryEmitter(state, argTarget)
    emitter.start(this)
    println("[simulator] escuchando comandos en UDP ${Config.TELLO_COMMAND_PORT}")
    try {
        while (true) {
            val buffer = ByteArray(2048)
            val packet = DatagramPacket(buffer, buffer.size)
            withContext(Dispatchers.IO) { socket.receive(packet) }
            val command = String(packet.data, 0, packet.length).trim()
            val response = handleCommand(command, state)
            val bytes = response.toByteArray()
            withContext(Dispatchers.IO) { socket.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port)) }
            println("[simulator] '$command' -> '$response'")
            // El destino de la telemetria se aprende del primer comando (el servidor).
            if (emitter.target == null) emitter.setTarget(packet.address)
        }
    } finally {
        socket.close()
        emitter.close()
    }
}

/** Procesa un comando, actualiza el estado simulado y devuelve la respuesta. */
internal fun handleCommand(command: String, state: SimulatorState): String {
    val parts = command.trim().lowercase().split(Regex("\\s+"))
    val name = parts.firstOrNull().orEmpty()
    val arg = parts.getOrNull(1)?.toDoubleOrNull()
    // Cada comando sustituye al anterior: la velocidad no se queda pegada.
    state.velX = 0.0; state.velY = 0.0; state.velZ = 0.0
    return when (name) {
        "command" -> "ok" // entrar en modo SDK
        "takeoff" -> { state.flying = true; state.height = state.height.coerceAtLeast(20.0); state.velZ = 1.0; "ok" }
        "land", "emergency" -> { state.flying = false; state.height = 0.0; state.velZ = 0.0; "ok" }
        "up" -> { state.height += arg ?: 10.0; state.velZ = 1.0; "ok" }
        "down" -> { state.height = (state.height - (arg ?: 10.0)).coerceAtLeast(0.0); state.velZ = -1.0; "ok" }
        "left" -> { state.velX = -1.0; "ok" }
        "right" -> { state.velX = 1.0; "ok" }
        "forward" -> { state.velY = 1.0; "ok" }
        "backward" -> { state.velY = -1.0; "ok" }
        "cw" -> { state.yaw = (state.yaw + (arg ?: 10.0)) % 360.0; "ok" }
        "ccw" -> { state.yaw = (state.yaw - (arg ?: 10.0) + 360.0) % 360.0; "ok" }
        else -> "error"
    }
}

/** Estado simulado del dron, que evoluciona segun los comandos recibidos. */
internal class SimulatorState {
    @Volatile var flying = false
    @Volatile var height = 0.0
    @Volatile var yaw = 0.0
    @Volatile var velX = 0.0
    @Volatile var velY = 0.0
    @Volatile var velZ = 0.0
}