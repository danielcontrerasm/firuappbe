# Plan de revisión del código por funcionalidad

La revisión de **grupos de búsqueda** cubrió creación y gestión, ingreso y reingreso, chat, notificaciones y sus flujos en el panel web. La política D01 distingue la salida voluntaria de la expulsión y reserva al creador la decisión sobre solicitudes de personas revocadas.

En la revisión de grupos del 28 de noviembre de 2026 pasaron **191 pruebas de Gradle** con PostgreSQL/PostGIS desechable y **7 de JavaScript** con Node. Se comprobó el flujo HTTP autenticado de ingreso, expulsión, reingreso privado, aprobación y acceso al chat, además de dos ejecuciones de la migración de membresías del creador en PostgreSQL.

El plan incorpora los cambios de `5687f43` en paseos directos y reservados, permisos de ubicación, geocercas y correo. Las comprobaciones específicas figuran en [Casos de regresión de paseos, geocercas y correo](#casos-de-regresión-de-paseos-geocercas-y-correo). Consulta también el [catálogo de requisitos](catalogo-requisitos.md) y la [matriz de API](matriz-trazabilidad-api.md).

## Forma de trabajar

La unidad de revisión será **una acción completa del usuario o del sistema**: por ejemplo, unirse a un grupo, revocar acceso o completar un paseo. Una acción puede corresponder a varios RF. En cada bloque se aborda una acción a la vez, siguiendo sus llamadas y efectos.

| Paso | Trabajo sobre el código | Resultado |
| --- | --- | --- |
| 1. Precisar comportamiento | Identificar actor, entradas, permisos, resultado esperado y decisiones pendientes. | Ejemplos concretos de éxito, rechazo y casos límite; separar regla acordada de comportamiento actual. |
| 2. Recorrer el flujo | Leer entrada HTTP/TCP/tarea, DTO, servicio, repositorios, entidades, restricciones de BD y efectos externos. Incluir la UI cuando invoque esa acción. | Explicación de qué hace cada bloque y dónde se aplica cada regla. |
| 3. Contrastar ramas | Revisar datos ausentes, IDs ajenos, estados previos, repetición, concurrencia cuando corresponda y fallos externos. | Hallazgos con archivo/método, condición que los activa, impacto y requisito afectado. |
| 4. Comprobar lo dudoso | Ejecutar pruebas relevantes y reproducir defectos. Usar depurador cuando valores, ramas o orden real no puedan resolverse por lectura. | Evidencia observable; los dobles de prueba no demuestran restricciones o carreras de PostgreSQL. |
| 5. Preparar corrección | Proponer un cambio pequeño que resuelva el defecto. Si depende de una regla de negocio pendiente, documentar opciones y recomendación. | Cambio y prueba de regresión concretos; una decisión pendiente no se presenta como aprobada. |
| 6. Verificar y registrar | Al implementar, ejecutar pruebas pertinentes y comprobar impactos sobre consumidores inmediatos. | Resultado de pruebas, riesgos restantes, referencias y actualización de la fila del catálogo. |

Seguridad, validación, transacciones, consultas, errores y privacidad se revisan en cada acción. Las mediciones globales de capacidad, recuperación y despliegue tienen además un bloque propio. No se presupone que todas las propuestas RNF ya tengan un objetivo aprobado.

## Orden de revisión

Los bloques 1–13 asignan una revisión principal a **134 RF de FiruApp** y reservan un bloque separado para **15 RF históricos de Transit**. Las dependencias se inspeccionan cuando haga falta, aunque su revisión completa esté en un bloque posterior. La columna «Orden dentro del bloque» define la secuencia de acciones.

| Bloque | Funcionalidades | Orden dentro del bloque | RF con revisión principal | Motivo |
| --- | --- | --- | --- | --- |
| 1 | Membresía en grupos | Join/reingreso → incorporación por gestor → salida → expulsión → concurrencia y notificación de altas. | RF-GRU-001 a RF-GRU-005; RF-GRU-017; RF-NOT-006 | Correcciones y pruebas HTTP aplicadas. Quedan escenarios concurrentes y entrega externa. |
| 2 | Autenticación, planes y administración de usuarios | Registro/plan inicial → login/JWT → identidad/logout → cambio de plan → cada límite y beneficio → listado administrativo. | RF-AUT-001 a RF-AUT-005; RF-PLA-001 a RF-PLA-007; RF-ADM-001 | Identidad y privilegios afectan a todos los módulos; B08 y decisión D02. |
| 3 | Alertas por WebSocket | Conexión → autenticación → autorización de cada suscripción → publicación al destinatario correcto. | RF-NOT-003 | B09: posible exposición de alertas a otra cuenta o a un visitante. |
| 4 | Compartir mascotas y cuidadores | Compartir/listar/revocar → enlace público de invitación → aceptar → vigencia → recurrencia → permisos por dato y consultas agregadas. | RF-ACC-001 a RF-ACC-004, RF-TMP-001 a RF-TMP-009 | B03, B04, B13 y B14. Revisar el acceso a la ubicación y al historial durante y después del paseo. |
| 5 | Paseadores, solicitudes y paseos | Perfil y aprobación → solicitud y chat → cotización → confirmación → inicio → ficha y posiciones → cierre o cancelación → listados → edición/borrado del perfil. Paseo directo → estado e inicio → ruta → finalización → historial. | RF-PAS-001 a RF-PAS-007, RF-SOL-001 a RF-SOL-007, RF-PSE-001 a RF-PSE-012 | B07 y D05. Contrastar los dos flujos, el precio, la exclusión de paseos simultáneos y el vencimiento de permisos. |
| 6 | Creación, consulta y chat de grupos | Crear/editar → visibilidad → detalle y listados → miembros/candidatos → chat → imagen y enlace WhatsApp. | RF-GRU-006 a RF-GRU-016; RF-CHA-001 a RF-CHA-002 | Correcciones de cuota, permisos, formulario y chat verificadas con pruebas automatizadas. B12 y D04 conservan decisiones de visibilidad y roles. |
| 7 | Gestión de mascotas | Crear → listar/consultar → editar → vincular terminal → subir/leer imagen → perdida/encontrada → eliminar con dependencias. | RF-MAS-001 a RF-MAS-010 | Propiedad del recurso, datos, archivos y consecuencias del cambio de estado/borrado. |
| 8 | GPS, ubicaciones e informes | Conexión → tramas/protocolos → ACK → hora/batería → persistencia/colas → posición manual → consultas/rutas → geocodificación → distancias → CSV/PDF. | RF-GPS-001 a RF-GPS-010; RF-LOC-001 a RF-LOC-009 | FIFO en ambos modos, fechas manuales, migración, ACK diferido, sesiones Topin y reintento de geocercas comprobados. Ver [evidencia y alcance pendiente](../REVISION_FUNCIONALIDADES.md#revisión-ingesta-gps). |
| 9 | Geocercas y alertas persistidas | Crear cada geometría → listar → desactivar/reactivar → evaluar posición → crear alerta → consultar/cerrar → borrar zona. | RF-GEO-001 a RF-GEO-008, RF-ALT-001 a RF-ALT-003 | Revisar permisos, cuota, zonas activas, bordes, alertas repetidas y destinatarios (D06). |
| 10 | Canales y eventos de notificación | SMTP y Gmail API → SMS/WhatsApp → pérdida/recuperación → aviso a voluntarios → convocatoria. | RF-NOT-001, RF-NOT-002, RF-NOT-004, RF-NOT-005, RF-NOT-007 | Revisar B06 y los fallos de cada proveedor. Completa los efectos ya inspeccionados en bloques 1, 7 y 9. |
| 11 | Transit (proyecto separado) | Revisar su persistencia, seguridad, notificaciones y despliegue en el [proyecto hermano](../../transit/README.md). | RF-TRA-001 a RF-TRA-015 | El servicio tiene su propia autenticación y sus propios canales de notificación. |
| 12 | Panel web y demostración | Sesión/roles → formularios y API → ficha del perro y vencimiento → mapa/posiciones → exportaciones → refresco/tema → datos demo al arrancar/login/tareas. | RF-WEB-001 a RF-WEB-012, RF-DEM-001 a RF-DEM-003 | Revisar las diferencias entre panel y API, las respuestas tardías y el aislamiento de datos sintéticos. |
| 13 | Métricas administrativas | Autorización → fuentes de métricas → significado y reinicio de contadores → presentación. | RF-ADM-002 | Que las señales operativas permitan detectar problemas y no induzcan conclusiones incorrectas. |
| 14 | Calidad y operación del sistema | Consolidar controles revisados → consultas/carga/colas → migraciones → retención/restauración → despliegue/cierre → accesibilidad y mantenimiento. | RNF del catálogo: 57 en total | Completar mediciones y escenarios que no se demuestran revisando un único endpoint. Acordar objetivos pendientes antes de evaluarlos. |

En el bloque 14 se comprueba la cobertura de RNF-SEG-001 a RNF-SEG-014, RNF-REN-001 a RNF-REN-009, RNF-CON-001 a RNF-CON-006, RNF-DAT-001 a RNF-DAT-007, RNF-OBS-001 a RNF-OBS-005, RNF-OPE-001 a RNF-OPE-006, RNF-USA-001 a RNF-USA-005 y RNF-MAN-001 a RNF-MAN-005. Las verificaciones específicas ya ejecutadas se reutilizan; solo se amplían cuando falta evidencia.

RF-FUT-001 a RF-FUT-008 y RF-COM-001 a RF-COM-003 se conservan como alcance futuro o externo. No tienen una implementación operativa que pueda darse por revisada en este recorrido; cualquier desarrollo asociado requiere su propia definición.

## Primera unidad: unirse o volver a un grupo

**Entrada:** POST /api/search-groups/{searchGroupId}/join. **Método principal:** `VolunteerService.joinSearchGroupWithResult`. **RF principales:** RF-GRU-001, RF-GRU-005 y RF-GRU-017.

Objetivo: determinar si cada actor puede entrar, si la respuesta representa correctamente el resultado y si la operación mantiene una sola membresía lógica con efectos coherentes.

| Orden de lectura | Código | Qué vamos a comprobar |
| --- | --- | --- |
| 1 | [SearchGroupController.java](../src/main/java/com/example/pettracker/controller/SearchGroupController.java), métodos `join` y `myRejoinOptions` | Identidad de la sesión, respuestas 200/201/202, indicadores de membresía y opciones paginadas del solicitante sin datos de contacto. |
| 2 | [VolunteerService.java](../src/main/java/com/example/pettracker/service/VolunteerService.java), `joinSearchGroupWithResult/canAccessSearchGroup` | Consulta de usuario/grupo/membresía y autorización de cada rama antes de modificar datos. |
| 3 | [VolunteerService.java](../src/main/java/com/example/pettracker/service/VolunteerService.java), `addVolunteerMembership` y [VolunteerRepository.java](../src/main/java/com/example/pettracker/repository/VolunteerRepository.java) | Reutilización del registro y coherencia de `active`, `revoked` y `joinedAt`. |
| 4 | [Volunteer.java](../src/main/java/com/example/pettracker/entity/Volunteer.java), [SearchGroup.java](../src/main/java/com/example/pettracker/entity/SearchGroup.java), [schema.sql](../src/main/resources/schema.sql) | Relaciones, restricciones de unicidad, transacción y dos intentos simultáneos. |
| 5 | [VolunteerService.java](../src/main/java/com/example/pettracker/service/VolunteerService.java), `leaveSearchGroup/removeVolunteer/addVolunteer` | De dónde viene active=false y cómo se autoriza una reincorporación. Inspección de dependencias para entender el join. |
| 6 | [VolunteerNotificationService.java](../src/main/java/com/example/pettracker/service/VolunteerNotificationService.java), notificaciones de join/reingreso; [SearchGroupChatService.java](../src/main/java/com/example/pettracker/service/SearchGroupChatService.java) | Notificación tras commit, solicitudes repetidas y consecuencias de la membresía para leer/escribir chat. |
| 7 | [VolunteerServiceTest.java](../src/test/java/com/example/pettracker/service/VolunteerServiceTest.java), [SearchGroupControllerTest.java](../src/test/java/com/example/pettracker/controller/SearchGroupControllerTest.java) y [PettrackerApplicationTests.java](../src/test/java/com/example/pettracker/PettrackerApplicationTests.java) | Servicio, contrato HTTP y recorrido autenticado verificados. Pendientes las pruebas concurrentes y la entrega con proveedores. |
| 8 | [app.js](../src/main/resources/static/app.js) y [search-groups.test.cjs](../src/test/js/search-groups.test.cjs) | Solicitud visible en el panel web, conservación de borradores durante el sondeo, respuestas antiguas descartadas y chat visible si se reemplaza la tarjeta. |

### Casos que deben quedar explicados y comprobados

| Caso | Resultado que se revisará |
| --- | --- |
| Visitante sin sesión | La seguridad HTTP no permite ejecutar join. |
| Usuario común, grupo PUBLIC, sin membresía | Crea una membresía activa; 201, alreadyMember=false, reactivated=false. |
| Miembro ya activo | Responde 200, alreadyMember=true y reactivated=false; no crea otra membresía ni repite aviso. |
| Usuario común, grupo PRIVATE, sin membresía | Rechaza sin revelar existencia del grupo, actualmente con 404. |
| Usuario común, grupo PRIVATE, salida voluntaria | El join propio no reactiva la membresía; requiere que dueño/creador/admin lo incorpore. |
| Miembro revocado intenta volver | POST join crea una solicitud PENDING y responde 202; los intentos repetidos reutilizan la solicitud pendiente. |
| Miembro revocado busca opciones privadas | `GET /api/search-groups/my/rejoin-options` devuelve únicamente ID, nombre y solicitud pendiente de sus propias membresías revocadas en grupos activos. |
| Creador revisa solicitud | Solo el creador puede listar, aprobar o rechazar. Aprobar reactiva la membresía; rechazar la mantiene revocada. Ambos resultados notifican al solicitante. |
| Admin, dueño u otro miembro intenta decidir | Solo funciona si esa persona también es el creador; los demás reciben 404. |
| Dueño de mascota, creador o administrador | Verificar su autorización propia aunque no tenga membresía activa. La mera inactividad no debe confundirse con ausencia de todos los permisos. |
| Usuario que salió voluntariamente, grupo PUBLIC activo | Puede volver por join. Si fue revocado, el join siempre crea solicitud, aunque el grupo sea público. |
| Grupo cerrado con solicitud pendiente | El creador puede consultar/rechazar; aprobar requiere reabrir primero el grupo. |
| Grupo inexistente | Responde 404 sin guardar ni notificar. |
| Dos joins simultáneos | Una membresía lógica y respuestas controladas; comprobar en BD real. Un mock de save no acredita este resultado. |
| Fallo de transacción o proveedor lento | No anunciar un alta que se revierte; revisar si el envío mantiene abierta la transacción. |

### Decisión aplicada

**D01 resuelta:** una salida voluntaria conserva `revoked=false`; se permite volver por join en público activo o mediante alta de un gestor en privado. Una expulsión conserva `revoked=true`; el miembro crea una solicitud y solo el creador la aprueba o rechaza. La aprobación está bloqueada si el grupo está cerrado.

El esquema marca como revocadas las membresías inactivas preexistentes durante la primera actualización, porque los datos anteriores no distinguen expulsión de salida voluntaria. La migración restaura la membresía activa del creador cuando falta o está inactiva y conserva la fecha de ingreso existente. Las solicitudes ordinarias siguen su flujo habitual.

La serialización por grupo, las restricciones de unicidad y las notificaciones tras commit se revisaron en código. La ejecución HTTP con PostgreSQL confirmó el recorrido secuencial de ingreso y reingreso. La comprobación de solicitudes simultáneas sigue pendiente.

### Verificación de regresiones de grupos

- [x] Arranque de Spring y registro de los cinco listeners de notificación después del commit.
- [x] Ingreso público, repetición, revocación y solicitud de reingreso privado, con aprobación exclusiva del creador.
- [x] Migración repetible de membresías activas del creador en PostgreSQL.
- [x] Acceso al historial y última página de chat, incluido el mensaje recién enviado si cambia la tarjeta durante la respuesta.
- [x] Respuestas web fuera de orden o de una sesión anterior descartadas y borradores conservados durante el sondeo de la bandeja.
- [x] Pruebas con dobles de envío comprueban que las alertas telefónicas largas se abrevian y que el correo conserva todos los nombres de los grupos.
- [ ] Simular en navegador los flujos de creación, gestión y reingreso con distintos perfiles.
- [ ] Ejecutar carreras de alta, cuota y envío de chat frente a cierre o expulsión con conexiones independientes.
- [ ] Confirmar entregas reales con SMTP, Gmail API y Twilio y acordar privacidad de contactos (D04), cupos tras cierre (D02) y cadencia de avisos entre posiciones GPS (D06).

## Casos de regresión de paseos, geocercas y correo

Las referencias T corresponden al [inventario de pruebas](catalogo-requisitos.md#inventario-de-pruebas-existentes). El [registro de pruebas](../REVISION_FUNCIONALIDADES.md#pruebas-de-paseos-geocercas-y-correo) distingue las comprobaciones ejecutadas de los escenarios pendientes. Cada fila propone un caso adicional para cerrar la revisión.

| Área | Cobertura en el repositorio | Comprobación adicional |
| --- | --- | --- |
| Paseo directo (T28) | Dos inicios simultáneos devuelven el mismo paseo. Se prueban la revocación del cuidador, el cierre por el dueño y la selección de puntos del collar. | Enfrentar el inicio directo al de una reserva para la misma mascota. Esperar un solo paseo activo y verificar qué recibe cada cliente. |
| Reserva y ficha (T29, T30) | Confirmación del dueño, inicio, acceso del paseador asignado, horarios, cancelación y cierre. | Probar reservas antiguas sin `ownerConfirmedAt`, decisiones concurrentes y envío de posiciones durante la cancelación. |
| Permisos de ruta (T28) | Se puede finalizar sin ver puntos ni consultar el historial. | Dar únicamente permiso de ubicación en una franja recurrente. Comprobar que la ruta en vivo excluye puntos previos a la aceptación o al comienzo de esa franja. |
| Panel (T33) | Cambio de solicitud o sesión mientras se carga la ficha y borrado al vencer. | En dos navegadores, cancelar como dueño y observar cuándo desaparece la ficha del paseador tras el refresco. |
| Geocercas (T10, T31) | Cambio explícito y repetido de `enabled`, permisos, ausencia de zonas activas y simulación. | Desactivar una zona al alcanzar la cuota y verificar que sigue contando. Reactivar una sola zona y comprobar la siguiente posición. |
| Correo (T32) | SMTP por defecto, envío Gmail con servidor HTTP local, renovación OAuth y fallos de proveedor. | Probar confirmación e invitación desde el dominio público y comprobar la entrega real con cada proveedor configurado por separado. |

## Registro y criterio de cierre

Cada unidad tendrá un registro breve con:

- Acción, RF/RNF relacionados y archivos/métodos recorridos.
- Regla esperada y decisiones de negocio utilizadas.
- Hallazgos: condición de reproducción, efecto, evidencia y prioridad.
- Corrección propuesta o aplicada, según avance del trabajo.
- Pruebas ejecutadas y resultado; diferenciar pruebas pendientes o bloqueadas.
- Pendientes concretos y siguiente unidad.

Estados de seguimiento: **Pendiente**, **En revisión**, **Pendiente de decisión**, **Revisada con hallazgos** y **Verificada**. Se puede avanzar en unidades independientes mientras una decisión sigue pendiente. «Verificada» exige haber comprobado los criterios aplicables, corregido los defectos que impidan cumplirlos y registrado la evidencia; leer el código o compilar no basta.

El estado de seguimiento pertenece al trabajo de revisión. Los estados OBS/PAR/DEC/PEN/PROP/EXT del catálogo siguen describiendo la situación del requisito y se actualizan cuando exista evidencia.

**Grupos revisados con hallazgos corregidos y verificación automatizada.** Para cerrar la revisión quedan las comprobaciones manuales y concurrentes registradas arriba y las decisiones de producto del catálogo.
