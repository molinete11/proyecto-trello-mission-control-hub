package com.proyecto.common.protocol

import com.proyecto.common.model.ClientRole
import com.proyecto.common.model.ConnectionMode
import com.proyecto.common.model.QueueEntry
import com.proyecto.common.model.QueueState
import com.proyecto.common.model.Telemetry

/**
 * Protocolo TCP entre cliente y servidor (canal cifhado con TLS).
 *
 * Cada mensaje ocupa una linea con el formato:
 *   TYPE:campo;campo;...
 *
 * Los comandos de vuelo llevan el token del turno:
 *   COMMAND:<cmd>;TOKEN:<token>
 */

/** Mensajes que el cliente envia al servidor. */
sealed interface ClientMessage {
    /** Login con usuario y contrasena. */
    data class Login(val username: String, val password: String) : ClientMessage

    /** Comando de vuelo con el token del turno. */
    data class FlightCommand(val command: String, val token: String) : ClientMessage

    /** Liberacion del turno con el token del turno. */
    data class Release(val token: String) : ClientMessage

    /** Entrar en la cola FIFO de pilotos. */
    data object JoinQueue : ClientMessage

    /** Salir de la cola FIFO de pilotos. */
    data object LeaveQueue : ClientMessage

    /** Petición de estado/cola/telemetria actual. */
    data object Status : ClientMessage

    /** Cierre de sesion. */
    data object Logout : ClientMessage

    fun encode(): String = when (this) {
        is Login -> "LOGIN:$username;$password"
        is FlightCommand -> "COMMAND:$command;TOKEN:$token"
        is Release -> "RELEASE;TOKEN:$token"
        JoinQueue -> "JOIN_QUEUE"
        LeaveQueue -> "LEAVE_QUEUE"
        Status -> "STATUS"
        Logout -> "LOGOUT"
    }

    companion object {
        /** Parsea una linea del protocolo; null si es invalida. */
        fun parse(line: String): ClientMessage? {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return null
            // El separador puede ser ':' o ';' (p.ej. RELEASE;TOKEN:...), por eso
            // el tipo se recorta en ambos.
            val rawType = trimmed.substringBefore(':', trimmed)
            val type = rawType.substringBefore(';', rawType)
            val payload = if (':' in trimmed) trimmed.substringAfter(':') else ""
            return when (type) {
                "LOGIN" -> payload.split(";").takeIf { it.size == 2 }?.let { Login(it[0], it[1]) }
                "COMMAND" -> {
                    val parts = payload.split(";")
                    val command = parts.getOrNull(0)
                    val token = parts.getOrNull(1)?.substringAfter("TOKEN:", "")
                    if (command.isNullOrBlank() || token.isNullOrBlank()) null else FlightCommand(command, token)
                }
                "RELEASE" -> payload
                    .substringAfter("TOKEN:", payload)
                    .takeIf { it.isNotBlank() }
                    ?.let { Release(it) }
                "JOIN_QUEUE" -> JoinQueue
                "LEAVE_QUEUE" -> LeaveQueue
                "STATUS" -> Status
                "LOGOUT" -> Logout
                else -> null
            }
        }
    }
}

/** Mensajes que el servidor envia al cliente. */
sealed interface ServerMessage {
    /** Login correcto: rol asignado y token de turno si viene dado. */
    data class AuthOk(val username: String, val role: ClientRole, val token: String?) : ServerMessage

    /** Login rechazado. */
    data class AuthError(val reason: String) : ServerMessage

    /** Entrada en la cola con su posicion. */
    data class QueueJoined(val position: Int) : ServerMessage

    /** Salida de la cola. */
    data object QueueLeft : ServerMessage

    /** Turno concedido: token UUID que habilita comandos de vuelo. */
    data class TurnGranted(val token: String) : ServerMessage

    /** Turno revocado (timeout, perdida de comunicacion, etc.). */
    data class TurnRevoked(val reason: String) : ServerMessage

    /** Comando de vuelo aceptado por el dron. */
    data class CmdOk(val result: String) : ServerMessage

    /** Comando de vuelo rechazado. */
    data class CmdError(val code: String, val message: String) : ServerMessage

    /** Turno liberado por el piloto. */
    data object Released : ServerMessage

    /** Estado del dron (conexion, modo real/simulacion, vuelo). */
    data class DroneStatus(val connected: Boolean, val mode: ConnectionMode, val flying: Boolean) : ServerMessage

