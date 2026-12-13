# Manual de instalación y pruebas — Tello Mission Control Hub

## 1. Requisitos

- JDK 17 o superior.
- Gradle Wrapper incluido (no hace falta instalar Gradle).
- Sin dependencias externas: todo usa la JDK (corrutinas de `kotlinx-coroutines`).

## 2. Compilar

```bash
./gradlew build
```

Si todo está en orden se compilan los cuatro módulos (`common`, `server`,
`client`, `simulator`).

## 3. Ejecutar el simulador (opcional, para pruebas independientes)

```bash
./gradlew :simulator:run
```

- Escucha comandos UDP en el puerto **8889** y responde `ok`/`error`.
- Emite telemetría cada 500 ms por UDP **8890**.
- El destino de la telemetría se aprende del primer comando recibido;
  también puede fijarse: `./gradlew :simulator:run --args="127.0.0.1"`.

Prueba rápida con netcat:

```bash
echo "takeoff" | nc -u -w1 127.0.0.1 8889   # -> ok
echo "xyz"      | nc -u -w1 127.0.0.1 8889   # -> error
```

## 4. Ejecutar el broker (servidor)

```bash
./gradlew :server:run
```

Al arrancar:
1. **RA1**: sonddea `192.168.10.1:8889` (1,5 s de timeout).
   - Si hay Tello real → **modo REAL**.
   - Si no → **modo SIMULATION**: lanza el simulador como proceso hijo
     (`ProcessBuilder`) y captura su salida.
2. Arranca el servidor **TCP TLS** en el puerto **8443**.
3. Arranca la **API REST** en el puerto **8080**.
4. Activa cola FIFO, watchdog y difusión de telemetría.

El cierre con `Ctrl+C` dispara el shutdown hook: el simulador hijo se cierra
limpiamente (SIGTERM → espera → SIGKILL).

### Usuarios de demo (RA5)

| Usuario | Contraseña |
|---|---|
| `noel` | `noel123` |
| `pau` | `pau123` |
| `observador` | `observador123` |

Fichero: `server/users.txt` (formato `usuario:salt:hash`, SHA-256+salt).
`noel` y `pau` tienen rol PILOTO; `observador`, rol OBSERVADOR.

## 5. Ejecutar el cliente CLI

En otra terminal:

```bash
./gradlew :client:run
```

Introduce usuario y contraseña. Según el rol se abre el menú de **piloto**
(cola, comandos de vuelo, liberar turno) o el de **observador**
(estado, cola, telemetría).

## 6. Pruebas de la API REST (RA4)

Con el broker arrancado:

```bash
curl http://localhost:8080/api/v1/queue       # estado de la cola FIFO
curl http://localhost:8080/api/v1/history     # historial de ordenes
curl "http://localhost:8080/api/v1/history?limit=10"
curl http://localhost:8080/api/v1/telemetry   # ultima telemetria del dron
```

La especificación completa está en `docs/openapi.yaml`.

## 7. Pruebas de los RA

| RA | Prueba | Resultado esperado |
|---|---|---|
| RA1 | Arrancar el broker sin Tello | Modo simulación, simulador lanzado como proceso hijo |
| RA1 | Arrancar el broker con Tello encendido | Modo real (sonda responde en 1,5 s) |
| RA2 | Dos pilotos entran en la cola | Posiciones 1 y 2; solo el primero vuela |
| RA2 | Piloto con turno 60 s | Turno liberado automáticamente |
| RA2 | Varios clientes conectados | Todos reciben telemetría (SharedFlow) |
| RA3 | `nc -u` al 8889/8890 | ok/error y telemetría según formato |
| RA3 | Cliente TLS al 8443 | Sesión cifrada, login y menús |
| RA4 | `curl` a los 3 endpoints | JSON según OpenAPI |
| RA5 | Login con contraseña incorrecta | `AUTH_ERROR` |
| RA5 | Comando con token inválido | `CMD_ERROR BAD_TOKEN` |
| RA5 | Comando con token válido | `CMD_OK` |

## 8. Solución de problemas

- **Puerto 8443/8889/8890/8080 ocupado**: cerrar el proceso que lo usa o
  esperar a que liberé el puerto.
- **El simulador no arranca desde el broker**: verificar que existe
  `simulator/build/install/simulator/lib` (el broker lo genera con
  `installDist` si falta).
- **TLS falla en el cliente**: el cliente confia en cualquier certificado
  (trust-all); regenerar el keystore con el comando de `TlsContext.kt`.
