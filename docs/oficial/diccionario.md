# Diccionario de datos

La revisión `ae182f1` contiene 17 [entidades JPA](../../src/main/java/com/example/pettracker/entity/) con 157 columnas y 30 asociaciones hacia otras filas. El [script de inicialización](../../src/main/resources/schema.sql) declara 104 de esas columnas mediante `CREATE TABLE` o `ADD COLUMN`. Para las 53 restantes, el tipo y las restricciones se deducen del mapeo. Las siete tablas `transit_*` del mismo script pertenecen al servicio heredado y quedan fuera del diccionario.

La ampliación para paseos reservados añade `dog_walks.paused_at` y la tabla `dog_walk_stops` con siete columnas.

**Resultado de la comprobación local en `ae182f1`**

Se contrastaron las fichas con el catálogo de una base PostGIS inicialmente vacía tras el arranque con Hibernate en `update` y la comprobación con `validate`. Coincidieron los nombres de las 157 columnas, su nulabilidad JPA y los 30 destinos de claves foráneas. Se contaron 17 claves primarias, 8 restricciones únicas, 10 restricciones `CHECK` y 53 índices. Los 29 nombres de índice del script para FiruApp incluyen `uk_volunteer_user_search_group`, que en este catálogo respalda también una restricción única.

Cuando Hibernate crea una columna antes que el script, `IF NOT EXISTS` deja vigente la definición previa. Las siguientes diferencias afectan a quienes importan datos, escriben SQL o preparan una migración. Las observaciones corresponden a la instalación de prueba.

| Elemento | Definición del script | Catálogo local |
| --- | --- | --- |
| `users.plan` y `search_group.visibility` | `varchar(20)` con valores iniciales `BASIC` y `PRIVATE` | `varchar(255)` sin valor predeterminado |
| `users.email_verified` y `location.tracker_recorded` | Obligatorios con valores iniciales `true` y `false` | Obligatorios sin valor predeterminado. Se deben suministrar al insertar. |
| `location.address` | `text` | `varchar(255)`. Una dirección más larga puede fallar al guardarse. |
| `volunteer.revoked` | Obligatorio al agregarlo, valor final `false` | Admite nulos y tiene valor predeterminado `false`. |
| `email_verification_token.user_id` | Borrado en cascada desde la cuenta | Referencia sin cascada. Una fila dependiente puede impedir borrar la cuenta. |
| Índices generales de `location` | Orden descendente de `timestamp` | Ascendente en los dos índices de JPA. El índice parcial del rastreador sí es descendente. |

Los únicos valores predeterminados de columna observados fueron `geofence.enabled = true`, `search_group.status = 'ACTIVE'` y `volunteer.revoked = false`. También se encontraron controles de dominio para `pet.status`, `geofence.type`, `alert.alert_type` y `alert.status`, además de los seis que declara el script.

**Cómo leer las fichas**

- **SQL** identifica una definición del script después de aplicar sus cambios en orden. **JPA** señala una columna inferida, incluida la conversión de nombres Java a `snake_case`. Las cláusulas `IF NOT EXISTS` conservan definiciones previas. Para conocer el tipo, la nulabilidad, los índices y las restricciones efectivos de una instalación hay que consultar su catálogo.
- **PK** indica una clave primaria `bigint` generada por identidad. **FK** indica una referencia al `id` de la tabla citada en la descripción. **NN** significa obligatorio y **U** significa único. Sin PK ni NN se admite `NULL` según la fuente indicada. En JPA, NN incluye los primitivos Java. Las reglas de entrada de la API pueden ser más estrictas.
- **DF** señala un `DEFAULT` previsto por el script. **B** indica el valor que aporta `@Builder.Default` al omitir el campo. **I** identifica un inicializador Java que el constructor de Lombok generado por `@Builder` puede omitir. «Ahora» en estas dos últimas categorías se calcula al construir el objeto. Un guion indica que no se declara ninguna de estas reglas para la columna.
- `timestamptz(6)` representa un instante (`Instant`). `timestamp(6)` y `time(6)` representan fecha y hora local u hora local sin zona. [AppTimeService](../../src/main/java/com/example/pettracker/service/AppTimeService.java) usa `pettracker.time-zone` con valor inicial `America/Bogota`. Las columnas locales carecen de información para reconstruir por sí solas el huso de origen.
- Los tipos de texto inferidos usan `varchar(255)` salvo indicación expresa. Los valores de los enumerados se guardan por nombre. Las fichas identifican los dominios con `CHECK` explícito. Estos controles de valores permiten nulos en columnas opcionales.

