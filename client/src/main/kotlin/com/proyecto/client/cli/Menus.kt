package com.proyecto.client.cli

import com.proyecto.client.state.ClientState
import com.proyecto.client.tcp.TlsClient
import com.proyecto.common.model.ClientRole
import com.proyecto.common.protocol.ClientMessage
import com.proyecto.common.protocol.ServerMessage

/**
 * Menus CLI (RA3): observador (estado/cola/telemetria) y piloto
 * (comandos de vuelo y liberacion del turno con token).
 */
fun observerMenu(client: TlsClient, state: ClientState) {
    println("--- Menu observador ---")
    while (true) {
        println("1) Estado del dron")
        println("2) Ver cola")
        println("3) Escuchar telemetria")
        println("0) Salir")
        when (readlnOrNull()?.trim()) {
            "1" -> handle(client.send(ClientMessage.Status))
            "2" -> handle(client.send(ClientMessage.Status))
            "3" -> listenTelemetry(client)
            "0" -> return
            else -> println("Opcion no valida")
        }
    }
}

fun pilotMenu(client: TlsClient, state: ClientState) {
    println("--- Menu piloto ---")
    while (true) {
        val inQueue = state.queuePosition != null
        val active = state.token != null
        if (!inQueue && !active) println("1) Entrar en la cola")
        if (inQueue) println("2) Salir de la cola")
        if (active) println("3) Comando de vuelo")
        if (active) println("4) Liberar turno")
        println("0) Salir")
        when (readlnOrNull()?.trim()) {
            "1" -> if (!inQueue && !active) {
                val response = client.send(ClientMessage.JoinQueue)
                handle(response)
                if (response is ServerMessage.QueueJoined) {
                    state.queuePosition = response.position
                    // Margen para que llegue el TURN_GRANTED (si la cola estaba libre).
                    Thread.sleep(200)
                }
            }
            "2" -> if (inQueue) {
                handle(client.send(ClientMessage.LeaveQueue))
                state.queuePosition = null
            }
            "3" -> if (active) sendFlightCommand(client, state)
            "4" -> if (active) {
                val response = client.send(ClientMessage.Release(state.token!!))
                handle(response)
                if (response is ServerMessage.Released) state.token = null
            }
            "0" -> return
            else -> println("Opcion no valida")
        }
    }
}

/** Envia un comando de vuelo con el token del turno y muestra el resultado. */
private fun sendFlightCommand(client: TlsClient, state: ClientState) {
    print("Comando de vuelo (takeoff, land, up 50, cw 90, ...): ")
    val command = readlnOrNull()?.trim().orEmpty()
    val token = state.token ?: return
    val response = client.send(ClientMessage.FlightCommand(command, token))
    when (response) {
        is ServerMessage.CmdOk -> println("Dron: ${response.result}")
        is ServerMessage.CmdError -> println("Error ${response.code}: ${response.message}")
        is ServerMessage.Error -> println("Error: ${response.message}")
        else -> println("Respuesta inesperada")
    }
}

/** Escucha actualizaciones push (telemetria, cola, turnos) y las muestra. */
private fun listenTelemetry(client: TlsClient) {
    println("Escuchando telemetria (Ctrl+C para salir)...")
    while (true) {
        when (val response = client.nextPush(1_000)) {
            is ServerMessage.TelemetryUpdate -> println("Telemetria: ${response.telemetry.toTelloFormat()}")
            is ServerMessage.QueueUpdate -> printQueue(response)
            is ServerMessage.TurnGranted -> println("Turno concedido (token ${response.token})")
            is ServerMessage.TurnRevoked -> println("Turno revocado: ${response.reason}")
            is ServerMessage.Error -> println("Error: ${response.message}")
            else -> {} // sin novedades: seguir escuchando
        }
    }
}

private fun handle(response: ServerMessage?) {
    when (response) {
        is ServerMessage.DroneStatus -> printDroneStatus(response)
        is ServerMessage.QueueUpdate -> printQueue(response)
        is ServerMessage.QueueJoined -> printQueueJoined(response)
        is ServerMessage.QueueLeft -> println("Has salido de la cola")
        is ServerMessage.TurnGranted -> println("Turno concedido (token ${response.token})")
        is ServerMessage.TurnRevoked -> println("Turno revocado: ${response.reason}")
        is ServerMessage.Released -> println("Turno liberado")
        is ServerMessage.Error -> println("Error: ${response.message}")
        null -> println("Sin respuesta del servidor")
        else -> println("Respuesta inesperada")
    }
}

private fun printDroneStatus(status: ServerMessage.DroneStatus) {
    println("Dron conectado=${status.connected}, modo=${status.mode}, volando=${status.flying}")
}

private fun printQueue(update: ServerMessage.QueueUpdate) {
    val active = update.state.activeUser ?: "-"
    println("Cola (turno activo: $active):")
    if (update.state.entries.isEmpty()) println("  (vacia)")
    update.state.entries.forEach { println("  ${it.position}) ${it.username}${if (it.active) " [AL MANDO]" else ""}") }
}

private fun printQueueJoined(joined: ServerMessage.QueueJoined) {
    println("Entrado en la cola en posicion ${joined.position}")
}

/** Aplica un mensaje push al estado local del cliente. */
private fun applyPush(state: ClientState, message: ServerMessage) {
    when (message) {
        is ServerMessage.TurnGranted -> {
            state.token = message.token
            state.queuePosition = null
            println("\n[servidor] Turno concedido. Ya puedes enviar comandos de vuelo.")
        }
        is ServerMessage.TurnRevoked -> {
            state.token = null
            println("\n[servidor] Turno revocado: ${message.reason}")
        }
        is ServerMessage.QueueUpdate -> {
            state.queuePosition = message.state.entries
                .firstOrNull { it.username == state.username }?.position
        }
        is ServerMessage.TelemetryUpdate -> state.lastTelemetry = message.telemetry
        else -> {}
    }
}

/** Muestra el menu segun el rol de la sesion. */
fun runMenu(client: TlsClient, state: ClientState) {
    client.onPush = { message -> applyPush(state, message) }
    when (state.role) {
        ClientRole.PILOTO -> pilotMenu(client, state)
        ClientRole.OBSERVADOR, null -> observerMenu(client, state)
    }
    client.send(ClientMessage.Logout)
    client.close()
}
