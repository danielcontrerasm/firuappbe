# Revisión de funcionalidades

Objetivo: revisar cada funcionalidad para decidir qué código es necesario para que la aplicación arranque y qué puede retirarse. No se considera revisada una funcionalidad hasta documentar su decisión y comprobar el recorrido que se conserva.

## Criterios por revisión

- [ ] Identificar controladores, servicios, entidades, repositorios, configuración y pantallas relacionados.
- [ ] Trazar dependencias con otras funcionalidades y con el arranque de Spring.
- [ ] Clasificar cada parte como **necesaria**, **opcional** o **retirable**.
- [ ] Documentar qué APIs, tablas, variables de entorno e integraciones afecta.
- [ ] Aplicar cambios pequeños y reversibles; actualizar documentación y configuración.
- [ ] Verificar el arranque y el recorrido que se decidió conservar.

## Orden de revisión

### Base mínima de la aplicación

- [ ] Arranque Spring Boot, configuración y manejo de errores
- [ ] Conexión a PostgreSQL/PostGIS, inicialización de esquema y validación JPA
- [ ] Seguridad compartida: JWT, roles, CORS y usuario actual
- [ ] Dashboard web estático y carga de recursos
- [ ] Configuración de despliegue y variables de entorno

### Funcionalidades del producto

