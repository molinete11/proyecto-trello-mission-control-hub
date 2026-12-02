package com.proyecto.common.model

/** Modo de funcionamiento del hub (RA1). */
enum class ConnectionMode {
    /** Tello real detectado en 192.168.10.1:8889. */
    REAL,

    /** Simulador UDP local. */
    SIMULATION,
}

/** Estado del dron tal como lo ve el broker. */
data class DroneState(
    val connected: Boolean = false,
    val mode: ConnectionMode = ConnectionMode.SIMULATION,
    val flying: Boolean = false,
)