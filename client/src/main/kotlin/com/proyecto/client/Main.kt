package com.proyecto.client

import com.proyecto.client.cli.runMenu
import com.proyecto.client.state.ClientState
import com.proyecto.client.tcp.TlsClient
import com.proyecto.common.model.UserCredentials
import com.proyecto.common.protocol.ClientMessage
import com.proyecto.common.protocol.ServerMessage

/**
 * Cliente CLI (RA3/RA5): conexion TLS al broker, login con usuario/contrasena
 * y menus de observador/piloto segun el rol (con posicion en la cola).
 */
fun main() {
    println("=== Tello Mission Control Hub ===")
    print("Usuario: ")
    val username = readlnOrNull().orEmpty().trim()
    print("Contrasena: ")
    val password = readlnOrNull().orEmpty()

    val client = TlsClient()
    val state = ClientState()
    val auth = runCatching { client.connect(UserCredentials(username, password)) }.getOrNull()

    when (auth) {
        is ServerMessage.AuthOk -> {
            state.username = auth.username
            state.role = auth.role
            state.token = auth.token
            state.connected = true
            println("Sesion iniciada: ${auth.username} (rol: ${auth.role})")
            state.token?.let { println("Turno activo con token: $it") }
            runMenu(client, state)
        }
        is ServerMessage.AuthError -> println("Login rechazado: ${auth.reason}")
        null -> println("Sin respuesta del servidor")
        else -> println("Respuesta inesperada del servidor")
    }

    client.close()
}
