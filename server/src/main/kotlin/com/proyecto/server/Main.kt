package com.proyecto.server

import com.proyecto.common.model.ConnectionMode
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
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Arranque completo del broker central (RA1-RA5):
 *  1. RA1: deteccion del Tello real; si no existe, simulador con ProcessBuilder.
 *  2. RA3: UDP 8889 (comandos) y UDP 8890 (telemetria).
 *  3. RA2: cola FIFO con Mutex, SharedFlow de telemetria, timeout de turno y watchdog.
 *  4. RA3/RA5: servidor TCP con TLS, auth SHA-256+salt y token UUID por turno.
 *  5. RA4: API REST HTTP segun docs/openapi.yaml.
 */
fun main() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // --- RA1: deteccion del dron y proceso del simulador ---
    val simulatorProcess = SimulatorProcess(scope)
    simulatorProcess.registerShutdownHook()

    // El mismo socket detecta el dron y luego envía los comandos.
    val drone = DroneUdp(ConnectionMode.SIMULATION)
    val detection = DroneDetector.detect(drone)
    if (!detection.realDrone) {
        simulatorProcess.start(findProjectRoot())
    }

    val droneState = DroneState()
    droneState.mode = detection.mode

    // --- RA3: UDP con el dron (comandos 8889 y telemetria 8890) ---
    val queue = PilotQueue()
    val history = HistoryLog()
    val flightHandler = FlightCommandHandler(queue, drone, droneState)

    val telemetryListener = TelemetryListener(scope)
    telemetryListener.subscribe { telemetry ->
        droneState.updateTelemetry(telemetry.toTelloFormat())
        TelemetryBus.emit(ServerMessage.TelemetryUpdate(telemetry)) // RA2: SharedFlow
    }
    telemetryListener.start()

    // --- RA2: timeout de turno (60s) y watchdog de conexion ---
    TurnTimeoutMonitor(queue, scope).start()
    ConnectionWatchdog(droneState, queue, drone, scope).start()

    // --- RA3/RA5: servidor TCP seguro con autenticacion ---
    TcpServer(userService = UserService(), queue = queue, flightHandler = flightHandler,
        droneState = droneState, history = history, scope = scope).start()

    // --- RA4: API REST HTTP (openapi.yaml) ---
    val api = ApiServer(queue, droneState, history)
    api.start()

    println("[server] broker listo: TCP TLS + HTTP API + UDP dron (${detection.mode})")

    // Cierre limpio al recibir Ctrl+C (el simulador lo cierra su propio hook).
    Runtime.getRuntime().addShutdownHook(Thread {
        println("[server] cerrando broker...")
        api.stop()
        telemetryListener.close()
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