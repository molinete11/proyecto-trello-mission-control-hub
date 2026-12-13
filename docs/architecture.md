# Arquitectura — Tello Mission Control Hub

## 1. Visión general

```text
                        ┌─────────────────────────────────────────────┐
                        │              SERVIDOR CENTRAL               │
                        │            (Tello Mission Control)          │
                        │                                             │
  clientes CLI ──TLS──▶ │  tcp/ ── auth ── queue/ ── udp/ ── dron     │
  (SSLSocket, auth      │   │           │           │        │        │
  usuario+contra,       │   │           │           │        │        │
  token UUID)           │   ▼           ▼           ▼        ▼        │
                        │  SharedFlow(telemetria)  watchdog           │
                        │   │               │        │                │
                        │   │               ▼        ▼                │
                        │   │            http/ (API REST :8080)       │
                        │   │            history/ (registro)          │
                        └───┼───────────────┬─────────────────────────┘
                            │               │
                 UDP 8889 ──┘               └── UDP 8890 (telemetría)
                            ▼
                   ┌──────────────────┐
                   │  DJI Tello real  │  192.168.10.1:8889/8890
                   │  o SIMULADOR     │  127.0.0.1:8889/8890 (ProcessBuilder)
                   └──────────────────┘
```

## 2. Procesos

| Proceso | Módulo | Función |
|---|---|---|
| Broker | `server/` | Servidor central: TCP TLS, UDP dron, cola, watchdog, HTTP API. |
| Cliente CLI | `client/` | Cliente de consola: login TLS, menús observador/piloto. |
| Simulador | `simulator/` | Proceso hijo lanzado por `ProcessBuilder` cuando no hay Tello real. |

El broker lanza el simulador como **proceso hijo** con `ProcessBuilder`,
captura su stdout/stderr en corrutinas y lo cierra con un **shutdown hook**
JVM (`destroy()` → espera 5 s → `destroyForcibly()`).

## 3. Concurrencia (RA2)

- **Corrutinas** en todos los componentes de E/S (TCP, UDP, watchdog, difusión).
- **`Mutex`** en `PilotQueue`: acceso exclusivo y sin condiciones de carrera
  a la cola FIFO y al token del turno activo.
- **`Channel`** en `PilotQueue.events`: cola de eventos de cambios de la cola.
- **`SharedFlow`** en `TelemetryBus`: difusión de telemetría/estado a todos
  los clientes conectados sin bloqueos (replay 10, buffer 64).
- **Cola FIFO**: los pilotos se encolan con `JOIN_QUEUE`; el servidor concede
  turnos en orden (el primero de la cola recibe `TURN_GRANTED` con token UUID).
- **Timeout de turno**: `TurnTimeoutMonitor` libera el turno a los 60 s y pasa
  al siguiente.
- **Watchdog**: `ConnectionWatchdog` comprueba cada 1 s la última telemetría;
  si supera 5 s de silencio con el dron volando → `land` + revocación de turno.

## 4. Seguridad (RA5)

- **Auth**: usuario/password contra fichero local `server/users.txt` con
  `SHA-256(salt + password)`; salt aleatorio de 16 bytes por usuario.
- **TLS**: `SSLServerSocket`/`SSLSocket` con keystore PKCS12 autofirmado
  (`server/src/main/resources/keystore.p12`); el cliente confia en el
  certificado autofirmado.
- **Token UUID**: cada turno activo tiene un token `UUID` con caducidad de
  60 s; todo comando de vuelo lleva `COMMAND:<cmd>;TOKEN:<token>` y se
  rechaza si el token es inválido o ha expirado.

## 5. Detección del dron (RA1)

Al arrancar, el broker envía una sonda UDP `command` a `192.168.10.1:8889`
con timeout de 1,5 s:
- Responde → **modo REAL** (usa el Tello directamente).
- No responde → **modo SIMULATION** (lanza el simulador con `ProcessBuilder`).

## 6. API-First (RA4)

La especificación OpenAPI (`docs/openapi.yaml`) se escribe **antes** de la
implementación HTTP (`server/http/ApiServer.kt` con `com.sun.net.httpserver`).

## 7. Módulos Gradle

| Módulo | Tipo | Responsabilidad |
|---|---|---|
| `common/` | librería | Modelos, protocolo, constantes compartidas. |
| `server/` | aplicación | Broker central (todo lo anterior). |
| `client/` | aplicación | Cliente CLI. |
| `simulator/` | aplicación | Simulador UDP del Tello. |
