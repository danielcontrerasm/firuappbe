# Base de datos de FiruApp

**FIR-DB · 1.0-rc.1 · 25 de diciembre de 2026 · Para revisión**

La base de datos enlaza tres historias de una mascota. El collar y las cargas manuales registran dónde estuvo. Los permisos, grupos y alertas determinan quién puede intervenir. Las reservas y los paseos registran quién prestó el servicio y qué recorrido comunicó. Distinguir esas historias evita atribuir a un collar los kilómetros medidos por un teléfono o conceder acceso al mapa por el solo hecho de pertenecer a un grupo.

Este documento describe la revisión `ae182f1`. El [diccionario de datos](diccionario.md) amplía los campos y las relaciones. [FIR-API](api.md) especifica las operaciones que leen o cambian esos datos. Las comprobaciones y propuestas operativas se distinguen del comportamiento implementado. La revisión del repositorio deja por verificar el catálogo, los planes de ejecución y la recuperación de cada instalación.

## 1. Alcance y fuentes de verdad

| Pregunta | Evidencia | Alcance de la evidencia |
| --- | --- | --- |
| ¿Qué lee y escribe el backend? | [Entidades](../../src/main/java/com/example/pettracker/entity/), [repositorios](../../src/main/java/com/example/pettracker/repository/) y [servicios](../../src/main/java/com/example/pettracker/service/) | 17 entidades JPA de FiruApp. Las reglas de negocio pueden ser más estrictas que las columnas. |
| ¿Qué cambia al arrancar? | [schema.sql](../../src/main/resources/schema.sql), [application.yml](../../src/main/resources/application.yml) y [configuración local](../../docker-compose.yml) | El script puede crear 10 tablas de FiruApp, presupone otras 7 y conserva 7 tablas `transit_*` ajenas a las operaciones actuales. |
| ¿Qué se instaló realmente? | Catálogos de PostgreSQL y registro del despliegue | Comprobar las definiciones, incluso si ya existe un objeto con el nombre esperado. Las consultas de las secciones 6 y 8 se ejecutan en una copia de ensayo. |

El entorno local de Compose usa PostgreSQL 15 con PostGIS 3.3. El servicio utiliza Spring Data JPA para las operaciones de dominio, `JdbcClient` para los listados de mascotas y `JdbcTemplate` para consultas de operación. Hibernate trabaja con `open-in-view=false`. El proceso debe obtener los datos necesarios antes de salir del ámbito de persistencia.

**Decisión operativa.** Para una instalación nueva se necesita una línea base compatible con las siete tablas históricas. Para una actualización se necesita un ensayo sobre una copia con los datos anteriores. Arrancar contra un volumen vacío solo con Compose y los valores predeterminados deja incompleto el esquema.

## 2. Modelo conceptual y relaciones

![Clases del dominio y derivación de la ruta de un paseo a partir del collar](figuras/05-dominio.svg)

El diagrama de clases muestra una selección del dominio. La asociación `/ruta del collar` es derivada. Se reconstruye con la mascota y el intervalo del paseo. En las tres vistas entidad–relación siguientes, el círculo indica mínimo cero, la barra indica uno y la pata de cuervo indica muchos. El asterisco destaca atributos obligatorios del modelo. `PK`, `FK` y `UQ` identifican claves primarias, foráneas y únicas. Las relaciones de las tablas históricas deben cotejarse con el catálogo.

### 2.1 Identidad, acceso y rastreo

![Relaciones entre usuarios, verificación, mascotas, permisos, ubicaciones, geocercas y alertas](figuras/04a-datos.svg)

Un usuario puede ser propietario de varias mascotas y compartir otras. `pet.owner_id` identifica al dueño, `pet_authorized_users` concede acceso permanente y `temporary_pet_access` conserva invitaciones independientes. Una mascota sin dueño es representable en el mapeo. El inicio de paseo directo exige que exista un dueño.

El rastreador se busca por `pet.terminal_id`. `imei` es otro atributo. Cada fila de `location` es una observación y `tracker_recorded` distingue el origen acreditado como collar. El valor `false` también cubre datos anteriores a la incorporación del indicador. Una alerta se asocia a la mascota. El texto de `alert.metadata` puede incluir hora y coordenadas, sin claves que identifiquen la posición o la zona concreta.

### 2.2 Búsqueda y colaboración

![Relaciones del grupo con su creador, mascota, miembros, mensajes y revisiones de reingreso](figuras/04b-datos.svg)

La visibilidad del grupo (`PRIVATE` o `PUBLIC`), su estado (`ACTIVE` o `CLOSED`) y la situación del miembro son independientes. El creador figura tanto en `created_by` como en la tabla de membresías. Salir conserva la fila. Una revocación exige revisión para volver. El historial de solicitudes reside en `volunteer_rejoin_requests` y solo se admite una pendiente por membresía.

Cada solicitud de reingreso guarda la membresía y el grupo. Sus dos claves foráneas comprueban existencia por separado. Una revisión de calidad debe confirmar además que el grupo corresponde al de la membresía. El remitente de un mensaje se enlaza a `users`. El permiso de publicar se evalúa al escribir, incluso si el remitente ya escribió antes.

### 2.3 Reservas y paseos

![Relaciones de perfiles de paseador, solicitudes, mensajes, paseos y puntos del teléfono](figuras/04c-datos.svg)

El perfil de paseador pertenece a una cuenta. La solicitud conserva dueño, perfil, hora solicitada, condiciones económicas y confirmación. Puede existir sin mascota vinculada. La conversación de negociación pertenece a la solicitud. Su precio acordado se copia al paseo al iniciarlo, con preferencia por la cotización del paseador sobre el presupuesto del dueño.

| Dato consultado | Procedencia | Consecuencia |
| --- | --- | --- |
| Recorrido directo | `dog_walks.started_by_id` identifica al iniciador. Se consultan filas de `location` con `tracker_recorded=true` de la misma mascota entre inicio y fin, ambos inclusive. | Un paseo puede carecer de puntos. Una purga de ubicaciones también altera su ruta histórica. |
| Trayecto del paseador | `dog_walk_positions.dog_walk_id` vincula cada posición del teléfono a una sesión. | El punto conserva su propio `recorded_at`. El historial del collar sigue siendo independiente. |
| Distancia semanal | [PetWalkDistanceService](../../src/main/java/com/example/pettracker/service/PetWalkDistanceService.java) consume solo posiciones de paseos asociados a las mascotas solicitadas. | Un paseo directo con puntos del collar y sin posiciones de teléfono aporta cero kilómetros al informe. |

### 2.4 Fechas, coordenadas y precisión

[AppTimeService](../../src/main/java/com/example/pettracker/service/AppTimeService.java) usa `APP_TIME_ZONE`, por defecto `America/Bogota`. La ingesta convierte el instante del collar a `LocalDateTime` antes de escribir `location.timestamp`. `walk_requests.requested_start` también representa hora local. La aceptación, la expiración, el comienzo real del paseo y los puntos del teléfono usan `Instant` y columnas con zona en el SQL. Las franjas recurrentes usan horas sin zona y días de la semana separados por comas.

