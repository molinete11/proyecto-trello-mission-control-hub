package com.proyecto.server.watchdog

import com.proyecto.common.config.Config
import com.proyecto.common.model.DroneState
import com.proyecto.server.queue.PilotQueue
import com.proyecto.server.udp.DroneUdp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Watchdog de conexion (RA2): cada WATCHDOG_PERIOD_MS comprueba si el dron
 * sigue enviando telemetria. Si se pierde la comunicacion durante mas de
 * WATCHDOG_TIMEOUT_MS, aterriza el dron (land) y revoca el turno del piloto.
 */
class ConnectionWatchdog(
    private val droneState: DroneState,
    private val queue: PilotQueue,
    private val drone: DroneUdp,
    private val scope: CoroutineScope,
) {

    fun start() {
        scope.launch(Dispatchers.Default) {
            while (isActive) {
                check()
                delay(Config.WATCHDOG_PERIOD_MS)
            }
        }
    }

    private suspend fun check() {
        if (!droneState.connected) return
        val lastTelemetry = droneState.lastTelemetryAt ?: return
        val silentFor = Instant.now().toEpochMilli() - lastTelemetry.toEpochMilli()
        if (silentFor <= Config.WATCHDOG_TIMEOUT_MS) return

        if (droneState.flying) {
            println("[watchdog] sin telemetria hace ${silentFor}ms -> aterrizaje de seguridad")
            droneState.flying = false
            drone.sendCommand("land")
            val user = queue.revokeActive("perdida de comunicacion con el dron")
            user?.let { println("[watchdog] turno revocado a $user") }
        }
        // Hasta que vuelva la telemetria no se considera conectado.
        droneState.connected = false
    }
}