package com.proyecto.server.security

import com.proyecto.common.config.Config
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

/**
 * Contexto TLS del servidor (RA5).
 *
 * Usa un keystore PKCS12 con certificado autofirmado incluido en los recursos
 * (server/src/main/resources/keystore.p12).
 *
 * Generacion del keystore (solo hace falta una vez; ya viene incluido):
 *
 *   keytool -genkeypair -alias tello -keyalg RSA -keysize 2048 -validity 3650 \
 *     -keystore server/src/main/resources/keystore.p12 -storetype PKCS12 \
 *     -storepass tello-keystore -keypass tello-keystore \
 *     -dname "CN=tello-broker, OU=DAM, O=Proyecto, L=Barcelona, C=ES" -noprompt
 */
object TlsContext {

    /** Contexto SSL del servidor: identidad (keystore) + truststore. */
    fun serverContext(): SSLContext {
        val keyStore = loadKeyStore()
        val keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keyManagerFactory.init(keyStore, Config.KEYSTORE_PASSWORD.toCharArray())
        val trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustManagerFactory.init(keyStore)
        val context = SSLContext.getInstance("TLS")
        context.init(keyManagerFactory.keyManagers, trustManagerFactory.trustManagers, null)
        return context
    }

    /** Contexto que confia en certificados autofirmados (para el cliente CLI). */
    fun trustAllContext(): SSLContext {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(trustAll), null)
        return context
    }

    /** Crea el SSLServerSocket del broker en el puerto configurado. */
    fun createServerSocket(port: Int = Config.TCP_SERVER_PORT): SSLServerSocket =
        serverContext().serverSocketFactory.createServerSocket(port) as SSLServerSocket

    private fun loadKeyStore(): KeyStore {
        val resource = Config::class.java.getResource(Config.KEYSTORE_RESOURCE)
            ?: error("Keystore no encontrado en ${Config.KEYSTORE_RESOURCE}")
        resource.openStream().use { stream ->
            val keyStore = KeyStore.getInstance(Config.KEYSTORE_TYPE)
            keyStore.load(stream, Config.KEYSTORE_PASSWORD.toCharArray())
            return keyStore
        }
    }
}