Al cambiar de zona hay que conservar la interpretación original de las observaciones y probar las transiciones de horario. [PetWalkService](../../src/main/java/com/example/pettracker/service/PetWalkService.java) omite en la ruta directa las horas locales que admiten cero o más de un desfase válido. Los precios del esquema de paseadores usan `numeric(10,2)`. La moneda carece de una columna propia.

[GeofencingService](../../src/main/java/com/example/pettracker/service/GeofencingService.java) recibe pares de latitud y longitud, construye coordenadas JTS con longitud en X y latitud en Y, y cierra el anillo del polígono. PostGIS almacena `geometry(Polygon,4326)`. Para un círculo, el borde queda dentro si la distancia en metros es igual al radio. Para un polígono, el [predicado `contains` de JTS](https://locationtech.github.io/jts/javadoc/org/locationtech/jts/geom/Geometry.html) excluye el borde. La evaluación carga las zonas habilitadas por mascota. Basta estar dentro de una zona para evitar la alerta y, sin zonas habilitadas, no se evalúa una salida.

## 3. Integridad física

Las 17 entidades usan un identificador `Long` generado por identidad. En PostgreSQL se espera `bigint`. El script declara `GENERATED BY DEFAULT AS IDENTITY` para las diez tablas de aplicación que crea. Tras importar identificadores explícitos conviene comprobar que la próxima inserción no colisiona con los existentes. Las imágenes de mascota y grupo se guardan en `bytea`. Las consultas de listado proyectan columnas concretas para evitar su transferencia.

### 3.1 Unicidad, referencias y eliminación

| Relación o valor | Mecanismo | Caso límite |
| --- | --- | --- |
| Correo | `User.email` es obligatorio y único para JPA. `ux_users_email_lower` añade unicidad sobre `LOWER(email)`, expresión que usa [UserRepository](../../src/main/java/com/example/pettracker/repository/UserRepository.java). | Dos cuentas que solo difieran en mayúsculas impiden instalar el índice. La expresión conserva los espacios. |
| Verificación | `email_verification_token` tiene dos restricciones únicas, una para `user_id` y otra para `token_hash`. | El DDL de creación declara `ON DELETE CASCADE` hacia el token al eliminar la cuenta. Una FK creada antes por Hibernate puede carecer de esta acción. |
| Identificación del collar | `Pet.imei` declara unicidad JPA. El SQL añade un índice ordinario sobre IMEI y uno único parcial sobre `terminal_id`. | Se admiten terminales nulos en distintas filas. Una cadena vacía cuenta como valor para el índice. |
| Acceso permanente | `ux_pet_authorized_user` restringe la pareja obligatoria `(pet_id, user_id)`. | La misma pareja admite varias invitaciones temporales. El script tampoco hace único `invitation_token_hash`. |
| Membresía y reingreso | `uk_volunteer_user_search_group` controla la pareja usuario y grupo. `uk_volunteer_rejoin_pending` controla la solicitud pendiente de cada miembro. | La primera regla cubre también a miembros inactivos. Conviene revisar nulos en las claves históricas. |
| Perfil y ejecución | `dog_walker_profiles.user_id` y `dog_walks.walk_request_id` son únicos por separado. El índice parcial de paseos directos se detalla en la sección 6. | El perfil requiere cuenta. La referencia a la solicitud admite nulos, por lo que pueden coexistir varios paseos sin reserva. |

En PostgreSQL las [claves primarias y restricciones únicas](https://www.postgresql.org/docs/15/indexes-unique.html) crean índices únicos. Por defecto, los valores nulos no se consideran iguales en esas claves. Una clave foránea garantiza que la referencia informada exista. El control de acceso, la correspondencia de dueño y mascota y la elección entre paseo directo y reservado corresponden al servicio.

[PetService.delete](../../src/main/java/com/example/pettracker/service/PetService.java) devuelve conflicto si existen grupos asociados, intenta el borrado y fuerza `flush` para detectar referencias que lo impidan. No hay una eliminación general en cascada del historial. Antes de retirar datos, inventariar dependencias y decidir qué conservar por separado.

### 3.2 Restricciones de dominio

Estas seis restricciones `CHECK` figuran en el SQL de FiruApp. Las dos de `users` se vuelven a crear. Las restantes se declaran al crear sus tablas. De estos seis campos, el único que el script declara además `NOT NULL` es `volunteer_rejoin_requests.status`.

| Nombre en el script | Campo | Valores admitidos cuando se informa |
| --- | --- | --- |
| `users_role_check` | `users.role` | `USER`, `WALKER`, `ADMIN` |
| `users_plan_check` | `users.plan` | `BASIC`, `FAMILY`, `PREMIUM` |
| `dog_walker_profiles_approval_status_check` | `dog_walker_profiles.approval_status` | `PENDING`, `APPROVED`, `REJECTED` |
| `walk_requests_status_check` | `walk_requests.status` | `PENDING`, `NEGOTIATING`, `ACCEPTED`, `REJECTED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED` |
| `dog_walks_status_check` | `dog_walks.status` | `IN_PROGRESS`, `COMPLETED`, `CANCELLED` |
| `volunteer_rejoin_status_check` | `volunteer_rejoin_requests.status` | `PENDING`, `APPROVED`, `REJECTED` |

En el ensayo de creación con Hibernate de la sección 8 se observaron además restricciones sobre `pet.status` (`ACTIVE`, `LOST`), `geofence.type` (`CIRCLE`, `POLYGON`), `alert.alert_type` (`BOUNDARY`, `LOST`, `MANUAL`) y `alert.status` (`OPEN`, `CLOSED`). El script de compatibilidad por sí solo no las incorpora a las tablas históricas.

Las transiciones válidas dependen del estado anterior, del actor y de la operación. Por ejemplo, el valor `ACCEPTED` puede ser legal en una fila aunque falte la evidencia temporal de confirmación. Consultar el [ciclo de la reserva](figuras/16-estados-reserva.svg) y el [ciclo de la membresía](figuras/17-estados-miembro.svg) junto a FIR-API.

## 4. Transacciones, concurrencia y reintentos

### 4.1 Dos inicios para la misma mascota

![Secuencia de dos transacciones que compiten por iniciar un paseo directo y otro reservado](figuras/18-escritura.svg)

La secuencia supone una reserva aceptada, una mascota vinculada y ausencia inicial de paseos activos. [PetRepository.findForWalkUpdate](../../src/main/java/com/example/pettracker/repository/PetRepository.java) toma un bloqueo pesimista de escritura sobre la mascota. [WalkerMarketplaceService](../../src/main/java/com/example/pettracker/service/WalkerMarketplaceService.java) bloquea primero la solicitud, valida al paseador y luego toma el bloqueo común si existe mascota. El paseo y el nuevo estado de la solicitud se confirman en la misma transacción.

- **Repetir un inicio directo** devuelve el estado del paseo en curso, incluso si lo inició el paseador de una reserva. El indicador `canFinish` se calcula para quien consulta.
- **Repetir la misma reserva** devuelve el paseo existente cuando ambos registros siguen en `IN_PROGRESS`. Una solicitud en otro estado o un paseo previo incompatible provoca conflicto.
- **Iniciar otra reserva** con una mascota ya en paseo provoca `409`. Si la reserva carece de mascota, solo operan la protección de la solicitud y la unicidad de `walk_request_id`.
- **Escribir por fuera del servicio** puede dejar dos sesiones activas de distinto origen. El índice parcial solo restringe las que tienen `started_by_id`. Antes de proponer una unicidad global por mascota activa se deben estudiar las filas históricas y la compatibilidad con reservas sin mascota.

### 4.2 Otras unidades de trabajo

| Operación | Qué coordina la aplicación | Garantía y riesgo restante |
| --- | --- | --- |
| Crear grupo | [VolunteerService](../../src/main/java/com/example/pettracker/service/VolunteerService.java) bloquea la cuenta del creador sujeto a cuota, cuenta grupos y guarda el grupo con las membresías iniciales. | El bloqueo serializa altas de ese creador que siguen el mismo camino. El recuento incluye grupos cerrados. |
| Unirse o pedir reingreso | Se bloquea el grupo antes de leer la membresía. Un miembro activo conserva su fila y una persona revocada reutiliza su solicitud pendiente. | Los índices únicos también limitan las carreras entre procesos. El cierre del grupo bloquea nuevas admisiones. |
| Leer y publicar en el chat | [SearchGroupChatService](../../src/main/java/com/example/pettracker/service/SearchGroupChatService.java) usa `REPEATABLE_READ` al contar y consultar la última página. Al escribir bloquea el grupo y valida acceso y estado. | La misma lectura conserva su vista durante el cálculo. Una petición posterior puede ver mensajes nuevos. Se ordena por `created_at, id`. |
| Compartir o crear una zona | [PetAccessService](../../src/main/java/com/example/pettracker/service/PetAccessService.java) devuelve la relación permanente si ya existe. Ambos servicios cuentan filas antes del alta. | La unicidad de la pareja impide compartirla dos veces. Dos altas diferentes pueden superar la cuota si leen el mismo recuento. Ensayar con el último cupo libre. |
| Aceptar una invitación | [TemporaryPetAccessService](../../src/main/java/com/example/pettracker/service/TemporaryPetAccessService.java) busca el resumen del token, marca aceptación y lo borra. | Una repetición posterior ya no encuentra el resumen. No hay bloqueo explícito ni actualización condicional que demuestre consumo único simultáneo. |

[VolunteerNotificationService](../../src/main/java/com/example/pettracker/service/VolunteerNotificationService.java) procesa eventos de comunidad después de la confirmación con `AFTER_COMMIT` y una transacción aparte de solo lectura (`REQUIRES_NEW`). Si el aviso falla, el dato confirmado permanece. El código carece de una tabla de entregas pendientes que permita garantizar el reenvío tras un reinicio.

### 4.3 Ingesta de posiciones

[GpsIngestionService](../../src/main/java/com/example/pettracker/service/GpsIngestionService.java) procesa en orden de llegada por terminal. Valida identidad, señal, coordenadas finitas y rangos. Con los valores por defecto acepta instantes desde diez minutos antes de la recepción hasta cinco minutos después, extremos incluidos.

1. El proceso toma un bloqueo local por mascota para cubrir también el cambio de terminal. Consulta el máximo `timestamp` de la mascota con `tracker_recorded=true`.
2. Si el instante local entrante es igual o anterior al máximo, rechaza la observación. En otro caso guarda la posición y solicita la evaluación asíncrona de geocercas. El guardado del repositorio y la evaluación tienen límites transaccionales distintos.
3. Si el ejecutor rechaza la tarea, una cola local admite hasta 1.000 evaluaciones. Se reintentan hasta 100 por ciclo, con demora predeterminada de un segundo. Una cola llena o un reinicio pueden dejar una posición persistida sin evaluar.

Los dos pasos de consulta e inserción carecen de un bloqueo compartido entre réplicas. El índice parcial de rastreo admite duplicados. Una restricción única por mascota e instante de collar protegería frente a empates. Dos instantes distintos aún podrían confirmarse fuera de orden. Una alternativa es serializar ambos pasos por mascota en PostgreSQL. Antes de cambiar el diseño, medir esperas y rendimiento con terminales concentrados en pocas mascotas.

Una carga manual se guarda en la transacción de la petición. `processGpsUpdate` rechaza fechas futuras y solicita evaluación asíncrona antes de terminar la transacción. Puede repetirse con la misma hora. No adelanta el máximo del collar, aunque puede aparecer como última ubicación general. Cada evaluación fuera de todas las zonas habilitadas puede generar otra alerta.

## 5. Listados y consultas críticas

![Actividad de lectura para fichas, mapa y agregados semanales con sus filtros de acceso](figuras/19-listados.svg)

[PetListController](../../src/main/java/com/example/pettracker/controller/PetListController.java), [PetListService](../../src/main/java/com/example/pettracker/service/PetListService.java) y [PetListRepository](../../src/main/java/com/example/pettracker/repository/PetListRepository.java) definen tres consultas de negocio bajo `/api/pets`. Al contar sentencias conviene separar la autenticación y la resolución del usuario. Una sola sentencia SQL puede ejecutar una búsqueda interna por cada mascota visible.

| Lectura | Selección y orden | Forma del resultado |
| --- | --- | --- |
| `GET /api/pets`, completa o `view=compact` | Para un usuario ordinario combina propiedad, acceso permanente y permisos temporales válidos. Ordena primero permanentes y después temporales, por `id` dentro de cada bloque. `ROLE_ADMIN` obtiene todas por `id`. | Una sentencia con `LEFT JOIN LATERAL` conserva las mascotas sin punto o sin permiso de ubicación. La ficha completa añade el dueño y la referencia a la imagen. La tarjeta puede incluir barrio. |
| `GET /api/pets/locations`, completa o `view=compact` | Solo propias o compartidas permanentemente, incluso para `ADMIN`. `UNION` quita repeticiones. Orden por mascota, sin paginación. | Una sentencia con `JOIN LATERAL` excluye mascotas sin posiciones. La variante compacta omite columnas de dirección y geocodificación. |
| `GET /api/pets/walk-distance/week` | Aplica `can_history` **después** de paginar las mascotas. Puede devolver menos entradas que las fichas de esa misma página. | Una consulta obtiene los identificadores. Si quedan filas, una segunda recorre las posiciones de todos esos paseos dentro de la transacción de lectura. |

### 5.1 Vigencia y paginación

Para fichas y distancias, `page` parte de 0 y `size` de 50. Una página negativa pasa a 0. El tamaño efectivo se limita al intervalo de 1 a 100 y el desplazamiento se calcula con `long`. Un usuario con un acceso permanente y dos invitaciones a la misma mascota recibe una sola entrada para esa mascota. `bool_or` consolida de forma independiente permanencia, ubicación e historial.

La consulta usa un único instante para fecha, día y hora locales. Exige `active`, aceptación registrada, ausencia de revocación y vigencia inclusiva. En recurrencia exige además coincidencia del día y de la franja horaria. La creación exige inicio anterior al fin de la franja. El procesamiento periódico de vencimientos puede retrasarse sin ampliar la ventana de lectura.

**Ejemplo de integración.** Si la primera página de tamaño dos contiene una mascota propia y una temporal con permiso solo de ubicación, las fichas incluyen ambas. El informe semanal conserva la propia. El mapa muestra la propia únicamente si tiene punto. Para combinar los resultados, usar el identificador de mascota y conservar los límites de la página original.

### 5.2 Último punto, direcciones y distancia

Las consultas laterales de los listados piden `ORDER BY timestamp DESC, id DESC LIMIT 1` sin restringir origen. El mayor identificador desempata. Un `timestamp` nulo podría quedar primero por el [orden descendente de PostgreSQL](https://www.postgresql.org/docs/15/indexes-ordering.html). Inventariar esos nulos antes de considerar `NULLS LAST`. Los métodos individuales de [LocationRepository](../../src/main/java/com/example/pettracker/repository/LocationRepository.java) que ordenan únicamente por fecha pueden resolver empates de otra forma.

Para fichas, tarjetas y mapa completo, el servicio consume las filas antes de resolver direcciones. Si falta alguna coordenada o ya hay información de dirección o de resolución, conserva lo almacenado. En los demás casos puede iniciar una consulta al proveedor durante el primer segundo desde la entrada al método. Luego utiliza solo aciertos de caché. Una consulta iniciada antes del límite puede finalizar después. Este presupuesto tampoco limita la duración del SQL.

[DogWalkPositionRepository](../../src/main/java/com/example/pettracker/repository/DogWalkPositionRepository.java) solicita lotes de 256 puntos y ordena por paseo, hora e identificador. La semana del informe colectivo empieza el lunes local y excluye la medianoche del siguiente lunes. El servicio suma la distancia Haversine entre puntos consecutivos del mismo paseo y asigna cada segmento al día del segundo punto. El primer punto de la semana no enlaza con la semana anterior. Devuelve siete días por mascota autorizada, redondeados a dos decimales en kilómetros.

## 6. Inventario de índices

El script contiene **34 instrucciones de creación de índices**. De las **29 correspondientes a FiruApp**, cinco son únicas y cinco tienen predicado parcial. Estas dos categorías se superponen. Las otras cinco pertenecen a Transit. Se muestra el orden de columnas que pide el script. Los índices de respaldo de claves y restricciones se contabilizan aparte.

### 6.1 Identidad, permisos y seguimiento

| Tabla | Índice | Clave y condición |
| --- | --- | --- |
| `users` | `ux_users_email_lower` | `UNIQUE (LOWER(email))` |
| `pet` | `idx_pet_owner_id` | `(owner_id)` |
| `pet` | `idx_pet_imei` | `(imei)` |
| `pet` | `ux_pet_terminal_id` | `UNIQUE (terminal_id) WHERE terminal_id IS NOT NULL` |
| `pet_authorized_users` | `idx_pet_authorized_users_user` | `(user_id)` |
| `temporary_pet_access` | `idx_temporary_pet_access_user_pet` | `(user_id, pet_id, active)` |
| `temporary_pet_access` | `idx_temporary_pet_access_pet_dates` | `(pet_id, starts_at, expires_at)` |
| `location` | `idx_location_pet_timestamp` | `(pet_id, timestamp DESC)` |
| `location` | `idx_location_tracker_pet_timestamp` | `(pet_id, timestamp DESC) WHERE tracker_recorded` |
| `location` | `idx_location_timestamp` | `(timestamp DESC)` |
| `geofence` | `idx_geofence_pet_id` | `(pet_id)` |
| `alert` | `idx_alert_pet_created` | `(pet_id, created_at DESC)` |

El índice general por mascota y fecha respalda búsquedas de última ubicación y rangos. El parcial restringe las entradas al collar y puede servir al máximo de la ingesta y al recorrido directo. El índice solo por fecha atiende búsquedas globales. Ninguno de los tres incorpora `id` como desempate. Las zonas se buscan por mascota y la geometría se evalúa en Java. No se declara un índice espacial sobre `geofence.polygon`.

### 6.2 Comunidad

| Tabla | Índice | Clave y condición |
| --- | --- | --- |
| `search_group` | `idx_search_group_pet_id` | `(pet_id)` |
| `volunteer` | `uk_volunteer_user_search_group` | `UNIQUE (user_id, search_group_id)` |
| `volunteer` | `idx_volunteer_user_active` | `(user_id, active)` |
| `volunteer` | `idx_volunteer_group_active` | `(search_group_id, active)` |
| `volunteer_rejoin_requests` | `uk_volunteer_rejoin_pending` | `UNIQUE (volunteer_id) WHERE status = 'PENDING'` |
| `volunteer_rejoin_requests` | `idx_volunteer_rejoin_group_status_created` | `(search_group_id, status, created_at)` |
| `search_group_messages` | `idx_search_group_messages_group_created` | `(search_group_id, created_at)` |

El orden de columnas favorece búsquedas de miembros por usuario o grupo y de solicitudes de un grupo por estado. La consulta de chat resuelve además los empates por identificador. El conteo por creador al aplicar la cuota no dispone de índice explícito sobre `search_group.created_by` en este script.

### 6.3 Perfiles, solicitudes y paseos

| Tabla | Índice | Clave y condición |
| --- | --- | --- |
| `dog_walker_profiles` | `idx_dog_walker_profiles_status_active_created` | `(approval_status, active, created_at DESC)` |
| `dog_walker_profiles` | `idx_dog_walker_profiles_user_id` | `(user_id)` |
| `walk_requests` | `idx_walk_requests_owner_created` | `(owner_id, created_at DESC)` |
| `walk_requests` | `idx_walk_requests_walker_created` | `(walker_profile_id, created_at DESC)` |
| `walk_messages` | `idx_walk_messages_request_created` | `(walk_request_id, created_at ASC)` |
| `dog_walks` | `idx_dog_walks_owner_started` | `(owner_id, started_at DESC)` |
| `dog_walks` | `idx_dog_walks_walker_started` | `(walker_profile_id, started_at DESC)` |
| `dog_walks` | `idx_one_active_direct_walk_per_pet` | `UNIQUE (pet_id) WHERE started_by_id IS NOT NULL AND status = 'IN_PROGRESS'` |
| `dog_walks` | `idx_direct_walk_history` | `(pet_id, started_at DESC) WHERE started_by_id IS NOT NULL AND status = 'COMPLETED'` |
| `dog_walk_positions` | `idx_dog_walk_positions_walk_recorded` | `(dog_walk_id, recorded_at DESC)` |

El índice ordinario de perfil por usuario puede duplicar la cobertura de la restricción única. Revisar también `idx_pet_imei` si la unicidad de IMEI está instalada. Medir uso, dependencias y coste de escritura antes de retirar un índice. El índice de paseos directos finalizados no cubre todas las formas de consulta por mascota y estado.

### 6.4 Objetos heredados

| Tabla | Índice | Clave y condición |
| --- | --- | --- |
| `transit_vehicle` | `idx_transit_vehicle_owner_id` | `(owner_id)` |
| `transit_location` | `idx_transit_location_vehicle_timestamp` | `(vehicle_id, timestamp DESC)` |
| `transit_scheduled_geofence` | `idx_transit_scheduled_geofence_vehicle_enabled` | `(vehicle_id, enabled)` |
| `transit_search_group` | `idx_transit_search_group_vehicle_id` | `(vehicle_id)` |
| `transit_volunteer` | `idx_transit_volunteer_user_active` | `(user_id, active)` |

El SQL también conserva `transit_geofence_event` y `transit_searchgroup_volunteers`. Esta última usa clave primaria compuesta `(group_id, user_id)`. Los siete objetos permanecen fuera del modelo funcional de FiruApp. Cualquier retirada requiere identificar consumidores y dependencias, incluidas las referencias hacia `users`.

### 6.5 Comprobación del catálogo

Estas consultas de solo lectura incluyen las relaciones de `public`, entre ellas las de extensiones y Transit. Filtrar por las 17 tablas del diccionario para comparar los recuentos de FiruApp. Revisar definición, orden, predicado, validez del índice, columnas obligatorias y estado de validación de las restricciones.

```sql
SELECT t.relname, i.relname, x.indisvalid, x.indisready,
       pg_get_indexdef(i.oid)
FROM pg_index x
JOIN pg_class i ON i.oid = x.indexrelid
JOIN pg_class t ON t.oid = x.indrelid
WHERE t.relnamespace = 'public'::regnamespace
ORDER BY 1, 2;

SELECT conrelid::regclass, conname, contype, convalidated,
       pg_get_constraintdef(oid)
FROM pg_constraint
WHERE connamespace = 'public'::regnamespace
ORDER BY 1, 2;
```

Para columnas, cotejar también `information_schema.columns`, en especial `is_nullable`, `column_default`, `is_identity`, tipo y longitud. [CREATE INDEX IF NOT EXISTS](https://www.postgresql.org/docs/15/sql-createindex.html) conserva objetos del mismo nombre aunque su definición difiera. Por ello dos bases que superen la misma validación JPA pueden tener planes distintos.

## 7. Rendimiento y capacidad

### 7.1 Ensayo reproducible del mapa compacto

Usar una copia aislada con estadísticas actualizadas y un usuario sintético. Sustituir el `1` de ambos filtros por el mismo identificador del conjunto de prueba. Para inspeccionar el plan sin ejecutar la lectura, empezar con `EXPLAIN` a secas. La siguiente versión de [EXPLAIN](https://www.postgresql.org/docs/15/sql-explain.html) ejecuta la consulta. Los límites de ensayo son locales a la transacción. Si un límite la interrumpe, emitir `ROLLBACK` antes de reintentar.

```sql
BEGIN READ ONLY;
SET LOCAL statement_timeout = '5s';
SET LOCAL lock_timeout = '1s';
EXPLAIN (ANALYZE, BUFFERS, TIMING OFF)
SELECT p.id AS pet_id, p.name, l.id, l.latitude, l.longitude,
       l.timestamp, l.battery_percent, l.battery_voltage
FROM (
    SELECT id FROM pet WHERE owner_id = 1
    UNION
    SELECT pet_id FROM pet_authorized_users WHERE user_id = 1
) visible
JOIN pet p ON p.id = visible.id
JOIN LATERAL (
    SELECT id, latitude, longitude, timestamp,
           battery_percent, battery_voltage
    FROM location
    WHERE pet_id = visible.id
    ORDER BY timestamp DESC, id DESC
    LIMIT 1
) l ON true
ORDER BY p.id;
ROLLBACK;
```

**Comprobación de la consulta.** En PostgreSQL 16.16 con PostGIS 3.7.0, el plan sobre las tablas vacías devolvió cero filas y la rama lateral quedó sin ejecutar. Para comprobar el resultado se sustituyeron las tres tablas por expresiones `WITH … VALUES` en memoria. La mascota 1 era propia y compartida con dos puntos de igual fecha, de identificadores 3 y 4. La 2 era propia sin punto, la 3 compartida con punto 5 y la 4 ajena con punto 6. Se obtuvieron exactamente los pares mascota y punto `(1, 4)` y `(3, 5)`. Este ejercicio comprueba filtros y desempate. La latencia bajo carga queda por medir.

### 7.2 Cómo decidir una optimización

Repetir con el conjunto propuesto en [rendimiento](rendimiento.md), que incluye un millón de ubicaciones y cuentas con 1, 10 y 100 mascotas visibles. Incorporar también 50 para representar la página predeterminada. Mantener la misma distribución de puntos y permisos en cada variante. Separar calentamiento y medición, alternar el orden de las variantes y conservar versión, configuración y volumen de datos.

| Hipótesis a ensayar | Coste o riesgo | Evidencia para decidir |
| --- | --- | --- |
| Añadir `id DESC` al índice de mascota y fecha para cubrir el desempate. | Mayor tamaño y trabajo por cada posición nueva. | Comparar ordenamientos, ciclos del nodo lateral, bloques leídos y p95 de escritura GPS con y sin empates frecuentes. |
| Comparar `LATERAL` con `DISTINCT ON` sobre el mismo conjunto autorizado. | Una búsqueda localizada por mascota puede favorecer conjuntos pequeños. Leer un conjunto muy amplio cambia el coste relativo. | Igualdad exacta de identificadores y puntos, mascotas sin punto, filas visitadas, memoria y escrituras temporales. |
| Sustituir desplazamientos profundos por paginación con cursor. | Cambia FIR-API. Un permiso que expira puede cambiar el orden por permanencia. | Medir páginas iniciales y profundas con revocaciones intercaladas. Comprobar ausencia de filtraciones, repeticiones y omisiones. |
| Incorporar índices para búsquedas de invitación por resumen o para consultas de paseos por mascota. | Más mantenimiento y tamaño. Una consulta poco frecuente puede no compensarlo. | Medir frecuencia, selectividad y tiempo total acumulado antes de cambiar el esquema. |

Registrar por operación sentencias SQL, filas estimadas y reales, ciclos, bloques, tiempo de planificación y ejecución, espera de conexión, p50, p95, p99 y errores. Aislar el tiempo de geocodificación con una respuesta local controlada. Invalidar cualquier mejora que cambie permisos, omita datos válidos o duplique filas. Los objetivos del anexo de rendimiento son criterios propuestos de ensayo.

### 7.3 Cuotas y límites efectivos

| Límite | Valor aplicado | Consideración al dimensionar |
| --- | --- | --- |
| Historial por plan | `BASIC` 30 días, `FAMILY` 90, `PREMIUM` 365. `ADMIN` sin corte por plan y 365 días por defecto en las consultas de rango de `PetService`. | Los días limitan la lectura. Las exportaciones autorizadas de CSV o PDF cargan el intervalo completo en memoria. |
| Acceso permanente | 5 y 10 personas por mascota para `BASIC` y `FAMILY`. `PetAccessService` exime a `PREMIUM` y `ADMIN`. | [PlanPolicy](../../src/main/java/com/example/pettracker/service/PlanPolicy.java) declara 20 para Premium. Esa cifra se omite al compartir. Las invitaciones temporales tienen reglas propias. |
| Zonas y grupos | Por orden de plan, 3, 5 y 10 zonas por mascota y 1, 3 y 5 grupos por creador. Administración exenta en estos controles. | Se cuentan zonas deshabilitadas y grupos cerrados. |
| Rutas y chat | Las consultas de ruta reciente y por rango de [LocationService](../../src/main/java/com/example/pettracker/service/LocationService.java) toman los primeros 720 puntos en orden ascendente. El chat de grupo usa 50 mensajes por defecto y máximo 200. | Los puntos más recientes pueden quedar fuera de una ruta extensa. El límite de 720 no se aplica a exportaciones ni al recorrido del paseo directo. |
| Conexiones | Hikari por instancia tiene máximo 20, mínimo inactivo 5, espera de adquisición 30 s y detección de posibles fugas a los 20 s. | Reservar margen para operación, migraciones y otros servicios. Multiplicar el máximo por el pico de réplicas simultáneas, incluidas las del despliegue. |
| Lotes y colas | Hibernate configura lotes JDBC y de lectura de 50. El ejecutor GPS usa 2 a 4 hilos y cola de 500. La cola opcional de mensajes viene desactivada y configura 10.000 entradas y un consumidor. | Los lotes configurados no predicen la cantidad real de sentencias. Vigilar esperas y descartes por separado de las conexiones. |

### 7.4 Crecimiento y observabilidad

Con 300 collares y un punto cada 15 segundos durante todo el día se recibirían 1.728.000 observaciones diarias. Si todas se guardaran serían 51.840.000 filas en 30 días, sin contar cargas manuales. Es un escenario aritmético. Para estimar espacio real, medir al inicio y al final del ensayo la variación de bytes totales por nueva fila, por tabla, con la misma mezcla de escrituras.

```sql
SELECT relname, n_live_tup, n_dead_tup,
       pg_total_relation_size(relid) AS bytes_totales,
       pg_indexes_size(relid) AS bytes_indices,
       last_autoanalyze, last_autovacuum
FROM pg_stat_user_tables
WHERE schemaname = 'public'
ORDER BY bytes_totales DESC;
```

Las [estadísticas de filas](https://www.postgresql.org/docs/15/monitoring-stats.html) son aproximadas. Los bytes totales ya incluyen índices. Presupuestar aparte el registro de escritura anticipada (WAL), los archivos temporales, las copias, las réplicas y el margen para reconstruir índices. Seguir a diario la pendiente de crecimiento, los bloqueos, las transacciones largas y la actividad de mantenimiento.

[JdbcConnectionWatchdog](../../src/main/java/com/example/pettracker/service/JdbcConnectionWatchdog.java) está desactivado de forma predeterminada. Si se activa, puede terminar sesiones `idle in transaction` del mismo usuario, base y nombre de aplicación. Compara la antigüedad de la transacción desde `xact_start` con un minuto por defecto. Varias réplicas pueden compartir ese nombre. Antes de activarlo, determinar el origen de la espera y el efecto de abortar una operación.

## 8. Instalación y evolución del esquema

### 8.1 Arranque efectivo y condiciones previas

La configuración de [Spring](../../src/main/resources/application.yml) habilita `SPRING_SQL_INIT_MODE=always` y `SPRING_SQL_INIT_CONTINUE_ON_ERROR=true`. Se intenta ejecutar `schema.sql` antes de la validación de Hibernate (`SPRING_JPA_HIBERNATE_DDL_AUTO=validate`). El inicializador puede continuar después de un error. La validación de los mapeos puede detectar una tabla ausente, pero el éxito del arranque no acredita que se ejecutara cada corrección de datos o se instalara cada índice.

El siguiente diagrama propone el procedimiento de revisión del equipo de operación. Los pasos de restauración, comparación y autorización requieren intervención del equipo.

![Actividad propuesta para ensayar una instalación o actualización con copia, validación de catálogo y decisión de despliegue](figuras/20-arranque.svg)

**Base vacía.** [El archivo de inicio de Compose](../../init.sql/01-enable-postgis.sql) solo habilita PostGIS en un volumen nuevo. `init.sql.yml` contiene ejemplos con otra estructura. Para la instalación normal, preparar una línea base comprobada o restaurar una copia compatible que contenga `users`, `pet`, `location`, `geofence`, `alert`, `search_group` y `volunteer` con sus claves y columnas previas. La creación de las otras tablas depende de esas referencias. Verificar versión, extensión, esquema `public` y permisos del ejecutor antes de iniciar la aplicación.

**Base existente.** Restaurar una copia de ensayo aislada. Inventariar datos incompatibles, referencias entrantes, restricciones y espacio libre. Deshabilitar cuentas y simuladores de demostración durante la prueba mediante `DEMO_WALKERS_ENABLED=false` y `DEMO_GPS_ENABLED=false`. [DemoWalkerDataService](../../src/main/java/com/example/pettracker/service/DemoWalkerDataService.java) está habilitado por defecto y puede crear cuentas, perfiles y una mascota al evento de aplicación lista.

### 8.2 Efectos del script de compatibilidad

| Área | Cambio de esquema o de datos | Revisión previa |
| --- | --- | --- |
| Cuentas | Añade `email_verified` con valor inicial verdadero y `plan` con `BASIC`. Rellena planes nulos y redefine las comprobaciones de rol y plan. | Validar el tratamiento de cuentas previas, valores fuera del conjunto y correos que colisionan al pasar a minúsculas. |
| Rastreo | Añade terminal, procedencia del punto, batería y datos de dirección. Habilita las geocercas anteriores e intenta retirar la unicidad histórica por mascota, incluido un bloque `DO` para restricciones con otros nombres. | Comprobar que se pueden crear dos zonas para la misma mascota y que las observaciones históricas siguen correctamente clasificadas. |
| Grupos | Añade imagen, enlace y visibilidad. Rellena visibilidad nula con `PRIVATE`. Un estado no canónico solo se conserva cerrado si al recortarlo y convertirlo a mayúsculas equivale a `CLOSED`. Los demás pasan a `ACTIVE`. | Cuantificar grupos que se reabrirían y revisar los que cambiarían de visibilidad. |
| Membresías | Si falta `revoked`, se agrega con verdadero para filas previas. Se pone en falso para miembros activos y se cambia el valor predeterminado a falso. | Distinguir salidas voluntarias antiguas de revocaciones. La nueva columna por sí sola no permite reconstruir esa diferencia. |
| Reservas y paseos | Añade `owner_confirmed_at` sin completar retrospectivamente la confirmación. Añade `started_by_id` y permite reserva y perfil nulos en `dog_walks`. | Contar reservas históricas sin confirmación y sesiones incompatibles antes de aplicar índices únicos. |

**La consolidación de miembros elimina filas.** Dentro de cada pareja usuario y grupo, el script conserva primero una fila activa, después la incorporación más reciente con nulos al final y, si persiste el empate, el menor `id`. Antes del ensayo, identificar las solicitudes que apuntan a filas descartables. Una referencia vigente puede impedir el borrado. Revisar también parejas nulas, que se agrupan durante la consolidación.

Después se intenta imponer unicidad y restaurar la membresía del creador. Si ya existe se reactiva sin reemplazar su fecha original. Si falta, se usa la fecha del grupo o la hora actual. El script marca como aprobadas las solicitudes pendientes del propio creador ya reincorporado y fija `resolved_at`.

### 8.3 Procedimiento de cambio propuesto

1. Preparar una copia recuperable y un inventario anterior. Ensayar primero en una restauración aislada con los mismos objetos y distribución. Registrar duración, errores, filas afectadas y bloqueos.
2. Ejecutar el archivo en la copia con el cliente nativo y detención al primer error. Un ejemplo para una base de ensayo previamente comprobada es `psql -X -v ON_ERROR_STOP=1 --single-transaction -d firu_ensayo -f src/main/resources/schema.sql`. El comando modifica datos. La transacción facilita revertir un ensayo fallido.
3. Comprobar el catálogo y los recuentos. En otra copia inicial repetir el arranque real de Spring para detectar diferencias de ejecución, en particular el bloque `DO` de geocercas. Repetir el arranque sobre la base resultante y verificar que no se pierden nuevas filas.
4. Si el ensayo es satisfactorio, reservar una ventana, limitar las escrituras y coordinar un único ejecutor de cambios. Ante una discrepancia suspender el despliegue y recuperar desde una copia verificada o aplicar una corrección ensayada. Volver al binario anterior no recupera las filas borradas.

**Evolución recomendada.** Crear una línea base versionada y migraciones incrementales con Flyway o Liquibase. Separar cambios de estructura, correcciones de datos e índices. Registrar orden, suma de comprobación y resultado. Una vez probada la equivalencia, retirar el inicializador repetido y mantener `validate`. El coste es mantener dos recorridos de prueba, desde cero y desde cada versión soportada. La ventaja es evitar que cada réplica repita alteraciones y consolidaciones en cada arranque.

### 8.4 Resultado del ensayo local

Se examinó una base temporal iniciada vacía con PostgreSQL 16.16 y PostGIS 3.7.0. Para construir las tablas se empleó `ddl-auto=update` en el entorno de ensayo y posteriormente `validate`. Excluyendo Transit y los objetos de PostGIS, se observaron **17 tablas, 157 columnas, 17 claves primarias, 30 foráneas, 8 restricciones únicas, 10 comprobaciones y 53 índices**. El índice de la pareja de membresía comparte nombre con el respaldo de la restricción única de Hibernate. Por ello los 29 índices del script y los respaldos de claves se superponen en una entrada.

El [diccionario](diccionario.md) detalla las diferencias de longitud, valores predeterminados, nulabilidad, referencias e índices. Dos consecuencias prácticas merecen atención. Primero, una importación que omita `users.email_verified` o `location.tracker_recorded` puede fallar en el esquema generado por Hibernate. Segundo, eliminar una cuenta con un token de verificación pendiente puede bloquearse si la clave foránea existente no declara la cascada prevista por el script.

También se comprobó que `idx_location_pet_timestamp` e `idx_location_timestamp` ordenaban la fecha en sentido ascendente. [Location](../../src/main/java/com/example/pettracker/entity/Location.java) declara los mismos nombres sin `DESC`. PostgreSQL puede recorrer un índice B-tree en sentido inverso. Comprobar el plan concreto antes de atribuir una demora a esta diferencia.

El ensayo muestra por qué `update` se reserva para pruebas locales. Una tabla que ya existe puede saltarse la rama de creación de `schema.sql`. Los resultados del ensayo no describen automáticamente una base desplegada ni el contenedor de la versión 15 de Compose.

## 9. Protección, conservación y continuidad

### 9.1 Clasificación y acceso

| Datos | Protección en el código | Control operativo que debe verificarse |
| --- | --- | --- |
| Cuenta, contraseña e invitaciones | [SecurityConfig](../../src/main/java/com/example/pettracker/security/SecurityConfig.java) configura BCrypt. Los tokens de verificación e invitación se buscan por resumen SHA-256. | Restringir lectura de tablas y copias. Evitar tokens, enlaces de aceptación, contraseñas y encabezados de autenticación en trazas y soporte. |
| Ubicación, dirección, zonas, rutas e identificadores de terminal | Los servicios evalúan propiedad y concesiones. El mapa compacto omite direcciones pero sigue conteniendo coordenadas. | Revisar también `alert.metadata` y los registros de ingesta que pueden incluir identificadores y coordenadas. Usar datos sintéticos para desarrollo. |
| Contactos, imágenes, enlaces de grupo, mensajes y condiciones de paseo | Los permisos dependen del recurso y de la participación. Los listados evitan leer el binario de la imagen. | Limitar exportaciones y copias, controlar accesos administrativos y evitar trasladar conversaciones reales a pruebas. |

Separar [privilegios de PostgreSQL](https://www.postgresql.org/docs/15/ddl-priv.html) para administrar extensiones, migrar, ejecutar la aplicación y consultar métricas. El arranque actual intenta DDL con la conexión de la aplicación. Para restringirla a las lecturas, escrituras y secuencias necesarias, ejecutar primero los cambios con un rol de migración y comprobar el arranque con `SPRING_SQL_INIT_MODE=never` en un entorno preparado. Verificar [TLS en las conexiones](https://www.postgresql.org/docs/15/ssl-tcp.html), rotación de secretos y protección de discos y copias en cada entorno. El repositorio no acredita esos controles externos.

### 9.2 Conservación y eliminación

[EmailVerificationService](../../src/main/java/com/example/pettracker/service/EmailVerificationService.java) emite verificaciones con vigencia de 24 horas, sustituye el token previo y elimina el consumido al verificar. El vencimiento impide el uso. Para invitaciones temporales, el proceso programado revisa accesos vencidos con demora de 60 segundos entre ejecuciones y marca inactividad y revocación. La aceptación elimina el resumen de la invitación. Ninguna de estas acciones constituye una política general de depuración.

El código revisado no define una purga periódica para ubicaciones, posiciones de paseos, mensajes, imágenes y alertas. Antes de implantarla, producto y operación deben acordar por categoría la finalidad, responsable, plazo, excepciones, tratamiento de copias y comprobante de eliminación. Ensayar lotes acotados y comprobar después que las rutas históricas, las exportaciones y las referencias conservadas siguen siendo coherentes.

### 9.3 Copias y recuperación propuestas

Determinar por servicio el máximo de datos que se puede perder (**RPO**) y el tiempo máximo hasta recuperar la operación (**RTO**). La configuración revisada no establece valores ni una programación verificable de copias. La periodicidad y el método deben elegirse a partir de esos objetivos.

- **Copia lógica.** Un archivo de [pg_dump](https://www.postgresql.org/docs/15/app-pgdump.html) en formato personalizado permite inspección y [restauración selectiva](https://www.postgresql.org/docs/15/app-pgrestore.html). Registrar por separado roles, configuración del servidor, versiones y disponibilidad de extensiones.
- **Recuperación a un instante.** Si perder los cambios posteriores a la última copia lógica excede el RPO, evaluar una copia física base con [archivado continuo del WAL](https://www.postgresql.org/docs/15/continuous-archiving.html) o el servicio equivalente del proveedor. Verificar la continuidad del archivo y practicar la recuperación hasta un instante anterior al incidente.

**Simulacro de restauración.** Trabajar en una red aislada, con un archivo confiable y una base de destino nueva. Bloquear notificaciones, ingesta real y simuladores. Registrar el instante de inicio y los controles siguientes.

1. Verificar integridad y procedencia de la copia, compatibilidad de versiones, capacidad libre, roles y disponibilidad de PostGIS. Para un archivo personalizado inspeccionar `pg_restore --list copia.dump`.
2. Restaurar en el destino vacío de ensayo con `pg_restore --exit-on-error --dbname=firu_recuperacion copia.dump`. Registrar fallos y no reutilizar una restauración parcial. Para recuperación física seguir el procedimiento del proveedor e identificar el último instante recuperado.
3. Comparar catálogos, restricciones, recuentos, secuencias y fechas de corte con el inventario de origen. Iniciar primero con `validate` e inicialización SQL desactivada para preservar la evidencia del estado recuperado.
4. Probar sesión de una cuenta de ensayo, acceso revocado, lectura de mapa, puntos de paseo, alta de una posición sintética y creación de una segunda zona. Comprobar que una recuperación anterior a una revocación no restablezca indebidamente permisos en servicio.
5. Medir diferencia entre incidente y último dato recuperado, y tiempo hasta restablecer lecturas y escrituras verificadas. Registrar cumplimiento de RPO y RTO, acciones pendientes y quién autorizó la reapertura. Conservar el origen hasta completar la conciliación y retirar la copia de ensayo según el procedimiento acordado.

## 10. Verificación y criterios de revisión

Las consultas siguientes devuelven recuentos sin exponer identificadores ni correos. Ejecutarlas en una copia con las columnas ya presentes. Un valor superior a cero requiere revisión antes de dar por válida la actualización. Comparar también la distribución anterior y posterior de estados, nulos, fechas y pares de membresía. Un recuento cero en tablas vacías aporta evidencia de sintaxis únicamente.

```sql
SELECT count(*) AS grupos_de_correos_duplicados
FROM (SELECT 1 FROM users GROUP BY lower(email) HAVING count(*) > 1) d;

SELECT count(*) AS terminales_repetidos
FROM (SELECT 1 FROM pet WHERE terminal_id IS NOT NULL
      GROUP BY terminal_id HAVING count(*) > 1) d;

SELECT count(*) AS mascotas_con_paseos_simultaneos
FROM (SELECT 1 FROM dog_walks
      WHERE pet_id IS NOT NULL AND status = 'IN_PROGRESS'
      GROUP BY pet_id HAVING count(*) > 1) d;

SELECT count(*) AS reingresos_incoherentes
FROM volunteer_rejoin_requests r
LEFT JOIN volunteer v ON v.id = r.volunteer_id
WHERE v.id IS NULL OR v.search_group_id IS DISTINCT FROM r.search_group_id;

SELECT count(*) AS creadores_sin_membresia
FROM search_group g
WHERE g.created_by IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM volunteer v
    WHERE v.user_id = g.created_by AND v.search_group_id = g.id
      AND v.active IS TRUE AND v.revoked IS FALSE
);
```

| Riesgo | Prueba o evidencia disponible | Criterio de aceptación |
| --- | --- | --- |
| Lectura indebida o doble conteo | [PetListsIntegrationTest](../../src/test/java/com/example/pettracker/controller/PetListsIntegrationTest.java) y prueba del mapa de la sección 7 | Un punto por mascota autorizada, permisos superpuestos consolidados, informe semanal equivalente al individual y temporal revocado excluido. |
| Doble inicio | [PetWalkIntegrationTest](../../src/test/java/com/example/pettracker/controller/PetWalkIntegrationTest.java) cubre dos inicios directos. Añadir carrera entre reserva y directo en dos sesiones. | Un paseo activo por mascota, identificador estable en reintento y resultado según la secuencia de la sección 4. |
| Acceso de paseador fuera de ventana | [WalkConfirmationIntegrationTest](../../src/test/java/com/example/pettracker/controller/WalkConfirmationIntegrationTest.java) | El permiso asociado a la confirmación termina al completar o cancelar el paseo. |
| Pérdida de orden o de evaluación | [GpsIngestionOrderTest](../../src/test/java/com/example/pettracker/service/GpsIngestionOrderTest.java) y [GpsGeofenceRetryTest](../../src/test/java/com/example/pettracker/service/GpsGeofenceRetryTest.java). Ampliar a dos procesos. | Distinguir descartes por validación, fallos de escritura y saturación de la evaluación. Conciliar cada posición aceptada con una fila. |
| Reingresos y mensajes concurrentes | [VolunteerServiceTest](../../src/test/java/com/example/pettracker/service/VolunteerServiceTest.java) y [SearchGroupChatServiceTest](../../src/test/java/com/example/pettracker/service/SearchGroupChatServiceTest.java). Ensayar además cierre y publicación a la vez. | Sin duplicados de membresía ni solicitudes pendientes simultáneas. El cierre impide nuevas publicaciones una vez confirmado. |
| Cambio incompatible o pérdida de datos | Ensayo local de catálogo y procedimientos de las secciones 8 y 9 | Acreditar por cada entorno el arranque repetido, las diferencias justificadas, la recuperación y los tiempos observados antes de aprobar el cambio. |

Para repetir la revisión, archivar junto a la versión del código los parámetros sin secretos, la versión real del motor y la extensión, las definiciones del catálogo, los resultados de pruebas, los planes con identificadores sintéticos y el acta de recuperación. Quedan pendientes la prueba con volumen representativo, las carreras entre réplicas, la migración desde bases históricas reales y el simulacro de recuperación del entorno de destino.

### Del resultado HTTP a los registros que lo explican

Esta guía cubre las 17 tablas del diccionario. Para reproducir un caso de [FIR-API](api.md), conservar los identificadores devueltos, la hora de la petición y el rol utilizado. Las rutas de esta tabla son relativas a `/api`. En una base aislada, contrastar la respuesta con el estado confirmado tras la operación.

| Caso de prueba | Operación de referencia | Tablas y evidencia |
| --- | --- | --- |
| Verificación | `GET /auth/verify-email` | [users](diccionario.md#users) queda verificada y se consume la fila de [email_verification_token](diccionario.md#email_verification_token). |
| Mapa | `GET /pets/locations` | Cruzar [pet](diccionario.md#pet) con [pet_authorized_users](diccionario.md#pet_authorized_users). Comparar el par de fecha e ID elegido en [location](diccionario.md#location). |
| Cuidador | `GET /pets` | En [temporary_pet_access](diccionario.md#temporary_pet_access) revisar usuario, mascota, aceptación, franja y revocación. Con varias filas comprobar la unión de permisos. |
| Salida de zona | `GET /alerts` | Comparar las zonas activas de [geofence](diccionario.md#geofence) y la hora del evento en [alert](diccionario.md#alert). La evaluación puede completarse después de la carga del punto. |
| Reingreso | `POST /search-groups/{searchGroupId}/join` | Comprobar estado de [search_group](diccionario.md#search_group), revocación en [volunteer](diccionario.md#volunteer) y solicitud pendiente en [volunteer_rejoin_requests](diccionario.md#volunteer_rejoin_requests). |
| Chat | `GET /search-groups/{searchGroupId}/messages/latest` | Comparar total y orden por fecha e ID de [search_group_messages](diccionario.md#search_group_messages) dentro de la misma vista transaccional. |
| Contratación | `POST /walk-requests` | Revisar aprobación en [dog_walker_profiles](diccionario.md#dog_walker_profiles), solicitud en [walk_requests](diccionario.md#walk_requests) y primer mensaje en [walk_messages](diccionario.md#walk_messages) si se enviaron notas. |
| Distancia | `GET /pets/walk-distance/week` | Asociar [dog_walks](diccionario.md#dog_walks) a [dog_walk_positions](diccionario.md#dog_walk_positions) y comparar los tramos por día local. Mantener separados los paseos consecutivos. |
