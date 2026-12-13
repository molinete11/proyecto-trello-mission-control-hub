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
    const val DETECTION_TIMEOUT_MS = 1_500L // sonda corta para detectar Tello real (RA1)
    const val UDP_REQUEST_TIMEOUT_MS = 3_000L // espera de ok/error del dron
    const val SESSION_MAX_MS = 60_000L // duración máxima de un turno (RA2)
    const val WATCHDOG_PERIOD_MS = 1_000L // intervalo de comprobación del watchdog (RA2)
    const val WATCHDOG_TIMEOUT_MS = 5_000L // sin telemetría este tiempo -> land
    const val TELEMETRY_PERIOD_MS = 500L // ritmo de emisión de telemetría del simulador

    // --- TLS (RA5) ---
    const val KEYSTORE_RESOURCE = "/keystore.p12" // recurso del classpath del servidor
    const val KEYSTORE_PASSWORD = "tello-keystore"
    const val KEYSTORE_TYPE = "PKCS12"
    const val KEY_ALIAS = "tello"
}