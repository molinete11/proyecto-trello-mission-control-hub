package com.proyecto.client.tcp

import com.proyecto.common.config.Config
import com.proyecto.common.model.UserCredentials
import com.proyecto.common.protocol.ClientMessage
import com.proyecto.common.protocol.ServerMessage
import java.io.BufferedReader
import java.io.PrintWriter
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Cliente TLS: conecta al broker con SSLSocket y hace el login.
 * Confia en el certificado autofirmado del servidor.
 */
class TlsClient(
    private val host: String = "localhost",
    private val port: Int = Config.TCP_SERVER_PORT,
) {

    private lateinit var socket: SSLSocket
    private lateinit var reader: BufferedReader
    private lateinit var writer: PrintWriter

    /** Establece la conexion TLS y envia el login; devuelve la respuesta. */
    fun connect(credentials: UserCredentials): ServerMessage? {
        socket = sslContext().socketFactory.createSocket(host, port) as SSLSocket
        socket.startHandshake()
        reader = socket.inputStream.bufferedReader()
        writer = PrintWriter(socket.outputStream, true)
        return send(ClientMessage.Login(credentials.username, credentials.password))
    }

    /** Envia un mensaje y devuelve la respuesta del servidor. */
    fun send(message: ClientMessage): ServerMessage? {
        writer.println(message.encode())
        return receive()
    }

    /** Lee el siguiente mensaje del servidor (respuesta o push). */
    fun receive(timeoutMs: Int = 0): ServerMessage? {
        if (timeoutMs > 0) socket.soTimeout = timeoutMs
        return try {
            val line = reader.readLine() ?: return null
            ServerMessage.parse(line)
        } catch (_: java.net.SocketTimeoutException) {
            null
        } finally {
            if (timeoutMs > 0) socket.soTimeout = 0
        }
    }

    fun close() {
        runCatching { socket.close() }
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