## users

[User](../../src/main/java/com/example/pettracker/entity/User.java) identifica una cuenta. La propiedad de mascotas, los accesos delegados y las membresías se determinan mediante relaciones independientes del rol.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · JPA | PK | Cuenta. |
| `name` | varchar(255) · JPA | — | Nombre visible. |
| `email` | varchar(255) · JPA | NN, U | Correo de acceso. |
| `password` | varchar(255) · JPA | NN | Hash de la contraseña. |
| `phone` | varchar(255) · JPA | — | Teléfono de contacto. |
| `role` | varchar(255) · JPA | I USER | Rol de la cuenta. |
| `plan` | varchar(20) · SQL | DF y B BASIC | Plan para cuotas y ventanas de consulta. |
| `email_verified` | boolean · SQL | NN, DF y B true | Verificación del correo. El registro inicial escribe `false`. |

El índice único `ux_users_email_lower` actúa sobre `LOWER(email)`. La unicidad declarada por JPA sobre el valor original deja fuera la normalización de mayúsculas. El script reinstala `users_role_check` para `USER`, `WALKER` y `ADMIN`, y `users_plan_check` para `BASIC`, `FAMILY` y `PREMIUM`. Rellena los planes nulos con `BASIC`. En JPA, `plan` carece de longitud explícita.

## email_verification_token

[EmailVerificationToken](../../src/main/java/com/example/pettracker/entity/EmailVerificationToken.java) conserva como máximo una fila por cuenta, incluso si el código anterior ya venció.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Registro de verificación. |
| `user_id` | bigint · SQL | NN, U, FK | Cuenta en `users`. |
| `token_hash` | varchar(64) · SQL | NN, U | Hash del valor enviado por correo. |
| `expires_at` | timestamptz(6) · SQL | NN | Vencimiento del código. |

El DDL declara `ON DELETE CASCADE` desde `users`. En la prueba local la referencia quedó sin cascada. Las dos restricciones únicas cubren búsquedas por cuenta y por hash. [EmailVerificationService](../../src/main/java/com/example/pettracker/service/EmailVerificationService.java) sustituye el registro al emitir otro código y evalúa la caducidad.

## pet

[Pet](../../src/main/java/com/example/pettracker/entity/Pet.java) vincula la ficha del animal con su dueño y los identificadores usados para reconocer al rastreador.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · JPA | PK | Mascota. |
| `name` | varchar(255) · JPA | — | Nombre de la mascota. |
| `type` | varchar(255) · JPA | — | Tipo de animal. |
| `race` | varchar(255) · JPA | — | Raza declarada. |
| `age` | integer · JPA | — | Edad informada. |
| `weight` | double precision · JPA | — | Peso informado. |
| `owner_id` | bigint · JPA | FK | Dueño en `users`. |
| `status` | varchar(255) · JPA | I ACTIVE | `LOST` indica extravío. La recuperación devuelve `ACTIVE`. |
| `imei` | varchar(255) · JPA | U | Identificador IMEI del equipo. |
| `created_at` | timestamptz(6) · JPA | I ahora | Alta de la ficha. |
| `terminal_id` | varchar(255) · SQL | U parcial | Identificador de terminal del rastreador. |
| `image_content_type` | varchar(255) · JPA | — | Tipo MIME de la foto. |
| `image_file_name` | varchar(255) · JPA | — | Nombre del archivo. |
| `image_data` | bytea · JPA | — | Contenido binario de la foto. |

El script añade `idx_pet_owner_id` sobre `owner_id` y `idx_pet_imei` sobre `imei`. Este último es ordinario. En la base local se confirmó además la restricción única de `imei` declarada por JPA. `ux_pet_terminal_id` exige unicidad cuando `terminal_id IS NOT NULL`.

## pet_authorized_users

[PetAccess](../../src/main/java/com/example/pettracker/entity/PetAccess.java) registra la autorización explícita de una cuenta sobre una mascota sin fecha de expiración en la fila.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Autorización. |
| `pet_id` | bigint · SQL | NN, FK | Mascota en `pet`. |
| `user_id` | bigint · SQL | NN, FK | Beneficiario en `users`. |
| `created_at` | timestamptz(6) · SQL | B ahora | Concesión del acceso. |

