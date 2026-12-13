package com.proyecto.common.model

import java.time.Instant

/** Token UUID que habilita el turno de un piloto (RA2/RA5). */
data class SessionToken(
    val token: String,
    val username: String,
    val issuedAt: Instant,
    val expiresAt: Instant,
) {
    /** true si el token es válido en el instante dado. */
    fun isValidAt(instant: Instant): Boolean =
        !instant.isBefore(issuedAt) && instant.isBefore(expiresAt)
}