package com.proyecto.client.tcp

import com.proyecto.common.config.Config
import com.proyecto.common.model.UserCredentials
import com.proyecto.common.protocol.ClientMessage
import com.proyecto.common.protocol.ServerMessage
import java.io.BufferedReader
import java.io.PrintWriter
import java.security.cert.X509Certificate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * Cliente TLS (RA3/RA5): conecta al broker con SSLSocket y hace el login.
 * Confía en el certificado autofirmado del servidor.
 *
 * Un hilo lector separa las respuestas de los mensajes push (telemetría,
 * turnos, cola), de modo que el menú nunca se desincroniza: `send` espera
 * solo la respuesta a su petición y los push se entregan a `onPush`.
 */
class TlsClient(
    private val host: String = "localhost",
    private val port: Int = Config.TCP_SERVER_PORT,
) {

    private lateinit var socket: SSLSocket
    private lateinit var reader: BufferedReader
    private lateinit var writer: PrintWriter

    /** Respuestas a peticiones (una por `send`). */
    private val responses = LinkedBlockingQueue<ServerMessage>()

    /** Últimos push recibidos, para el modo de escucha de telemetría. */
    private val pushes = LinkedBlockingQueue<ServerMessage>(PUSH_BUFFER)

    /** Callback de los mensajes push (se ejecuta en el hilo lector). */
    @Volatile var onPush: ((ServerMessage) -> Unit)? = null

    private var readerThread: Thread? = null

    /** Establece la conexión TLS y envía el login; devuelve la respuesta. */
    fun connect(credentials: UserCredentials): ServerMessage? {
        socket = sslContext().socketFactory.createSocket(host, port) as SSLSocket
        socket.startHandshake()
        reader = socket.inputStream.bufferedReader()
        writer = PrintWriter(socket.outputStream, true)
        startReader()
        return send(ClientMessage.Login(credentials.username, credentials.password))
    }

    /** Hilo lector: clasifica respuestas y push, y reparte los push. */
    private fun startReader() {
        readerThread = thread(start = true, isDaemon = true, name = "tls-client-reader") {
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val line = reader.readLine() ?: break
                    val message = ServerMessage.parse(line) ?: continue
                    if (isPush(message)) {
                        // Buffer acotado: si está lleno se descarta el más antiguo.
                        if (!pushes.offer(message)) {
                            pushes.poll()
                            pushes.offer(message)
                        }
                        onPush?.invoke(message)
                    } else {
                        responses.put(message)
                    }
                }
            } catch (_: Exception) {
                // conexión cerrada
            }
        }
    }

    /** Envía un mensaje y devuelve la siguiente respuesta (ignora los push). */
    fun send(message: ClientMessage): ServerMessage? {
        writer.println(message.encode())
        return responses.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    /** Siguiente mensaje push recibido, o null si no llega en el timeout. */
    fun nextPush(timeoutMs: Long): ServerMessage? = pushes.poll(timeoutMs, TimeUnit.MILLISECONDS)

    fun close() {
        runCatching { if (::socket.isInitialized) socket.close() }
        readerThread?.interrupt()
    }

    companion object {
        private const val RESPONSE_TIMEOUT_MS = 10_000L
        private const val PUSH_BUFFER = 64

        /** Mensajes que el servidor empuja sin que el cliente los pida. */
        fun isPush(message: ServerMessage): Boolean = when (message) {
            is ServerMessage.TurnGranted,
            is ServerMessage.TurnRevoked,
            is ServerMessage.TelemetryUpdate,
            is ServerMessage.QueueUpdate,
            -> true
            else -> false
        }
    }

    private fun sslContext(): SSLContext {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf<TrustManager>(trustAll), null)
        return context
    }
}