Los requisitos de cada etapa están en el [catálogo de requisitos funcionales](docs/catalogo-requisitos.md#requisitos-funcionales).

#### Cuenta y sesión

- [ ] Registro, confirmación de correo, inicio de sesión y sesión JWT
- [ ] Carga del perfil del usuario
- [ ] Carga del menú y sus opciones según usuario/rol

#### Planes y límites

- [ ] Asignación de plan y límites de uso

#### Mascotas y rastreadores

- [ ] Carga de la lista de mascotas
- [ ] Carga del perfil de cada mascota
- [x] Bloqueo de borrado de mascotas con grupos o registros dependientes. Se conserva el registro y se devuelve HTTP 409.

#### Acceso compartido y temporal

- [ ] Acceso temporal y compartición de mascotas
- [ ] Invitación con enlace público, aceptación, franjas recurrentes y efecto de la revocación durante un paseo directo

#### Dispositivos GPS e ingestión

- [x] Ingesta y carga de datos GPS con pruebas de admisión, protocolos y ACK. Validación con dispositivos y carga real pendiente.
- [x] Manejo de ejecuciones concurrentes de GPS. FIFO y paralelismo comprobados en ambos modos dentro de una instancia; faltan varias réplicas y carga real.

#### Ubicaciones e informes

- [x] Creación y persistencia de ubicaciones GPS y manuales. Comprobados rechazo HTTP 400, consulta del collar y migración en PostgreSQL.
- [ ] Carga de rutas para ventanas de 10 minutos y 3 horas
- [ ] Carga de la ruta del día
- [ ] Cálculo y carga de recorridos diarios y semanales
- [ ] Flujo de geolocalización de principio a fin

#### Geocercas y alertas

- [ ] Creación, consulta, activación, desactivación y eliminación de geocercas. Verificar la cuota con zonas desactivadas.
- [x] Reintento de evaluación por saturación tras guardar GPS, con ACK positivo y una sola escritura.

#### Grupos de búsqueda

- [x] Crear, editar, cerrar y reabrir grupos — permisos, validación y cuota revisados. Queda la comprobación manual por rol.
- [x] Unión directa y salida voluntaria — ambas cubiertas por pruebas de servicio. La unión también tiene cobertura HTTP.
- [x] Alta de voluntarios por el gestor y revocación — protección del creador, búsqueda de candidatos y restricciones de grupo cerrado revisadas.
- [x] Reingreso tras una expulsión — recorrido privado probado por HTTP contra PostgreSQL desde la revocación hasta la aprobación. El rechazo tiene cobertura de servicio.
- [ ] Completar la prueba manual por rol y decidir las reglas pendientes de invitaciones, visibilidad y reintentos de reingreso.

#### Chat de búsqueda

- [x] Leer el historial y enviar mensajes — autorización, grupo cerrado, orden y última página cubiertos por pruebas de servicio, HTTP y JavaScript.
- [ ] Validar el chat en navegador con dos sesiones y operaciones simultáneas.

#### Paseadores y paseos

- [ ] Marketplace de paseadores: perfiles, postulaciones y aprobación
- [ ] Solicitudes de paseo, cotizaciones, mensajes, confirmación del dueño, posiciones, cancelación y finalización
- [ ] Ficha y última ubicación del collar para el paseador asignado dentro del horario autorizado
- [ ] Paseos directos del dueño o cuidador temporal, inicio simultáneo con una reserva, ruta e historial

#### Notificaciones

- [ ] Entrega por SMTP o Gmail API, SMS, WhatsApp y WebSocket
- [x] Eventos de grupos y alertas a sus miembros — arranque, destinatarios, deduplicación y resumen para teléfono cubiertos por pruebas. Falta comprobar la entrega con proveedores.

#### Administración y panel

- [ ] Carga de usuarios
- [ ] Métricas y operaciones de administración

#### Datos de demostración

- [ ] Preparación de cuentas, mascotas y simulación GPS de demostración
- [ ] Simulación de salida con todas las zonas desactivadas y tras reactivar una de ellas

### Detalle por revisión

Para cada elemento anterior, documentar el recorrido de usuario/API, las clases y tablas involucradas, el manejo de errores, permisos y dependencias. Para GPS y concurrencia, revisar además colas, hilos, orden de eventos, duplicados y persistencia bajo carga. Para las rutas, confirmar zona horaria, límites de ventana, orden cronológico y reglas de agregación diaria/semanal.

## Revisión: creación de grupos de voluntarios

**Estado:** recorrido de creación, membresía y chat revisado y con pruebas automatizadas. Quedan validaciones manuales y decisiones de producto detalladas abajo.

### Recorrido actual

1. El formulario `searchGroupForm` pide mascota, nombre, visibilidad, descripción, zona y ciudad.
2. El navegador envía `POST /api/search-groups` como JSON.
3. El controlador exige usuario autenticado, busca la mascota y permite crear el grupo al dueño de la mascota o a un administrador.
4. `VolunteerService` aplica el límite de grupos del plan, normaliza visibilidad, guarda el grupo y agrega al creador como miembro activo.
5. La API permite que un administrador incluya IDs de voluntarios al crear el grupo. El formulario web permite altas por ID desde el grupo ya creado.
6. La API devuelve HTTP 201. Un listener asíncrono consulta y avisa a los miembros activos después del commit.

### Código y datos involucrados

- Controlador: `SearchGroupController` (`POST /api/search-groups`, JSON o multipart).
- Lógica: `VolunteerService.createSearchGroupForLostPet`.
- Entidades y repositorios: `SearchGroup`, `Volunteer`, `VolunteerRejoinRequest` y `SearchGroupMessage`, con sus repositorios. `SearchGroupMapper` obtiene por lote el estado de membresía del usuario y los conteos del listado.
- Límite de creación: `PlanPolicy.searchGroups`.
- Interfaz actual: `searchGroupForm` en `static/index.html` y `createSearchGroup` en `static/app.js`.
- Esquema vigente: `search_group`, `volunteer`, `volunteer_rejoin_requests` y `search_group_messages`.

### Hallazgos y decisiones

- **Decisión:** se permite crear grupos para mascotas de cualquier estado, incluido `LOST`.
- El backend valida y recorta el nombre del grupo al crear y editar. También comprueba los límites de longitud de la descripción, otros campos y el nombre de archivo de imagen. La visibilidad admite `PRIVATE` o `PUBLIC`. La cuota se verifica tras bloquear la fila del usuario creador.
- `status` representa el ciclo de vida del grupo. Se inicializa en `ACTIVE` y el creador puede cambiarlo entre `ACTIVE` y `CLOSED`.
- **Decisión implementada:** quien crea el grupo siempre queda como miembro activo. `Volunteer` es la fuente de verdad para membresías y reemplaza la relación anterior `SearchGroup.volunteers`.
- `schema.sql` consolida las membresías duplicadas, restaura las membresías activas de creadores existentes y marca sus solicitudes pendientes como aprobadas. Los índices únicos cubren la pareja usuario/grupo y una solicitud `PENDING` por membresía. Al incorporar `revoked`, las bajas históricas quedan clasificadas como revocadas.
- Las nuevas creaciones guardan el teléfono del líder cuando la solicitud lo indica de forma explícita. Queda por decidir la exposición de los contactos guardados.
- El borrado de una mascota con grupos vinculados devuelve HTTP 409. Los conflictos de integridad al borrar mascotas o cuentas de paseadores también devuelven HTTP 409. La política de borrado o conservación del historial sigue pendiente.
- **Pendiente de migración física:** `schema.sql` ya no crea `searchgroup_volunteers`, pero tampoco contiene un `DROP TABLE` para instalaciones existentes. La tabla antigua puede seguir en bases ya inicializadas; confirmar si se conserva temporalmente o se elimina mediante una migración explícita.

### ¿Para qué serviría el estado del grupo?

`SearchGroup.status` controla descubrimiento, joins y envío de mensajes; `Volunteer.active` controla si la membresía está activa y `Volunteer.revoked` distingue una expulsión de una salida voluntaria.

Un estado de grupo puede servir para cerrar o archivar una coordinación cuando termina (por ejemplo, búsqueda finalizada, cancelada o duplicada), aunque la mascota siga existiendo y el historial del grupo deba conservarse. Como ahora se permitirá crear grupos para mascotas no perdidas, el estado de la mascota no alcanza para representar el ciclo de vida de cada grupo.

**Decisión aprobada:** el creador puede cerrar el grupo para retirarlo del descubrimiento público y suspender nuevas membresías y mensajes. Los miembros activos y los administradores todavía lo ven en el listado general. El historial se conserva para usuarios autorizados. El creador puede reabrir el grupo.

### Incorporación, salida y reingreso

- `POST /api/search-groups/{id}/join` devuelve HTTP 201 al crear o reactivar una membresía, HTTP 200 si ya está activa y HTTP 202 si el miembro revocado registra o reutiliza una solicitud pendiente. Para un usuario ajeno a un grupo privado, devuelve HTTP 404 incluso si el grupo está cerrado.
- Salir conserva la fila de membresía para permitir un retorno directo a un grupo público activo. En un grupo privado, el gestor puede volver a agregar a quien salió voluntariamente. Una expulsión marca la membresía como revocada y requiere solicitud incluso en un grupo público. El creador se mantiene activo.
- **Reingreso a grupos** usa `GET /api/search-groups/my/rejoin-options`. Lista las membresías revocadas del usuario autenticado en grupos activos con `groupId`, `groupName` y `pendingRequestId`. El miembro puede solicitar el retorno aunque ya no pueda consultar el detalle privado.
- Solo el creador consulta y resuelve las solicitudes de su grupo. Aprobar reactiva la membresía y exige un grupo abierto. Rechazar conserva la revocación. Después de decidir, el panel vuelve a mostrar las solicitudes pendientes. Si el grupo está cerrado, las solicitudes ofrecen solo el rechazo.
- El panel muestra acciones según el rol, la membresía y el estado del grupo. La búsqueda de candidatos por nombre/correo es exclusiva de administradores y excluye miembros activos o revocados. El alta por ID está disponible para los gestores.

### Chat, interfaz y notificaciones

- El chat conserva sus permisos de lectura para miembros activos, dueño, creador y administradores. El envío toma el mismo bloqueo del grupo que el cierre y los cambios de membresía para comprobar el acceso y el estado antes de guardar. El historial ordena por fecha e ID.
- `GET /api/search-groups/{id}/messages/latest` devuelve `page` y `messages` con los mismos límites que el historial. El panel abre la última página al consultar el chat y después de enviar. Si el mensaje guardado queda fuera de esa página, el panel lo muestra como confirmación.
- El refresco automático de la bandeja de paseos conserva los borradores del panel de grupos. Las cargas de listados descartan respuestas de refrescos anteriores. El chat conserva el orden de solicitudes por grupo y verifica la sesión antes de renderizar en la tarjeta actual, incluso si la tarjeta se reemplazó durante la consulta.
- Los eventos de creación, unión, alta y reingreso usan listeners asíncronos `AFTER_COMMIT` con `REQUIRES_NEW`. El registro de estos listeners se comprobó con Spring. El aviso de unión se dirige al dueño y la solicitud al creador. La decisión se envía al solicitante.
- Al marcar una mascota como perdida se genera el aviso de pérdida del dueño. Las alertas de pérdida y geocerca dirigidas a grupos activos se agrupan por usuario con membresía activa. Cuando el texto con los nombres de grupos excede 640 unidades UTF-16, se usa un resumen para el canal telefónico y se conserva el detalle en el correo.

### Validación de grupos del 28 de noviembre de 2026

- [x] Suite completa de Gradle con PostgreSQL/PostGIS desechable. Pasaron 191 pruebas. La integración HTTP cubrió creación de grupo público, unión inicial, expulsión, cambio a privado, opciones de reingreso, reintento, denegación del intento de aprobación por otro usuario y aprobación por el creador. También comprobó la paginación del chat. [PettrackerApplicationTests.java](src/test/java/com/example/pettracker/PettrackerApplicationTests.java)
- [x] Pruebas de servicio/controlador de la cuota, entradas inválidas, membresía, grupo cerrado, registro de listeners, deduplicación de alertas y errores de borrado. [VolunteerServiceTest.java](src/test/java/com/example/pettracker/service/VolunteerServiceTest.java), [SearchGroupControllerTest.java](src/test/java/com/example/pettracker/controller/SearchGroupControllerTest.java), [SearchGroupChatServiceTest.java](src/test/java/com/example/pettracker/service/SearchGroupChatServiceTest.java), [VolunteerNotificationServiceTest.java](src/test/java/com/example/pettracker/service/VolunteerNotificationServiceTest.java), [GroupDeletionGuardTest.java](src/test/java/com/example/pettracker/service/GroupDeletionGuardTest.java)
- [x] Dos ejecuciones del bloque de actualización de membresías sobre una base desechable para comprobar la migración de creadores. Se probaron además las consultas JPA de reingreso, paginación y conteo de miembros en PostgreSQL. [schema.sql](src/main/resources/schema.sql)
- [x] Siete pruebas de JavaScript con `node --test src/test/js/search-groups.test.cjs`. Cubren borradores durante sondeo, respuestas fuera de orden, resultados de otra sesión, reemplazo de tarjetas y confirmación del mensaje que inaugura una página. [search-groups.test.cjs](src/test/js/search-groups.test.cjs)

### Validación y decisiones pendientes

- [ ] Validar el navegador con sesiones de dueño, administrador y voluntario. Incluir creación para mascotas en ambos estados, permiso de administrador para mascotas ajenas, alta por ID, salida y revocación, reapertura, historial cerrado y decisiones de reingreso.
- [ ] Medir concurrencia real con transacciones independientes. Probar dos altas simultáneas, solicitudes duplicadas, cierre concurrente con un envío y el límite de creación con varias solicitudes.
- [ ] Comprobar entregas con SMTP, Gmail API, SMS y WhatsApp configurados. Evaluar recuperación ante fallos de proveedor o del proceso. Los avisos actuales son asíncronos y carecen de reintento persistente.
- [ ] Definir consentimiento/invitación para grupos privados, reglas de reintento tras rechazo y consulta del resultado por el solicitante dentro de la aplicación.
- [ ] Alinear descubrimiento, gestión y lista de miembros para un dueño sin membresía cuando un administrador creó el grupo. Revisar la acción de retirar que puede mostrarse para la fila del creador en ese caso.
- [ ] Definir la visibilidad del contacto del líder y del enlace de WhatsApp para usuarios externos, incluidos los datos de contacto guardados antes de este cambio.
- [ ] Comprobar navegación con un número exacto de páginas completas en descubrimiento y reingreso. El botón Siguiente todavía puede volver a la última página llena cuando la siguiente está vacía.

### Proyecto separado

- [ ] Revisar la autenticación y los canales de notificación de [Transit](../transit/README.md) en su propio proyecto.

## Revisión: ingesta GPS

**Estado:** admisión, ACK, orden por terminal, fechas manuales y reintento de geocercas revisados. Quedan pendientes pruebas de saturación sostenida, apagado bajo carga, varias réplicas y compatibilidad con rastreadores físicos.

### Recorrido actual

1. Netty detecta Topin o V41/JT808/ASCII. La caché de terminales se precarga; cuando falta una entrada, el lookup se ejecuta fuera de Netty. Topin espera el primer resultado, procesa los paquetes en cola y restaura el valor previo de `autoRead` al terminar los logins pendientes.
2. La ingesta procesa FIFO por terminal tanto con el executor directo como con la cola opcional. Terminales distintos pueden avanzar en paralelo con varios workers. JT808 encola la posición antes de resolver el terminal.
3. Se validan fix, coordenadas, ventanas de 10 min de antigüedad y 5 min de adelanto por defecto y orden respecto del último punto identificado como collar. La API manual devuelve 400 para fechas futuras. Los registros anteriores a la migración permanecen en el historial y quedan fuera del control de orden.
4. Los ACK de posición aplicables siguen el resultado de persistencia o descarte deliberado. Si falla el guardado o se satura la cola GPS, se responde con fallo JT808 o se omite el ACK positivo Topin/ASCII. El listener Topin independiente envía directamente sus ACK de posición.
5. Tras guardar el punto de collar se solicita geocerca. Si el executor rechaza el trabajo, la ubicación conserva su ACK positivo y la evaluación se reintenta por defecto cada segundo. La cola de geocercas admite 1.000 pendientes en memoria; pierde su contenido ante caída y registra descartes si se llena.

### Evidencia ejecutada

- **104 casos de GPS y Topin con JUnit** en la revisión de ingesta. Incluyen ACK tras persistencia, rechazos, logins Topin consecutivos, los dos perfiles del servidor independiente y reintento de geocerca sin volver a guardar.
- **4 casos de orden y timestamps con JUnit.** Cubren ambos modos de ingesta, paralelismo, HTTP 400 y registro futuro previo.
- **PostgreSQL 16.16 aislado.** Se aplicó dos veces el cambio de origen y se comprobó la conservación de la fila previa, el índice parcial y la consulta por mascota.

### Métodos y componentes revisados

| Archivo | Métodos | Motivo |
| --- | --- | --- |
| `GpsTcpServer` | `start`, `shutdown`, `shutdownEventLoops`, `await`, `remainingNanos` | Control del listener, clientes y plazo de cierre. |
| `GpsProtocolDetector`, `V41ProtocolDecoder` | `decode`, `decodeLocation` | Selección del protocolo y extracción de la posición. |
| `GpsMessageHandler` | `channelRead0`, `handleJt808Reply`, `lookupTerminal`, `onEventLoop`, `nextReplySequence`, `sendJt808Reply`, `handleAsciiBracketFrame`, `persistLocation`, `enqueueDecodedLocation`, `writeAsciiAck`, `sendAsciiAckAfterProcessing` | Admisión, orden de entrega y ACK en JT808/ASCII. |
| `TopinSessionHandler`, `StandaloneTopinServer`, `TopinLocationHandler` | `channelRead0`, `processPacket`, `beginLoginLookup`, `finishLoginLookup`, `rejectLogin`, `runOnEventLoop`, `installPipeline` | Admisión, pausa y recuperación de lectura, publicación y ACK en ambos modos Topin. |
| `GpsIngestionService` | `isKnownTerminalId`, `isKnownTerminalIdAsync`, `evictPetCache`, `findPetByTerminalIdCached`, `warmTerminalCache`, `refreshTerminalCacheAsync`, `loadTerminalCacheEntry` | Consultas acotadas fuera de Netty, precarga e invalidación. |
| `GpsIngestionService` | `startMessageQueue`, `stopMessageQueue`, `processDecodedLocation`, `enqueueLocation`, `scheduleTerminal`, `consumeQueuedMessages`, `drainTerminal`, `persistAndComplete` | Capacidad, FIFO por terminal, paralelismo, métricas y drenaje. |
| `GpsIngestionService`, `LocationRepository`, `PetService` | `processGpsUpdate`, `persistDecodedLocation`, `isValidGpsFix`, `findLatestTrackerTimestamp`, `addLocation` | Validación, origen de puntos y orden independiente de registros manuales. |
| `GpsIngestionService`, `AlertConfig`, `GpsCacheConfig` | `submitTrackerGeofence`, `retryPendingGeofences`, `gpsExecutor`, `gpsTerminalLookupExecutor`, `geofenceExecutor`, `gpsPetByTerminalIdCache` | Capacidad de ejecutores, caché y reintento de evaluación separado del ACK. |

### Decisiones pendientes

- Confirmar con cada modelo de terminal que la respuesta diferida conserva su temporización/reintentos; los fallos de infraestructura se responden con error JT808 o sin ACK Topin/ASCII.
- Definir recuperación durable para las colas GPS y de reintento de geocercas.
- Si se despliega más de una instancia, serializar el control de timestamp por mascota en PostgreSQL para cerrar carreras entre procesos.

### Validación pendiente

- [ ] Cache miss/expiración con PostgreSQL lento mientras reciben datos varios terminales; confirmar que Netty sigue procesando.
- [ ] Saturación de executor y cola; comprobar ACK negativo/omitido y comparar recibidos, guardados, fallidos y descartados.
- [ ] Error de base de datos y apagado con cola ocupada; comprobar drenaje dentro del timeout y contabilización de lo no guardado.
- [ ] Fix V41 inválido, fuera de rango, duplicado, atrasado y fuera de orden; confirmar que no se guarda ni dispara geocerca.
- [ ] Ejecución de carga con perfiles de terminal y configuración de producción.

## Cambios en paseos, geocercas y correo

El cambio `5687f43` afecta a los siguientes recorridos. Esta sección registra las dependencias observadas en el código. El [plan de revisión](docs/plan-revision-codigo.md#casos-de-regresión-de-paseos-geocercas-y-correo) identifica las pruebas existentes y los escenarios pendientes.

### Paseos directos y reservas

| Flujo | Regla y dependencias |
| --- | --- |
| Paseo directo | [PetWalkService](src/main/java/com/example/pettracker/service/PetWalkService.java) atiende `/api/pets/{petId}/walks`. El dueño o cuidador temporal con acceso vigente puede consultar el estado e iniciar un paseo. El dueño puede finalizarlo y el cuidador puede hacerlo si lo inició y conserva acceso. La respuesta al cierre indica si queda un paseo en curso. |
| Inicio simultáneo | Ambos flujos bloquean la fila de la mascota cuando existe. Ante un paseo en curso, el inicio directo devuelve su estado, incluso si corresponde a una reserva. El inicio de otra reserva devuelve 409. Reintentar la misma reserva en curso devuelve el paseo existente. El índice único parcial de [schema.sql](src/main/resources/schema.sql) cubre solo los paseos directos en curso. |
| Ruta e historial | La ruta directa usa `location.tracker_recorded` y el intervalo del paseo. El acceso temporal a ubicación sin historial restringe los puntos en vivo a la franja aceptada y vigente. El historial y las rutas completadas requieren permiso de historial y aplican el plan del lector. El mapa del marketplace y la distancia semanal usan `dog_walk_positions`. |
| Reserva | [WalkerMarketplaceService](src/main/java/com/example/pettracker/service/WalkerMarketplaceService.java) bloquea la solicitud para cotizar, decidir e iniciar. Solo el dueño confirma. El inicio exige `ACCEPTED`. Enviar posiciones exige solicitud y paseo en curso. Cancelar o completar actualiza ambos registros cuando hay un paseo en curso. |
| Ficha del perro | [WalkPetAccessService](src/main/java/com/example/pettracker/service/WalkPetAccessService.java) limita `GET /api/walk-requests/{id}/pet` al paseador asignado. Exige confirmación expresa y ambos registros en curso. La posición debe provenir del collar durante el intervalo autorizado. Fuera de ese intervalo la API devuelve 403. |

En `dog_walks`, el campo `started_by_id` identifica quién inició un paseo directo. Las columnas `walk_request_id` y `walker_profile_id` admiten valores nulos. En `walk_requests` la migración añade `owner_confirmed_at` sin inferir una confirmación para las reservas antiguas. Conviene probar por separado esas reservas, ya que el inicio comprueba el estado y la ficha exige además la fecha de confirmación.

### Geocercas y correo

- [GeofencingService](src/main/java/com/example/pettracker/service/GeofencingService.java) permite al dueño o administrador fijar `geofence.enabled` con `PUT /api/geofences/{petId}/{geofenceId}/enabled`. La migración habilita las zonas existentes por defecto. El listado y la cuota incluyen todas las zonas. Las alertas solo consideran las activas. Si todas están desactivadas, `DemoGpsSimulator` omite la salida simulada.
- `NotificationService` usa SMTP por defecto. Con `NOTIFICATIONS_EMAIL_PROVIDER=gmail-api`, [GmailApiMailSender](src/main/java/com/example/pettracker/service/GmailApiMailSender.java) comprueba al arrancar el formato del remitente y la presencia de las credenciales. Un 401 al enviar invalida el token para el siguiente envío. El mensaje fallido no se reenvía por SMTP.
- `TemporaryPetAccessService` compone el enlace de invitación con `APP_VERIFICATION_BASE_URL`, la misma base pública de verificación de cuentas. Verificar que el enlace que recibe el cuidador apunta al entorno correcto.

### Pruebas de paseos, geocercas y correo

En `5687f43` pasaron 40 pruebas con Java 21 y Gradle en modo local. Se ejecutaron `WalkPetAccessServiceTest` (22), `GeofenceActivationTest` (4), `DemoGpsSimulatorTest` (8) y `GmailApiMailSenderTest` (6). La prueba de Gmail usa un servidor HTTP local. Esta ejecución no incluyó `PetWalkIntegrationTest` ni `WalkConfirmationIntegrationTest` con PostgreSQL/PostGIS, ni envíos reales. El [README](README.md#start-firuapp) incluye los comandos para repetir las pruebas.

Pasaron las 10 pruebas de `node --test src/test/js/*.test.cjs` sobre `5687f43`. Las siete de grupos se complementan con tres de [walk-pet.test.cjs](src/test/js/walk-pet.test.cjs) que cubren el descarte de respuestas tras cambiar de solicitud o sesión y el borrado de la ficha al vencer el acceso. Queda la comprobación en navegador con sesiones separadas.

## Métodos revisados del flujo de grupos

La marca `REVIEWED` identifica métodos inspeccionados en el código. La tabla incluye también los métodos agregados y las funciones web cubiertas por esta revisión. El apartado de validación registra el alcance de las pruebas.

### `SearchGroupController`

| Método | Motivo de revisión |
| --- | --- |
| `create` | Revisar la entrada JSON y confirmar que delega la creación en el flujo común. |
| `createWithImage` | Revisar la entrada multipart y el tratamiento opcional de la imagen al crear. |
| `createSearchGroup` | Comprobar autenticación, existencia y propiedad de la mascota, acceso de administrador, respuesta HTTP y delegación al servicio. |
| `update` | Revisar autenticación, actualización JSON y selección del DTO de respuesta. |
| `updateWithImage` | Revisar autenticación, actualización multipart y propagación de la imagen opcional. |
| `close` | Comprobar que el controlador delega el cambio de estado al servicio y responde con el grupo actualizado. |
| `join` | Revisar códigos HTTP y mensajes para miembro existente, ingreso, reactivación y solicitud de reingreso pendiente. |
| `addVolunteer` | Comprobar que el usuario autenticado se entrega al servicio para autorizar agregar a otro miembro. |
| `getById`, `getImage`, `listAll`, `listForPet`, `myGroups` | Revisar alcance de consultas, visibilidad y datos devueltos por rol. |
| `volunteers`, `memberCandidates`, `pageRequest`, `candidatePageRequest` | Comprobar permisos, filtros y límites de paginación. |
| `myRejoinOptions` | Revisar el alcance por usuario autenticado, los datos mínimos y la paginación de opciones de reingreso. |
| `pendingRejoinRequests` | Comprobar que la consulta de solicitudes pasa por el servicio, que restringe el acceso al creador. |
| `approveRejoinRequest` | Revisar que la aprobación usa el usuario autenticado y el grupo/solicitud indicados. |
| `rejectRejoinRequest` | Revisar que el rechazo usa el usuario autenticado y el grupo/solicitud indicados. |
| `removeVolunteer` | Comprobar la delegación de la revocación con la identidad del usuario que la solicita. |
| `leave` | Comprobar que el miembro se identifica desde la sesión y no desde un ID arbitrario del cliente. |

### `VolunteerService`

| Método | Motivo de revisión |
| --- | --- |
| `joinSearchGroup(Long, Long)` | Revisar la compatibilidad del método antiguo y confirmar que delega en el resultado detallado del join. |
| `joinSearchGroupWithResult` | Revisar bloqueo del grupo, grupos cerrados, acceso, membresía duplicada, reactivación y tratamiento separado de miembros revocados. |
| `requestVolunteerRejoin` | Comprobar que reutiliza solicitudes pendientes y crea/publica una nueva solicitud cuando corresponde. |
| `canAccessSearchGroup` | Revisar reglas de acceso según rol, visibilidad, estado, propiedad de mascota, creación y membresía activa. |
| `leaveSearchGroup` | Comprobar que dejar el grupo desactiva la membresía voluntariamente y que el creador no puede dejar de ser miembro activo. |
| `createSearchGroupForLostPet` (sobrecarga antigua) | Revisar que la firma posicional obsoleta conserva compatibilidad y delega en el comando de creación. |
| `createSearchGroupForLostPet` (con `SearchGroupCreationCommand`) | Revisar validación de nombre/visibilidad/estado, creación del grupo, membresía activa del creador y publicación de eventos. |
| `updateSearchGroup` (sin imagen) | Comprobar que la actualización JSON delega en la implementación común sin imagen. |
| `updateSearchGroup` (con imagen) | Revisar permisos de gestión, validación de campos y que solo el creador cambie el estado del grupo. |
| `addVolunteer` | Revisar permisos, grupos cerrados, prevención de bypass para miembros revocados y notificación al crear/reactivar una membresía. |
| `removeVolunteer` | Comprobar permisos, protección del creador y que la eliminación marca al miembro como revocado para exigir aprobación al volver. |
| `listPendingRejoinRequests` | Revisar que solo el creador pueda consultar solicitudes pendientes del grupo. |
| `approveRejoinRequest` | Comprobar autorización exclusiva del creador, estado pendiente, reapertura de membresía y registro de resolución. |
| `rejectRejoinRequest` | Comprobar autorización exclusiva del creador y cierre de la solicitud sin reactivar la membresía. |
| `requirePendingRejoinRequest` | Revisar que la solicitud pertenece al grupo indicado y que no se procese dos veces. |
| `requireGroupCreator` | Comprobar la regla común que limita decisiones de reingreso al creador. |
| `toRejoinRequestDto` | Revisar la transformación de la solicitud y sus datos de voluntario al DTO de API. |
| `addVolunteerMembership` | Comprobar la creación/reactivación de una única membresía activa y sus marcas temporales. |
| `requireSearchGroupForUpdate` | Revisar la carga del grupo con bloqueo para serializar cambios concurrentes de membresía/estado. |
| `requireGroupManager` | Comprobar la regla de autorización compartida para operaciones de gestión del grupo. |
| `closeSearchGroup` | Revisar que solo el creador puede cerrar el grupo. |
| `canManageSearchGroup`, `isActiveMember` | Comprobar identidad del gestor y que una membresía revocada no cuente como activa. |
| `searchVolunteerCandidates`, `getActiveVolunteersForGroup`, `getUserSearchGroups` | Revisar paginación y alcance de las tres consultas de membresía. |
| `isCreator` | Comprobar la comparación segura de identidad usada por las reglas del creador. |
| `notifyVolunteersInGroup` | Revisar envío a miembros activos, destinatarios y ejecución mediante el executor asíncrono. |

### `VolunteerNotificationService`

| Método | Motivo de revisión |
| --- | --- |
| `notifyGroupMembersWhenCreated` | Comprobar que avisa solo a miembros activos del grupo y que el listener corre asíncronamente después del commit. |
| `notifyOwnerWhenVolunteerJoins` | Revisar que el aviso de ingreso va al dueño de la mascota y solo para una membresía activa, después del commit. |
| `notifyVolunteerWhenAdded` | Comprobar que el voluntario agregado recibe el aviso y que un listener separado evita la llamada interna que anulaba `@Async`. |
| `notifyCreatorAboutRejoinRequest` | Revisar que la solicitud pendiente notifica al creador, con datos de decisión, después del commit y en forma asíncrona. |
| `notifyVolunteerAboutRejoinDecision` | Comprobar que quien pidió volver recibe la decisión de aprobación o rechazo después del commit. |
| `notifyPetGroupMembers` | Revisar que alertas de mascota se envían a miembros activos de grupos activos asociados con esa mascota. |

Los cinco listeners `AFTER_COMMIT` usan transacciones de lectura `REQUIRES_NEW`. Se comprobó el registro del servicio real en un contexto aislado con Spring 6.1.10.

### Repositorios

| Archivo y método | Motivo de revisión |
| --- | --- |
| `SearchGroupRepository.findByIdForUpdate` | Comprobar el bloqueo pesimista usado para serializar operaciones concurrentes sobre el mismo grupo. |
| `UserRepository.findByIdForUpdate` | Revisar el bloqueo del creador antes del conteo de grupos que consume su cuota. |
| `VolunteerRejoinRequestRepository.findRejoinOptions` | Comprobar filtros de usuario, grupo activo y membresía revocada, además de la proyección de la solicitud pendiente. |
| `VolunteerRejoinRequestRepository.findFirstByVolunteerIdAndStatusOrderByCreatedAtDesc` | Revisar la búsqueda de una solicitud pendiente para impedir duplicados lógicos al reintentar. |
| `VolunteerRejoinRequestRepository.findByIdAndSearchGroupId` | Comprobar que una decisión solo localiza solicitudes pertenecientes al grupo de la ruta. |
| `VolunteerRejoinRequestRepository.findWithDetailsById` | Revisar la carga de usuario, grupo y creador que necesita la notificación al creador. |
| `VolunteerRejoinRequestRepository.findBySearchGroupIdAndStatusOrderByCreatedAtAsc` | Comprobar que la bandeja obtiene las solicitudes por grupo, estado y orden de creación con relaciones necesarias. |
| `SearchGroupMessageRepository.countBySearchGroupId`, `findBySearchGroupIdOrderByCreatedAtAscIdAsc` | Revisar conteo y orden estable para las páginas. |
| `VolunteerRepository.findActiveMembersOfActiveGroupsByPetId` | Confirmar destinatarios activos de alertas. |
| `VolunteerRepository.findActiveMemberCounts` | Revisar el conteo agrupado de miembros activos para el listado. |

### Mascota y avisos

| Método | Motivo de revisión |
| --- | --- |
| `PetService.delete` | Comprobar permisos, respuesta 409 y conservación de datos ante dependencias. |
| `PetService.markPetAsLost`, `markPetAsFound` | Revisar el estado guardado y la llamada al aviso. |
| `LostPetNotificationService.notifyPetLost`, `notifyPetFound`, `loadPet`, `NotificationService.notifyLostPet` | Comprobar el uso de datos reales, los destinatarios y el tratamiento de una mascota inexistente. |

### Chat de búsqueda

| Método | Motivo de revisión |
| --- | --- |
| `SearchGroupChatService.listMessages` y `listLatestMessages` | Comprobar los permisos de lectura, el orden por fecha e ID y el cálculo de la última página sobre una misma instantánea de la base. |
| `SearchGroupChatController.listMessages`, `listLatestMessages`, `addMessage` | Revisar rutas de lectura, última página y publicación. |
| `SearchGroupChatService.findGroup`, `requireChatAccess`, `pageSize`, `readMessages`, `toDto` | Comprobar alcance de grupo, permisos, paginación y datos devueltos. |
| `SearchGroupChatService.addMessage` | Comprobar el uso del bloqueo del grupo antes de validar membresía, estado y contenido. |

### `src/main/resources/static/app.js`

| Función | Motivo de revisión |
| --- | --- |
| `handleSearchGroupClick` y `handleSearchGroupForm` | Revisar unión, salida, decisiones de reingreso, moderación, edición y envío de mensajes. |
| `loadSearchGroups` | Comprobar carga de descubrimiento y reingreso con paginación e invalidación de respuestas anteriores. |
| `loadPendingRejoinRequests` | Comprobar la consulta/renderizado de solicitudes y el escape de datos presentados en la lista del creador. |
| `renderSearchGroups` | Revisar estados vacíos, grupos visibles y controles que aparecen para unirse, cerrar o gestionar solicitudes según permisos/estado. |
| `loadSearchGroupPage`, `refreshSearchGroups`, `applyGroupAction`, `loadGroupRoster` | Revisar carga y refresco de páginas tras acciones del grupo y lectura de la nómina. |
| `isActiveSearchGroup`, `groupActionButton`, `renderGroupPagination`, `renderGroupManagement`, `renderGroupMessage` | Comprobar controles según estado, paginación y presentación de mensajes. |
| `loadGroupChat` | Comprobar carga de última página, confirmación de envío y renderizado en la tarjeta vigente de la sesión. |
| `refreshInbox` y `renderInbox` | Revisar que el sondeo de la bandeja actualiza sus listas y métricas sin reconstruir el panel de grupos. |

## Registro de decisiones

| Funcionalidad | Estado | Decisión | Dependencias que deben permanecer | Notas |
| --- | --- | --- | --- | --- |
| Base mínima de la aplicación | Pendiente | — | — | — |
| Registro y autenticación | Pendiente | — | — | — |
| Mascotas y rastreadores | Pendiente | — | — | — |
| Acceso temporal | Pendiente | — | — | — |
| GPS y ubicaciones | Ingesta y fechas verificadas en pruebas | FIFO por terminal, ACK tras persistencia y fecha manual sin efecto sobre el collar | Listener, servicio de ingesta, caché, ejecutores, origen de ubicación y reintento de geocerca | Medir carga, apagado, hardware y coordinación entre instancias. |
| Geocercas y alertas | Revisión pendiente | — | `GeofencingService`, `GeofenceRepository`, `geofence.enabled` y simulador | Comprobar cuota, reactivación y alertas con varias zonas. |
| Comunidad de búsqueda | Revisada con validación parcial | Conservar grupos, membresías, reingreso por solicitud, moderación e historial de chat | `SearchGroupController`, `VolunteerService`, `SearchGroupChatService`, repositorios, esquema y panel web | Pruebas HTTP y PostgreSQL ejecutadas. Quedan validación manual por rol, concurrencia independiente y decisiones de invitación/visibilidad |
| Marketplace y paseos | Revisión pendiente | — | `WalkerMarketplaceService`, `WalkPetAccessService`, `PetWalkService`, permisos temporales y registros del collar | Comprobar concurrencia entre flujos, reservas antiguas y revocación de permisos. |
| Notificaciones | Revisión parcial de grupos | Conservar eventos de membresía después del commit y avisos de alertas de mascota agrupados por destinatario | `VolunteerNotificationService`, `LostPetNotificationService`, `NotificationService`, `notificationExecutor` y proveedor de correo seleccionado | Arranque, selección de destinatarios y límite del mensaje telefónico probados. Quedan entrega con proveedores y política de reintento. |
| Métricas y administración | Pendiente | — | — | — |
| Transit (proyecto separado) | Pendiente | — | — | — |

## Resultado final

- **Ruta mínima de arranque:** pendiente de determinar.
- **Funcionalidades conservadas:** pendiente de revisión.
- **Funcionalidades retiradas o aisladas:** pendiente de revisión.
- **Configuración y documentación por actualizar:** pendiente de revisión.
