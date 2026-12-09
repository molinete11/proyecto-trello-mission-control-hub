package com.proyecto.server

import com.proyecto.server.bootstrap.DroneDetector
import com.proyecto.server.process.SimulatorProcess
import com.proyecto.server.security.UserService
import com.proyecto.server.tcp.TcpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Arranque del broker (parcial): deteccion del dron (RA1), simulador si hace
 * falta y servidor TCP seguro (RA3/RA5). La integracion completa (cola,
 * telemetria, watchdog, HTTP) llega en el commit de integracion final.
 */
fun main() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val simulatorProcess = SimulatorProcess(scope)
    simulatorProcess.registerShutdownHook()

    // RA1: detectar Tello real; si no lo hay, lanzar el simulador UDP.
    val detection = DroneDetector.detect()
    if (!detection.realDrone) {
        simulatorProcess.start(findProjectRoot())
    }

    TcpServer(userService = UserService(), scope = scope).start()

    println("[server] broker TCP listo")
}

/** Busca la raiz del proyecto Gradle desde el directorio de trabajo. */
private fun findProjectRoot(): File {
    var dir = File(System.getProperty("user.dir")).absoluteFile
    while (dir.parentFile != null && !File(dir, "gradlew").exists()) {
        dir = dir.parentFile
    }
    return dir
}