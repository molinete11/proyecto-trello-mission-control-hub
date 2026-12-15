# Tello Mission Control Hub

Proyecto del módulo **0490 — Programació de serveis i processos** (Grau Superior en Desenvolupament d'Aplicacions Multiplataforma).

Servidor central (broker) y cliente CLI en **Kotlin** para coordinar el acceso concurrente de varios usuarios a un dron **DJI Tello** (o a un simulador UDP local cuando no hay dron disponible).

## Módulos

| Módulo | Rol |
|---|---|
| `common` | Modelos, protocolo y constantes compartidas (puertos 8889/8890, IP del Tello, timeouts). |
| `server` | Broker central: autodetección de dron real/simulación, servidor TCP con TLS, autenticación, cola FIFO de turnos, telemetría y API HTTP. |
| `client` | Cliente CLI: login, menú de observador y menú de piloto. |
| `simulator` | Simulador UDP del Tello: responde comandos en el puerto 8889 y emite telemetría por el 8890. |

## Requisitos

- JDK 17 o superior.
- Gradle no hace falta instalarlo: el proyecto incluye el *wrapper* (`gradlew`).

## Compilación

```bash
./gradlew build
```

## Ejecución

```bash
./gradlew :server:run      # 1) arrancar el broker
./gradlew :client:run      # 2) arrancar un cliente (en otra terminal)
./gradlew :simulator:run   # opcional: el servidor lo arranca solo si no hay Tello real
```

> El cliente CLI es interactivo: la tarea `:client:run` ya tiene la entrada estándar conectada.

## Uso rápido (demo)

1. **Arranca el broker** (`./gradlew :server:run`). Al iniciar detecta si hay un Tello real en `192.168.10.1:8889`:
   - si responde → modo **REAL** (controla el dron físico);
   - si no → modo **SIMULACIÓN** y lanza el simulador UDP automáticamente con `ProcessBuilder`.
2. **Arranca uno o varios clientes** (`./gradlew :client:run`) e inicia sesión con un usuario de prueba.
3. **Piloto**: entra en la cola (`1`), espera a recibir el turno y envía comandos de vuelo (`takeoff`, `land`, `up/down/left/right/forward/backward/cw/ccw`). Al terminar libera el turno (`4`) o sal con `0`.
4. **Observador**: puede consultar estado/cola y escuchar la telemetría, pero no puede enviar comandos de vuelo.
5. La **API REST** queda disponible en `http://localhost:8080` (ver más abajo).

### Usuarios de prueba

| Usuario | Contraseña | Rol |
|---|---|---|
| `noel` | `noel123` | PILOTO |
| `pau` | `pau123` | PILOTO |
| `observador` | `observador123` | OBSERVADOR |

Las contraseñas se guardan como `SHA-256(salt + password)` en `server/src/main/resources/users.txt` (nunca en claro).

### Flujo de turno (piloto)

- `JOIN_QUEUE` → el servidor asigna posición FIFO y entrega un **token UUID** cuando llega el turno.
- Cada comando de vuelo se envía como `COMMAND:<cmd>;TOKEN:<uuid>`; el servidor lo rechaza si el token no es válido o ha expirado.
- El turno dura como máximo **60 s** (se libera automáticamente al expirar). También se puede liberar con `RELEASE`.
- Si el cliente piloto se desconecta teniendo el dron en vuelo, el broker ejecuta un aterrizaje de seguridad.

### Modo real con dron Tello

1. Enciende el Tello y conecta el ordenador a su WiFi (`TELLO-XXXXXX`, IP típica del PC `192.168.10.2`).
2. Arranca el broker: mostrará `modo REAL` si detecta el dron.
3. El broker entra en modo SDK (`command`), envía un *keep-alive* mientras haya un piloto volando y aterriza al liberar/desconectar.
4. Recomendaciones: volar en interior despejado, batería suficiente (>15%) y sobre una superficie plana.

Al arrancar, el servidor intenta detectar un Tello real en `192.168.10.1:8889` con un timeout corto; si no responde, pasa a modo simulación y lanza el simulador automáticamente.

## Documentación

- `docs/openapi.yaml`: especificación OpenAPI de la API del broker (API-First).
- `docs/protocol.md` y `docs/architecture.md`: protocolo TCP/UDP y arquitectura.
- `docs/manual-instalacion-pruebas.md`: manual de instalación y pruebas.

## Equipo y reparto

| Miembro | Responsabilidades |
|---|---|
| **Noel** (`molinete11`) | Gradle/base, modelos comunes, simulador UDP + `ProcessBuilder` + autodetección + shutdown hook, UDP dron 8889, cola FIFO + token UUID, watchdog, integración final, manual. |
| **Pau** (`mniokok`) | Protocolo TCP, seguridad (SHA-256+salt + TLS), servidor TCP auth, cliente CLI, telemetría UDP 8890, timeout de turno, consumo de telemetría en cliente, OpenAPI + HTTP, docs técnicas, README. |

Flujo de trabajo: `main` (estable) ← `develop` (integración) ← `feature/*`, todo por PR con revisión cruzada.

## Cumplimiento de los RA

- **RA1 (multiproceso):** autodetección del Tello real con timeout corto; simulador lanzado con `ProcessBuilder` y cerrado con shutdown hook.
- **RA2 (concurrencia):** corrutinas + `Mutex`/`Channel` (cola FIFO), `SharedFlow` (telemetría), watchdog con aterrizaje de seguridad y sesión máxima de 60 s.
- **RA3 (red):** TCP TLS cliente↔servidor, UDP 8889 servidor→dron, UDP 8890 dron→servidor.
- **RA4 (API-First):** `docs/openapi.yaml` antes de la implementación; `HttpServer` con `/queue`, `/history` y `/telemetry`.
- **RA5 (seguridad):** auth con SHA-256+salt, TLS con `SSLServerSocket`/`SSLSocket` y token UUID obligatorio en los comandos de vuelo.
