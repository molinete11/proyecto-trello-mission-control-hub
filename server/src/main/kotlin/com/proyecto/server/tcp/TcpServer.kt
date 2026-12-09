package com.proyecto.server.tcp

import com.proyecto.common.model.ClientRole
import com.proyecto.common.model.UserCredentials
import com.proyecto.common.protocol.ClientMessage
import com.proyecto.common.protocol.ServerMessage
import com.proyecto.server.security.TlsContext
import com.proyecto.server.security.UserService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.PrintWriter
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Servidor TCP seguro (RA3/RA5): acepta SSLSockets (canal cifhado con TLS) y
 * autentica a los clientes con usuario y contrasena contra el servicio de
 * usuarios local (SHA-256 + salt).
 */
class TcpServer(
    private val sslServerSocket: SSLServerSocket = TlsContext.createServerSocket(),
    private val userService: UserService = UserService(),
    private val scope: CoroutineScope,
) {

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
    private fun authenticate(socket: SSLSocket) {
        socket.use { ssl ->
            val reader = ssl.inputStream.bufferedReader()
            val writer = PrintWriter(ssl.outputStream, true)
            val line = reader.readLine()
            val message = line?.let { ClientMessage.parse(it) }
            if (message is ClientMessage.Login) {
                val user = userService.authenticate(UserCredentials(message.username, message.password))
                if (user != null) {
                    writer.println(ServerMessage.AuthOk(user.username, ClientRole.OBSERVADOR, null).encode())
                    println("[tcp] login correcto: ${user.username}")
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
    private fun session(reader: BufferedReader, writer: PrintWriter, username: String) {
        try {
            while (true) {
                val line = reader.readLine() ?: break // el cliente cerro la conexion
                val message = line.let { ClientMessage.parse(it) } ?: continue
                when (message) {
                    is ClientMessage.Logout -> break
                    else -> writer.println(ServerMessage.Error("comandos de vuelo disponibles proximamente").encode())
                }
            }
        } catch (e: Exception) {
            println("[tcp] error en la sesion de $username: ${e.message}")
        } finally {
            println("[tcp] sesion cerrada: $username")
        }
    }
}