package com.proyecto.server.tcp

import com.proyecto.common.model.ClientRole
import com.proyecto.common.model.DroneState
import com.proyecto.common.model.UserCredentials
import com.proyecto.common.protocol.ClientMessage
import com.proyecto.common.protocol.ServerMessage
import com.proyecto.server.history.HistoryLog
import com.proyecto.server.queue.FlightCommandHandler
import com.proyecto.server.queue.PilotQueue
import com.proyecto.server.queue.QueueEvent
import com.proyecto.server.security.TlsContext
import com.proyecto.server.security.UserService
import com.proyecto.server.telemetry.TelemetryBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.PrintWriter
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Servidor TCP seguro (RA3/RA5): acepta SSLSockets (canal cifrado con TLS),
 * autentica clientes y gestiona la sesión completa: cola FIFO, turnos con
 * token UUID, comandos de vuelo y difusión de telemetría (SharedFlow).
 */
class TcpServer(
    private val sslServerSocket: SSLServerSocket = TlsContext.createServerSocket(),
    private val userService: UserService = UserService(),
    private val queue: PilotQueue,
    private val flightHandler: FlightCommandHandler,
    private val droneState: DroneState,
    private val history: HistoryLog,
    private val scope: CoroutineScope,
) {

    /** Usuarios con rol de piloto (el resto, observador). */
    private val pilots = setOf("noel", "pau")

    /** Escritores de las sesiones activas, para entregar turnos dirigidos. */
    private val sessions = ConcurrentHashMap<String, PrintWriter>()

    /** Arranca la aceptación de conexiones de clientes y el reparto de eventos. */
    fun start() {
        scope.launch(Dispatchers.IO) { dispatchQueueEvents() }
        scope.launch(Dispatchers.IO) {
            println("[tcp] escuchando en el puerto ${sslServerSocket.localPort}")
            while (!sslServerSocket.isClosed) {
                val socket = runCatching { sslServerSocket.accept() as SSLSocket }.getOrNull()
                if (socket == null) {
                    if (!sslServerSocket.isClosed) delay(100) // evita bucle activo ante errores
                    continue
                }
                scope.launch(Dispatchers.IO) { authenticate(socket) }
            }
            println("[tcp] servidor TCP cerrado")
        }
    }

    /** Reparte los eventos de la cola: estado a todos y turnos a su dueño. */
    private suspend fun dispatchQueueEvents() {
        for (event in queue.events) {
            when (event) {
                is QueueEvent.Updated -> TelemetryBus.emit(ServerMessage.QueueUpdate(event.state))
                is QueueEvent.TurnGranted ->
                    sessions[event.username]?.let { send(it, ServerMessage.TurnGranted(event.token.token)) }
                is QueueEvent.TurnRevoked ->
                    sessions[event.username]?.let { send(it, ServerMessage.TurnRevoked(event.reason)) }
            }
        }
    }

    /** Handshake TLS y login con usuario/contraseña. */
    private suspend fun authenticate(socket: SSLSocket) {
        socket.use { ssl ->
            val reader = ssl.inputStream.bufferedReader()
            val writer = PrintWriter(ssl.outputStream, true)
            ssl.soTimeout = LOGIN_TIMEOUT_MS // evita sesiones colgadas que nunca envían LOGIN
            val line = reader.readLine()
            val message = line?.let { ClientMessage.parse(it) }
            if (message is ClientMessage.Login) {
                val user = userService.authenticate(UserCredentials(message.username, message.password))
                if (user != null) {
                    val role = if (user.username in pilots) ClientRole.PILOTO else ClientRole.OBSERVADOR
                    if (sessions.putIfAbsent(user.username, writer) != null) {
                        send(writer, ServerMessage.AuthError("el usuario ya tiene una sesión activa"))
                        return@use
                    }
                    ssl.soTimeout = 0 // la sesión ya puede esperar mensajes sin límite
                    try {
                        send(writer, ServerMessage.AuthOk(user.username, role, null))
                        println("[tcp] login correcto: ${user.username} ($role)")
                        session(reader, writer, user.username)
                    } finally {
                        // Solo limpia si esta sesión sigue siendo la registrada.
                        if (sessions.remove(user.username, writer)) cleanupSession(user.username)
                    }
                } else {
                    send(writer, ServerMessage.AuthError("usuario o contraseña inválidos"))
                    println("[tcp] login rechazado")
                }
            } else {
                send(writer, ServerMessage.Error("se esperaba LOGIN:usuario;password"))
            }
        }
    }

    /** Ciclo de vida de la sesión: bucle de mensajes y cierre seguro. */
    private suspend fun session(reader: BufferedReader, writer: PrintWriter, username: String) {
        // Difusión de telemetría/estado a este cliente vía SharedFlow (RA2).
        val broadcast = scope.launch(Dispatchers.IO) {
            TelemetryBus.messages.collect { message -> send(writer, message) }
        }
        try {
            while (true) {
                val line = reader.readLine() ?: break // el cliente cerró la conexión
                val message = line.let { ClientMessage.parse(it) } ?: continue
                when (message) {
                    is ClientMessage.JoinQueue -> {
                        try {
                            val position = queue.join(username)
                            send(writer, ServerMessage.QueueJoined(position))
                        } catch (e: IllegalArgumentException) {
                            send(writer, ServerMessage.Error(e.message ?: "no se pudo entrar en la cola"))
                        }
                    }
                    is ClientMessage.LeaveQueue -> {
                        queue.leave(username)
                        send(writer, ServerMessage.QueueLeft)
                    }
                    is ClientMessage.FlightCommand -> {
                        val result = flightHandler.execute(username, message.command, message.token)
                        history.record(username, message.command, resultLabel(result))
                        when (result) {
                            is FlightCommandHandler.Result.Accepted ->
                                send(writer, ServerMessage.CmdOk(result.droneResponse))
                            is FlightCommandHandler.Result.Rejected ->
                                send(writer, ServerMessage.CmdError(result.code, result.message))
                            is FlightCommandHandler.Result.Timeout ->
                                send(writer, ServerMessage.CmdError("TIMEOUT", result.message))
                        }
                    }
                    is ClientMessage.Release -> {
                        val turn = queue.validateToken(message.token)
                        when {
                            turn == null || turn.username != username ->
                                send(writer, ServerMessage.Error("token inválido o expirado"))
                            queue.release(username) -> send(writer, ServerMessage.Released)
                            else -> send(writer, ServerMessage.Error("no tienes el turno activo"))
                        }
                    }
                    is ClientMessage.Status -> sendStatus(writer)
                    is ClientMessage.Login -> {} // login solo al inicio de la sesión
                    is ClientMessage.Logout -> break
                }
            }
        } catch (e: Exception) {
            println("[tcp] error en la sesión de $username: ${e.message}")
        } finally {
            broadcast.cancel()
            println("[tcp] sesión cerrada: $username")
        }
    }

    /** Libera el turno (o la espera) del usuario al desconectarse. */
    private suspend fun cleanupSession(username: String) {
        val revoked = queue.revokeIfActive(username, "desconexión del cliente")
        if (!revoked) queue.leave(username)
    }

    /** Envía el estado del dron al cliente que lo pide (una sola respuesta). */
    private fun sendStatus(writer: PrintWriter) {
        send(writer, ServerMessage.DroneStatus(droneState.connected, droneState.mode, droneState.flying))
    }

    /** Etiqueta del resultado según el enum documentado en OpenAPI. */
    private fun resultLabel(result: FlightCommandHandler.Result): String = when (result) {
        is FlightCommandHandler.Result.Accepted -> "ok"
        is FlightCommandHandler.Result.Rejected -> "rejected"
        is FlightCommandHandler.Result.Timeout -> "timeout"
    }

    /** Escritura serializada: varias corrutinas comparten el mismo socket. */
    private fun send(writer: PrintWriter, message: ServerMessage) {
        synchronized(writer) { writer.println(message.encode()) }
    }

    companion object {
        /** Tiempo máximo (ms) para enviar LOGIN tras conectar. */
        private const val LOGIN_TIMEOUT_MS = 30_000
    }
}
