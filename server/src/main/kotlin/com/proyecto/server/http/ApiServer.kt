package com.proyecto.server.http

import com.proyecto.common.config.Config
import com.proyecto.common.model.DroneState
import com.proyecto.server.history.HistoryLog
import com.proyecto.server.queue.PilotQueue
import kotlinx.coroutines.runBlocking
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress

/**
 * API REST del broker (RA4): servidor HTTP plano con los endpoints definidos
 * en docs/openapi.yaml: /api/v1/queue, /api/v1/history y /api/v1/telemetry.
 */
class ApiServer(
    private val queue: PilotQueue,
    private val droneState: DroneState,
    private val history: HistoryLog,
) {

    private lateinit var server: HttpServer

    fun start(port: Int = Config.HTTP_API_PORT) {
        server = HttpServer.create(InetSocketAddress(port), 0)
        server.createContext("/api/v1/queue", ::handleQueue)
        server.createContext("/api/v1/history", ::handleHistory)
        server.createContext("/api/v1/telemetry", ::handleTelemetry)
        server.executor = null
        server.start()
        println("[http] API REST escuchando en el puerto $port")
    }

    fun stop() {
        if (::server.isInitialized) server.stop(0)
    }

    private fun handleQueue(exchange: HttpExchange) {
        val state = runBlocking { queue.state() }
        val entries = state.entries.joinToString(",") { """{"username":"${it.username}","position":${it.position}}""" }
        val active = state.activeUser?.let { "\"$it\"" } ?: "null"
        respond(exchange, 200, """{"activeUser":$active,"entries":[$entries]}""")
    }

    private fun handleHistory(exchange: HttpExchange) {
        val limit = exchange.requestURI.query
            ?.split("&")
            ?.mapNotNull { it.split("=").takeIf { p -> p.size == 2 }?.let { p -> p[0] to p[1] } }
            ?.toMap()
            ?.get("limit")
            ?.toIntOrNull()
            ?.coerceIn(1, 500)
            ?: 50
        val entries = history.recent(limit).joinToString(",") {
            """{"timestamp":"${it.timestamp}","username":"${it.username}","command":"${it.command}","result":"${it.result}"}"""
        }
        respond(exchange, 200, """{"entries":[$entries]}""")
    }

    private fun handleTelemetry(exchange: HttpExchange) {
        val tello = droneState.lastTelloFormat
        val body = if (tello != null) {
            """{"available":true,"tello":"$tello"}"""
        } else {
            """{"available":false,"tello":""}"""
        }
        respond(exchange, 200, body)
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}