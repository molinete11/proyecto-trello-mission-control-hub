package com.proyecto.common.model

/**
 * Telemetría en formato Tello:
 * `pitch:...;roll:...;yaw:...;velX:...;velY:...;velZ:...;bat:...;height:...;temp:...;time:...`
 */
data class Telemetry(
    val pitch: Double = 0.0,
    val roll: Double = 0.0,
    val yaw: Double = 0.0,
    val velX: Double = 0.0,
    val velY: Double = 0.0,
    val velZ: Double = 0.0,
    val bat: Int = 100,
    val height: Double = 0.0,
    val temp: Int = 0,
    val time: Long = 0,
) {
    /** Serializa al formato de la API SDK del Tello. */
    fun toTelloFormat(): String = buildString {
        append("pitch:").append(pitch.toInt())
        append(";roll:").append(roll.toInt())
        append(";yaw:").append(yaw.toInt())
        append(";velX:").append(velX.toInt())
        append(";velY:").append(velY.toInt())
        append(";velZ:").append(velZ.toInt())
        append(";bat:").append(bat)
        append(";height:").append(height.toInt())
        append(";temp:").append(temp)
        append(";time:").append(time)
    }

    companion object {
        /** Parsea una cadena de telemetría en formato Tello; null si es inválida. */
        fun fromTelloFormat(raw: String): Telemetry? {
            val fields = raw.split(";").mapNotNull { field ->
                val idx = field.indexOf(':')
                if (idx <= 0) null else field.substring(0, idx).trim() to field.substring(idx + 1).trim()
            }.toMap()

            // Una cadena sin pares clave:valor no es telemetría válida.
            if (fields.isEmpty()) return null

            fun doubleOf(key: String): Double = fields[key]?.toDoubleOrNull() ?: 0.0
            fun intOf(key: String): Int = fields[key]?.toIntOrNull() ?: 0

            return Telemetry(
                pitch = doubleOf("pitch"),
                roll = doubleOf("roll"),
                yaw = doubleOf("yaw"),
                velX = doubleOf("velX"),
                velY = doubleOf("velY"),
                velZ = doubleOf("velZ"),
                bat = intOf("bat"),
                height = doubleOf("height"),
                temp = intOf("temp"),
                time = intOf("time").toLong(),
            )
        }
    }
}