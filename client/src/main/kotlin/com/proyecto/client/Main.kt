package com.proyecto.client

import com.proyecto.client.state.ClientState
import com.proyecto.client.tcp.TlsClient
import com.proyecto.common.model.UserCredentials
import com.proyecto.common.protocol.ServerMessage

/**
 * Cliente CLI (RA3/RA5): conexion TLS al broker y login con usuario/contrasena.
 * Los menus de observador y piloto se anaden en el siguiente commit.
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
            println("Sesion iniciada: ${auth.username} (${auth.role})")
        }
        is ServerMessage.AuthError -> println("Login rechazado: ${auth.reason}")
        null -> println("Sin respuesta del servidor")
        else -> println("Respuesta inesperada del servidor")
    }

    client.close()
}