    /** Telemetria del dron en formato Tello. */
    data class TelemetryUpdate(val telemetry: Telemetry) : ServerMessage

    /** Instantánea de la cola FIFO. */
    data class QueueUpdate(val state: QueueState) : ServerMessage

    /** Error generico. */
    data class Error(val message: String) : ServerMessage

    fun encode(): String = when (this) {
        is AuthOk -> "AUTH_OK:USER:$username;ROLE:${role.name};TOKEN:${token ?: "-"}"
        is AuthError -> "AUTH_ERROR:REASON:$reason"
        is QueueJoined -> "QUEUE_JOINED:POSITION:$position"
        QueueLeft -> "QUEUE_LEFT"
        is TurnGranted -> "TURN_GRANTED:TOKEN:$token"
        is TurnRevoked -> "TURN_REVOKED:REASON:$reason"
        is CmdOk -> "CMD_OK:RESULT:$result"
        is CmdError -> "CMD_ERROR:CODE:$code;MESSAGE:$message"
        Released -> "RELEASED"
        is DroneStatus -> "STATE:CONNECTED:$connected;MODE:${mode.name};FLYING:$flying"
        is TelemetryUpdate -> "TELEMETRY:${telemetry.toTelloFormat()}"
        is QueueUpdate -> encodeQueue(state)
        is Error -> "ERROR:MESSAGE:$message"
    }

    private fun encodeQueue(state: QueueState): String {
        val entries = state.entries.joinToString(";") { "${it.username}:${it.position}:${it.active}" }
        return "QUEUE_UPDATE:ACTIVE:${state.activeUser ?: "-"};ENTRIES:$entries"
    }

    companion object {
        /** Parsea una linea del protocolo; null si es invalida. */
        fun parse(line: String): ServerMessage? {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return null
            val type = trimmed.substringBefore(':', trimmed)
            val payload = if (':' in trimmed) trimmed.substringAfter(':') else ""
            val fields = payload.split(";").mapNotNull { field ->
                val idx = field.indexOf(':')
                if (idx < 0) null else field.substring(0, idx) to field.substring(idx + 1)
            }.toMap()
            return when (type) {
                "AUTH_OK" -> AuthOk(
                    fields["USER"] ?: "",
                    fields["ROLE"]?.let { runCatching { ClientRole.valueOf(it) }.getOrNull() } ?: ClientRole.OBSERVADOR,
                    fields["TOKEN"]?.takeIf { it != "-" },
                )
                "AUTH_ERROR" -> AuthError(fields["REASON"] ?: "")
                "QUEUE_JOINED" -> QueueJoined(fields["POSITION"]?.toIntOrNull() ?: 0)
                "QUEUE_LEFT" -> QueueLeft
                "TURN_GRANTED" -> fields["TOKEN"]?.let { TurnGranted(it) }
                "TURN_REVOKED" -> TurnRevoked(fields["REASON"] ?: "")
                "CMD_OK" -> CmdOk(fields["RESULT"] ?: "")
                "CMD_ERROR" -> CmdError(fields["CODE"] ?: "", fields["MESSAGE"] ?: "")
                "RELEASED" -> Released
                "STATE" -> DroneStatus(
                    fields["CONNECTED"]?.toBoolean() ?: false,
                    fields["MODE"]?.let { runCatching { ConnectionMode.valueOf(it) }.getOrNull() } ?: ConnectionMode.SIMULATION,
                    fields["FLYING"]?.toBoolean() ?: false,
                )
                "TELEMETRY" -> Telemetry.fromTelloFormat(payload)?.let { TelemetryUpdate(it) }
                "QUEUE_UPDATE" -> {
                    val active = fields["ACTIVE"]?.takeIf { it != "-" }
                    val entries = (fields["ENTRIES"] ?: "")
                        .split(";")
                        .filter { it.isNotBlank() }
                        .mapIndexed { index, entry ->
                            val parts = entry.split(":")
                            QueueEntry(
                                parts.getOrNull(0) ?: "",
                                parts.getOrNull(1)?.toIntOrNull() ?: index,
                                parts.getOrNull(2)?.toBoolean() ?: false,
                            )
                        }
                    QueueUpdate(QueueState(entries, active))
                }
                "ERROR" -> Error(fields["MESSAGE"] ?: "")
                else -> null
            }
        }
    }
}