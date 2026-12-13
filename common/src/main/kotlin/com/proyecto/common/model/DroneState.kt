package com.proyecto.common.model

/** Modo de funcionamiento del hub (RA1). */
enum class ConnectionMode {
    /** Tello real detectado en 192.168.10.1:8889. */
    REAL,

    /** Simulador UDP local. */
    SIMULATION,
}

/** Estado del dron tal como lo ve el broker (mutable: lo actualiza el broker). */
class DroneState {
    @Volatile var connected: Boolean = false

    @Volatile var mode: ConnectionMode = ConnectionMode.SIMULATION

    @Volatile var flying: Boolean = false

    /** Instantanea del ultimo paquete de telemetria recibido (null si nunca). */
    @Volatile var lastTelemetryAt: java.time.Instant? = null

    fun updateTelemetry() {
        lastTelemetryAt = java.time.Instant.now()
        connected = true
    }
}