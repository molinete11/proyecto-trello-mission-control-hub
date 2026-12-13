# Tello Mission Control Hub

Servidor central (*broker*) y cliente CLI en Kotlin para coordinar el acceso concurrente
a un dron DJI Tello (o a un simulador UDP local).

Proyecto del módulo **0490 · Programació de serveis i processos** (DAM).

## Objetivo

Un único servidor gestiona la comunicación con el dron y reparte el acceso entre varios
clientes conectados:

- Detecta al arrancar si hay un Tello real (`192.168.10.1:8889`); si no lo hay, lanza el
  simulador UDP incluido en el repositorio.
- Autentica a los clientes y cifra el canal cliente ↔ servidor (TCP sobre TLS).
- Reparte turnos de vuelo mediante una cola FIFO con un token UUID por turno.
- Difunde la telemetría del dron a todos los clientes conectados.
- Vigila la conexión (watchdog) y aterriza por seguridad si se pierde la comunicación.
- Expone una pequeña API REST (HTTP) con el estado de la cola, el historial y la telemetría.

## Módulos

| Módulo | Descripción |
|---|---|
| `common` | Modelos, protocolo de mensajes y configuración compartidos. |
| `server` | Broker: detección del dron, UDP, TCP/TLS, cola de turnos, telemetría, watchdog y API HTTP. |
| `client` | Cliente de consola (CLI) con login y menús de observador y piloto. |
| `simulator` | Simulador UDP del Tello (comandos en 8889 y telemetría en 8890). |

## Requisitos

- **JDK 17** o superior.
- Git.
- El Tello es opcional: sin él se usa el simulador incluido.

## Compilación y ejecución

El proyecto usa Gradle con *wrapper*, no hace falta instalar Gradle.

```bash
# Compilar todo el proyecto
./gradlew build

# Arrancar el servidor (broker)
./gradlew :server:run

# Arrancar el cliente CLI
./gradlew :client:run

# Arrancar solo el simulador del Tello
./gradlew :simulator:run
```

## Estructura del repositorio

```text
.
├── common/      # modelos, protocolo y configuración compartidos
├── server/      # servidor central (broker)
├── client/      # cliente CLI
├── simulator/   # simulador UDP del Tello
└── docs/        # documentación técnica (OpenAPI, protocolo, arquitectura, manual)
```

## Documentación

La documentación técnica (especificación OpenAPI, protocolo TCP/UDP, arquitectura y
manual de instalación y pruebas) se irá añadiendo en `docs/`.

## Licencia

Consulta el archivo [LICENSE](LICENSE).
