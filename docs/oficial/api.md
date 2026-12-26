# Guía de integración de FiruApp

**FIR-API · 1.0-rc.1 · 25 de diciembre de 2026 · Para revisión**

La revisión `ae182f1` contiene **88 operaciones HTTP en 71 rutas**. Los 14 [controladores](../../src/main/java/com/example/pettracker/controller/) implementan 94 métodos. Cuatro operaciones seleccionan el método por el tipo de cuerpo y otras dos por el parámetro `view`. Se excluyen los recursos estáticos, las peticiones técnicas `OPTIONS` y la negociación de SockJS. El servidor TCP de los collares tiene un protocolo independiente.

El [contrato OpenAPI](openapi.json) de `docs/oficial/openapi.json` sigue [OpenAPI 3.0.3](https://spec.openapis.org/oas/v3.0.3.html). Incluye seguridad, parámetros, mensajes, formatos y resultados por operación. Puede importarse directamente en herramientas compatibles. El PDF incorpora la referencia de operaciones y los 64 esquemas generados desde ese archivo. [FIR-DB](base-datos.md) describe las garantías y límites de persistencia.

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

El [controlador de cuentas](../../src/main/java/com/example/pettracker/controller/AuthController.java) crea un `USER` con el plan solicitado o `BASIC` si se omite. La ruta pública acepta el campo `plan`. El código revisado no acredita un pago ni una validación de compra en el registro. Conviene resolver esa decisión antes de usar el plan como evidencia de suscripción pagada.

El enlace de verificación dura 24 horas. [EmailVerificationService](../../src/main/java/com/example/pettracker/service/EmailVerificationService.java) reemplaza el token anterior al reenviar. Un `201` con `emailSent=false` indica que ya hay cuenta. La acción que corresponde es reenviar. Un nuevo registro con el mismo correo puede devolver `400`. Un GET de verificación válido consume el enlace.

## 2. Sesión, permisos y planes

Enviar `Authorization: Bearer <token>`. [JwtAuthFilter](../../src/main/java/com/example/pettracker/security/JwtAuthFilter.java) valida el JWT y carga las autoridades del usuario. [SecurityConfig](../../src/main/java/com/example/pettracker/security/SecurityConfig.java) establece sesiones HTTP sin estado. La caducidad configurable es `JWT_EXPIRATION_MS`, con 86 400 000 ms de forma predeterminada. No se expone una operación para renovar tokens. Al cerrar sesión, borrar la credencial y los datos de la cuenta en el cliente.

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
| `/api/pets` | Une accesos, agrupa por mascota y combina permisos vigentes. Primero permanentes, luego temporales y dentro de cada grupo ID ascendente. ADMIN usa ID ascendente. | Lista `PetDto` o `PetCard` con `view=compact`. Puede haber mascotas sin posición. |
| `/api/pets/locations` | Propias y compartidas permanentemente con posición. Última por `timestamp DESC, id DESC`. Orden final por ID de mascota. | Lista `LocationDTO` o `MapPoint` con `view=compact`. Carece de paginación. |
| `/api/pets/walk-distance/week` | Aplica la misma página de mascotas y luego conserva las que tienen historial. | Mapa por ID textual con siete elementos por clave. Solo semana actual. |
| `/api/pets/{id}/walk-distance/week` | Permiso de historial. `weekStart` opcional, por ejemplo `2026-12-21`. | Siete días desde la fecha indicada, aunque el primer día solicitado no sea lunes. |

Omitir `view` para obtener el formato completo. `view=full` produjo 400. Las dos vistas pueden devolver `[]` y comparten campos. Por eso el contrato usa `anyOf` y el cliente selecciona el tipo a partir de la solicitud. En el siguiente ejemplo una mascota sin barrio puede tener o carecer de punto.

```json
[{"id":44,"name":"Luna","type":"DOG","race":null,
  "status":"ACTIVE","statusLabel":"Live","neighborhood":null}]
```

[PetListService](../../src/main/java/com/example/pettracker/service/PetListService.java) puede resolver un barrio para las tarjetas. El presupuesto de un segundo determina cuándo consultar solo la caché. No limita la duración total de la respuesta. El mapa compacto evita esa resolución. El [repositorio de listados](../../src/main/java/com/example/pettracker/repository/PetListRepository.java) calcula los permisos en cada petición. Al cruzar lecturas, usar la página vigente como referencia, descartar respuestas tardías y eliminar datos cuyo acceso haya cambiado. Una clave de distancia ausente significa que el agregado no llegó para esa mascota. Un cero es un valor calculado.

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

Para editar, enviar PUT al recurso correspondiente. [PetMapper](../../src/main/java/com/example/pettracker/mapper/PetMapper.java) asigna campos aunque falten en la entrada. Partir de la ficha más reciente y conservar expresamente los editables. Las imágenes se descargan con autorización, `Content-Disposition: inline` y `Cache-Control: no-cache`. Revalidarlas y limpiar los objetos locales cuando cambie la cuenta.

## 4. Zonas, alertas y avisos en tiempo real

Las zonas se definen por mascota. Un círculo recibe `centerLat`, `centerLng` y `radiusMeters` positivo. Un polígono recibe al menos tres pares en orden **latitud, longitud**. [GeofencingService](../../src/main/java/com/example/pettracker/service/GeofencingService.java) los transforma a X e Y y añade el primer vértice al final. La respuesta entrega **longitud, latitud** con el anillo cerrado. Para editar a partir de lo leído, retirar el cierre y permutar los ejes antes de construir una nueva entrada.

```json
{"coordinates":[[4.650,-74.090],[4.651,-74.080],[4.647,-74.081]]}
```

![Secuencia de evaluación, aviso al dueño y recuperación desde la bandeja](figuras/23-entrega.svg)

Cuando el punto se encuentra dentro de al menos una zona habilitada se evita la alerta de salida. El círculo incluye el borde por la comparación `<=`. El polígono usa `contains` y un punto en la frontera queda fuera de ese polígono. Cada evaluación exterior puede originar un nuevo `BOUNDARY`. Conviene identificar alertas por su ID y evitar inferir una transición única por salida.

[WebSocketConfig](../../src/main/java/com/example/pettracker/config/WebSocketConfig.java) expone SockJS en `/ws` y un broker STOMP en memoria bajo `/topic`. [NotificationService](../../src/main/java/com/example/pettracker/service/NotificationService.java) publica texto en `/topic/alerts/{ownerId}`. El cliente puede escuchar, actualizar la bandeja con `GET /api/alerts` al reconectar y retirar la suscripción al cerrar sesión. `DELETE /api/alerts/{id}` cambia el estado persistido a `CLOSED`.

**Revisión pendiente de privacidad.** El acceso HTTP a `/ws/**` es público y el punto SockJS declara un patrón de origen amplio. El código revisado no demuestra una autorización por destinatario de `SUBSCRIBE`. Verificar identidad, origen y pertenencia al canal antes de tratarlo como privado. Probar también la entrega entre réplicas. El broker local carece de un historial duradero y los intentos de correo o teléfono pueden fallar independientemente de la alerta guardada.

## 5. Grupos de búsqueda y chat

En este documento, **gestor** designa al creador del grupo, al dueño de la mascota o a un ADMIN. Esta abreviatura explica [VolunteerService](../../src/main/java/com/example/pettracker/service/VolunteerService.java). El servidor comprueba otras condiciones cuando se trata de cerrar, decidir reingresos, buscar personas o ver miembros.

| Acción | Cuenta autorizada y regla de acceso |
| --- | --- |
| Descubrir y consultar | Un grupo PUBLIC abierto se puede consultar con sesión. Para uno privado o cerrado se comprueba la gestión o la membresía activa sin revocación. |
| Modificar información y miembros | El gestor puede editar los datos generales, incorporar miembros y retirar a quienes no sean el creador. El cambio de estado corresponde al creador. |
| Revisar candidatos y voluntarios | El buscador por texto se reserva a ADMIN. El listado de miembros comprueba dueño de mascota o ADMIN. |
| Volver después de una salida | La salida voluntaria desactiva la fila. En un grupo privado puede requerirse una incorporación por el gestor. Una expulsión conduce al proceso de reingreso, incluso en un grupo privado. |
| Autorizar reingreso | Solo el creador lista y decide las solicitudes. Si el grupo está cerrado se impide aprobar. |
| Consultar y publicar mensajes | Gestionar el grupo o pertenecer activamente a él habilita la lectura. Un grupo cerrado conserva el historial y rechaza nuevos mensajes. |

### Cómo interpretar una incorporación

![Secuencia de reingreso, repetición de solicitudes y decisión del creador](figuras/09-reingreso.svg)

`POST /api/search-groups/{searchGroupId}/join` puede devolver tres éxitos distintos. Con `200`, `alreadyMember` identifica la membresía ya activa. Con `201` hubo ingreso o reactivación. Con `202` presentar el ID de la solicitud y esperar una decisión. `requestAlreadyPending` permite conservar el mismo seguimiento. El 202 deja el chat sin habilitar para el expulsado que carece de privilegios de gestión.

### Leer una conversación larga

![Secuencia de consulta de la última página y de publicación en el chat](figuras/12-chat.svg)

[SearchGroupChatService](../../src/main/java/com/example/pettracker/service/SearchGroupChatService.java) calcula la última página a partir del total y el tamaño efectivo dentro de una transacción de lectura repetible. Con 101 mensajes y tamaño 50 devuelve página 2 con un mensaje. Consultar después 1 y 0 para retroceder. Al combinar lecturas, deduplicar por ID y mantener el orden de creación e ID. El envío con texto vacío, o que sobrepase 2000 unidades UTF-16 después del recorte, devuelve 400. El chat de reservas tiene su propio contrato.

## 6. Paseo directo y ruta del collar

![Secuencia de inicio, consulta y finalización de un paseo directo](figuras/10-directo.svg)

El dueño o un cuidador temporal vigente puede consultar el estado, iniciar y, con las restricciones de autoría, finalizar. Un acceso únicamente permanente resulta insuficiente. Al iniciar, el servicio bloquea la mascota y consulta el paseo en curso. Dos intentos pueden devolver el mismo `walkId`. Si ya existe un paseo reservado, leer `directWalk` y `canFinish` antes de ofrecer la finalización directa.

El estado sin paseo contiene `walkId=null`, `startedAt=null`, `canFinish=false` y `directWalk=false`. Tras finalizar, usar el estado devuelto. Para consultar el recorrido concluido conservar el ID anterior y comprobar que la cuenta puede ver historial.

![Actividad de autorización para una ruta de paseo directo vivo o terminado](figuras/14-permisos.svg)

Una ruta en curso con `canViewRoute=false` puede contener los metadatos y `points=[]`. Una lista igualmente vacía con permiso concedido indica que no hay puntos elegibles. El servicio selecciona posiciones del collar, recorta la ventana según el permiso temporal y descarta horas locales ambiguas. Los tres GET del controlador de paseos directos indican `Cache-Control: no-store`.

## 7. Reservas y paseadores

El directorio devuelve perfiles aprobados y activos. Usar el `id` de la ficha de paseador como `walkerProfileId`. La cuenta se identifica con `userId`. La postulación pública crea un perfil pendiente de aprobación. El alta administrativa admite elegir la aprobación y el estado activo. [WalkerMarketplaceService](../../src/main/java/com/example/pettracker/service/WalkerMarketplaceService.java) implementa el ciclo de la reserva.

![Máquina de estados de una solicitud de paseo](figuras/16-estados-reserva.svg)

1. Crear una solicitud con `walkerProfileId`. Si lleva `petId`, debe ser una mascota del solicitante. `requestedStart` representa hora local. Con mascota y sin duración se asignan 60 minutos.
2. Cotizar o rechazar mediante `PUT /api/walk-requests/{id}/quote`. El paseador puede ajustar la propuesta mientras siga pendiente o en negociación.
3. El dueño confirma mediante `PUT /api/walk-requests/{id}/decision` y `{"status":"ACCEPTED"}`. Un ADMIN ajeno a la reserva carece del permiso de confirmación. La cancelación en curso cambia ambos estados.
4. El inicio devuelve el ID del paseo. Usar este identificador para `/api/dog-walks/{id}/positions` y `/complete`. Conservar el ID de solicitud para los mensajes y para `/api/walk-requests/{id}/pet`.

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
| Grupos, opciones de retorno y voluntarios | 50 | 100 | 1 |
| Candidatos a voluntario | 20 | 20 | 1 |
| Mensajes del grupo y última página | 50 | 200 | 50 |
| Perfiles, reservas, chat de reserva y paseos contratados | 50 | 200 | 1 |
| Posiciones del paseador | 500 | 2000 | 1 |

Para las distancias colectivas, usar como guía la página de **mascotas**. Una respuesta `{}` del resumen no indica necesariamente el final. Los permisos de historial se aplican a los identificadores de esa página. La vista del mapa y varios inventarios administrativos carecen de paginación. Medir tamaño de respuesta, tiempo y memoria antes de incrementar la frecuencia de actualización.

### Respuestas y tratamiento del error

[ApiExceptionHandler](../../src/main/java/com/example/pettracker/controller/ApiExceptionHandler.java) usa el objeto `{"error":"mensaje"}`. Un error de Spring puede sumar `status`, `timestamp` y `path`. Algunos controladores devuelven el estado sin cuerpo. Comprobar código, tipo y longitud antes de decodificar. Las cadenas de error están en más de un idioma y pueden contener detalles internos. Evitar que la lógica del cliente dependa del texto exacto.

| Estado | Interpretación y respuesta del cliente |
| --- | --- |
| 200, 201 | Leer la representación si existe. Un perfil de paseador ausente en `/api/walkers/me` produjo 200 sin cuerpo. Un alta puede informar que el envío de correo falló. |
| 202, 204 | En reingreso, 202 conserva una solicitud pendiente. Los borrados correctos devuelven 204 sin cuerpo. |
| 400 | Revisar parámetros, permisos de negocio y cuerpo. También aparece por credenciales incorrectas, correo pendiente y excepciones de ejecución tratadas de forma general. |
| 403 | Se observó sin JWT, con rol insuficiente y después de terminar un paseo. Distinguir una sesión vencida de un recurso, una cuota o una ventana no permitidos. |
| 404 | Recurso ausente, imagen inexistente o grupo oculto. Un token de invitación consumido deja de localizarse. |
| 409 | Conflicto de estado o integridad. Recargar antes de actuar. Ejemplos probados incluyen publicar tras cerrar el grupo y borrar una mascota con paseos asociados. |
| 410 | Invitación conocida, inactiva o vencida. Solicitar una nueva al dueño si procede. |
| 413, 415 | Comprobar límites de carga, tipo del cuerpo, tipo de la parte JSON y separador del formulario. |
| 500 | [PetListController](../../src/main/java/com/example/pettracker/controller/PetListController.java) traduce fallos de acceso a datos en `Unable to load pet data`. Conservar el error como tal y evitar mostrar una lista vacía por defecto. |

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

La muestra de la revisión del 25 de diciembre de 2026 se ejecutó con Java 21, la aplicación en localhost, PostgreSQL 16.16 y PostGIS 3.7.0 desechables. La primera preparación usó Hibernate `update` y los ensayos posteriores `validate`. Se desactivaron la demostración de paseadores y la geocodificación externa. Se probaron el fallo de envío y un receptor SMTP local sin reenvío. Se prepararon cuentas sintéticas, incluido el rol administrativo en la base de prueba. Se consumieron enlaces locales de verificación e invitación.

| Comprobación | Evidencia obtenida |
| --- | --- |
| Inventario Java y [contrato](openapi.json) | 14 controladores, 94 métodos, 71 rutas y 88 operaciones. Se comprobaron parámetros, formatos, ejemplos y trazabilidad hacia 101 identificadores del [catálogo](../catalogo-requisitos.md). |
| Recorridos HTTP | 142 respuestas registradas. Cada operación produjo al menos un 2xx. Se probaron las dos vistas, JSON y multipart en mascotas y grupos, y la incorporación con 200, 201 y 202. |
| Cuerpos | 127 respuestas JSON contrastadas con sus esquemas, con el token de sesión sustituido por un marcador. Se comprobaron además dos PNG, un CSV y un PDF por tipo y presencia de contenido, y 11 respuestas sin cuerpo. |
| Estados de la muestra | 93 de 200, 24 de 201, 2 de 202, 10 de 204, 3 de 400, 3 de 403, 5 de 404 y 2 de 409. El campo `x-prueba-local` registra los recuentos de cada operación. |
| Regresión | 240 pruebas Java y 12 de JavaScript aprobadas. Entre ellas se incluyen listados con permisos superpuestos, inicios simultáneos, límites de carga y acceso temporal del paseador. |

### Repetir y ampliar la revisión

1. Ejecutar [verificar-contratos.py](verificar-contratos.py) con las dependencias indicadas en el [índice](README.md). El control estático interpreta las anotaciones actuales y valida OpenAPI y los ejemplos. Al modificar la forma de declarar controladores o entidades, revisar también el extractor.
2. En una base de ensayo compatible, ejecutar `./gradlew test --rerun-tasks` con Java 21 y `node --test src/test/js/*.test.cjs`. Dirigir base, correo y demás integraciones al entorno aislado. Las [pruebas de los controladores](../../src/test/java/com/example/pettracker/controller/) aportan datos y condiciones de referencia.
3. Importar el contrato, preparar cuentas de dueño, miembro, paseador y ADMIN, y usar los ID devueltos. Recorrer la aceptación de invitaciones, pérdida y recuperación de acceso, avisos, grupos y reservas. Comprobar los estados después de cada escritura y comparar por separado las vistas compactas y completas.
4. Registrar revisión y recuentos nuevos antes de reemplazar `x-prueba-local`. Conservar `operationId` si la operación sigue siendo compatible. Revisar los cambios de campos, permisos, orden y códigos con los consumidores y regenerar el PDF desde la misma fuente.

Quedan pendientes la autorización de suscripciones por destinatario, la exposición de coordenadas por la ruta de barrio para cuentas sin permiso de ubicación, los datos de contacto en el directorio público y la política de planes en registro. La muestra local cubre los éxitos de cada operación y una selección de fallos. La entrega externa, el tráfico real, la coordinación entre réplicas y la compatibilidad de todos los clientes requieren pruebas específicas.
