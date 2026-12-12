package com.proyecto.server.queue

import com.proyecto.common.config.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Monitor del timeout de turno (RA2): cada WATCHDOG_PERIOD_MS comprueba si el
 * turno activo ha superado los 60 segundos; si es asi, lo libera automaticamente
 * y concede el turno al siguiente de la cola FIFO.
 */
class TurnTimeoutMonitor(
    private val queue: PilotQueue,
    private val scope: CoroutineScope,
) {

    fun start() {
        scope.launch(Dispatchers.Default) {
            while (isActive) {
                val expired = queue.releaseIfExpired()
                if (expired != null) {
                    println("[queue] timeout de turno: $expired supero ${Config.SESSION_MAX_MS / 1000}s; turno liberado")
                }
                delay(Config.WATCHDOG_PERIOD_MS)
            }
        }
    }
}