# Matriz de trazabilidad de la API

Esta matriz relaciona las **87 operaciones HTTP distintas de 13 controladores** de FiruApp con el [catálogo de requisitos](catalogo-requisitos.md). La versión de referencia es `5687f43`.

Hay 91 métodos asociados a rutas. Cada una de las cuatro operaciones para crear o editar mascotas y grupos admite variantes JSON y multipart en la misma ruta. `ApiExceptionHandler` maneja errores. Las operaciones de Transit se documentan en el proyecto separado `../transit`.

«JWT» indica el requisito de autenticación HTTP. **También aplican los permisos por recurso descritos en cada RF**. «Público» permite acceso sin sesión, pero la verificación de correo y la aceptación temporal exigen un token válido. Los grupos PUBLIC siguen requiriendo JWT. Las rutas de administración de esta aplicación requieren ADMIN.

Los enlaces RF llevan a su sección del catálogo, donde se encuentra la fila con el identificador. La validación de los flujos de grupos se describe debajo de sus rutas.

## AdminMetricsController

Fuente: [AdminMetricsController.java](../src/main/java/com/example/pettracker/controller/AdminMetricsController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| GET | `/api/admin/metrics` | [RF-ADM-002](catalogo-requisitos.md#administración-y-panel-web) | ADMIN |

## AlertController

Fuente: [AlertController.java](../src/main/java/com/example/pettracker/controller/AlertController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| GET | `/api/alerts` | [RF-ALT-002](catalogo-requisitos.md#geocercas-y-alertas) | JWT |
| DELETE | `/api/alerts/{id}` | [RF-ALT-003](catalogo-requisitos.md#geocercas-y-alertas) | JWT |

## AuthController

Fuente: [AuthController.java](../src/main/java/com/example/pettracker/controller/AuthController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | [RF-AUT-001](catalogo-requisitos.md#autenticación-y-sesión), [RF-PLA-001](catalogo-requisitos.md#planes-y-límites), [RF-NOT-001](catalogo-requisitos.md#notificaciones) | Público |
| GET | `/api/auth/verify-email` | [RF-AUT-001](catalogo-requisitos.md#autenticación-y-sesión) | Público + token |
| POST | `/api/auth/resend-verification` | [RF-AUT-001](catalogo-requisitos.md#autenticación-y-sesión), [RF-NOT-001](catalogo-requisitos.md#notificaciones) | Público |
| POST | `/api/auth/login` | [RF-AUT-002](catalogo-requisitos.md#autenticación-y-sesión) | Público |

## GeofenceController

Fuente: [GeofenceController.java](../src/main/java/com/example/pettracker/controller/GeofenceController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| POST | `/api/geofences/circle/{petId}` | [RF-GEO-001](catalogo-requisitos.md#geocercas-y-alertas), [RF-PLA-006](catalogo-requisitos.md#planes-y-límites) | JWT, dueño o ADMIN |
| POST | `/api/geofences/polygon/{petId}` | [RF-GEO-002](catalogo-requisitos.md#geocercas-y-alertas), [RF-PLA-006](catalogo-requisitos.md#planes-y-límites) | JWT, dueño o ADMIN |
| GET | `/api/geofences/{petId}` | [RF-GEO-003](catalogo-requisitos.md#geocercas-y-alertas) | JWT, con acceso a la mascota |
| PUT | `/api/geofences/{petId}/{geofenceId}/enabled` | [RF-GEO-008](catalogo-requisitos.md#geocercas-y-alertas) | JWT, dueño o ADMIN |
| DELETE | `/api/geofences/{petId}` | [RF-GEO-004](catalogo-requisitos.md#geocercas-y-alertas) | JWT, dueño o ADMIN |
| DELETE | `/api/geofences/{petId}/{geofenceId}` | [RF-GEO-005](catalogo-requisitos.md#geocercas-y-alertas) | JWT, dueño o ADMIN |

El PUT recibe `{"enabled":false}` para desactivar o `{"enabled":true}` para reactivar y devuelve la zona actualizada. Omitir el valor o enviar `null` en ese campo da `400`. Una zona desactivada sigue en el listado y cuenta para la cuota. Solo se evalúan las habilitadas.

## PetAccessController

Fuente: [PetAccessController.java](../src/main/java/com/example/pettracker/controller/PetAccessController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| POST | `/api/pets/{petId}/shares` | [RF-ACC-001](catalogo-requisitos.md#acceso-permanente-compartido), [RF-PLA-004](catalogo-requisitos.md#planes-y-límites) | JWT |
| GET | `/api/pets/{petId}/shares` | [RF-ACC-002](catalogo-requisitos.md#acceso-permanente-compartido) | JWT |
| DELETE | `/api/pets/{petId}/shares/{userId}` | [RF-ACC-003](catalogo-requisitos.md#acceso-permanente-compartido) | JWT |

## PetController

Fuente: [PetController.java](../src/main/java/com/example/pettracker/controller/PetController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| GET | `/api/pets/locations` | [RF-LOC-001](catalogo-requisitos.md#ubicaciones-e-informes) | JWT |
| GET | `/api/pets` | [RF-MAS-002](catalogo-requisitos.md#mascotas) | JWT |
| GET | `/api/pets/{id}` | [RF-MAS-003](catalogo-requisitos.md#mascotas) | JWT |
| POST | `/api/pets` | [RF-MAS-001](catalogo-requisitos.md#mascotas), [RF-MAS-006](catalogo-requisitos.md#mascotas), [RF-MAS-008](catalogo-requisitos.md#mascotas) | JWT |
| PUT | `/api/pets/{id}` | [RF-MAS-004](catalogo-requisitos.md#mascotas), [RF-MAS-006](catalogo-requisitos.md#mascotas), [RF-MAS-008](catalogo-requisitos.md#mascotas) | JWT |
| GET | `/api/pets/{id}/image` | [RF-MAS-007](catalogo-requisitos.md#mascotas) | JWT |
| DELETE | `/api/pets/{id}` | [RF-MAS-005](catalogo-requisitos.md#mascotas) | JWT, dueño o ADMIN. Devuelve `409` si hay grupos de búsqueda u otras referencias que impiden el borrado. |
| POST | `/api/pets/{id}/lost` | [RF-MAS-009](catalogo-requisitos.md#mascotas), [RF-NOT-004](catalogo-requisitos.md#notificaciones) | JWT |
| POST | `/api/pets/{id}/found` | [RF-MAS-010](catalogo-requisitos.md#mascotas), [RF-NOT-004](catalogo-requisitos.md#notificaciones) | JWT |
| GET | `/api/pets/{id}/locations` | [RF-LOC-002](catalogo-requisitos.md#ubicaciones-e-informes), [RF-PLA-003](catalogo-requisitos.md#planes-y-límites), [RF-TMP-009](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| GET | `/api/pets/{id}/route` | [RF-LOC-003](catalogo-requisitos.md#ubicaciones-e-informes) | JWT |
| GET | `/api/pets/{id}/route/range` | [RF-LOC-004](catalogo-requisitos.md#ubicaciones-e-informes), [RF-PLA-003](catalogo-requisitos.md#planes-y-límites), [RF-TMP-009](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| GET | `/api/pets/{id}/history/export` | [RF-LOC-007](catalogo-requisitos.md#ubicaciones-e-informes), [RF-LOC-008](catalogo-requisitos.md#ubicaciones-e-informes), [RF-PLA-003](catalogo-requisitos.md#planes-y-límites), [RF-TMP-009](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| GET | `/api/pets/{id}/neighborhood` | [RF-LOC-005](catalogo-requisitos.md#ubicaciones-e-informes), [RF-TMP-009](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| GET | `/api/pets/{id}/walk-distance/week` | [RF-LOC-006](catalogo-requisitos.md#ubicaciones-e-informes), [RF-PLA-007](catalogo-requisitos.md#planes-y-límites), [RF-TMP-009](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| POST | `/api/pets/{id}/locations` | [RF-LOC-009](catalogo-requisitos.md#ubicaciones-e-informes), [RF-GEO-006](catalogo-requisitos.md#geocercas-y-alertas), [RF-ALT-001](catalogo-requisitos.md#geocercas-y-alertas) | JWT |

## PetWalkController

[PetWalkController.java](../src/main/java/com/example/pettracker/controller/PetWalkController.java) expone el estado y las rutas de paseos por mascota.

| Método | Ruta | Requisitos | Acceso HTTP y por recurso |
| --- | --- | --- | --- |
| GET | `/api/pets/{petId}/walks/current` | [RF-PSE-008](catalogo-requisitos.md#paseos-directos-por-mascota) | JWT, dueño o cuidador temporal vigente |
| POST | `/api/pets/{petId}/walks/start` | [RF-PSE-009](catalogo-requisitos.md#paseos-directos-por-mascota) | JWT, dueño o cuidador temporal vigente |
| POST | `/api/pets/{petId}/walks/{walkId}/finish` | [RF-PSE-010](catalogo-requisitos.md#paseos-directos-por-mascota) | JWT, dueño o cuidador que inició el paseo y conserva acceso vigente |
| GET | `/api/pets/{petId}/walks/history` | [RF-PSE-011](catalogo-requisitos.md#paseos-directos-por-mascota), [RF-PLA-003](catalogo-requisitos.md#planes-y-límites) | JWT, permiso de historial |
| GET | `/api/pets/{petId}/walks/{walkId}/route` | [RF-PSE-012](catalogo-requisitos.md#paseos-directos-por-mascota), [RF-TMP-009](catalogo-requisitos.md#acceso-temporal-para-cuidadores), [RF-PLA-003](catalogo-requisitos.md#planes-y-límites) | JWT, acceso a la mascota. Los puntos en vivo requieren ubicación y la ruta terminada requiere historial. |

Los POST no necesitan cuerpo. Junto con `current`, devuelven `{walkId, startedAt, canFinish, directWalk}`. Si la mascota ya tiene un paseo en curso, `start` devuelve ese estado, incluso si el paseo procede de una reserva. Para un paseo reservado, `directWalk` y `canFinish` son falsos. El rol ADMIN o un acceso compartido permanente, por sí solos, permiten consultar historial y rutas, pero no gestionar el paseo directo.

Las tres lecturas envían `Cache-Control: no-store`. La ruta se construye con puntos del collar. Las posiciones enviadas por el paseador se consultan por separado en `/api/dog-walks/{id}/positions`.

## SearchGroupChatController

Fuente: [SearchGroupChatController.java](../src/main/java/com/example/pettracker/controller/SearchGroupChatController.java).

| Método | Ruta | Requisitos | Acceso HTTP y por recurso |
| --- | --- | --- | --- |
| GET | `/api/search-groups/{searchGroupId}/messages` | [RF-CHA-001](catalogo-requisitos.md#chat-de-búsqueda) | JWT, miembro activo, creador, dueño de la mascota o ADMIN. |
| GET | `/api/search-groups/{searchGroupId}/messages/latest` | [RF-CHA-001](catalogo-requisitos.md#chat-de-búsqueda) | JWT, miembro activo, creador, dueño de la mascota o ADMIN. |
| POST | `/api/search-groups/{searchGroupId}/messages` | [RF-CHA-002](catalogo-requisitos.md#chat-de-búsqueda) | JWT, los mismos actores que en la lectura, con el grupo activo. |

Ambas lecturas conservan el historial de los grupos cerrados para usuarios con permiso y ordenan los mensajes por fecha e ID ascendentes. El historial recibe `page` y `size`. La última página recibe `size` y devuelve `{page, messages}` con el índice de página desde cero. El tamaño predeterminado es 50 y el máximo es 200.

## SearchGroupController

Fuente: [SearchGroupController.java](../src/main/java/com/example/pettracker/controller/SearchGroupController.java).

| Método | Ruta | Requisitos | Acceso HTTP y por recurso |
| --- | --- | --- | --- |
| POST | `/api/search-groups` | [RF-GRU-006](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-008](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-013](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-014](catalogo-requisitos.md#grupos-de-búsqueda), [RF-PLA-005](catalogo-requisitos.md#planes-y-límites) | JWT, dueño de la mascota o ADMIN. |
| PUT | `/api/search-groups/{searchGroupId}` | [RF-GRU-007](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-008](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-013](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-014](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, gestor. Solo el creador cambia el estado. |
| POST | `/api/search-groups/{searchGroupId}/close` | [RF-GRU-007](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, creador |
| GET | `/api/search-groups/{searchGroupId}` | [RF-GRU-012](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, acceso al detalle según visibilidad, estado y membresía. |
| GET | `/api/search-groups/{searchGroupId}/image` | [RF-GRU-013](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, mismo acceso que al detalle. |
| GET | `/api/search-groups` | [RF-GRU-009](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, grupos PUBLIC activos y grupos con membresía activa propia. ADMIN consulta todos. |
| GET | `/api/search-groups/pet/{petId}` | [RF-GRU-011](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, dueño de la mascota o ADMIN consulta todos sus grupos. Los demás consultan sus membresías activas. |
| POST | `/api/search-groups/{searchGroupId}/join` | [RF-GRU-001](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-005](catalogo-requisitos.md#grupos-de-búsqueda), [RF-GRU-017](catalogo-requisitos.md#grupos-de-búsqueda), [RF-NOT-006](catalogo-requisitos.md#notificaciones) | JWT, grupo activo, con acceso según las reglas de unión y reingreso. |
| GET | `/api/search-groups/{searchGroupId}/rejoin-requests` | [RF-GRU-005](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, creador |
| POST | `/api/search-groups/{searchGroupId}/rejoin-requests/{requestId}/approve` | [RF-GRU-005](catalogo-requisitos.md#grupos-de-búsqueda), [RF-NOT-006](catalogo-requisitos.md#notificaciones) | JWT, creador, con el grupo activo. |
| POST | `/api/search-groups/{searchGroupId}/rejoin-requests/{requestId}/reject` | [RF-GRU-005](catalogo-requisitos.md#grupos-de-búsqueda), [RF-NOT-006](catalogo-requisitos.md#notificaciones) | JWT, creador |
| POST | `/api/search-groups/{searchGroupId}/volunteers/{userId}` | [RF-GRU-002](catalogo-requisitos.md#grupos-de-búsqueda), [RF-NOT-006](catalogo-requisitos.md#notificaciones) | JWT, gestor, con el grupo activo y la membresía sin revocación. |
| DELETE | `/api/search-groups/{searchGroupId}/volunteers/{userId}` | [RF-GRU-004](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, gestor. La membresía del creador está protegida. |
| GET | `/api/search-groups/{searchGroupId}/member-candidates` | [RF-GRU-016](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, ADMIN, con el grupo activo. |
| POST | `/api/search-groups/{searchGroupId}/leave` | [RF-GRU-003](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, miembro activo distinto del creador, incluso con el grupo cerrado. |
| GET | `/api/search-groups/{searchGroupId}/volunteers` | [RF-GRU-015](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, dueño de la mascota o ADMIN. |
| GET | `/api/search-groups/my` | [RF-GRU-010](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, membresías activas propias en grupos activos o cerrados. |
| GET | `/api/search-groups/my/rejoin-options` | [RF-GRU-005](catalogo-requisitos.md#grupos-de-búsqueda) | JWT, membresías revocadas e inactivas propias en grupos activos. |

Son gestores el dueño de la mascota, el creador y ADMIN. El detalle y la imagen admiten gestores, miembros activos y, para grupos PUBLIC activos, cualquier usuario autenticado. El listado de descubrimiento mantiene sus propios filtros.

`POST /join` devuelve `201` al activar una membresía, `200` al repetir la unión de una membresía activa y `202` al crear o reutilizar una solicitud de reingreso. Una persona con membresía revocada requiere aprobación del creador, incluso si el grupo es público o si la persona tiene permisos de gestión. `GET /my/rejoin-options` devuelve una lista paginada con `groupId`, `groupName` y `pendingRequestId`. La solicitud se envía por `POST /join`.

### Validación de los flujos de grupos

La integración HTTP cubre la revocación, el reingreso privado y el acceso restaurado tras aprobar. También verifica el orden del historial y la última página de chat. Las pruebas de Node verifican la conservación del borrador durante el sondeo de la bandeja, el orden de las respuestas y la visualización de mensajes recién enviados. [Inventario de pruebas T18 y T23–T27](catalogo-requisitos.md#inventario-de-pruebas-existentes)

Las notificaciones de grupos se comprueban con dobles de correo y teléfono. Las pruebas cubren un aviso por destinatario, evento y canal aunque la persona pertenezca a varios grupos. También comprueban el resumen de textos largos para teléfono y el detalle completo en correo. [VolunteerNotificationServiceTest.java](../src/test/java/com/example/pettracker/service/VolunteerNotificationServiceTest.java), [NotificationServiceTest.java](../src/test/java/com/example/pettracker/service/NotificationServiceTest.java)

## TemporaryPetAccessController

Fuente: [TemporaryPetAccessController.java](../src/main/java/com/example/pettracker/controller/TemporaryPetAccessController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| POST | `/api/pets/{petId}/temporary-access` | [RF-TMP-001](catalogo-requisitos.md#acceso-temporal-para-cuidadores), [RF-TMP-002](catalogo-requisitos.md#acceso-temporal-para-cuidadores), [RF-TMP-003](catalogo-requisitos.md#acceso-temporal-para-cuidadores), [RF-TMP-008](catalogo-requisitos.md#acceso-temporal-para-cuidadores), [RF-TMP-009](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| GET | `/api/pets/{petId}/temporary-access` | [RF-TMP-005](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| DELETE | `/api/pets/{petId}/temporary-access/{accessId}` | [RF-TMP-006](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | JWT |
| GET | `/api/temporary-access/accept` | [RF-TMP-004](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | Público + token |
| POST | `/api/temporary-access/accept` | [RF-TMP-004](catalogo-requisitos.md#acceso-temporal-para-cuidadores) | Público + token |

## UserPlanController

Fuente: [UserPlanController.java](../src/main/java/com/example/pettracker/controller/UserPlanController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| GET | `/api/admin/users` | [RF-ADM-001](catalogo-requisitos.md#administración-y-panel-web) | ADMIN |
| PUT | `/api/admin/users/{userId}/plan` | [RF-PLA-002](catalogo-requisitos.md#planes-y-límites) | ADMIN |

## WalkPetAccessController

[WalkPetAccessController.java](../src/main/java/com/example/pettracker/controller/WalkPetAccessController.java) expone la ficha durante una reserva.

| Método | Ruta | Requisitos | Acceso HTTP y por recurso |
| --- | --- | --- | --- |
| GET | `/api/walk-requests/{id}/pet` | [RF-PSE-007](catalogo-requisitos.md#ejecución-de-paseos) | JWT, solo el WALKER asignado durante la ventana confirmada |

El ID corresponde a la solicitud. Tanto la solicitud como el paseo tienen que estar en curso. La respuesta incluye `id`, `name`, `race`, `age`, `weight`, `lastLocation` y `expiresAt`, con `Cache-Control: no-store`. Si no hay posición válida del collar en el intervalo, `lastLocation` es nulo. Una solicitud inexistente, un actor sin permiso o una consulta fuera del intervalo reciben `403`.

## WalkerMarketplaceController

Fuente: [WalkerMarketplaceController.java](../src/main/java/com/example/pettracker/controller/WalkerMarketplaceController.java).

| Método | Ruta | Requisitos | Acceso HTTP |
| --- | --- | --- | --- |
| GET | `/api/public/walkers` | [RF-PAS-002](catalogo-requisitos.md#catálogo-y-administración-de-paseadores) | Público |
| POST | `/api/walker-applications` | [RF-PAS-001](catalogo-requisitos.md#catálogo-y-administración-de-paseadores) | Público |
| GET | `/api/me` | [RF-AUT-004](catalogo-requisitos.md#autenticación-y-sesión) | JWT |
| GET | `/api/walkers/me` | [RF-PAS-003](catalogo-requisitos.md#catálogo-y-administración-de-paseadores) | JWT |
| POST | `/api/walk-requests` | [RF-SOL-001](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) | JWT |
| GET | `/api/walk-requests` | [RF-SOL-002](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) | JWT |
| GET | `/api/walk-requests/{id}` | [RF-SOL-003](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) | JWT |
| PUT | `/api/walk-requests/{id}/quote` | [RF-SOL-004](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) | JWT, paseador asignado o ADMIN |
| PUT | `/api/walk-requests/{id}/decision` | [RF-SOL-005](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) | JWT, dueño o ADMIN. Solo el dueño puede confirmar. |
| GET | `/api/walk-requests/{id}/messages` | [RF-SOL-006](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) | JWT |
| POST | `/api/walk-requests/{id}/messages` | [RF-SOL-007](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) | JWT |
| POST | `/api/walk-requests/{id}/start` | [RF-PSE-001](catalogo-requisitos.md#ejecución-de-paseos) | JWT, paseador asignado o ADMIN |
| GET | `/api/dog-walks` | [RF-PSE-002](catalogo-requisitos.md#ejecución-de-paseos) | JWT |
| GET | `/api/dog-walks/{id}` | [RF-PSE-003](catalogo-requisitos.md#ejecución-de-paseos) | JWT |
| GET | `/api/dog-walks/{id}/positions` | [RF-PSE-005](catalogo-requisitos.md#ejecución-de-paseos) | JWT |
| POST | `/api/dog-walks/{id}/positions` | [RF-PSE-004](catalogo-requisitos.md#ejecución-de-paseos) | JWT, paseador asignado o ADMIN |
| POST | `/api/dog-walks/{id}/complete` | [RF-PSE-006](catalogo-requisitos.md#ejecución-de-paseos) | JWT, paseador asignado o ADMIN |
| GET | `/api/admin/walkers` | [RF-PAS-004](catalogo-requisitos.md#catálogo-y-administración-de-paseadores) | ADMIN |
| POST | `/api/admin/walkers` | [RF-PAS-005](catalogo-requisitos.md#catálogo-y-administración-de-paseadores) | ADMIN |
| PUT | `/api/admin/walkers/{id}` | [RF-PAS-006](catalogo-requisitos.md#catálogo-y-administración-de-paseadores) | ADMIN |
| DELETE | `/api/admin/walkers/{id}` | [RF-PAS-007](catalogo-requisitos.md#catálogo-y-administración-de-paseadores) | ADMIN. Devuelve `409` si hay referencias que impiden el borrado, incluidas las del historial de grupos. |

El inicio de una reserva requiere `ACCEPTED`. Repetir el inicio de esa misma reserva en curso devuelve el paseo existente. Si la mascota tiene otro paseo en curso, el inicio de la reserva devuelve `409`. Los POST de posiciones y finalización requieren un paseo ligado a una solicitud. Para finalizar un paseo directo se usa `/api/pets/{petId}/walks/{walkId}/finish`.

## Servicio Transit separado

Las rutas de Transit se excluyen de esta matriz. El [proyecto Transit](../../transit/README.md) documenta sus propias reglas de autenticación y acceso.

## Capacidades sin endpoint propio

La cobertura HTTP se complementa con estos requisitos del catálogo:

| Entrada o proceso | Requisitos principales |
| --- | --- |
| Listener TCP, decodificación, ACK y persistencia GPS | RF-GPS-001 a RF-GPS-010 |
| Evaluación automática de geocercas | RF-GEO-006, RF-GEO-007, RF-ALT-001 |
| Correo, SMS/WhatsApp y broker WebSocket | RF-NOT-001 a RF-NOT-007; RNF-SEG-006, RNF-CON-003 |
| Caducidad y verificación temporal en cada consulta | RF-TMP-007, RF-TMP-008, RF-TMP-009 |
| Datos de demostración al arrancar, login y tareas periódicas | RF-DEM-001 a RF-DEM-003 |
| Navegador, sesión local, mapa, tema, refresco y ficha para el paseador | RF-AUT-005, RF-WEB-001 a RF-WEB-012 |
| Watchdog, métricas, configuración y ciclo del proceso | RNF-OBS-001 a RNF-OBS-005, RNF-OPE-001 a RNF-OPE-006 |
| Funcionalidades futuras y compromisos externos | RF-FUT-001 a RF-FUT-008, RF-COM-001 a RF-COM-003 |

La matriz no atribuye endpoints a funciones previstas, a métodos comentados ni a servicios internos sin ruta expuesta. Tampoco certifica el frontend React externo mencionado en el README.