La restricción `ux_pet_authorized_user` impide repetir el par `(pet_id, user_id)`. El índice `idx_pet_authorized_users_user` cubre el recorrido inverso por `user_id`.

## temporary_pet_access

[TemporaryPetAccess](../../src/main/java/com/example/pettracker/entity/TemporaryPetAccess.java) representa una invitación con intervalo de vigencia y permisos independientes. Un mismo usuario y mascota pueden aparecer en varias filas.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Invitación. |
| `pet_id` | bigint · SQL | NN, FK | Mascota en `pet`. |
| `user_id` | bigint · SQL | NN, FK | Destinatario en `users`. |
| `starts_at` | timestamptz(6) · SQL | NN | Inicio de vigencia. |
| `expires_at` | timestamptz(6) · SQL | NN | Fin de vigencia. |
| `recurring` | boolean · SQL | B false | Aplica una franja semanal dentro de la vigencia. |
| `recurring_days` | varchar(255) · SQL | — | Días `DayOfWeek` separados por comas, p. ej. `MONDAY,FRIDAY`. |
| `recurring_start_time` | time(6) · SQL | — | Apertura diaria local. |
| `recurring_end_time` | time(6) · SQL | — | Cierre diario local. |
| `can_view_location` | boolean · SQL | B true | Permiso de ubicación. |
| `can_view_alerts` | boolean · SQL | B true | Permiso de alertas. |
| `can_view_history` | boolean · SQL | B true | Permiso de historial. |
| `active` | boolean · SQL | B true | Habilitación de la invitación. |
| `invitation_token_hash` | varchar(255) · SQL | — | Hash de la invitación. Se limpia al aceptar. |
| `created_at` | timestamptz(6) · SQL | B ahora | Emisión. |
| `accepted_at` | timestamptz(6) · SQL | — | Aceptación. El nulo indica que aún falta aceptar. |
| `revoked_at` | timestamptz(6) · SQL | — | Momento de revocación. |

[TemporaryPetAccessService](../../src/main/java/com/example/pettracker/service/TemporaryPetAccessService.java) comprueba la aceptación, la actividad y el intervalo inclusivo. En la recurrencia verifica también día y horas locales, con inicio anterior al fin dentro del día. Una consulta que filtre solo `active` puede incluir invitaciones pendientes o vencidas.

El índice `idx_temporary_pet_access_user_pet` cubre `(user_id, pet_id, active)` y `idx_temporary_pet_access_pet_dates` cubre `(pet_id, starts_at, expires_at)`. El script deja la validez de los intervalos y el control de solapamientos a la aplicación.

## location

[Location](../../src/main/java/com/example/pettracker/entity/Location.java) conserva lecturas del rastreador y posiciones de otros orígenes. El enriquecimiento geográfico puede quedar incompleto.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · JPA | PK | Punto registrado. |
| `pet_id` | bigint · JPA | FK | Mascota en `pet`. |
| `latitude` | double precision · JPA | NN | Latitud en grados. |
| `longitude` | double precision · JPA | NN | Longitud en grados. |
| `timestamp` | timestamp(6) · JPA | B ahora | Hora local del punto. El inicializador usa `LocalDateTime.now()`. |
| `tracker_recorded` | boolean · SQL | NN, DF false | Marca una lectura del dispositivo. |
| `battery_percent` | integer · SQL | — | Nivel de batería en porcentaje. |
| `battery_voltage` | double precision · SQL | — | Tensión de batería en voltios. |
| `city` | varchar(255) · SQL | — | Ciudad asociada. |
| `address` | text · SQL | — | Dirección. JPA infiere `varchar(255)`. |
| `neighborhood` | varchar(255) · SQL | — | Barrio. |
| `comuna` | varchar(255) · SQL | — | Comuna o división local. |
| `neighborhood_resolved` | boolean · SQL | — | Resultado de la resolución del barrio. Puede faltar. |
| `neighborhood_source` | varchar(255) · SQL | — | Procedencia de la información de barrio. |

