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
        println("1) Entrar en la cola")
        if (inQueue) println("2) Salir de la cola")
        if (active) println("3) Comando de vuelo")
        if (active) println("4) Liberar turno")
        println("0) Salir")
        when (readlnOrNull()?.trim()) {
            "1" -> {
                val response = client.send(ClientMessage.JoinQueue)
                handle(response)
                if (response is ServerMessage.QueueJoined) state.queuePosition = response.position
            }
            "2" -> if (inQueue) {
                handle(client.send(ClientMessage.LeaveQueue))
                state.queuePosition = null
            }
            "3" -> if (active) sendFlightCommand(client, state)
            "4" -> if (active) {
                handle(client.send(ClientMessage.Release(state.token!!)))
                state.token = null
            }
            "0" -> return
            else -> println("Opcion no valida")
        }
    }
}

/** Envia un comando de vuelo con el token del turno y muestra el resultado. */
private fun sendFlightCommand(client: TlsClient, state: ClientState) {
    print("Comando de vuelo (takeoff, land, up, down, ...): ")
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

/** Escucha actualizaciones de telemetria y las muestra. */
private fun listenTelemetry(client: TlsClient) {
    println("Escuchando telemetria (Ctrl+C para salir del menu)...")
    while (true) {
        val response = client.receive() ?: break
        when (response) {
            is ServerMessage.TelemetryUpdate -> println("Telemetria: ${response.telemetry.toTelloFormat()}")
            is ServerMessage.QueueUpdate -> printQueue(response)
            is ServerMessage.DroneStatus -> printDroneStatus(response)
            is ServerMessage.Error -> println("Error: ${response.message}")
            else -> {}
        }
    }
}

private fun handle(response: ServerMessage?) {
    when (response) {
        is ServerMessage.DroneStatus -> printDroneStatus(response)
        is ServerMessage.QueueUpdate -> printQueue(response)
        is ServerMessage.QueueJoined -> printQueueJoined(response)
        is ServerMessage.QueueLeft -> println("Has salido de la cola")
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

/** Muestra el menu segun el rol de la sesion. */
fun runMenu(client: TlsClient, state: ClientState) {
    when (state.role) {
        ClientRole.PILOTO -> pilotMenu(client, state)
        ClientRole.OBSERVADOR, null -> observerMenu(client, state)
    }
    client.send(ClientMessage.Logout)
    client.close()
}
