package com.proyecto.simulator

import com.proyecto.common.config.Config
import com.proyecto.common.model.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.random.Random

/**
 * Emite telemetria simulada de forma periodica por UDP 8890 (RA1/RA3).
 *
 * El formato es el de la API SDK del Tello:
 *   pitch:...;roll:...;yaw:...;velX:...;velY:...;velZ:...;bat:...;height:...;temp:...;time:...
 *
 * El destino puede fijarse al arrancar (argumento) o se aprende del primer
 * comando recibido (el servidor que controla el simulador).
 */
internal class TelemetryEmitter(
    private val state: SimulatorState,
    initialTarget: InetAddress?,
) {
    /** Direccion del receptor de telemetria (servidor en el puerto 8890). */
    var target: InetAddress? = initialTarget
        private set

    private val socket = DatagramSocket()
    private var ticks = 0

    fun setTarget(address: InetAddress) {
        target = address
    }

    /** Arranca la emision periodica en el scope indicado. */
    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                target?.let { emit(it) }
                delay(Config.TELEMETRY_PERIOD_MS)
            }
        }
    }

    private fun emit(address: InetAddress) {
        ticks++
        val telemetry = Telemetry(
            pitch = Random.nextDouble(-2.0, 2.0),
            roll = Random.nextDouble(-2.0, 2.0),
            yaw = state.yaw,
            velX = state.velX,
            velY = state.velY,
            velZ = state.velZ,
            bat = (100 - ticks / 100).coerceAtLeast(0), // bateria baja lentamente
            height = state.height,
            temp = 30 + Random.nextInt(0, 15),
            time = (ticks / 2).toLong(), // periodo 500 ms: 2 ticks por segundo
        )
        val bytes = telemetry.toTelloFormat().toByteArray()
        socket.send(DatagramPacket(bytes, bytes.size, address, Config.TELLO_TELEMETRY_PORT))
    }

    fun close() {
        socket.close()
    }
}