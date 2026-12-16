package com.proyecto.server.process

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Lanza el simulador UDP como proceso hijo con ProcessBuilder (RA1) y captura
 * su stdout/stderr en corrutinas.
 *
 * El simulador se ejecuta directamente con java usando la distribucion
 * instalada por Gradle (simulator/build/install/simulator), de forma que el
 * proceso hijo se puede cerrar limpiamente con destroy().
 */
class SimulatorProcess(private val scope: CoroutineScope) {

    private var process: Process? = null

    /** true si el proceso hijo del simulador esta vivo. */
    val running: Boolean get() = process?.isAlive == true

    /**
     * Lanza el simulador y captura su salida.
     * @param projectRoot raiz del repositorio Gradle (donde esta gradlew).
     * @return el proceso lanzado, o null si no se pudo arrancar.
     */
    fun start(projectRoot: File): Process? {
        if (running) return process
        ensureDistribution(projectRoot)
        val javaBin = File(System.getProperty("java.home"), "bin/java").absolutePath
        val classpath = File(projectRoot, "simulator/build/install/simulator/lib").absolutePath + File.separator + "*"
        val builder = ProcessBuilder(javaBin, "-cp", classpath, "com.proyecto.simulator.MainKt")
        builder.directory(projectRoot)
        return runCatching {
            builder.start().also {
                process = it
                captureOutput(it)
                println("[server] simulador lanzado (pid=${it.pid()})")
            }
        }.getOrElse { error ->
            println("[server] no se pudo lanzar el simulador: ${error.message}")
            null
        }
    }

    /** Captura stdout y stderr del proceso hijo en corrutinas. */
    private fun captureOutput(proc: Process) {
        scope.launch(Dispatchers.IO) {
            proc.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { println("[simulator:out] $it") }
            }
        }
        scope.launch(Dispatchers.IO) {
            proc.errorStream.bufferedReader().useLines { lines ->
                lines.forEach { println("[simulator:err] $it") }
            }
        }
    }

    /** Cierra el simulador: SIGTERM, espera y fuerza si es necesario (RA1). */
    fun stop() {
        val proc = process ?: return
        if (!proc.isAlive) {
            process = null
            return
        }
        println("[server] cerrando simulador (SIGTERM)...")
        proc.destroy()
        if (!proc.waitFor(5, TimeUnit.SECONDS)) {
            println("[server] el simulador no termina; fuerza con SIGKILL")
            proc.destroyForcibly()
            proc.waitFor(5, TimeUnit.SECONDS)
        }
        println("[server] simulador cerrado")
        process = null
    }

    /** Registra un shutdown hook de la JVM que cierra el simulador limpiamente. */
    fun registerShutdownHook() {
        Runtime.getRuntime().addShutdownHook(
            Thread {
                println("[server] shutdown hook: cerrando procesos hijo...")
                stop()
                println("[server] cierre limpio completado")
            },
        )
    }

    /** Asegura que la distribución del simulador esté al día (installDist). */
    private fun ensureDistribution(projectRoot: File) {
        val gradlew = File(projectRoot, "gradlew")
        val lib = File(projectRoot, "simulator/build/install/simulator/lib")
        if (!gradlew.exists()) {
            // Sin wrapper (p. ej. distribución ya instalada): usar lo que haya.
            check(lib.exists()) { "no hay gradlew ni distribución del simulador en $lib" }
            return
        }
        // Se ejecuta siempre: Gradle no recompila si no hay cambios, y así el
        // proceso hijo nunca arranca con una versión antigua del simulador.
        println("[server] actualizando distribucion del simulador (installDist)...")
        val builder = ProcessBuilder(gradlew.absolutePath, ":simulator:installDist", "--quiet")
        builder.directory(projectRoot)
        val proc = builder.start()
        proc.inputStream.bufferedReader().useLines { lines -> lines.forEach { println("[installDist] $it") } }
        proc.errorStream.bufferedReader().useLines { lines -> lines.forEach { println("[installDist:err] $it") } }
        proc.waitFor(5, TimeUnit.MINUTES)
        println("[server] installDist terminado (exit=${proc.exitValue()})")
        check(proc.exitValue() == 0) { "installDist falló con exit=${proc.exitValue()}" }
    }
}