El script declara `idx_location_pet_timestamp` en `(pet_id, timestamp DESC)` e `idx_location_timestamp` en `(timestamp DESC)`. Los índices homónimos de JPA omiten la dirección. También declara `idx_location_tracker_pet_timestamp` en `(pet_id, timestamp DESC)` solo para `tracker_recorded` verdadero.

[LocationRepository](../../src/main/java/com/example/pettracker/repository/LocationRepository.java) restringe `findWalkFixes` a lecturas del dispositivo entre dos límites y ordena por `timestamp` e `id`. Los métodos de historial general pueden incluir otros puntos. Al agregar la columna con valor inicial `false`, las filas antiguas quedan fuera del filtro de rastreador salvo reclasificación posterior.

## geofence

[Geofence](../../src/main/java/com/example/pettracker/entity/Geofence.java) admite varias zonas por mascota. Las columnas de forma son opcionales. La aplicación debe validar que correspondan al tipo elegido.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · JPA | PK | Zona. |
| `pet_id` | bigint · JPA | FK | Mascota en `pet`. |
| `type` | varchar(255) · JPA | — | `CIRCLE` o `POLYGON`. |
| `enabled` | boolean · SQL | NN, DF y B true | Habilita la evaluación de la zona. |
| `center_lat` | double precision · JPA | — | Latitud del centro del círculo. |
| `center_lng` | double precision · JPA | — | Longitud del centro del círculo. |
| `radius_meters` | double precision · JPA | — | Radio del círculo en metros. |
| `polygon` | geometry(Polygon,4326) · JPA | — | Polígono PostGIS con SRID 4326. |

El script elimina `geofence_pet_id_key` y busca otras restricciones únicas de una sola columna sobre `public.geofence.pet_id` para retirarlas. Crea `idx_geofence_pet_id` sobre `pet_id`. La cuota por plan incluye zonas deshabilitadas.

## alert

[Alert](../../src/main/java/com/example/pettracker/entity/Alert.java) conserva el suceso y su estado de atención.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · JPA | PK | Alerta. |
| `pet_id` | bigint · JPA | FK | Mascota en `pet`. |
| `alert_type` | varchar(255) · JPA | — | `BOUNDARY`, `LOST` o `MANUAL`. |
| `status` | varchar(255) · JPA | I OPEN | `OPEN` o `CLOSED`. |
| `metadata` | text · JPA | — | Texto libre o JSON serializado, sin validación estructural en la columna. |
| `created_at` | timestamptz(6) · JPA | I ahora | Creación de la alerta. |

El índice `idx_alert_pet_created` cubre `(pet_id, created_at DESC)`. La tabla permite varias alertas del mismo tipo para una mascota.

## search_group

[SearchGroup](../../src/main/java/com/example/pettracker/entity/SearchGroup.java) concentra los datos de una búsqueda. La cuenta creadora, los contactos publicados y las personas inscritas se registran por separado.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · JPA | PK | Grupo. |
| `pet_id` | bigint · JPA | FK | Mascota buscada en `pet`. |
| `group_name` | varchar(255) · JPA | — | Nombre del grupo. |
| `visibility` | varchar(20) · SQL | DF y B PRIVATE | Visibilidad `PRIVATE` o `PUBLIC`. |
| `description` | varchar(1000) · JPA | — | Descripción de la búsqueda. |
| `status` | varchar(255) · SQL | DF y B ACTIVE | Estado `ACTIVE` o `CLOSED`. |
| `area` | varchar(255) · JPA | — | Área de búsqueda en texto. |
| `city` | varchar(255) · JPA | — | Ciudad. |
| `leader_name` | varchar(255) · JPA | — | Contacto de coordinación. |
| `leader_phone` | varchar(255) · JPA | — | Teléfono de coordinación. |
| `coverage_radius_km` | double precision · JPA | — | Radio de cobertura en kilómetros. |
| `created_by` | bigint · JPA | FK | Creador en `users`. |
| `image_content_type` | varchar(255) · SQL | — | Tipo MIME de la imagen. |
| `image_file_name` | varchar(255) · SQL | — | Nombre del archivo. |
| `image_data` | bytea · SQL | — | Contenido binario. |
| `whatsapp_group_link` | varchar(1000) · SQL | — | Enlace externo de coordinación. |
| `created_at` | timestamptz(6) · JPA | B ahora | Creación del grupo. |

