package com.proyecto.common.model

/** Usuario almacenado localmente con hash salado (RA5). */
data class User(
    val username: String,
    val salt: String, // salt aleatorio en hexadecimal
    val hash: String, // SHA-256(salt + password) en hexadecimal
)

/** Credenciales que el cliente envía en el login. */
data class UserCredentials(
    val username: String,
    val password: String,
)