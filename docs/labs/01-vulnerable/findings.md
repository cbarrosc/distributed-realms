# Por qué Quest sigue esperando después de la reentrega

En la ejecución local `684b87c9a2` con Floci 2.7.0 nativo, el [experimento](experiment.md) produjo estos resultados.

| Recompensa | Estado de Quest | XP | Pociones |
| --- | --- | ---: | ---: |
| ok-684b87c9a2 | COMPLETED | 100 | 1 |
| fail-684b87c9a2 | XP_PENDING | 100 | 0 |

## Evidencia de Hero

Extracto de las trazas del comando GrantExperience para fail-684b87c9a2. Ambas recepciones tienen el mismo messageId.

```text
RECEIVED {ApproximateReceiveCount=1} type=GrantExperience rewardId=fail-684b87c9a2 messageId=f894080b-a15c-45fd-b257-4146ceefd244
COMMIT type=GrantExperience rewardId=fail-684b87c9a2 messageId=f894080b-a15c-45fd-b257-4146ceefd244
BUSINESS_COMMITTED_BEFORE_RESULT_PUBLICATION type=GrantExperience rewardId=fail-684b87c9a2 messageId=f894080b-a15c-45fd-b257-4146ceefd244
RECEIVED {ApproximateReceiveCount=2} type=GrantExperience rewardId=fail-684b87c9a2 messageId=f894080b-a15c-45fd-b257-4146ceefd244
DUPLICATE type=GrantExperience rewardId=fail-684b87c9a2 messageId=f894080b-a15c-45fd-b257-4146ceefd244
ACK type=GrantExperience rewardId=fail-684b87c9a2 messageId=f894080b-a15c-45fd-b257-4146ceefd244
```

El primer proceso confirmó el incremento y el resultado local en DynamoDB. La barrera permitió terminarlo antes del envío a SQS y antes de borrar el comando. El segundo proceso detectó la recompensa ya aplicada y borró el comando. Durante el ensayo no se registró una publicación de ExperienceGranted para esa recompensa.

En [Participant.handle](../../../common/src/main/java/lab/Participant.java), la salida por duplicado protege la XP, pero omite la publicación. Sin ese evento, [Quest](../../../quest/src/main/java/lab/Quest.java) no inicia la entrega. La DLQ tampoco interviene porque Hero confirmó el comando.

## Alternativas

Republicar el resultado almacenado al detectar un duplicado podría reparar esta ventana si llega otra copia del comando. La [propuesta de outbox](https://github.com/cbarrosc/distributed-realms/issues/1) permitiría recuperar el envío aun sin esa reentrega. En ambos casos pueden llegar resultados repetidos.

Esta observación se limita al intervalo del ensayo en Floci. La etiqueta lab-01-vulnerable conserva el comportamiento para compararlo en el futuro.
