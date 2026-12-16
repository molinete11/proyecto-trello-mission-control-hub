package com.proyecto.server

import com.proyecto.common.config.Config
import com.proyecto.common.model.DroneState
import com.proyecto.common.protocol.ServerMessage
import com.proyecto.server.bootstrap.DroneDetector
import com.proyecto.server.history.HistoryLog
import com.proyecto.server.http.ApiServer
import com.proyecto.server.process.SimulatorProcess
import com.proyecto.server.queue.FlightCommandHandler
import com.proyecto.server.queue.PilotQueue
import com.proyecto.server.queue.TurnTimeoutMonitor
import com.proyecto.server.security.UserService
import com.proyecto.server.tcp.TcpServer
import com.proyecto.server.telemetry.TelemetryBus
import com.proyecto.server.udp.DroneUdp
import com.proyecto.server.udp.TelemetryListener
import com.proyecto.server.watchdog.ConnectionWatchdog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Arranque completo del broker central:
 *  1. deteccion del Tello real; si no existe, simulador con ProcessBuilder.
 *  2. UDP 8889 (comandos) y UDP 8890 (telemetria).
 *  3. cola FIFO con Mutex, SharedFlow de telemetria, timeout de turno y watchdog.
 *  4. servidor TCP con TLS, auth SHA-256+salt y token UUID por turno.
 *  5. API REST HTTP segun docs/openapi.yaml.
 */
fun main() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // --- deteccion del dron y proceso del simulador ---
    val simulatorProcess = SimulatorProcess(scope)
    simulatorProcess.registerShutdownHook()

    val detection = DroneDetector.detect()
    if (!detection.realDrone) {
        simulatorProcess.start(findProjectRoot())
    }

    val droneState = DroneState()
    droneState.mode = detection.mode

    // --- UDP con el dron (comandos 8889 y telemetria 8890) ---
    val drone = DroneUdp(detection.mode)
    // Entrar en modo SDK del dron real (el Tello exige "command" antes de volar).
    val sdk = drone.enterSdkMode()
    println("[server] modo SDK: ${sdk ?: "sin respuesta"}")

    val queue = PilotQueue()
    val history = HistoryLog()
    val flightHandler = FlightCommandHandler(queue, drone)

    val telemetryListener = TelemetryListener(scope, droneHost = if (detection.realDrone) Config.TELLO_IP else "127.0.0.1")
    var lastEmitMs = 0L
    telemetryListener.subscribe { telemetry ->
        droneState.updateTelemetry(telemetry.toTelloFormat())
        droneState.flying = drone.isFlying // sincronizar el estado visible
        // Limitar la difusion: el Tello real emite ~10 msg/s y taparia las respuestas.
        val now = System.currentTimeMillis()
        if (now - lastEmitMs >= Config.TELEMETRY_EMIT_PERIOD_MS) {
            lastEmitMs = now
            TelemetryBus.emit(ServerMessage.TelemetryUpdate(telemetry)) // SharedFlow
        }
    }
    telemetryListener.start()

    // --- timeout de turno (60s) y watchdog de conexion ---
    TurnTimeoutMonitor(queue, drone, scope).start()
    ConnectionWatchdog(droneState, queue, drone, scope).start()

    // --- keep-alive: el Tello aterra solo a los 15s sin ordenes ---
    scope.launch(Dispatchers.Default) {
        while (isActive) {
            delay(Config.WATCHDOG_PERIOD_MS)
            val idleMs = (System.nanoTime() - drone.lastCommandNanos) / 1_000_000
            if (drone.isFlying && idleMs > Config.KEEP_ALIVE_MS && queue.hasPilot()) {
                drone.sendCommand("battery?") // mantiene el dron en el aire
            }
        }
    }

    // --- servidor TCP seguro con autenticacion ---
    TcpServer(userService = UserService(), queue = queue, flightHandler = flightHandler,
        drone = drone, droneState = droneState, history = history, scope = scope).start()

    // --- API REST HTTP (openapi.yaml) ---
    val api = ApiServer(queue, droneState, history)
    api.start()

    println("[server] broker listo: TCP TLS + HTTP API + UDP dron (${detection.mode})")

    // Cierre limpio al recibir Ctrl+C.
    Runtime.getRuntime().addShutdownHook(Thread {
        println("[server] cerrando broker...")
        api.stop()
        telemetryListener.close()
        runBlocking { drone.landIfFlying() }
        simulatorProcess.stop()
    })
}

/** Busca la raiz del proyecto Gradle desde el directorio de trabajo. */
private fun findProjectRoot(): File {
    var dir = File(System.getProperty("user.dir")).absoluteFile
    while (dir.parentFile != null && !File(dir, "gradlew").exists()) {
        dir = dir.parentFile
    }
    return dir
}