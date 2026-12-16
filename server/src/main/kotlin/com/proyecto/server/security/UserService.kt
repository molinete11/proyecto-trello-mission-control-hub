package com.proyecto.server.security

import com.proyecto.common.model.User
import com.proyecto.common.model.UserCredentials
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Servicio de usuarios (RA5): carga los usuarios de un fichero local y valida
 * credenciales con SHA-256 + salt.
 *
 * Formato del fichero (un usuario por linea):
 *   usuario:salt:hash
 * donde hash = SHA-256(salt + password) en hexadecimal. Las lineas que empiezan
 * por "#" son comentarios.
 */
class UserService(private val usersFile: File = resolveUsersFile()) {

    private val users: MutableMap<String, User> = load()

    private fun load(): MutableMap<String, User> {
        if (!usersFile.exists()) return mutableMapOf()
        return usersFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split(":")
                if (parts.size != 3) null else User(parts[0], parts[1], parts[2])
            }
            .associateBy { it.username }
            .toMutableMap()
    }

    /** Valida las credenciales; devuelve el usuario o null si no coinciden. */
    fun authenticate(credentials: UserCredentials): User? {
        val user = users[credentials.username] ?: return null
        val expected = user.hash.toByteArray()
        val actual = hash(credentials.password, user.salt).toByteArray()
        return if (MessageDigest.isEqual(expected, actual)) user else null
    }

    /** Registra un usuario nuevo (genera salt y hash) y lo persiste. */
    fun register(username: String, password: String): User {
        require(username.isNotBlank() && password.isNotBlank()) { "usuario y contrasena obligatorios" }
        require(username !in users) { "usuario ya existente: $username" }
        val salt = generateSalt()
        val user = User(username, salt, hash(password, salt))
        users[username] = user
        usersFile.appendText("$username:$salt:${user.hash}\n")
        return user
    }

    fun exists(username: String): Boolean = username in users

    fun count(): Int = users.size

    companion object {
        private val SECURE_RANDOM = SecureRandom()

        /** SHA-256(salt + password) en hexadecimal. */
        fun hash(password: String, salt: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update((salt + password).toByteArray())
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** Salt aleatorio en hexadecimal (16 bytes). */
        fun generateSalt(): String =
            ByteArray(16).also { SECURE_RANDOM.nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /** Busca el fichero de usuarios en las rutas habituales de ejecucion. */
        private fun resolveUsersFile(): File =
            listOf("users.txt", "server/users.txt", "../users.txt")
                .map(::File)
                .firstOrNull { it.exists() }
                ?: File("users.txt")
    }
}