# Guía de integración de FiruApp

**FIR-API · 1.0-rc.4 · 26 de diciembre de 2026 · Para revisión**

La revisión `d042b30` ofrece **92 operaciones HTTP en 75 rutas**. Los 15 [controladores](../../src/main/java/com/example/pettracker/controller/) implementan 103 métodos Java. Cuatro operaciones eligen el método según el tipo de cuerpo y otras cuatro según los parámetros de consulta. Se excluyen los recursos estáticos, las peticiones técnicas `OPTIONS` y la negociación de SockJS. El servidor TCP de los collares tiene un protocolo independiente.

El [contrato OpenAPI](openapi.json) sigue [OpenAPI 3.0.3](https://spec.openapis.org/oas/v3.0.3.html). Incluye seguridad, parámetros, cuerpos y resultados por operación. El PDF incorpora la referencia de operaciones y los 72 esquemas. Los ejemplos ilustran el contrato actual. La sección 9 distingue los resultados por revisión, incluidos los 23 intercambios de `18b742e` y los 142 de `ae182f1`. [FIR-DB](base-datos.md) describe la persistencia de `ae182f1`.

## 1. Primera integración

La dirección de desarrollo predeterminada es `http://localhost:8080`. Las rutas empiezan con `/api` y carecen de versión en la URL. Elegir el origen del entorno en la configuración del cliente. Usar HTTPS fuera del entorno local. Sustituir los valores de prueba y mantener las credenciales fuera de las trazas.

### De una cuenta verificada a la primera tarjeta

El ejemplo usa Bash, curl y jq. La variable `CORREO` debe contener una cuenta de ensayo verificada. El primer comando permite comprobar conexión y formato antes de iniciar sesión. El segundo lee la contraseña sin mostrarla, comprueba el resultado y extrae el token del cuerpo.

```bash
BASE=http://localhost:8080
curl -fsS "$BASE/api/public/walkers?page=0&size=2"
read -rs -p 'Contraseña de ensayo ' CLAVE
TOKEN=$(printf '%s' "$CLAVE" |
  jq -Rs --arg email "$CORREO" '{email:$email,password:.}' |
  curl -fsS -H 'Content-Type: application/json' \
    --data-binary @- "$BASE/api/auth/login" |
  jq -er '.token')
unset CLAVE
curl -fsS -H "Authorization: Bearer $TOKEN" "$BASE/api/me"
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "$BASE/api/pets?view=compact&page=0&size=50"
```

Una lista vacía es válida. Si se muestra una tarjeta, conservar el `id` de la mascota como clave estable. El `id` de un punto GPS pertenece a la ubicación. Para asociarla a la tarjeta usar `petId`. Al terminar las pruebas, retirar `TOKEN` del entorno del intérprete.

### Registro y verificación

![Secuencia de registro, reenvío, verificación y acceso](figuras/07-cuenta.svg)

El [controlador de cuentas](../../src/main/java/com/example/pettracker/controller/AuthController.java) crea un `USER` sin verificar con el plan solicitado o `BASIC` si se omite. El plan recibido en el registro no acredita una compra.

- **Alta.** Para `POST /api/auth/register`, enviar un nombre de 1 a 255 caracteres tras quitar espacios exteriores y un correo válido de hasta 255. La contraseña debe contener algún carácter distinto de espacio y ocupar como máximo 72 bytes UTF-8. El teléfono es opcional y admite hasta 255 caracteres. El servidor normaliza el correo a minúsculas y elimina los espacios exteriores. Un duplicado devuelve 409, incluso si dos altas compiten por el mismo correo.
- **Entrega.** El 201 confirma la creación. Si `emailSent=false`, solicitar otro enlace mediante `POST /api/auth/resend-verification` con `{"email":"persona@example.org"}`. Para cualquier dirección válida, el 200 contiene el mismo `message`, sin indicar existencia de cuenta ni resultado del envío.
- **Confirmación.** [EmailVerificationService](../../src/main/java/com/example/pettracker/service/EmailVerificationService.java) publica un enlace de 24 horas tras un envío correcto. Un fallo de reenvío conserva el enlace anterior y su vencimiento. Evitar reenvíos simultáneos. `GET /api/auth/verify-email?token=…` consume el enlace una sola vez. Un token usado, inválido o vencido devuelve 400.
- **Ingreso.** `POST /api/auth/login` devuelve 200 con `token` para una cuenta verificada, 401 para credenciales incorrectas y 403 para credenciales válidas con verificación pendiente. Enviar estas solicitudes públicas sin un token de otra sesión.

## 2. Sesión, permisos y planes

Enviar `Authorization: Bearer <token>`. [JwtAuthFilter](../../src/main/java/com/example/pettracker/security/JwtAuthFilter.java) valida el JWT y carga las autoridades del usuario. [SecurityConfig](../../src/main/java/com/example/pettracker/security/SecurityConfig.java) establece sesiones HTTP sin estado. La caducidad configurable es `JWT_EXPIRATION_MS`, con 86 400 000 ms de forma predeterminada. No se expone una operación para renovar tokens. Al cerrar sesión o cambiar de cuenta, retirar la credencial anterior, borrar los datos y borradores privados y descartar las respuestas tardías. Un fallo al cargar una lista del panel no invalida por sí solo la sesión.

![Actividad de autorización de peticiones HTTP](figuras/21-acceso-api.svg)

El filtro permite las cuatro operaciones de cuentas, el directorio público, la postulación de paseador y las dos variantes de aceptación de acceso temporal. Las rutas `/api/admin/**` requieren `ADMIN`. Las demás operaciones de la referencia exigen autenticación. Un grupo `PUBLIC` sigue dentro de esa regla. La lista CORS para HTTP procede de `APP_CORS_ALLOWED_ORIGINS`. La configuración enumera GET, POST, PUT, DELETE y OPTIONS.

### Permisos por recurso

| Relación con la mascota | Qué habilita | Qué comprobar además |
| --- | --- | --- |
| Titular | Ficha, edición, gestión de permisos, ubicación, historial y paseo directo. | Las cuotas y ventanas corresponden al servicio y al plan aplicable. |
| Compartida permanente | Acceso general, ubicación e historial. Puede aparecer en el mapa global. | Este vínculo por sí solo deja fuera la gestión de la ficha, el paseo directo y la bandeja de alertas. |
| Cuidador temporal | Acceso general en la franja aceptada y permisos independientes de ubicación, historial y alertas. Puede iniciar un paseo directo. | Revisar vencimiento o revocación en cada lectura. El mapa global usa solo vínculos permanentes y propiedad. |
| Paseador asignado | Ficha limitada de una reserva en curso con dueño confirmado. | Comprobar el intervalo de la sección 7. La reserva no concede acceso permanente a la mascota. |
| ADMIN | Acceso general y gestión de mascotas, cuentas y perfiles. | El mapa global tiene el mismo filtro de propiedad y acceso permanente. El rol por sí solo no permite confirmar una reserva ajena ni resolver reingresos de otro creador. |

Los servicios [PetAccessService](../../src/main/java/com/example/pettracker/service/PetAccessService.java), [PetWalkService](../../src/main/java/com/example/pettracker/service/PetWalkService.java) y [WalkPetAccessService](../../src/main/java/com/example/pettracker/service/WalkPetAccessService.java) responden a preguntas distintas. El cliente debe usar la autorización específica de cada operación. Ocultar un botón no cambia los datos que el servidor entrega.

### Límites efectivos de cada plan

| Regla | BASIC | FAMILY | PREMIUM |
| --- | --- | --- | --- |
| Ventana ordinaria de historial | 30 días | 90 días | 365 días |
| Personas compartidas por mascota | 5 | 10 | Sin tope en el alta |
| Zonas por mascota | 3 | 5 | 10 |
| Grupos creados | 1 | 3 | 5 |
| Invitación de cuidador | No | Sí | Sí |
| Horario recurrente y exportación | No | No | Sí |

[PlanPolicy](../../src/main/java/com/example/pettracker/service/PlanPolicy.java) define 20 personas para PREMIUM, pero `PetAccessService.share` omite ese tope. Al calcular el cupo de grupos se cuentan también los cerrados. Desactivar una zona conserva su plaza. ADMIN queda exento de los topes ordinarios. En consultas con ventana predeterminada de ubicaciones y en exportación usa 365 días. Estos comportamientos técnicos requieren conciliación con el catálogo comercial.

### Invitaciones y vigencia

![Ciclo lógico de un acceso. Varias concesiones de una misma mascota pueden coexistir](figuras/24-temporal.svg)

El diagrama muestra estados calculados. La tabla almacena marcas de tiempo y permisos. [TemporaryPetAccessService](../../src/main/java/com/example/pettracker/service/TemporaryPetAccessService.java) acepta `userId` o `email` y prioriza el ID. Un correo desconocido puede crear una cuenta. Enviar las tres opciones explícitamente evita conceder las omitidas. Ejemplo de permiso únicamente de ubicación durante una hora.

```json
{
  "email": "cuidador@example.invalid",
  "startsAt": "2027-01-06T13:00:00Z",
  "expiresAt": "2027-01-06T14:00:00Z",
  "canViewLocation": true,
  "canViewAlerts": false,
  "canViewHistory": false
}
```

Para una concesión recurrente añadir `recurring=true`, días como `["MONDAY","WEDNESDAY"]` y horas locales crecientes, por ejemplo `08:00:00` y `09:00:00`. Los límites temporales son inclusivos. Un turno que atraviesa medianoche necesita una definición que respete el orden diario. Al listar, `currentlyActive` calcula horario y aceptación. Verificar también `active` y `revokedAt` para distinguir una revocación.

GET y POST en `/api/temporary-access/accept?token=…` consumen la misma invitación. Un segundo uso secuencial dio 404. Conservar el token fuera de métricas, historiales compartidos y previsualizaciones automáticas de enlaces. Un enlace aceptado deja pendiente la autenticación de la cuenta. La entrega real de correo es independiente del alta.

## 3. Mascotas, posiciones y distancias

### Una página de tarjetas y un mapa

![Secuencia de consumo sugerida para el panel, con lecturas independientes de tarjetas y distancias](figuras/22-vistas-api.svg)

Una página con 50 mascotas puede cargar tarjetas y resumen semanal con dos solicitudes en lugar de una de listado y 50 individuales. El ahorro es de 49 solicitudes si todas necesitan el resumen de la semana actual. El mapa añade una lectura independiente. Es un recuento de solicitudes del cliente. La latencia y el coste SQL dependen de los datos.

| Solicitud GET | Selección y orden | Resultado |
| --- | --- | --- |
| `/api/pets` | Une accesos, agrupa por mascota y combina permisos vigentes. Primero permanentes, luego temporales y dentro de cada grupo ID ascendente. ADMIN usa ID ascendente. | Lista `PetDto` o una de las tres vistas compactas. Puede haber mascotas sin posición. |
| `/api/pets/locations` | Propias y compartidas permanentemente con posición. Última por `timestamp DESC, id DESC`. Orden final por ID de mascota. | Lista `LocationDTO` o una de las dos vistas compactas. Carece de paginación. |
| `/api/pets/walk-distance/week` | Aplica la misma página de mascotas y luego conserva las que tienen historial. | Mapa por ID textual con siete elementos por clave. Solo semana actual. |
| `/api/pets/{id}/walk-distance/week` | Permiso de historial. `weekStart` opcional, por ejemplo `2026-12-21`. | Siete días desde la fecha indicada, aunque el primer día solicitado no sea lunes. |

Omitir `view` para obtener el formato completo. En mascotas, `view=full` devuelve 400. Para los formatos siguientes enviar `view=compact` y añadir `context` solo cuando se indique. El contrato usa `anyOf` porque una lista vacía es válida para todas las vistas. Elegir el tipo según la solicitud.

| Ruta y contexto | Esquema y uso |
| --- | --- |
| `/api/pets` sin contexto | `PetCard` para tarjetas y selectores. Incluye `statusLabel` y barrio cuando se permite. |
| `/api/pets` con `context=dashboard` | `DashboardPet` para la página autorizada. Incluye edad, peso, nombre del dueño, `imageUrl` y `canManage`. La ciudad y el barrio requieren permiso de ubicación. |
| `/api/pets` con `context=directory` | `DirectoryPet` para las mascotas gestionables de esa página. Incluye `createdAt`, omite la ubicación y evita consultarla. El filtro se aplica después de paginar. Una página corta o vacía puede preceder a otra con resultados. |
| `/api/pets/locations` sin contexto | `MapPoint` con identificadores, nombre, coordenadas, hora y batería. Evita la geocodificación inversa. |
| `/api/pets/locations` con `context=dashboard` | `DashboardPoint` añade dirección, ciudad y barrio cuando están disponibles. |

En ambas vistas de perfil, `canManage` corresponde al dueño o a ADMIN e `imageUrl` puede ser nulo. Se omiten el correo del dueño y los identificadores del collar. El siguiente ejemplo ilustra `GET /api/pets?view=compact`.

```json
[{"id":44,"name":"Luna","type":"DOG","race":null,
  "status":"ACTIVE","statusLabel":"Live","neighborhood":null}]
```

[PetListService](../../src/main/java/com/example/pettracker/service/PetListService.java) puede resolver un barrio para las tarjetas. Los datos almacenados tienen prioridad. La caché local conserva hasta 2000 búsquedas correctas por coordenadas exactas durante 15 minutos. Tras un segundo solo se admiten aciertos de caché para nuevas búsquedas. Una consulta en curso puede prolongar la respuesta.

El [repositorio de listados](../../src/main/java/com/example/pettracker/repository/PetListRepository.java) calcula los permisos en cada petición. Al cruzar lecturas, usar la página vigente como referencia, descartar respuestas tardías y eliminar datos cuyo acceso haya cambiado. Una clave de distancia ausente significa que el agregado no llegó para esa mascota. Un cero es un valor calculado.

### Relojes y límites de lectura

El [reloj de la aplicación](../../src/main/java/com/example/pettracker/service/AppTimeService.java) usa `APP_TIME_ZONE`, por defecto `America/Bogota`. Un `Instant` representa un instante absoluto. Un `LocalDateTime` representa una fecha y hora sin desplazamiento. Conservar esta diferencia al mostrar las rutas, programar un paseo y calcular días de semana.

- [LocationService](../../src/main/java/com/example/pettracker/service/LocationService.java) admite ISO 8601 con `Z`, con desplazamiento o local. `2026-12-25T13:00:00Z` y `2026-12-25T08:00:00-05:00` identifican el mismo instante. Usar `--data-urlencode` para conservar los signos de desplazamiento.
- `GET /api/pets/{id}/locations` exige ubicación y usa la ventana del plan. `/route` lee desde hace tres horas. `/route/range` exige historial y ambos parámetros. Los tres entregan hasta los primeros 720 puntos por tiempo ascendente. Una respuesta de 720 puede estar truncada.
- La exportación requiere historial y PREMIUM o ADMIN. El formato predeterminado es CSV UTF-8. `format=pdf` devuelve un PDF. La consulta de exportación no aplica el límite de 720. Evitar intervalos innecesariamente extensos. Validar el tipo de respuesta antes de guardar un adjunto.
- [PetWalkDistanceService](../../src/main/java/com/example/pettracker/service/PetWalkDistanceService.java) suma tramos entre posiciones consecutivas de un mismo paseo en la semana. Atribuye cada tramo al día local del segundo punto y redondea a dos decimales en kilómetros. La fuente es `dog_walk_positions`. Un paseo directo con trazas de collar puede aportar cero al resumen.

```bash
curl -fsSG -H "Authorization: Bearer $TOKEN" \
  "$BASE/api/pets/$PET_ID/route/range" \
  --data-urlencode "from=$DESDE" --data-urlencode "to=$HASTA"
```

### Fotografías y actualización

Crear y editar mascotas y grupos admite `application/json` o `multipart/form-data`. La parte de metadatos debe llevar tipo JSON y llamarse `pet` o `group`. La parte opcional `image` admite JPEG, PNG, WebP o GIF. El [archivo de configuración](../../src/main/resources/application.yml) fija por defecto 20 MB por archivo y 21 MB por solicitud. Dejar que el cliente calcule el separador multipart.

```bash
curl -fsS -H "Authorization: Bearer $TOKEN" \
  -F 'pet={"name":"Luna","type":"DOG","status":"ACTIVE"};type=application/json' \
  -F 'image=@luna.png;type=image/png' "$BASE/api/pets"
```

Para editar, enviar PUT al recurso correspondiente. [PetMapper](../../src/main/java/com/example/pettracker/mapper/PetMapper.java) asigna campos aunque falten en la entrada. Consultar primero `GET /api/pets/{id}` y conservar expresamente los campos editables, incluidos `imei` y `terminalId`. La edición parcial de grupos se explica en la sección 5. Las imágenes se descargan con autorización, `Content-Disposition: inline` y `Cache-Control: no-cache`. Revalidarlas y limpiar los objetos locales cuando cambie la cuenta.

## 4. Zonas, alertas y avisos en tiempo real

### Zonas activas del panel

Enviar `GET /api/geofences/dashboard` con JWT y sin parámetros. Se puede consultar en paralelo con las mascotas y sus últimas posiciones. El [controlador del panel](../../src/main/java/com/example/pettracker/controller/DashboardGeofenceController.java) devuelve las zonas habilitadas de dos conjuntos de mascotas.

1. **Primera página.** Se toman las primeras 50 mascotas del panel antes de filtrar las que gestiona el usuario. Se incluyen las propias, aunque carezcan de posición. Para ADMIN se incluye toda esa primera página.
2. **Mapa de posiciones.** Se añaden las mascotas propias y compartidas permanentemente con al menos una ubicación registrada, incluso fuera de esa página. Para ADMIN rige la misma condición fuera de la primera página. Un permiso temporal por sí solo queda excluido, aunque permita ver la ubicación.

Cada zona aparece una vez, en orden ascendente de `petId` y luego de `id`. Asociar cada `DashboardGeofence` a la mascota por `petId`. Se omiten el nombre, el indicador `enabled` y los campos ajenos a cada figura. Un 200 con `[]` indica que no hay zonas visibles habilitadas. Un fallo de acceso a datos devuelve 500 con `{"error":"Unable to load pet data"}`.

```json
[
  {"id":7,"petId":44,"type":"CIRCLE",
   "centerLat":6.2,"centerLng":-75.6,"radiusMeters":125},
  {"id":8,"petId":44,"type":"POLYGON",
   "coordinates":[[-75.6,6.2],[-75.5,6.2],[-75.6,6.3],[-75.6,6.2]]}
]
```

### Consultar y gestionar una mascota

`GET /api/geofences/{petId}` devuelve todas las zonas de esa mascota por ID ascendente, incluidas las deshabilitadas. Cada `GeofenceResponseDto` incluye `petName` y `enabled`. Basta el acceso general a la mascota, incluso mediante una concesión temporal vigente. Esta lectura no exige una posición registrada ni un permiso específico de ubicación. Solo el dueño o ADMIN puede crear, activar, desactivar o eliminar zonas.

Un círculo recibe `centerLat`, `centerLng` y `radiusMeters` positivo. Al crear un polígono, enviar al menos tres pares en orden **latitud, longitud**. [GeofencingService](../../src/main/java/com/example/pettracker/service/GeofencingService.java) invierte los ejes y cierra el anillo. Ambas consultas devuelven pares **longitud, latitud**. Para crear el polígono anterior, enviar a `POST /api/geofences/polygon/44` los vértices sin repetir el primero.

```json
{"coordinates":[[6.2,-75.6],[6.2,-75.5],[6.3,-75.6]]}
```

### Alertas y avisos

![Secuencia de evaluación, aviso al dueño y recuperación desde la bandeja](figuras/23-entrega.svg)

Cuando el punto se encuentra dentro de al menos una zona habilitada se evita la alerta de salida. El círculo incluye el borde por la comparación `<=`. El polígono usa `contains` y un punto en la frontera queda fuera de ese polígono. Cada evaluación exterior puede originar un nuevo `BOUNDARY`. Conviene identificar alertas por su ID y evitar inferir una transición única por salida.

[WebSocketConfig](../../src/main/java/com/example/pettracker/config/WebSocketConfig.java) expone SockJS en `/ws` y un broker STOMP en memoria bajo `/topic`. [NotificationService](../../src/main/java/com/example/pettracker/service/NotificationService.java) publica texto en `/topic/alerts/{ownerId}`. El cliente puede escuchar, actualizar la bandeja con `GET /api/alerts` al reconectar y retirar la suscripción al cerrar sesión. `DELETE /api/alerts/{id}` cambia el estado persistido a `CLOSED`.

Enviar `Authorization: Bearer <token>` en las cabeceras STOMP de `CONNECT`. Obtener el identificador numérico mediante `GET /api/me` y usarlo en `SUBSCRIBE`. El servidor solo admite el canal del usuario autenticado. Para clientes previos que usan su propio correo en la ruta, el servidor lo traduce al identificador numérico. Probar también la entrega entre réplicas. El broker local carece de un historial duradero y los intentos de correo o teléfono pueden fallar independientemente de la alerta guardada.

## 5. Grupos de búsqueda y chat

### Crear, editar y cerrar

El dueño de la mascota y ADMIN pueden crear grupos con `POST /api/search-groups`. Enviar `petId` y `groupName` no vacío de hasta 255 caracteres. El grupo nace `ACTIVE`, con visibilidad `PRIVATE` por defecto y el creador como miembro activo. Solo se aplica `volunteerUserIds` en altas de ADMIN. Se ignoran duplicados, valores nulos y el ID del creador. Un ID inexistente en esa lista impide el alta con 400.

```bash
curl -isS -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -H 'Prefer: return=minimal' \
  --data '{"petId":44,"groupName":"Buscar a Luna","visibility":"PUBLIC"}' \
  "$BASE/api/search-groups"
```

El ejemplo usa una mascota de ensayo. Sustituir 44 por un ID autorizado. Con `Prefer: return=minimal`, la creación devuelve 201 y `Location` con la ruta del grupo. El PUT de edición y el POST de cierre devuelven 204. Las tres respuestas carecen de cuerpo e incluyen `Preference-Applied: return=minimal`. La preferencia se aplica también a altas y ediciones multipart. Al omitirla se obtiene `SearchGroupDto` con 201 al crear o 200 al editar o cerrar.

[VolunteerService](../../src/main/java/com/example/pettracker/service/VolunteerService.java) permite gestionar el grupo al creador, al dueño de la mascota y a ADMIN. En `PUT /api/search-groups/{searchGroupId}` enviar solo los cambios. Omitir un campo o enviar `null` conserva su valor. Usar `""` para borrar la descripción o el enlace de WhatsApp. El enlace externo no concede membresía. Solo el creador puede cambiar `status`, cerrar con `POST /api/search-groups/{searchGroupId}/close` o reabrir con `{"status":"ACTIVE"}` mediante PUT.

### Elegir una vista y comprobar permisos

Las rutas abreviadas que siguen parten de `/api/search-groups`. Las vistas compactas de grupos y voluntarios usan `view=compact` sin `context`. Omitir `view` conserva la representación completa. Las respuestas dependen de la cuenta y su membresía. Evitar compartir la caché entre sesiones.

| Solicitud GET | Selección y resultado |
| --- | --- |
| `/api/search-groups?view=compact` | Grupos públicos activos y grupos con membresía activa propia, incluidos los cerrados. ADMIN ve todos. `SearchGroupCard` contiene datos de edición, nombre de mascota, `membersCount` y permisos del solicitante. Omite contactos, enlaces y lista de miembros. |
| `/my` y `/pet/{petId}` | La primera devuelve los grupos donde el usuario participa activamente. La segunda los filtra por mascota. El dueño y ADMIN pueden consultar todos los de esa mascota. |
| `/{searchGroupId}` y `/{searchGroupId}/image` | Cualquier cuenta autenticada puede ver un grupo público activo. Para uno privado o cerrado se exige gestión o membresía activa sin revocar. Si se deniega, se devuelve 404. Poder consultar el detalle no garantiza aparecer en el listado general. |
| `/{searchGroupId}/volunteers?view=compact` | Solo dueño de la mascota o ADMIN. Devuelve `VolunteerCard` con `userId`, `userName` y `canRemove`. Un grupo oculto devuelve 404. Si es visible y falta el permiso de listado, devuelve 403. |
| `/{searchGroupId}/member-candidates?q=…` | Solo ADMIN con el grupo activo. Busca por nombre o correo con 2 a 100 caracteres tras recortar espacios. |

### Incorporar, salir y volver

![Secuencia de reingreso, repetición de solicitudes y decisión del creador](figuras/09-reingreso.svg)

El servidor procesa los cambios de membresía de un mismo grupo de uno en uno. La combinación de usuario y grupo identifica una sola membresía. En un grupo activo, `POST /{searchGroupId}/join` se envía sin cuerpo. Una persona ajena a un grupo privado recibe 404. Un grupo cerrado rechaza el ingreso con 409 cuando el solicitante tiene acceso.

| Resultado de `join` | Acción del cliente |
| --- | --- |
| 201 | Ingreso o reactivación. `reactivated` distingue la segunda. |
| 200 | `alreadyMember=true`. Conservar la membresía activa existente. |
| 202 | `pendingApproval=true`. Mostrar `rejoinRequestId`. Al repetir mientras siga pendiente se reutiliza el ID y `requestAlreadyPending=true`. Los campos `volunteer.petId` y `volunteer.petName` son nulos. La solicitud no concede acceso al chat. |

- **Alta por un gestor.** `POST /{searchGroupId}/volunteers/{userId}` devuelve 201 también si la persona ya pertenece al grupo. Repetir el alta activa conserva la fila y evita otro aviso. Si el grupo está cerrado o la persona fue expulsada, devuelve 409.
- **Salida voluntaria.** `POST /{searchGroupId}/leave` desactiva la membresía con 204, incluso tras el cierre. Repetir la salida devuelve 409. Para volver, un voluntario puede unirse a un grupo público activo. En uno privado necesita que lo reincorpore un gestor.
- **Retiro.** `DELETE /{searchGroupId}/volunteers/{userId}` revoca la membresía y devuelve 204, también si ya estaba revocada. Si la persona salió voluntariamente, devuelve 409. El creador no puede salir ni ser retirado. Ambos intentos devuelven 409.
- **Reingreso.** `GET /my/rejoin-options` lista solo las membresías propias revocadas e inactivas en grupos activos. Entrega `groupId`, `groupName` y `pendingRequestId`. Si el último es nulo, usar `join`, incluso para un grupo privado.
- **Decisión.** Solo el creador consulta `GET /{searchGroupId}/rejoin-requests`. Para decidir, añadir `/{requestId}/approve` o `/{requestId}/reject` a esa ruta y enviar POST. Las solicitudes se ordenan por fecha de creación e ID ascendentes. Al omitir tanto `page` como `size` se reciben todas las pendientes. Repetir una decisión devuelve 409. Un grupo cerrado permite rechazar y bloquea la aprobación.

### Leer y publicar mensajes

![Secuencia de consulta de la última página y de publicación en el chat](figuras/12-chat.svg)

El chat requiere gestión o membresía activa sin revocar. La visibilidad pública por sí sola es insuficiente. [SearchGroupChatService](../../src/main/java/com/example/pettracker/service/SearchGroupChatService.java) calcula la página de `GET /{searchGroupId}/messages/latest?size=50` y lee sus mensajes en una misma transacción de lectura repetible. Con 101 mensajes devuelve la página 2 con un mensaje. Con cero devuelve `{"page":0,"messages":[]}`. Usar `/{searchGroupId}/messages?page=1&size=50` y luego la página 0 para retroceder. Combinar por ID conservando el orden ascendente de fecha e ID.

Enviar `{"body":"Revisé la entrada norte"}` a `POST /{searchGroupId}/messages`. El servidor comprueba los permisos y el estado tras bloquear el grupo. Devuelve 404 sin acceso, 409 si está cerrado y 400 para un texto vacío, con carácter nulo o de más de 2000 unidades UTF-16 tras el recorte. El cierre conserva el historial. Cada POST aceptado crea un mensaje distinto con 201, incluso si el texto coincide. Si se pierde la respuesta, comprobar primero el historial. Si solo falla la recarga tras un 201, conservar el mensaje recibido.

## 6. Paseo directo y ruta del collar

![Secuencia de inicio, consulta y finalización de un paseo directo](figuras/10-directo.svg)

El dueño o un cuidador temporal vigente puede consultar el estado, iniciar y, con las restricciones de autoría, finalizar. Un acceso únicamente permanente resulta insuficiente. Al iniciar, el servicio bloquea la mascota y consulta el paseo en curso. Dos intentos pueden devolver el mismo `walkId`. Si ya existe un paseo reservado, leer `directWalk` y `canFinish` antes de ofrecer la finalización directa.

El estado sin paseo contiene `walkId=null`, `startedAt=null`, `canFinish=false` y `directWalk=false`. Tras finalizar, usar el estado devuelto. Para consultar el recorrido concluido conservar el ID anterior y comprobar que la cuenta puede ver historial.

![Actividad de autorización para una ruta de paseo directo vivo o terminado](figuras/14-permisos.svg)

Una ruta en curso con `canViewRoute=false` puede contener los metadatos y `points=[]`. Una lista igualmente vacía con permiso concedido indica que no hay puntos elegibles. El servicio selecciona posiciones del collar, recorta la ventana según el permiso temporal y descarta horas locales ambiguas. Los tres GET del controlador de paseos directos indican `Cache-Control: no-store`.

## 7. Reservas y paseadores

El directorio devuelve perfiles aprobados y activos. Usar el `id` de la ficha de paseador como `walkerProfileId`. La cuenta se identifica con `userId`. La postulación pública exige un correo válido y crea un perfil pendiente de aprobación. El alta administrativa admite elegir la aprobación y el estado activo. [WalkerMarketplaceService](../../src/main/java/com/example/pettracker/service/WalkerMarketplaceService.java) implementa el ciclo de la reserva.

![Máquina de estados de una solicitud de paseo](figuras/16-estados-reserva.svg)

1. Crear una solicitud con `walkerProfileId`. Si lleva `petId`, debe ser una mascota del solicitante. `requestedStart` representa hora local. Con mascota y sin duración se asignan 60 minutos.
2. Cotizar o rechazar mediante `PUT /api/walk-requests/{id}/quote`. El paseador puede ajustar la propuesta mientras siga pendiente o en negociación.
3. El dueño confirma mediante `PUT /api/walk-requests/{id}/decision` y `{"status":"ACCEPTED"}`. Un ADMIN ajeno a la reserva carece del permiso de confirmación. La cancelación en curso cambia ambos estados.
4. El inicio devuelve el ID del paseo. Usar este identificador para las acciones bajo `/api/dog-walks/{id}`. Conservar el ID de solicitud para los mensajes y para `/api/walk-requests/{id}/pet`.

El paseador asignado o ADMIN puede enviar `POST /pause` y `POST /resume` sin cuerpo. Las respuestas muestran `PAUSED` e `IN_PROGRESS`, respectivamente. Repetir la misma acción conserva el estado. Durante una pausa, `POST /positions` devuelve 409 y se permite finalizar con `POST /complete`. La reserva sigue en curso y la pausa no amplía el permiso para leer la ficha.

Para registrar una parada, enviar `POST /stops` con una nota y, opcionalmente, latitud y longitud juntas. El siguiente ejemplo registra una parada sin ubicación.

```json
{"note":"Agua","clientRequestId":"stop-1"}
```

Si se pierde la respuesta, repetir el mismo cuerpo con la misma clave. El servidor devuelve 201 con el ID original. Cambiar los datos de la misma clave en ese paseo devuelve 409. Sin clave, cada solicitud aceptada crea una parada. `GET /api/dog-walks/{id}` incluye `stops` por ID ascendente. Las paradas no añaden puntos al recorrido.

![Secuencia de reserva, comprobación de acceso del paseador y cierre](figuras/11-reserva.svg)

### Duración real del permiso

La lectura de la ficha requiere rol WALKER, asignación al perfil, mascota del dueño de la solicitud, confirmación de este y los dos estados `IN_PROGRESS`. Además se comprueba la correspondencia de la solicitud con el paseo. Si se omite el inicio programado, el código usa el efectivo. Tomar todos los instantes en la misma zona al comparar.

- El acceso comienza en el último de los tres momentos de inicio programado, inicio real y confirmación.
- El límite exclusivo se calcula sumando la duración al más temprano entre el inicio real y el programado.
- Con programación a las 08:00, confirmación previa, inicio real a las 08:15 y duración de 60 minutos, la ficha se ve desde las 08:15 hasta antes de las 09:00. Si los intervalos no se superponen, nunca se habilita.
- El servidor devuelve `expiresAt` y la última posición elegible del collar o `null`. Borrar esos datos al vencer, al completar, al cancelar o al recibir 403. La respuesta indica `no-store`.

El campo `activeDogWalkId` señala una asociación persistida. Para decidir si mostrar controles hay que leer los estados de la reserva y del paseo. El envío de puntos del teléfono y la lectura temporal del collar utilizan fuentes y autorizaciones diferentes.

## 8. Paginación, errores y reintentos

Las listas empiezan en `page=0`. Una página negativa se normaliza a cero. El tamaño se limita por familia. Mantener el tamaño efectivo y la misma sesión al recorrer páginas. Los listados que devuelven arreglos omiten un total global. Si la última página llega llena, otra solicitud permite comprobar si quedan registros.

| Familia | Tamaño predeterminado | Máximo efectivo | Si se pide cero o menos |
| --- | --- | --- | --- |
| Mascotas y resumen semanal colectivo | 50 | 100 | 1 |
| Grupos, opciones de retorno, solicitudes paginadas y voluntarios | 50 | 100 | 1 |
| Candidatos a voluntario | 20 | 20 | 1 |
| Mensajes del grupo y última página | 50 | 200 | 50 |
| Perfiles, reservas, chat de reserva y paseos contratados | 50 | 200 | 1 |
| Posiciones del paseador | 500 | 2000 | 1 |

En grupos y chat, un desplazamiento `page × size` efectivo superior a 2 147 483 647 devuelve 400. Para las distancias colectivas y el directorio, usar como guía la página de **mascotas**. Una respuesta `{}` del resumen no indica necesariamente el final. Los permisos de historial se aplican a los identificadores de esa página. La vista del mapa y varios inventarios administrativos carecen de paginación. Medir tamaño de respuesta, tiempo y memoria antes de incrementar la frecuencia de actualización.

### Respuestas y tratamiento del error

[ApiExceptionHandler](../../src/main/java/com/example/pettracker/controller/ApiExceptionHandler.java) usa el objeto `{"error":"mensaje"}`. Un error de Spring puede sumar `status`, `timestamp` y `path`. Algunos controladores devuelven el estado sin cuerpo. Comprobar código, tipo y longitud antes de decodificar. Las cadenas de error están en más de un idioma y pueden contener detalles internos. Evitar que la lógica del cliente dependa del texto exacto.

| Estado | Interpretación y respuesta del cliente |
| --- | --- |
| 200, 201 | Leer la representación si existe. Un perfil de paseador ausente en `/api/walkers/me` produjo 200 sin cuerpo. Un alta puede informar que el envío de correo falló. |
| 202, 204 | En reingreso, 202 conserva una solicitud pendiente. Los borrados correctos devuelven 204 sin cuerpo. |
| 400 | Revisar parámetros, cuerpo y validez del enlace de verificación. También cubre excepciones de ejecución tratadas de forma general. |
| 401 | Credenciales incorrectas en el inicio de sesión. |
| 403 | En el ingreso indica correo pendiente de verificación. En rutas protegidas puede faltar el JWT, el rol o un permiso vigente. Distinguir una sesión vencida de un recurso, una cuota o una ventana no permitidos. |
| 404 | Recurso ausente, imagen inexistente o grupo oculto. Un token de invitación consumido deja de localizarse. |
| 409 | Conflicto de estado o integridad. Comprobar si ya existe la cuenta, si se cerró el grupo o si se resolvió el reingreso. |
| 410 | Invitación conocida, inactiva o vencida. Solicitar una nueva al dueño si procede. |
| 413, 415 | Comprobar límites de carga, tipo del cuerpo, tipo de la parte JSON y separador del formulario. |
| 500 | Los listados de [mascotas](../../src/main/java/com/example/pettracker/controller/PetListController.java) y de zonas del panel traducen fallos de acceso a datos en `Unable to load pet data`. Conservar el error como tal y evitar mostrar una lista vacía por defecto. |

El contrato enumera respuestas relevantes de la aplicación. Proxies y transporte pueden añadir fallos de conexión, tiempo de espera y otros códigos. La ausencia de una variante en la muestra local no implica que sea imposible.

### Si se perdió la respuesta

| Operación | Recuperación recomendada |
| --- | --- |
| Verificar correo o aceptar invitación | Ambos GET tienen efectos. Después de un corte, comprobar el estado resultante. Evitar la precarga del enlace y los reintentos automáticos. |
| Iniciar paseo | Consultar el actual o la solicitud. Un reintento del inicio en curso puede recuperar el mismo paseo. Preservar el ID original al finalizar. |
| Compartir, unir o resolver reingreso | Leer el vínculo y comprobar si ya existe una solicitud pendiente o una decisión. Un reintento secuencial y dos altas simultáneas son casos distintos. |
| Crear grupo, enviar posición o publicar mensaje | El contrato carece de una clave general de idempotencia. Consultar primero el resultado y advertir si persiste la incertidumbre. |
| Marcar pérdida o hallazgo | Verificar el estado antes de repetir. Una nueva llamada puede producir notificaciones adicionales. |

## 9. Evidencia y mantenimiento

### Integración de geocercas, paseos y alertas

Las 284 pruebas Java pasaron con PostGIS tanto al crear el esquema con Hibernate como al migrar la base de la revisión anterior mediante `schema.sql`.

**Ampliación de paseos reservados.** Las tres operaciones nuevas tienen su propia muestra en `x-prueba-local`. Las cinco pruebas de [WalkConfirmationIntegrationTest](../../src/test/java/com/example/pettracker/controller/WalkConfirmationIntegrationTest.java) con MockMvc y PostGIS comprobaron seis respuestas de pausa, seis de reanudación y doce de parada, incluidos dos envíos simultáneos con la misma clave. Estas 24 respuestas se distinguen por `x-fuente-prueba-local` y `x-revision-prueba-local` (`a45d0b9`) y quedan fuera de los 142 intercambios históricos.

### Verificación de la revisión 47da9b7

El inventario de anotaciones Java identifica 100 métodos para 89 operaciones en 72 rutas. El contrato contiene 70 esquemas, incluido `DashboardGeofence`. Las variantes de cuerpo, vista y contexto comparten operación. Los ejemplos del contrato describen los formatos de esta edición. Su validación estática comprueba la forma de los datos.

El 26 de diciembre de 2026 pasaron 275 pruebas Java, 30 de JavaScript y 10 del verificador de contratos. Se ejecutó el JAR en localhost con PostgreSQL y PostGIS aislados, sin entregar correo externo. Se comprobaron 37 respuestas HTTP frente a OpenAPI, incluidas 14 de geocercas. Las demás cubrieron autenticación, mascotas, grupos y chat.

- **Panel.** Las siete consultas devolvieron seis respuestas 200 y un 403 sin sesión. Se verificaron listas vacías, orden, exclusión de zonas desactivadas y ausencia de duplicados después de registrar una posición.
- **Gestión.** Se crearon un círculo y un polígono. Se desactivó el círculo y se comprobó que seguía visible en la consulta individual. Tras reactivarlo, se eliminó el polígono y luego el resto de las zonas. El anillo devuelto coincidió con los vértices enviados tras invertir los ejes y cerrar el recorrido.
- **Carga de la respuesta.** Con ambas zonas activas, el panel devolvió 204 bytes de JSON y la consulta individual 342 bytes para la misma mascota. La diferencia depende de los nombres, identificadores y geometrías de la muestra.

El campo `x-revision-prueba-local` identifica la revisión de cada recuento publicado en `x-prueba-local`. La operación del panel registra sus siete respuestas. Las operaciones anteriores conservan la muestra de `ae182f1` indicada en `info`.

### Verificaciones anteriores

**Revisión `18b742e` del 26 de diciembre de 2026.** Pasaron 270 pruebas Java, 30 de JavaScript y 7 del verificador. En localhost se contrastaron 23 respuestas HTTP de `18b742e` con OpenAPI sobre el JAR y una base PostGIS aislada. Se usó una cuenta sintética con verificación activada en la base de ensayo y sin entrega de correo externo.

| Recorrido | Comprobaciones en `18b742e` |
| --- | --- |
| Autenticación | Registro, correo duplicado, credenciales incorrectas, verificación pendiente, reenvío y acceso. |
| Mascotas | Creación, alta de ubicación, tres vistas compactas de mascotas y dos de posiciones. |
| Grupos | Creación con 201, edición y cierre con 204. Las tres respuestas mínimas carecían de cuerpo. Se validaron las cabeceras, las vistas compactas de grupos y miembros y la consulta de reingreso con y sin paginación. |
| Chat | Publicación, lectura de la última página y rechazo de un mensaje después del cierre con 409. |

**Muestra histórica de `ae182f1`.** Los 142 intercambios y las pruebas de la tabla corresponden al 25 de diciembre de 2026. No acreditan las nuevas variantes de respuesta ni los cambios de autenticación. La revisión se ejecutó con Java 21, la aplicación en localhost, PostgreSQL 16.16 y PostGIS 3.7.0 desechables. La primera preparación usó Hibernate `update` y los ensayos posteriores `validate`. Se desactivaron la demostración de paseadores y la geocodificación externa. Se probaron el fallo de envío y un receptor SMTP local sin reenvío. Se prepararon cuentas sintéticas, incluido el rol administrativo en la base de prueba. Se consumieron enlaces locales de verificación e invitación.

| Comprobación | Evidencia obtenida |
| --- | --- |
| Inventario Java y contrato de `ae182f1` | 14 controladores, 94 métodos, 71 rutas y 88 operaciones. Se comprobaron parámetros, formatos, ejemplos y trazabilidad hacia 101 identificadores del [catálogo](../catalogo-requisitos.md). |
| Recorridos HTTP | 142 respuestas registradas. Cada operación produjo al menos un 2xx. Se probaron las dos vistas, JSON y multipart en mascotas y grupos, y la incorporación con 200, 201 y 202. |
| Cuerpos | 127 respuestas JSON contrastadas con sus esquemas, con el token de sesión sustituido por un marcador. Se comprobaron además dos PNG, un CSV y un PDF por tipo y presencia de contenido, y 11 respuestas sin cuerpo. |
| Estados de la muestra | 93 de 200, 24 de 201, 2 de 202, 10 de 204, 3 de 400, 3 de 403, 5 de 404 y 2 de 409. El campo `x-prueba-local` registra los recuentos de cada operación. |
| Regresión | 240 pruebas Java y 12 de JavaScript aprobadas. Entre ellas se incluyen listados con permisos superpuestos, inicios simultáneos, límites de carga y acceso temporal del paseador. |

### Repetir y ampliar la revisión

1. Ejecutar [verificar-contratos.py](verificar-contratos.py) y las [pruebas de regresión](test_contratos.py) con las dependencias indicadas en el [índice](README.md). El control estático interpreta las anotaciones actuales y valida OpenAPI y los ejemplos. Al modificar la forma de declarar controladores o entidades, revisar también el extractor.
2. En una base de ensayo compatible, ejecutar `./gradlew test --rerun-tasks` con Java 21 y `node --test src/test/js/*.test.cjs`. Dirigir base, correo y demás integraciones al entorno aislado. Las [pruebas de los controladores](../../src/test/java/com/example/pettracker/controller/) aportan datos y condiciones de referencia.
3. Importar el contrato, preparar cuentas de dueño, miembro, paseador y ADMIN, y usar los ID devueltos. Recorrer la aceptación de invitaciones, pérdida y recuperación de acceso, avisos, grupos y reservas. Comprobar los estados después de cada escritura, los reintentos concurrentes, las respuestas con y sin `Prefer`, y cada combinación documentada de vista y contexto.
4. Registrar revisión y recuentos nuevos antes de reemplazar `x-prueba-local`. Conservar `operationId` si la operación sigue siendo compatible. Revisar los cambios de campos, permisos, orden y códigos con los consumidores y regenerar el PDF desde la misma fuente.

Quedan pendientes la exposición de coordenadas por la ruta de barrio para cuentas sin permiso de ubicación, los datos de contacto en el directorio público y la política de planes en registro. La muestra de `ae182f1` cubre los éxitos de las 88 operaciones de esa revisión y una selección de fallos. La entrega externa, el tráfico real, la coordinación entre réplicas y la compatibilidad de todos los clientes requieren pruebas específicas.
