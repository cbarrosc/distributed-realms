# Operación del laboratorio 1.1

Ejecuta `task` para consultar la lista de tareas. El [recorrido manual](getting-started.md) incluye los resultados esperados.

| Tareas | Efecto |
| --- | --- |
| `doctor`, `build`, `test` | Comprueban el entorno, empaquetan sin pruebas o ejecutan Maven verify. |
| `up`, `restart`, `down` | Compilan y levantan todo, reinician sin barrera o detienen todo conservando el volumen. Tras editar Java usa restart para cargar el nuevo JAR. |
| `status`, `logs` | Muestran conexiones y PID o siguen los registros de las tres JVM. |
| `infra:up`, `infra:down`, `infra:health`, `infra:logs`, `infra:ui` | Controlan los contenedores. Detén primero los consumidores si vas a parar Floci. |
| `services:up`, `services:stop` | Arrancan los JAR ya compilados con Floci activo o detienen las JVM gestionadas. |
| `hero:up`, `hero:stop`, `hero:kill`, `hero:restart`, `hero:logs` | Inician, envían SIGTERM, envían SIGKILL, reinician o siguen la traza. También admiten los prefijos quest e inventory. |
| `reward`, `inspect`, `watch` | Usan HERO y REWARD. Watch consulta cada dos segundos hasta Ctrl+C. |
| `lab:01:manual REWARD=abc` | Prepara Hero para detenerse tras el commit de abc. Hay que enviar la recompensa por separado. |
| `lab:01` | Ejecuta scripts/lab.py sin otros consumidores. Deja la infraestructura activa. |
| `reset` | Tras confirmar, detiene los procesos gestionados y elimina el volumen de Compose con las tablas y colas del proyecto. Conserva logs locales. |

## Diagnóstico

- **Puertos ocupados.** Quest, Hero e Inventory usan 8080, 8081 y 8082 en loopback. Los procesos ajenos se dejan intactos. Consulta .lab/logs y detén desde el IDE cualquier instancia externa. No borres .lab/pids mientras los procesos estén vivos.
- **Docker.** Comprueba `docker info`. Floci 2.7.0 escucha en 4566 y Floci UI 0.11.0 en 4500. La consola se conecta por la red privada de Compose, sin acceso al socket Docker. Abre el puerto 4500 directamente. El endpoint de consola bajo 4566 intentaría iniciar otro contenedor.
- **Recompensa anterior.** La persistencia sobrevive a down. Usa identificadores inéditos. Un mismo rewardId no dispara dos veces la barrera.
- **Trazas.** Las tareas manuales añaden líneas a .lab/logs por servicio. El ensayo automático imprime su directorio .lab/ID. Las vistas de los tres servicios se consultan por separado y pueden reflejar instantes distintos.