El índice `idx_search_group_pet_id` cubre `pet_id`. El script rellena visibilidades nulas con `PRIVATE` y normaliza estados a `CLOSED` si el texto recortado y en mayúsculas coincide, o `ACTIVE` en los demás casos. Son cadenas sin `CHECK` de dominio en el script. JPA infiere 255 caracteres para `visibility`.

## volunteer

[Volunteer](../../src/main/java/com/example/pettracker/entity/Volunteer.java) representa la membresía de una cuenta en una búsqueda. La aplicación distingue una salida voluntaria de una revocación.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · JPA | PK | Membresía. |
| `user_id` | bigint · JPA | FK | Participante en `users`. |
| `search_group_id` | bigint · JPA | FK | Grupo en `search_group`. |
| `joined_at` | timestamptz(6) · JPA | B ahora | Fecha de incorporación. |
| `active` | boolean · JPA | B true | Participación activa. |
| `revoked` | boolean · SQL | NN, DF y B false | Revocación que exige autorización para volver. |

Al añadir `revoked`, el script usa inicialmente `true`, cambia las filas activas a `false` y fija `false` para futuras inserciones. La propiedad Java es `Boolean` y su mapeo permite nulos.

Antes de crear el índice único `uk_volunteer_user_search_group` en `(user_id, search_group_id)`, el script conserva por pareja la fila priorizada por actividad, incorporación más reciente e identificador menor. Después restablece las membresías de los creadores. Conviene revisar las solicitudes que referencien filas duplicadas antes de ejecutar esa limpieza. Los índices `idx_volunteer_user_active` e `idx_volunteer_group_active` cubren `(user_id, active)` y `(search_group_id, active)` respectivamente.

## volunteer_rejoin_requests

[VolunteerRejoinRequest](../../src/main/java/com/example/pettracker/entity/VolunteerRejoinRequest.java) conserva el historial de decisiones sobre reingresos.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Solicitud de reingreso. |
| `volunteer_id` | bigint · SQL | NN, FK | Membresía en `volunteer`. |
| `search_group_id` | bigint · SQL | NN, FK | Grupo en `search_group`. |
| `status` | varchar(20) · SQL | NN, B PENDING | Decisión pendiente, aprobada o rechazada. |
| `created_at` | timestamptz(6) · SQL | NN, B ahora | Presentación. |
| `resolved_at` | timestamptz(6) · SQL | — | Resolución. |
| `reviewed_by` | bigint · SQL | FK | Revisor en `users`, cuando consta. |

`volunteer_rejoin_status_check` admite `PENDING`, `APPROVED` y `REJECTED`. El índice único parcial `uk_volunteer_rejoin_pending` cubre `volunteer_id` solo en `PENDING`. Una resolución libera la posibilidad de otra petición. El índice `idx_volunteer_rejoin_group_status_created` cubre `(search_group_id, status, created_at)`.

Las dos referencias obligatorias comprueban la existencia de las filas por separado. La aplicación debe verificar que la membresía corresponda al mismo grupo. Al restaurar a un creador, el script aprueba sus peticiones pendientes que coincidan con la membresía y el grupo.

## search_group_messages

[SearchGroupMessage](../../src/main/java/com/example/pettracker/entity/SearchGroupMessage.java) almacena el chat de una búsqueda. El emisor se conserva como cuenta aunque cambie su pertenencia al grupo.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Mensaje de grupo. |
| `search_group_id` | bigint · SQL | NN, FK | Conversación en `search_group`. |
| `sender_id` | bigint · SQL | NN, FK | Autor en `users`. |
| `body` | varchar(2000) · SQL | NN | Texto del mensaje. |
| `created_at` | timestamptz(6) · SQL | B ahora | Envío. |

El índice `idx_search_group_messages_group_created` cubre `(search_group_id, created_at)`. El control de pertenencia activa y de cierre del grupo corresponde al servicio.

## dog_walker_profiles

