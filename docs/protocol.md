# Protocolo de comunicación — Tello Mission Control Hub

Este documento describe los tres canales de comunicación del sistema
(RA3): TCP TLS cliente↔servidor, UDP servidor→dron y UDP dron→servidor.

---

## 1. Canal TCP cliente ↔ servidor (TLS, puerto 8443)

- Transporte: TCP cifrado con TLS (`SSLServerSocket` / `SSLSocket`).
- Códificación: una línea de texto por mensaje, UTF-8, terminada en `\n`.
- Formato general: `TYPE:campo;campo;...`

### 1.1 Mensajes cliente → servidor (`common/protocol/Protocol.kt`, `ClientMessage`)

| Mensaje | Línea | Descripción |
|---|---|---|
| Login | `LOGIN:<usuario>;<password>` | Autenticación (SHA-256+salt en el servidor). |
| Comando de vuelo | `COMMAND:<cmd>;TOKEN:<token>` | Comando con el token UUID del turno (RA5). |
| Liberar turno | `RELEASE;TOKEN:<token>` | Libera el turno activo. |
| Entrar en la cola | `JOIN_QUEUE` | Se introduce en la cola FIFO de pilotos. |
| Salir de la cola | `LEAVE_QUEUE` | Se retira de la cola. |
| Estado | `STATUS` | Pide estado del dron, cola y última telemetría. |
| Cierre | `LOGOUT` | Cierra la sesión de forma limpia. |

### 1.2 Mensajes servidor → cliente (`ServerMessage`)

| Mensaje | Línea |
|---|---|
| Login correcto | `AUTH_OK:USER:<user>;ROLE:<PILOTO\|OBSERVADOR>;TOKEN:<token\|->` |
| Login rechazado | `AUTH_ERROR:REASON:<motivo>` |
| Entrada en la cola | `QUEUE_JOINED:POSITION:<n>` |
| Salida de la cola | `QUEUE_LEFT` |
| Turno concedido | `TURN_GRANTED:TOKEN:<uuid>` |
| Turno revocado | `TURN_REVOKED:REASON:<motivo>` |
| Comando aceptado | `CMD_OK:RESULT:<respuesta del dron>` |
| Comando rechazado | `CMD_ERROR:CODE:<code>;MESSAGE:<texto>` |
| Turno liberado | `RELEASED` |
| Estado del dron | `STATE:CONNECTED:<bool>;MODE:<REAL\|SIMULATION>;FLYING:<bool>` |
| Telemetría | `TELEMETRY:<texto formato Tello>` |
| Cola | `QUEUE_UPDATE:ACTIVE:<user\|->;ENTRIES:<user:pos:active>;...` |
| Error | `ERROR:MESSAGE:<texto>` |

### 1.3 Secuencia típica de una sesión

```text
cliente                                   servidor
  |-------- LOGIN:pau;pau123 ------------->|
  |<------- AUTH_OK:USER:pau;ROLE:PILOTO --|
  |-------- JOIN_QUEUE ------------------->|
  |<------- QUEUE_JOINED:POSITION:1 -------|
  |<------- TURN_GRANTED:TOKEN:<uuid> -----|   (turno inmediato si la cola iba vacía)
  |-------- COMMAND:takeoff;TOKEN:<uuid> ->|
  |<------- CMD_OK:RESULT:ok --------------|
  |<------- TELEMETRY:bat:99;... ----------|   (difusión SharedFlow, push)
  |-------- RELEASE;TOKEN:<uuid> --------->|
  |<------- RELEASED ----------------------|
  |-------- LOGOUT ----------------------->|
```

---

## 2. Canal UDP servidor → dron (puerto 8889)

- El servidor envía comandos de texto plano al Tello real (`192.168.10.1:8889`)
  o al simulador local (`127.0.0.1:8889` en modo simulación).
- Comandos válidos: `command`, `takeoff`, `land`, `up`, `down`, `left`,
  `right`, `forward`, `backward`, `cw`, `ccw`.
- Respuesta esperada: `ok` o `error` (timeout de 3 s → se reporta TIMEOUT).
- Antes de cualquier comando de vuelo se envía `command` para entrar en modo SDK.

## 3. Canal UDP dron → servidor (puerto 8890)

- El dron (o el simulador) emite telemetría periódica cada 500 ms:
  ```text
  pitch:0.5;roll:-1.2;yaw:90;velX:0;velY:0;velZ:1;bat:95;height:120;temp:33;time:15
  ```
- El servidor la parsea (`Telemetry.fromTelloFormat`), actualiza `DroneState`
  y la difunde a todos los clientes por `SharedFlow`.
- Si el watchdog no recibe telemetría durante 5 s con el dron volando →
  envía `land` y revoca el turno.

## 4. API REST HTTP (puerto 8080, RA4)

Definida en `docs/openapi.yaml` (API-First): `GET /api/v1/queue`,
`GET /api/v1/history` y `GET /api/v1/telemetry`, todas en JSON.
