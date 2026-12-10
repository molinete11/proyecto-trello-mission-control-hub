package com.proyecto.client.state

import com.proyecto.common.model.ClientRole

/** Estado local de la sesion del cliente (rol, token, cola). */
class ClientState {
    var username: String? = null
    var role: ClientRole? = null
    var token: String? = null // token del turno activo (piloto)
    var queuePosition: Int? = null // posicion en la cola (piloto)
    var connected: Boolean = false
}