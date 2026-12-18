# Fase 1 · Reproducir la pérdida de un resultado

Predicción inicial. Si Hero persiste la recompensa y cae antes de publicar el resultado, SQS volverá a entregar el comando. Hero reconocerá el duplicado. La XP quedará intacta y Quest seguirá esperando.

## Cómo reconstruir la implementación

1. Parte de la especificación en `distributed_realms_plan.md`. Crea un proyecto Maven con un POM padre de Spring Boot 4.0.5, Java 25 y cuatro módulos. Genera el wrapper con `mvn wrapper:wrapper -Dmaven=3.9.11`. Los tres ejecutables dependen de `common`. Usa el plugin de Spring Boot para empaquetarlos.
2. En `common/src/main/java/lab/Event.java`, define el sobre y valida la versión, las identidades y la recompensa fija. Cada paso conserva el rewardId y enlaza el messageId anterior como causationId.
3. En `Bus.java`, configura el SDK Java 2.31.78 para Floci local, región us-east-1 y credenciales ficticias. Crea hero-commands, inventory-commands y quest-results con una DLQ por cola, cinco recepciones antes de redirigir y cinco segundos de invisibilidad. Borra la entrada solo después de que el manejador termine. Los fallos técnicos, conflictos y mensajes inválidos dejan trazas distintas y se reintentan hasta la DLQ.
4. En `Store.java`, crea una tabla por proceso (realms-quest, realms-hero y realms-inventory), con clave de texto pk. Agrupa los cambios locales y el mensaje procesado en TransactWriteItems. Usa condiciones para impedir sobrescrituras. Mantén el envío a SQS fuera de la transacción.
5. En `Quest.java`, guarda la recompensa y el comando inicial en XP_PENDING, revisión 0. Publica GrantExperience. Al recibir ExperienceGranted valida contenido y causa, cambia a ITEM_PENDING, revisión 1, y publica DeliverItem. ItemDelivered lleva a COMPLETED, revisión 2. Cada transición exige estado y revisión anteriores. Los registros de comandos conservan la correlación y carecen de un publicador de recuperación.
6. En `Participant.java`, guarda el resultado por rewardId junto con el incremento del contador del héroe. Hero suma 100 XP e Inventory suma una poción. Ambos exponen sus contadores mediante HTTP. Si la recompensa ya existe y coincide, confirma el duplicado sin republicar. Si contradice los datos guardados, registra el conflicto.
7. Añade la barrera tras la transacción de Hero y antes del envío. Verifica tanto el camino normal como la interrupción. Los registros de procesamiento sobreviven al reinicio de Java mientras Floci sigue activo.

## Preparar el entorno

Ejecuta desde la raíz del repositorio con Bash, JDK 25, curl y, para el ensayo automático, Python 3.9 o posterior. La primera compilación necesita acceso a Maven Central. El wrapper descarga Maven.

```bash
java -version
./mvnw clean verify
```

Si necesitas un JDK temporal en Linux x86-64, antes de compilar puedes ejecutar lo siguiente.

```bash
jdk=$(mktemp -d)
curl -fLsS https://corretto.aws/downloads/latest/amazon-corretto-25-x64-linux-jdk.tar.gz |
  tar -xz --strip-components=1 -C "$jdk"
export JAVA_HOME="$jdk"
export PATH="$JAVA_HOME/bin:$PATH"
```

Elige una sola instancia local y aislada de Floci. En Linux x86-64 probé el binario oficial en una terminal independiente.

```bash
dir=$(mktemp -d)
curl -fLsS https://github.com/floci-io/floci/releases/download/2.7.0/floci-aws-linux-amd64 -o "$dir/floci"
chmod +x "$dir/floci"
"$dir/floci"
```

Con Docker disponible puedes usar `docker compose up -d`. Desde la versión 1.1 Compose también incluye la consola en 4500. Consulta la [guía con Task](../../getting-started.md) para ejecutar esa variante.

## Ensayo automático

Con Floci activo y los puertos 8080 a 8082 libres, ejecuta lo siguiente.

```bash
python3 scripts/lab.py
```

El script inicia los tres procesos, prueba la repetición HTTP y el conflicto 409, reenvía comandos y un resultado con nuevos identificadores, mata Hero en la barrera, lo reinicia y comprueba la reentrega del mismo mensaje. Al salir detiene sus procesos. Guarda las trazas en `.lab/<ejecución>/`. Usa una instancia sin otros consumidores.

## Ensayo manual

Con Floci activo, abre tres terminales en la raíz con Java 25 en el PATH. Ejecuta una línea por terminal. Espera a que cada aplicación indique Started.

```bash
java -jar quest/target/quest-1.jar
PAUSE_REWARD=fallo1 java -jar hero/target/hero-1.jar
java -jar inventory/target/inventory-1.jar
```

En una cuarta terminal, inicia y consulta la recompensa normal.

```bash
iniciar() {
  curl -i -H 'Content-Type: application/json' \
    -d "{\"heroId\":\"$2\",\"xp\":100,\"item\":\"potion\"}" \
    "http://127.0.0.1:8080/rewards/$1"
}
consultar() {
  curl -sS "http://127.0.0.1:8080/rewards/$1"; echo
  curl -sS "http://127.0.0.1:8081/heroes/$2"; echo
  curl -sS "http://127.0.0.1:8082/heroes/$2"; echo
}
iniciar normal1 ada
consultar normal1 ada
```

Repite la consulta hasta ver COMPLETED, 100 XP y una poción. Repetir `iniciar normal1 ada` devuelve la recompensa existente. Prueba `iniciar normal1 otro` y comprueba el HTTP 409.

1. Ejecuta `iniciar fallo1 lin`. Espera en Hero la línea BUSINESS_COMMITTED_BEFORE_RESULT_PUBLICATION para fallo1.
2. Identifica el PID de Hero con `jps -l` y confirma que pertenece a hero-1.jar. Desde la cuarta terminal ejecuta `kill -KILL PID` sustituyendo PID por ese número. Mantén activos Floci, Inventory y Quest.
3. Deja transcurrir cinco segundos y reinicia Hero con `java -jar hero/target/hero-1.jar`, sin PAUSE_REWARD.
4. Busca RECEIVED con el mismo messageId y contador de recepción mayor que uno, luego DUPLICATE y ACK. Si no llega en 60 segundos, considera el ensayo inconcluso.
5. Ejecuta `consultar fallo1 lin`. Debes ver XP_PENDING, 100 XP y cero pociones. Verifica que para fallo1 solo hubo un COMMIT en Hero y ninguna línea PUBLISHED de ExperienceGranted durante el ensayo.

Al repetir, usa nuevos identificadores de recompensa y héroe y ajusta PAUSE_REWARD. Detén los procesos con Ctrl+C y, si usaste Compose, ejecuta `docker compose down`. Desde la versión 1.1, Compose conserva los datos en un volumen local.

## Interpretación

La idempotencia evita sumar XP dos veces. La doble escritura y la decisión de confirmar duplicados sin republicar dejan a Quest sin resultado. Republicar el resultado almacenado ante duplicados podría recuperar esta ventana si hay reentrega. En la fase 2, el outbox permitirá registrar la publicación pendiente en la misma transacción y recuperarla independientemente de la reentrega. Este ensayo acotado en Floci no demuestra equivalencia completa con AWS.