[DogWalkerProfile](../../src/main/java/com/example/pettracker/entity/DogWalkerProfile.java) contiene la oferta de un paseador. El directorio y las solicitudes tienen en cuenta la aprobación y la actividad.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Perfil comercial. |
| `user_id` | bigint · SQL | NN, U, FK | Cuenta del paseador en `users`. |
| `bio` | varchar(1500) · SQL | — | Presentación. |
| `neighborhood` | varchar(255) · SQL | — | Barrio de servicio. |
| `experience_years` | integer · SQL | — | Años de experiencia. |
| `base_price` | numeric(10,2) · SQL | — | Precio de referencia. |
| `price_notes` | varchar(1000) · SQL | — | Condiciones de la tarifa. |
| `services` | varchar(1000) · SQL | — | Servicios ofrecidos. |
| `availability` | varchar(1000) · SQL | — | Disponibilidad descrita en texto. |
| `active` | boolean · SQL | — | Perfil habilitado. |
| `approval_status` | varchar(255) · SQL | — | Resolución administrativa. |
| `created_at` | timestamptz(6) · SQL | — | Alta del perfil. |
| `updated_at` | timestamptz(6) · SQL | — | Última edición. |

`dog_walker_profiles_approval_status_check` admite `PENDING`, `APPROVED` y `REJECTED`. El índice `idx_dog_walker_profiles_status_active_created` cubre `(approval_status, active, created_at DESC)`. El acceso por `user_id` aparece en `idx_dog_walker_profiles_user_id` y en la restricción única. Antes de retirar un índice conviene verificar ambas definiciones en el catálogo.

## walk_requests

[WalkRequest](../../src/main/java/com/example/pettracker/entity/WalkRequest.java) reúne los términos propuestos y la decisión del dueño. [WalkerMarketplaceService](../../src/main/java/com/example/pettracker/service/WalkerMarketplaceService.java) crea la solicitud en `PENDING` y guarda la fecha de confirmación al aceptar.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Solicitud de paseo. |
| `owner_id` | bigint · SQL | NN, FK | Solicitante en `users`. |
| `walker_profile_id` | bigint · SQL | NN, FK | Oferta elegida en `dog_walker_profiles`. |
| `pet_id` | bigint · SQL | FK | Mascota opcional en `pet`. |
| `requested_start` | timestamp(6) · SQL | — | Fecha y hora local solicitadas. |
| `duration_minutes` | integer · SQL | — | Duración positiva. Con mascota, el servicio usa 60 minutos si se omite. |
| `owner_budget` | numeric(10,2) · SQL | — | Presupuesto del dueño. |
| `walker_quoted_price` | numeric(10,2) · SQL | — | Precio cotizado por el paseador. |
| `service_address` | varchar(1000) · SQL | — | Dirección del servicio. |
| `notes` | varchar(2000) · SQL | — | Indicaciones iniciales. |
| `status` | varchar(255) · SQL | — | Estado de la negociación y del servicio. |
| `created_at` | timestamptz(6) · SQL | — | Apertura. |
| `updated_at` | timestamptz(6) · SQL | — | Última actualización. |
| `owner_confirmed_at` | timestamptz(6) · SQL | — | Confirmación expresa del dueño. |

`walk_requests_status_check` admite `PENDING`, `NEGOTIATING`, `ACCEPTED`, `REJECTED`, `IN_PROGRESS`, `COMPLETED` y `CANCELLED`. Las transiciones se comprueban en el servicio. El script añade `owner_confirmed_at` mediante `ALTER TABLE`, sin completar las confirmaciones históricas. [WalkPetAccessService](../../src/main/java/com/example/pettracker/service/WalkPetAccessService.java) requiere esta marca para calcular la ventana de acceso del paseador.

Los índices `idx_walk_requests_owner_created` y `idx_walk_requests_walker_created` sirven a las dos bandejas mediante `(owner_id, created_at DESC)` y `(walker_profile_id, created_at DESC)`.

## walk_messages

[WalkMessage](../../src/main/java/com/example/pettracker/entity/WalkMessage.java) conserva la conversación ligada a la solicitud desde su apertura. Si las notas iniciales tienen contenido, el servicio también las guarda como primer mensaje del dueño.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Mensaje de la reserva. |
| `walk_request_id` | bigint · SQL | NN, FK | Solicitud en `walk_requests`. |
| `sender_id` | bigint · SQL | NN, FK | Autor en `users`. |
| `body` | varchar(2000) · SQL | NN | Texto del mensaje. |
| `created_at` | timestamptz(6) · SQL | — | Envío. |

El índice `idx_walk_messages_request_created` cubre `(walk_request_id, created_at ASC)`. La referencia al autor permite identificarlo. La comprobación de acceso a la solicitud corresponde al servicio.

