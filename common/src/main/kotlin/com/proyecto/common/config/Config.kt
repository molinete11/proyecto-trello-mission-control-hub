package com.proyecto.common.config

/**
 * Constantes compartidas del Tello Mission Control Hub.
 * Puertos, direcciones y timeouts usados por server, client y simulator.
 */
object Config {
    // --- Dron (Tello) ---
    const val TELLO_IP = "192.168.10.1"
    const val TELLO_COMMAND_PORT = 8889 // servidor -> dron (comandos UDP)
    const val TELLO_TELEMETRY_PORT = 8890 // dron -> servidor (telemetría UDP)

    // --- Servidor ---
    const val TCP_SERVER_PORT = 8443 // cliente <-> servidor (TCP con TLS)
    const val HTTP_API_PORT = 8080 // API REST (HTTP plano)

    // --- Timeouts (ms) ---
    const val DETECTION_TIMEOUT_MS = 2_000L // sonda para detectar Tello real
    const val UDP_REQUEST_TIMEOUT_MS = 3_000L // espera de ok/error del dron
    const val UDP_QUICK_TIMEOUT_MS = 5_000L // comandos rapidos ("command", consultas "?")
    const val UDP_ACTION_TIMEOUT_MS = 20_000L // comandos de accion (takeoff, land, ...)
    const val LOCAL_COMMAND_PORT = 9000 // puerto local fijo: el Tello solo responde al primero que le habla
    const val SESSION_MAX_MS = 60_000L // duración máxima de un turno
    const val WATCHDOG_PERIOD_MS = 1_000L // intervalo de comprobación del watchdog
    const val WATCHDOG_TIMEOUT_MS = 5_000L // sin telemetría este tiempo -> land
    const val TELEMETRY_PERIOD_MS = 500L // ritmo de emisión de telemetría del simulador
    const val TELEMETRY_EMIT_PERIOD_MS = 300L // ritmo máximo de difusión de telemetría a clientes
    const val KEEP_ALIVE_MS = 10_000L // el Tello aterra solo a los 15s sin ordenes: ping de bateria
    const val MIN_TAKEOFF_BATTERY = 15 // por debajo de este % el Tello rehuye el despegue

    // --- TLS ---
    const val KEYSTORE_RESOURCE = "/keystore.p12" // recurso del classpath del servidor
    const val KEYSTORE_PASSWORD = "tello-keystore"
    const val KEYSTORE_TYPE = "PKCS12"
    const val KEY_ALIAS = "tello"
}