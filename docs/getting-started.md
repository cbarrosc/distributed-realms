# Ejecutar el laboratorio 01 con Task

La versión 1.1 permite controlar tres procesos Java locales y dos contenedores. El experimento sigue mostrando la pérdida de un resultado después de una escritura exitosa.

## Preparación

Usa Linux con pidfd (kernel 5.3 o superior), Python 3.9+, JDK 25, Docker con Compose v2 y [Task de go-task](https://taskfile.dev/docs/installation) (probado con 3.45.5). Maven Wrapper descarga Maven. Ejecuta los comandos desde la raíz del repositorio, con el mismo usuario. Si ya tienes Floci nativo o servicios de otra ejecución, detenlos antes de empezar.

```bash
task doctor
task up
task status
task infra:ui
```

La primera ejecución descarga imágenes y dependencias. Si el navegador no se abre, entra en [Floci UI](http://127.0.0.1:4500). Usa la región us-east-1 y la cuenta local predeterminada. Comprueba que aparecen las tablas realms-quest, realms-hero y realms-inventory en DynamoDB. En SQS busca hero-commands, inventory-commands y quest-results, cada una con su DLQ.

## 1. Establecer el resultado normal

Usa nombres nuevos en cada ensayo. Los contadores de un héroe acumulan todas sus recompensas. Los siguientes comandos generan un sufijo que debes conservar en la misma terminal.

```bash
RUN=$(date +%s)
task reward HERO=ada-$RUN REWARD=ok-$RUN
task inspect HERO=ada-$RUN REWARD=ok-$RUN
```

El POST devuelve XP_PENDING al iniciar la saga. Repite la consulta hasta ver COMPLETED, 100 XP y una poción. Repetir el POST con los mismos datos conserva los totales. Cambiar solo el héroe devuelve HTTP 409.

## 2. Interrumpir Hero

Predicción. Al reiniciar Hero, la reentrega evitará perder el comando. ¿Bastará eso para completar la saga?

```bash
task lab:01:manual REWARD=fallo-$RUN
task reward HERO=lin-$RUN REWARD=fallo-$RUN
task hero:logs
```

El primer comando inicia el entorno si hace falta y arranca Hero con la barrera para esa recompensa. Espera la línea **BUSINESS_COMMITTED_BEFORE_RESULT_PUBLICATION** del rewardId actual. Anota el messageId. Sal de los logs con Ctrl+C. Hero sigue en ejecución.

En Floci UI, inspecciona la fila de la recompensa en realms-quest y el contador hero#lin-… en realms-hero. La primera debe mostrar XP_PENDING y el segundo totalAmount igual a 100. Inventory todavía no recibió la orden. En SQS observa los contadores sin recibir ni purgar mensajes. Una recepción manual alteraría el experimento.

```bash
task hero:kill
task inspect HERO=lin-$RUN REWARD=fallo-$RUN
sleep 6
task hero:up
task hero:logs
```

Mientras Hero esté detenido, la consulta indica que no hay conexión con ese servicio. La espera supera los cinco segundos de invisibilidad. Hero vuelve sin barrera. Busca RECEIVED con el mismo messageId y un contador mayor que uno, seguido de DUPLICATE y ACK. Si no hay evidencia de reentrega en 60 segundos, el ensayo queda inconcluso. Pulsa Ctrl+C.

```bash
task inspect HERO=lin-$RUN REWARD=fallo-$RUN
grep "rewardId=fallo-$RUN " .lab/logs/hero
```

Resultado esperado para el nuevo héroe: XP_PENDING, 100 XP y cero pociones. Verifica un solo COMMIT y ninguna publicación de ExperienceGranted para esa recompensa durante el ensayo. El duplicado se confirma, de modo que la DLQ no recupera el evento. Lee el [diagnóstico](labs/01-vulnerable/findings.md).

## 3. Verificación automática y cierre

```bash
task services:stop
task lab:01
task down
```

El ensayo automático usa identificadores nuevos, comprueba ambos casos y termina sus procesos Java. Para cerrar sin repetir el ensayo basta con ejecutar `task down`. Se conservan los datos. Consulta la [referencia operativa](tooling.md) para reiniciar, limpiar o diagnosticar el laboratorio.