## dog_walks

[DogWalk](../../src/main/java/com/example/pettracker/entity/DogWalk.java) registra una sesión real. [PetWalkService](../../src/main/java/com/example/pettracker/service/PetWalkService.java) crea paseos directos con iniciador. Un paseo reservado conserva la solicitud y el perfil que lo atendió.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Sesión de paseo. |
| `walk_request_id` | bigint · SQL | U, FK | Reserva en `walk_requests`, si existe. |
| `owner_id` | bigint · SQL | NN, FK | Dueño en `users`. |
| `walker_profile_id` | bigint · SQL | FK | Paseador contratado en `dog_walker_profiles`. |
| `started_by_id` | bigint · SQL | FK | Iniciador directo en `users`. |
| `pet_id` | bigint · SQL | FK | Mascota en `pet`. |
| `agreed_price` | numeric(10,2) · SQL | — | Precio cotizado o, si falta, presupuesto del dueño. |
| `started_at` | timestamptz(6) · SQL | — | Inicio efectivo. |
| `paused_at` | timestamptz(6) · SQL | — | Inicio de la pausa vigente. Mientras hay pausa, la fila conserva `IN_PROGRESS` y la API devuelve `PAUSED`. |
| `completed_at` | timestamptz(6) · SQL | — | Fin efectivo, también en cancelación de una sesión activa. |
| `status` | varchar(255) · SQL | — | Estado de ejecución. |

`dog_walks_status_check` admite `IN_PROGRESS`, `COMPLETED` y `CANCELLED`. Tras crear la tabla, el script agrega `started_by_id` y retira `NOT NULL` de `walk_request_id` y `walker_profile_id`. Se conserva la unicidad de las referencias a una reserva. El DDL permite múltiples referencias nulas y deja la coherencia entre modalidades al servicio.

- `idx_one_active_direct_walk_per_pet` exige unicidad de `pet_id` con `started_by_id IS NOT NULL` y `status = 'IN_PROGRESS'`. El control entre modalidades depende también del bloqueo de la mascota en los servicios.
- `idx_direct_walk_history` cubre `(pet_id, started_at DESC)` para paseos con iniciador directo y estado `COMPLETED`.
- `idx_dog_walks_owner_started` y `idx_dog_walks_walker_started` cubren `(owner_id, started_at DESC)` y `(walker_profile_id, started_at DESC)`.

## dog_walk_positions

[DogWalkPosition](../../src/main/java/com/example/pettracker/entity/DogWalkPosition.java) contiene posiciones comunicadas durante el paseo contratado. La ruta del collar se obtiene por separado de `location`.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Muestra del paseo. |
| `dog_walk_id` | bigint · SQL | NN, FK | Sesión en `dog_walks`. |
| `latitude` | double precision · SQL | NN | Latitud en grados. |
| `longitude` | double precision · SQL | NN | Longitud en grados. |
| `recorded_at` | timestamptz(6) · SQL | — | Instante de la muestra. |

El índice `idx_dog_walk_positions_walk_recorded` cubre `(dog_walk_id, recorded_at DESC)`. Admite dos muestras de la misma sesión con idéntica fecha. La hora por sí sola resulta insuficiente como identificador de una posición.

## dog_walk_stops

[DogWalkStop](../../src/main/java/com/example/pettracker/entity/DogWalkStop.java) registra una parada del paseo reservado. El script elimina estas filas en cascada al borrar el paseo.

| Columna | Tipo y fuente | Reglas | Significado |
| --- | --- | --- | --- |
| `id` | bigint · SQL | PK | Parada. |
| `dog_walk_id` | bigint · SQL | NN, FK | Sesión en `dog_walks`. |
| `client_request_id` | varchar(64) · SQL | — | Clave de reintento única por paseo cuando se facilita. |
| `note` | varchar(1000) · SQL | NN | Nota del paseador. |
| `latitude` | double precision · SQL | — | Latitud entre −90 y 90 grados. |
| `longitude` | double precision · SQL | — | Longitud entre −180 y 180 grados. |
| `recorded_at` | timestamptz(6) · SQL | NN | Instante de registro en el servidor. |

Las coordenadas se guardan juntas o ambas quedan nulas. La restricción única sobre `(dog_walk_id, client_request_id)` admite múltiples paradas sin clave.
