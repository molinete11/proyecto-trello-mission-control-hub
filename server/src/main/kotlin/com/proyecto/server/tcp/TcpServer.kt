package com.proyecto.server.tcp

import com.proyecto.common.model.ClientRole
import com.proyecto.common.model.DroneState
import com.proyecto.common.model.UserCredentials
import com.proyecto.common.protocol.ClientMessage
import com.proyecto.common.protocol.ServerMessage
import com.proyecto.server.history.HistoryLog
import com.proyecto.server.queue.FlightCommandHandler
import com.proyecto.server.queue.PilotQueue
import com.proyecto.server.security.TlsContext
import com.proyecto.server.security.UserService
import com.proyecto.server.telemetry.TelemetryBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.PrintWriter
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Servidor TCP seguro (RA3/RA5): acepta SSLSockets (canal cifrado con TLS),
 * autentica clientes y gestiona la sesion completa: cola FIFO, turnos con
 * token UUID, comandos de vuelo y difusion de telemetria (SharedFlow).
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

    /** Arranca la aceptacion de conexiones de clientes. */
    fun start() {
        scope.launch(Dispatchers.IO) {
            println("[tcp] escuchando en el puerto ${sslServerSocket.localPort}")
            while (!sslServerSocket.isClosed) {
                val socket = runCatching { sslServerSocket.accept() as SSLSocket }.getOrNull() ?: continue
                scope.launch(Dispatchers.IO) { authenticate(socket) }
            }
            println("[tcp] servidor TCP cerrado")
        }
    }

    /** Handshake TLS y login con usuario/contrasena. */
    private suspend fun authenticate(socket: SSLSocket) {
        socket.use { ssl ->
            val reader = ssl.inputStream.bufferedReader()
            val writer = PrintWriter(ssl.outputStream, true)
            val line = reader.readLine()
            val message = line?.let { ClientMessage.parse(it) }
            if (message is ClientMessage.Login) {
                val user = userService.authenticate(UserCredentials(message.username, message.password))
                if (user != null) {
                    val role = if (user.username in pilots) ClientRole.PILOTO else ClientRole.OBSERVADOR
                    writer.println(ServerMessage.AuthOk(user.username, role, null).encode())
                    println("[tcp] login correcto: ${user.username} (${role})")
                    session(reader, writer, user.username)
                } else {
                    writer.println(ServerMessage.AuthError("usuario o contrasena invalidos").encode())
                    println("[tcp] login rechazado")
                }
            } else {
                writer.println(ServerMessage.Error("se esperaba LOGIN:usuario;password").encode())
            }
        }
    }

    /** Ciclo de vida de la sesion: bucle de mensajes y cierre seguro. */
    private suspend fun session(reader: BufferedReader, writer: PrintWriter, username: String) {
        // Difusion de telemetria/estado a este cliente via SharedFlow (RA2).
        val broadcast = scope.launch(Dispatchers.IO) {
            TelemetryBus.messages.collect { message ->
                writer.println(message.encode())
            }
        }
        try {
            while (true) {
                val line = reader.readLine() ?: break // el cliente cerro la conexion
                val message = line.let { ClientMessage.parse(it) } ?: continue
                when (message) {
                    is ClientMessage.JoinQueue -> {
                        val position = queue.join(username)
                        writer.println(ServerMessage.QueueJoined(position).encode())
                        queue.grantNextTurn()?.let { token ->
                            if (token.username == username) {
                                writer.println(ServerMessage.TurnGranted(token.token).encode())
                            }
                        }
                    }
                    is ClientMessage.LeaveQueue -> {
                        queue.leave(username)
                        writer.println(ServerMessage.QueueLeft.encode())
                    }
                    is ClientMessage.FlightCommand -> {
                        val result = flightHandler.execute(message.command, message.token)
                        history.record(username, message.command, result.toString())
                        when (result) {
                            is FlightCommandHandler.Result.Accepted ->
                                writer.println(ServerMessage.CmdOk(result.droneResponse).encode())
                            is FlightCommandHandler.Result.Rejected ->
                                writer.println(ServerMessage.CmdError(result.code, result.message).encode())
                            is FlightCommandHandler.Result.Timeout ->
                                writer.println(ServerMessage.CmdError("TIMEOUT", result.message).encode())
                        }
                    }
                    is ClientMessage.Release -> {
                        if (queue.release(username)) writer.println(ServerMessage.Released.encode())
                        else writer.println(ServerMessage.Error("no tienes el turno activo").encode())
                    }
                    is ClientMessage.Status -> sendStatus(writer)
                    is ClientMessage.Login -> {} // login solo al inicio de la sesion
                    is ClientMessage.Logout -> break
                }
            }
        } catch (e: Exception) {
            println("[tcp] error en la sesion de $username: ${e.message}")
        } finally {
            broadcast.cancel()
            println("[tcp] sesion cerrada: $username")
        }
    }

    /** Envia el estado del dron y la cola al cliente que lo pide. */
    private fun sendStatus(writer: PrintWriter) {
        writer.println(
            ServerMessage.DroneStatus(droneState.connected, droneState.mode, droneState.flying).encode(),
        )
        val state = kotlinx.coroutines.runBlocking { queue.state() }
        writer.println(ServerMessage.QueueUpdate(state).encode())
        droneState.lastTelloFormat?.let {
            com.proyecto.common.model.Telemetry.fromTelloFormat(it)?.let { t ->
                writer.println(ServerMessage.TelemetryUpdate(t).encode())
            }
        }
    }
}