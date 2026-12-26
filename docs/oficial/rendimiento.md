# FiruApp · Rendimiento, capacidad y decisiones de optimización

**FIR-REN · 1.0-rc.1 · 25 de diciembre de 2026 · Para revisión**

Anexo de [arquitectura](arquitectura.md) y [requisitos](requisitos.md) · Línea base `62bb198`

La primera intervención recomendada es reducir el trabajo por mascota en los listados y aislar la geocodificación de la lectura. El riesgo más importante al cambiar esas consultas es mostrar una ubicación a quien solo puede ver alertas. Por eso la primera prueba compara la autorización y los datos que recibe cada actor. Después se comparan tiempos y consumo.

Este anexo distingue el **comportamiento observado** en el código publicado, los **cálculos** derivados de ese código y las **propuestas** que requieren medición. El trabajo local en curso sobre listados y geocodificación queda fuera de esta línea base. Los valores de laboratorio están pendientes de aprobación en [D09](../catalogo-requisitos.md#decisiones-de-producto-pendientes). Las consultas y pruebas de carga de este anexo aún no se han ejecutado.

## Perfil de carga y criterios de aceptación

### P1 · Operación sostenida

Propuesta de ensayo para RNF-REN-001 y RNF-REN-009. Usar una instancia de FiruApp, PostgreSQL con PostGIS en un entorno aislado y un generador de carga independiente. Registrar CPU, memoria, límites de contenedor, versiones de Java y PostgreSQL, latencia de red, configuración y tamaño real de las tablas. Usar identidades sintéticas, simuladores de collar y dobles locales de correo, telefonía y geocodificación.

| Variable | Valor de ensayo propuesto |
| --- | --- |
| Usuarios y tráfico HTTP | 100 sesiones autenticadas y 20 solicitudes/s en total. Repartir los inicios de petición a ritmo constante. |
| Mezcla por segundo | 6 listados de mascotas, 4 mapas, 3 lecturas de ruta reciente, 3 lecturas de última página del chat, 2 consultas de alertas y 2 mensajes en grupos activos. |
| GPS en paralelo | 300 collares conocidos con una posición válida cada 15 s y fases escalonadas, equivalentes a 20 posiciones/s. |
| Datos iniciales | 1.000 mascotas, 1.000.000 de ubicaciones y 10 grupos con 10.000 mensajes cada uno. Reservar cuentas con 1, 10 y 100 mascotas accesibles. Incluir mascotas sin ubicación y otras con mucho historial. |
| Duración | 5 min de calentamiento, 30 min de medición y drenaje controlado. Restaurar el mismo conjunto inicial entre versiones. |

En los 30 minutos medidos se programan **36.000 solicitudes HTTP** y **36.000 posiciones GPS**. Contar por separado las operaciones programadas, iniciadas y terminadas. Si el generador no sostiene la tasa, la ejecución queda inconclusa. El calentamiento se excluye de los percentiles y se registran aparte las solicitudes que cruzan los límites de la ventana.

| Operación | p95 propuesto | p99 propuesto | Medición |
| --- | ---: | ---: | --- |
| Lecturas interactivas | ≤ 300 ms | ≤ 800 ms | Por método y ruta normalizada, desde el cliente hasta recibir el cuerpo completo. |
| Escritura de chat | ≤ 500 ms | ≤ 1 s | Desde el envío del mensaje hasta la respuesta de creación. |
| Posición GPS válida | ≤ 1 s | ≤ 2 s | Desde el envío de la trama hasta la confirmación de protocolo (ACK) en el simulador. |

El percentil 95 representa el tiempo que no supera el 95 % de la muestra. Informar tamaño de muestra, percentiles de operaciones exitosas y fallos por separado. Los fallos HTTP inesperados deben representar menos del 0,5 % de los intentos. Incluir respuestas de estado o cuerpo incorrectos, errores de conexión y vencimientos de espera. Una filtración de datos, una escritura duplicada o una posición válida única faltante después del drenaje invalidan el ensayo aunque se cumplan los tiempos. Las exportaciones y las pruebas de fallo tienen perfiles propios.

### P2 · Ráfaga y recuperación

Mantener el tráfico HTTP de P1 y sincronizar los 300 collares para que emitan dentro del mismo segundo cada 15 s durante cinco minutos. Así se conserva la tasa media y se modifica la concentración de trabajo. Registrar profundidad máxima de cola, tiempo hasta vaciarla, fallos y p99 de ACK por intervalo. Repetir en modo directo y con cola opcional, con los mismos datos. El objetivo propuesto es recuperar la capacidad antes de la siguiente ráfaga sin perder posiciones válidas. Si falla, aislar primero la espera de BD, el turno por terminal y la duración de cada escritura.

## Escenarios y análisis de alternativas

### E1 · Listar mascotas y mostrar la última posición

**Punto de partida.** En `GET /api/pets`, la página predeterminada tiene 50 elementos y el máximo es 100. [PetService.listForUser](../../src/main/java/com/example/pettracker/service/PetService.java) pagina en la base para ADMIN. Para otros usuarios combina mascotas propias, compartidas y temporales, elimina duplicados por ID y aplica `subList` en memoria. La consulta de mascotas propias y compartidas carece de orden explícito en esta ruta.

[PetMapper](../../src/main/java/com/example/pettracker/mapper/PetMapper.java) llama a [LocationService](../../src/main/java/com/example/pettracker/service/LocationService.java) por mascota para obtener el barrio. Cuando faltan datos locales y se habilita el proveedor, la lectura puede llamar a Nominatim e intentar guardar el resultado. Una página de 50 mascotas implica 50 búsquedas de última posición desde el mapeador y hasta 50 solicitudes externas. Es un recuento de invocaciones posibles. La cantidad real de sentencias SQL y el tiempo de retención de la conexión se deben medir.

| Alternativa | Ventaja | Coste o riesgo |
| --- | --- | --- |
| Mantener el DTO y agrupar las consultas | Conserva el contrato de los clientes existentes. Una consulta por lote puede sustituir las búsquedas individuales. | Se sigue transfiriendo información de detalle y hay que resolver los barrios pendientes sin esperar al proveedor. |
| Ofrecer una proyección breve por página | Solo carga los campos de la tarjeta o del mapa. Permite limitar filas y bytes desde SQL. | Requiere acordar el contrato, actualizar el panel y mantener compatibilidad durante la transición. |

**Decisión propuesta.** Empezar por agrupar las lecturas sin retirar campos del contrato vigente. Evaluar una proyección específica si el tamaño o el tiempo de serialización siguen dominando. Aplicar deduplicación, permisos y orden antes de paginar. Separar la consulta de barrio del camino crítico. Si el consumidor requiere el barrio en la primera respuesta, acordar antes la semántica de valor pendiente y su actualización. Evitar que una operación HTTP lenta mantenga abierta la transacción de lectura.

**Control de permisos.** El método `findLastLocationsByUserId` de [LocationRepository](../../src/main/java/com/example/pettracker/repository/LocationRepository.java), usado por `GET /api/pets/locations`, filtra por propietario o acceso permanente. El conjunto de mascotas del listado puede ser mayor. Reutilizar sin más los ID de la lista podría ampliar el acceso al mapa. Para cualquier variante que admita cuidadores, revisar aceptación, vigencia, revocación, franja recurrente y permiso de ubicación. Verificar también ciudad, barrio y dirección. La autorización se vuelve a comprobar en cada página.

**Prueba discriminante.** Medir con 1, 10 y 100 mascotas por cuenta, con barrios completos y ausentes. Usar un proveedor simulado con demoras de 0 y 500 ms y después con error. Registrar SQL por solicitud, llamadas externas, bytes y tiempo con conexión adquirida. La variante agrupada debe mantener acotadas las consultas por página, sin una consulta adicional por mascota. Verificar la ausencia de filas repetidas al combinar dos permisos para una mascota. Repetir después de revocar un permiso entre páginas.

### E2 · Rutas extensas e informes

Las rutas generales consultan los primeros 720 puntos en orden cronológico. Si se registra un punto cada 10 s durante tres horas, hay 1.080 puntos para un intervalo semiabierto. En ese ejemplo quedan 360 fuera de la primera respuesta. La ruta de paseo directo obtiene todos los puntos de collar del intervalo. El historial exportado carga el conjunto completo y genera un archivo en memoria. El límite de días de cada plan tampoco limita la frecuencia de muestreo.

**Alternativas.** La simplificación geométrica reduce el tamaño del mapa, pero puede ocultar desvíos. La paginación por la pareja `(timestamp, id)` mantiene los puntos y requiere varias peticiones. Para informes grandes, la generación por lotes reduce el uso máximo de memoria a cambio de controlar progreso, consistencia y cancelación.

**Decisión propuesta.** Conservar la ruta completa para informes y paseos directos. Ofrecer una vista simplificada solo como opción de visualización. Para una interfaz paginada nueva, ordenar por fecha e ID, mantener el límite superior del intervalo, devolver un cursor y marcar si hay continuación. Una fecha final fija no excluye inserciones tardías. Para exportaciones reproducibles, definir una instantánea consistente y registrar el corte antes de procesar por lotes. Revisar permisos al solicitar y descargar el archivo.

**Prueba.** Comparar 719, 720, 721, 725 y 100.000 puntos con fechas empatadas y registros manuales intercalados. Validar continuidad, orden, origen de cada punto y número de filas del CSV. Comparar memoria máxima, pausas del recolector, tiempo al primer byte y duración total con una y tres exportaciones simultáneas. Mantener en paralelo las lecturas de P1 para detectar interferencias.

### E3 · Ingesta de collares y geocercas

[GpsIngestionService](../../src/main/java/com/example/pettracker/service/GpsIngestionService.java) mantiene el orden por terminal dentro del proceso y compara la fecha del collar bajo un bloqueo por mascota. Un punto con fecha igual o anterior al último registro del collar se rechaza aunque cambien sus coordenadas. Los registros manuales quedan fuera de esa comparación. El ACK positivo de una posición puede reflejar una persistencia o un descarte deliberado. El fallo de infraestructura impide el ACK positivo.

| Recurso | Valor predeterminado | Interpretación |
| --- | --- | --- |
| Ejecutor GPS directo | 2 a 4 hilos y cola de 500 tareas | El control de admisión admite hasta 504 posiciones entre pendientes y activas. Una tarea puede drenar varias posiciones de un terminal. |
| Cola GPS opcional | Desactivada, 10.000 pendientes y 1 consumidor al activarse | Amortigua ráfagas en memoria a costa de demora y riesgo de pérdida al terminar el proceso. |
| Resolución de terminales | 2 a 4 hilos y cola de 1.000 tareas | Las consultas fuera de caché se apartan del hilo de red. |
| Geocercas | Cola de 200 tareas y reintento separado de 1.000 posiciones | El reintento procesa hasta 100 por ciclo, con demora predeterminada de 1 s entre ciclos. Puede detenerse antes si persiste la saturación. |

Fuentes de configuración · [application.yml](../../src/main/resources/application.yml), [AlertConfig](../../src/main/java/com/example/pettracker/config/AlertConfig.java) y [servicio de ingesta](../../src/main/java/com/example/pettracker/service/GpsIngestionService.java).

**Escalado.** El modo directo evita operar un intermediario. La cola en memoria puede absorber un pico corto. Ninguna variante coordina el orden entre procesos. Si se requieren varias réplicas de ingesta, comparar el reparto estable por terminal con una cola durable particionada y una comprobación atómica por mascota en BD. El reparto simplifica la operación, pero durante reconexiones o cambios de collar dos terminales pueden apuntar a una mascota. La cola durable permite recuperar trabajo a cambio de almacenamiento, deduplicación, monitorización y gestión de reintentos. Antes de adoptarla, acordar en D07 qué hecho autoriza el ACK.

**Prueba de fallo.** Inyectar por separado un duplicado, una inversión de orden, una demora de BD y el rechazo del ejecutor de geocercas después de persistir. En este último caso debe conservarse una sola ubicación y el ACK de éxito. Medir por separado si se encoló y ejecutó la evaluación. El desbordamiento del reintento se registra y un reinicio puede perder evaluaciones. La recuperación durable requiere diseño adicional.

### E4 · Operaciones concurrentes

Usar dos sesiones con transacciones independientes y una barrera de inicio. Verificar respuestas, estado final y efectos secundarios después de ambas confirmaciones. Repetir invirtiendo el orden de llegada. Un ensayo sin coincidencia temporal de las operaciones no prueba la contención.

| Carrera | Resultado esperado o brecha | Decisión |
| --- | --- | --- |
| Dos inicios directos para una mascota | Mismo ID y una sola fila en curso. | Conservar bloqueo de mascota e índice parcial. |
| Reserva e inicio directo | Si gana la reserva, el inicio directo devuelve el paseo reservado. Si gana el directo, iniciar la reserva devuelve 409. | El índice parcial de directos solo cubre una parte de la regla. Validar el bloqueo común en PostgreSQL. |
| Dos reingresos de un voluntario expulsado | Una solicitud pendiente por membresía y el mismo ID en ambos intentos. | Conservar bloqueo del grupo e índices únicos. Medir esperas en grupos muy activos. |
| Cierre del grupo y envío de chat | Si el cierre se confirma primero, la publicación autorizada devuelve 409. Si el mensaje entra primero, queda en el historial. | Mantener las escrituras serializadas por grupo. Leer la última página con una instantánea común para conteo y filas. |
| Dos altas cuando queda una zona disponible | Objetivo pendiente de verificar en RNF-DAT-002. El recuento seguido de inserción podría superar el cupo. | Comparar bloqueo de la mascota con contador transaccional. Preferir bloqueo para cuotas pequeñas y medir esperas. Incluir zonas desactivadas en el recuento. |

Conservar los controles de acceso al reintentar. El bloqueo por recurso reduce contención entre mascotas y grupos diferentes. Una transacción que espera a un proveedor externo durante el bloqueo también retrasa a todos los solicitantes del mismo recurso.

## Análisis de PostgreSQL

### Comparación de planes para el mapa

La consulta actual usa `DISTINCT ON` y ordena por mascota y fecha descendente. Para comparar dos estrategias con la misma semántica, los siguientes ejemplos proyectan solo ID, fecha y coordenadas, y añaden el ID descendente como desempate determinista. Este desempate es una **propuesta**. Ambos ejemplos conservan la regla de propietario o acceso permanente del mapa. Ejecutar únicamente sobre datos de prueba y sustituir 42 por una cuenta sintética existente.

```sql
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY;
SET LOCAL statement_timeout = '10s';

EXPLAIN (ANALYZE, BUFFERS, TIMING OFF, SUMMARY ON)
SELECT DISTINCT ON (l.pet_id)
       l.pet_id, l.id, l.timestamp, l.latitude, l.longitude
FROM location l JOIN pet p ON p.id = l.pet_id
WHERE p.owner_id = 42
   OR EXISTS (
       SELECT 1 FROM pet_authorized_users a
       WHERE a.user_id = 42 AND a.pet_id = p.id
   )
ORDER BY l.pet_id, l.timestamp DESC, l.id DESC;

EXPLAIN (ANALYZE, BUFFERS, TIMING OFF, SUMMARY ON)
SELECT p.id AS pet_id, u.id, u.timestamp, u.latitude, u.longitude
FROM pet p
CROSS JOIN LATERAL (
    SELECT l.id, l.timestamp, l.latitude, l.longitude
    FROM location l
    WHERE l.pet_id = p.id
    ORDER BY l.timestamp DESC, l.id DESC
    LIMIT 1
) u
WHERE p.owner_id = 42
   OR EXISTS (
       SELECT 1 FROM pet_authorized_users a
       WHERE a.user_id = 42 AND a.pet_id = p.id
   )
ORDER BY p.id;

ROLLBACK;
```

Ambas consultas omiten las mascotas sin ubicación. Comparar primero sus filas sin `EXPLAIN`, usando `EXCEPT ALL` en ambos sentidos. Después comparar el trabajo de cada plan. `LATERAL` permite buscar una fila por mascota y puede favorecer cuentas con pocas mascotas y mucho historial. Con muchas mascotas, los accesos repetidos pueden costar más que recorrer un conjunto ordenado. Medir antes de elegir.

Revisar filas reales frente a estimadas, ciclos por nodo, bloques leídos, bloques ya en memoria, ordenamientos en disco y tiempo de ejecución. Alternar el orden de ejecución para minimizar el sesgo de caché. El coste estimado del plan no se expresa en milisegundos. [EXPLAIN ANALYZE](https://www.postgresql.org/docs/15/sql-explain.html) ejecuta la consulta. La referencia de PostgreSQL detalla [LATERAL](https://www.postgresql.org/docs/15/queries-table-expressions.html#QUERIES-LATERAL) y [DISTINCT ON](https://www.postgresql.org/docs/15/sql-select.html#SQL-DISTINCT).

### Índices e integridad

El [esquema de arranque](../../src/main/resources/schema.sql) declara los siguientes índices. Comprobar en cada entorno que se hayan creado, ya que la configuración predeterminada permite continuar tras errores del script.

| Índice declarado | Uso y criterio de evaluación |
| --- | --- |
| `idx_location_pet_timestamp` | `(pet_id, timestamp DESC)` para la última ubicación y rangos. Comparar con una variante que añada `id DESC` solo si los empates u ordenamientos lo justifican. |
| `idx_location_tracker_pet_timestamp` | Misma clave con `WHERE tracker_recorded`. Sirve a consultas que restringen el origen al collar. El mapa general también admite otras fuentes. |
| `idx_search_group_messages_group_created` | `(search_group_id, created_at)`. Medir lecturas profundas y coste de contar antes de proponer cursor por fecha e ID. |
| `idx_one_active_direct_walk_per_pet` | Único por mascota cuando `started_by_id IS NOT NULL` y el estado es `IN_PROGRESS`. Protege la integridad de los paseos directos. |
| `uk_volunteer_user_search_group` y `uk_volunteer_rejoin_pending` | Restringen la membresía por usuario y grupo y la solicitud pendiente por voluntario. Son garantías de integridad. |

Un índice adicional ocupa disco y añade trabajo por escritura. Comparar tamaño, latencia de inserción GPS, volumen de escritura y p99 de lectura antes y después. Confirmar en el plan real si el predicado permite utilizar un [índice parcial](https://www.postgresql.org/docs/15/indexes-partial.html). Nunca retirar un índice de unicidad solo por su escaso uso en lecturas.

### Conexiones y crecimiento

El máximo predeterminado de Tomcat es de 200 hilos y Hikari mantiene entre 5 y 20 conexiones, con espera de adquisición de hasta 30 s. HTTP, GPS y trabajos secundarios comparten ese presupuesto. Dos réplicas con la misma configuración podrían solicitar hasta 40 conexiones. Reservar capacidad para administración, migraciones y otros consumidores antes de aumentar réplicas. Si Hikari acumula esperas, revisar primero duración de transacciones, consultas lentas y trabajo externo dentro de cada transacción.

Si se sostuvieran las 20 posiciones/s de P1 durante un día completo, se intentarían registrar 1.728.000 posiciones. Para proyectar almacenamiento, medir el crecimiento de tabla e índices por lote confirmado y multiplicarlo por el volumen esperado. Modelar por separado copias de seguridad y registros de escritura. La ventana comercial de historial no autoriza borrar datos. Acordar conservación y recuperación en D08 antes de evaluar particiones o reducción de puntos.

## Validación, despliegue y reversión

1. **Fijar el punto de comparación.** Registrar versión, plan del usuario, cardinalidades, distribución de accesos, cachés y configuración. Ejecutar los casos de permisos y concurrencia antes de tomar tiempos. El [inventario de pruebas](../catalogo-requisitos.md#inventario-de-pruebas-existentes) identifica los casos existentes. Añadir los ensayos de carga y las carreras pendientes.
2. **Medir.** Tomar una muestra de `GET /api/admin/metrics` antes y después y observar durante la prueba la espera de Hikari, las sesiones ociosas en transacción y las colas. Registrar externamente latencia por ruta, consultas por petición, llamadas a proveedores, CPU, memoria y pausas de Java. Excluir del tráfico de P1 las consultas de monitorización. Evitar identificadores de usuarios, posiciones y tokens en etiquetas.
3. **Conciliar.** Con las colas drenadas y sin reinicios, contrastar los incrementos de `receivedLocations` con la suma de `persistedLocations`, `rejectedLocations` y `failedTasks`. Los descartes ya están incluidos en fallos. Comparar además las claves de los puntos sintéticos enviados con las filas de collar guardadas. Una igualdad de contadores por sí sola puede ocultar una pérdida compensada por un duplicado.
4. **Decidir.** Ejecutar tres repeticiones por variante en condiciones equivalentes. Informar percentiles y dispersión de cada corrida. Si la diferencia queda dentro de la variación observada, mantener la alternativa más sencilla. Una mejora de lectura que incumple la integridad o degrada el ACK por encima del objetivo se descarta.
5. **Desplegar de forma gradual.** Para consultas nuevas, proponer un selector de implementación y comparar resultados en una muestra controlada. Para cambios de esquema, aplicar una migración versionada compatible con ambas versiones y validar índices antes de usarla. Reducir el alcance del despliegue ante esperas sostenidas, errores de acceso, divergencia de filas o pérdida de posiciones.
6. **Revertir.** Volver a la consulta y versión anteriores, detener la ampliación del tráfico y verificar de nuevo P1 y la conciliación. Si la versión anterior vulnera un permiso, deshabilitar la operación afectada hasta corregirla. Conservar los datos ya escritos y las restricciones de integridad. Evaluar por separado la retirada de índices experimentales.

**Registro de evidencia por ejecución.** Ingeniería debe guardar el identificador de la versión, los datos de prueba, la configuración, los planes SQL, los percentiles y los resultados de conciliación. Operaciones valida el presupuesto de recursos y la recuperación. Producto confirma las metas de D09. Hasta completar ese registro, la capacidad soportada permanece sin determinar.

## Cambio candidato en los listados

Durante la revisión se observó en la rama `perf/pet-location-lists` una variante de E1. Se describe para orientar las pruebas de integración. El inventario de 87 operaciones y el comportamiento de referencia corresponden a `62bb198`. Esta variante requiere su propia revisión de contrato al incorporarse a la línea base.

| Superficie candidata | Cambio observado | Comparación antes de adoptar |
| --- | --- | --- |
| `GET /api/pets?view=compact` | Ficha breve con nombre, tipo, raza, estado y barrio. La página se selecciona en SQL antes de leer datos auxiliares. | Comparar IDs y orden entre ficha completa y breve. Una invitación sin ubicación no debe revelar el barrio. Medir bytes, consultas y tiempo de conexión por página. |
| `GET /api/pets/locations?view=compact` | Proyección de mapa sin geocodificación inversa. La consulta lateral desempata por fecha e ID. | Probar dos posiciones con la misma hora, una mascota sin datos y otra con permiso exclusivamente temporal. Comparar la selección con la vista completa. |
| `GET /api/pets/walk-distance/week` | Una petición por página agrupa la distancia por mascota y omite los IDs sin historial autorizado. | Comparar con la suma de respuestas individuales de la misma semana. Distinguir ausencia por falta de permiso de una semana autorizada con distancia cero. |
| Resolución del barrio | Uso preferente de datos guardados y caché local por coordenadas. La aplicación limita el inicio de nuevas consultas remotas tras el presupuesto de un segundo. | Simular un proveedor lento con caché fría y caliente. El presupuesto no cancela una consulta ya iniciada. Verificar que la espera no retiene una conexión JDBC. |

Con 50 mascotas autorizadas en una página, sustituir 50 peticiones de distancia por una ahorra 49 viajes HTTP en ese paso. Esta diferencia se calcula a partir del contrato. Para saber si disminuye el trabajo total hay que medir también las filas de posiciones leídas, el tiempo de agregación y el tamaño de la respuesta.

Al adoptar la variante, revisar CU-02, CU-03 y CU-10, las brechas B03, B04 y B10, el componente de lectura y la matriz HTTP. El parámetro `view` crea representaciones alternativas de dos rutas existentes. La distancia semanal colectiva sí agrega una combinación de método y ruta.
