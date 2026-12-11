package com.proyecto.server.udp

import com.proyecto.common.config.Config
import com.proyecto.common.model.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket

/**
 * Listener de telemetria UDP (RA3): escucha el puerto 8890 donde el dron
 * (real o simulador) emite su telemetria, la parsea al modelo Telemetry y
 * notifica a los suscritos.
 */
class TelemetryListener(private val scope: CoroutineScope) {

    private var socket: DatagramSocket? = null

    /** Suscritores a cada paquete de telemetria parseado. */
    private val listeners = mutableListOf<(Telemetry) -> Unit>()

    fun subscribe(listener: (Telemetry) -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
    }

    /** Arranca la escucha del puerto 8890 en una corrutina. */
    fun start() {
        scope.launch(Dispatchers.IO) {
            val udp = DatagramSocket(Config.TELLO_TELEMETRY_PORT)
            socket = udp
            println("[udp] escuchando telemetria en el puerto ${Config.TELLO_TELEMETRY_PORT}")
            try {
                while (!udp.isClosed) {
                    val buffer = ByteArray(1024)
                    val packet = DatagramPacket(buffer, buffer.size)
                    udp.receive(packet)
                    val text = String(packet.data, 0, packet.length).trim()
                    val telemetry = Telemetry.fromTelloFormat(text) ?: continue
                    synchronized(listeners) { listeners.toList() }.forEach { it(telemetry) }
                }
            } catch (_: Exception) {
                // socket cerrado: fin de la escucha
            } finally {
                udp.close()
                println("[udp] listener de telemetria cerrado")
            }
        }
    }

    fun close() {
        socket?.close()
    }
}