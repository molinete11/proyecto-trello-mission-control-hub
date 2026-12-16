package com.proyecto.server.queue

import com.proyecto.common.config.Config
import com.proyecto.server.udp.DroneUdp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Monitor del timeout de turno: cada WATCHDOG_PERIOD_MS comprueba si el
 * turno activo ha superado los 60 segundos maximos. Si es asi, libera el turno,
 * ATERRIZA el dron y concede el turno al siguiente de la cola FIFO.
 */
class TurnTimeoutMonitor(
    private val queue: PilotQueue,
    private val drone: DroneUdp,
    private val scope: CoroutineScope,
) {

    fun start() {
        scope.launch(Dispatchers.Default) {
            while (isActive) {
                val expired = queue.releaseIfExpired()
                if (expired != null) {
                    println("[queue] timeout de turno: $expired supero ${Config.SESSION_MAX_MS / 1000}s; turno liberado")
                    drone.landIfFlying() // el dron aterriza al acabar el turno
                }
                delay(Config.WATCHDOG_PERIOD_MS)
            }
        }
    }
}