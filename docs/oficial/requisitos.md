# Especificación de requisitos de FiruApp

**FIR-SRS · 1.0-rc.1 · 25 de diciembre de 2026 · Para revisión**

| Control | Valor |
| --- | --- |
| Línea base | Repositorio `firuappbe`, revisión [`62bb198`](https://github.com/danielcontrerasm/firuappbe/tree/62bb198) |
| Destinatarios | Producto, desarrollo, pruebas, seguridad y operación |
| Objeto de revisión | Alcance, comportamiento exigible, riesgos y evidencia para decidir la aceptación |
| Documentos asociados | [Arquitectura](arquitectura.md) · [Diagramas](diagramas.md) · [Rendimiento](rendimiento.md) |
| Aprobación | Pendiente de revisión de producto y técnica |

## 1. Propósito y alcance

FiruApp permite a una familia localizar una mascota, recibir alertas de salida, coordinar una búsqueda y delegar cuidados o paseos. El reto principal es que cada persona vea los datos de la mascota correcta durante el tiempo autorizado. Por ejemplo, el paseador de una reserva puede necesitar la posición del collar durante el paseo. La reserva por sí sola no le da acceso a los recorridos anteriores.

Esta especificación abarca la API HTTP, el panel web estático, la recepción TCP de posiciones, los avisos y la persistencia de FiruApp. Incluye las interfaces con collares, proveedores y clientes externos. El servicio TransitGPS, el firmware, la implementación del cliente React y las operaciones internas de terceros quedan fuera de la línea base.

### 1.1 Cómo leer los requisitos

El [catálogo de requisitos](../catalogo-requisitos.md) es el anexo de detalle de esta especificación. Cada identificador conserva su regla, criterio de aceptación, estado y referencia técnica. Los intervalos de identificadores incluyen ambos extremos. La [matriz de API](../matriz-trazabilidad-api.md) relaciona 87 operaciones HTTP con los requisitos. La recepción TCP y los trabajos programados se verifican por sus efectos y eventos.

| Inventario | Alcance de la revisión |
| --- | --- |
| 134 RF de FiruApp | Doce casos de uso agrupan las reglas del servicio, el panel y la demostración. La convocatoria por cercanía, RF-NOT-007, sigue pendiente. |
| 26 RF separados | [RF-TRA-001 a RF-TRA-015](../catalogo-requisitos.md#transporte) conservan antecedentes de TransitGPS. [RF-FUT-001 a RF-FUT-008](../catalogo-requisitos.md#funcionalidades-previstas-o-expresamente-fuera-del-alcance-actual) son funciones futuras. [RF-COM-001 a RF-COM-003](../catalogo-requisitos.md#compromisos-comerciales-y-operativos) corresponden a la oferta comercial. |
| 57 RNF | Ocho grupos de calidad. El catálogo clasifica 10 como observables, 30 parciales, 13 propuestos y 4 pendientes. |

**Interpretación.** En los casos de uso, «debe» indica el resultado esperado para aceptar el requisito. Los apartados de brechas señalan los incumplimientos conocidos o las comprobaciones pendientes. El estado [OBS](../catalogo-requisitos.md#convenciones-y-estados) identifica comportamiento visible en el código. Para declararlo verificado hace falta una ejecución con resultados reproducibles. Las propuestas quedan sujetas a aprobación.

**Prioridad de verificación propuesta.** La prioridad **crítica** protege la privacidad, la integridad y la continuidad del seguimiento. La prioridad **alta** cubre la operación habitual y sus informes. Si un flujo afecta a un control crítico, ese control conserva su prioridad.

### 1.2 Referencias de revisión

La organización del documento toma como guía la descripción pública de [ISO/IEC/IEEE 29148:2018](https://www.iso.org/standard/72089.html) para relacionar necesidades, requisitos y verificación. El [modelo de calidad ISO/IEC 25010:2023](https://www.iso.org/standard/25010) orienta la selección de propiedades evaluables. Las ocho familias RNF proceden del catálogo de FiruApp. Los actores y objetivos se relacionan con las vistas de casos de uso de [UML 2.5.1 de OMG](https://www.omg.org/spec/UML/2.5.1/). Esta revisión documental no acredita conformidad formal ni certificación.

## 2. Actores, datos y reglas comunes

### 2.1 Actores y límites de autorización

Un **rol** pertenece a una cuenta. Una **relación** habilita acciones sobre un recurso específico. Una cuenta con rol `WALKER` puede ser propietaria de su propia mascota y paseadora asignada de otra. Cada solicitud se evalúa en su contexto.

| Actor | Objetivo y límite |
| --- | --- |
| Visitante | Registrarse, verificar el correo, solicitar alta como paseador o consultar el catálogo público. El enlace de invitación exige el token correspondiente. |
| Usuario autenticado | Consultar su identidad y trabajar con recursos autorizados. Un grupo `PUBLIC` exige sesión. |
| Propietario | Administrar sus mascotas, personas autorizadas y zonas. Puede confirmar sus propias reservas. |
| Persona con acceso permanente | Consultar la mascota compartida. Esta relación por sí sola no habilita su edición ni el inicio de paseos directos. |
| Cuidador temporal | Acceder dentro de una invitación aceptada y vigente. La ubicación, el historial y las alertas tienen permisos independientes. |
| Voluntario y creador de grupo | El voluntario participa según su membresía. El creador decide reingresos, cierra y reabre el grupo. |
| Paseador asignado | Negociar, ejecutar y finalizar una reserva. El acceso a la ficha depende del estado, la confirmación y la hora. |
| Administrador | Gestionar planes y perfiles, supervisar métricas y realizar las acciones autorizadas por recurso. Ser administrador no sustituye la confirmación del dueño. |
| Collar GPS | Enviar tramas por TCP. El servicio interpreta identidad, posición y telemetría de acuerdo con el protocolo. |
| Proveedores externos | Resolver direcciones o aceptar solicitudes de envío de correo, SMS y WhatsApp. La entrega al destinatario depende del canal. |

### 2.2 Glosario y fuentes de datos

| Término | Interpretación para las pruebas |
| --- | --- |
| Posición del collar | Registro de `location` con `tracker_recorded=true`. Se usa para controlar el orden de las tramas y reconstruir recorridos directos. |
| Posición manual | Punto registrado por HTTP. Participa en la consulta general y en la evaluación de zonas. No adelanta la marca de tiempo del collar. |
| Posición del paseador | Punto de `dog_walk_positions` enviado para una reserva. Alimenta el mapa del paseo contratado y el cálculo semanal de distancia. |
| Geocerca | Círculo o polígono guardado para una mascota. Solo las zonas habilitadas participan en la evaluación. |
| ACK | Respuesta de protocolo. En una posición, un ACK positivo puede indicar persistencia o descarte deliberado de un dato inválido. |
| Vigencia | Intersección de las condiciones de aceptación, fechas, horario recurrente cuando proceda y ausencia de revocación. |
| Ventana de historial | Antigüedad que el plan permite consultar. La conservación física de datos se decide por separado en D08. |

### 2.3 Políticas compartidas

1. **Acceso.** Para admitir una operación protegida, el servicio debe validar la sesión, la relación con el recurso y el permiso para el dato. También debe controlar los datos derivados, como el barrio. B03, B04 y B09 documentan diferencias pendientes.
2. **Tiempo.** Las fechas con desplazamiento identifican un instante. La zona de la aplicación se configura mediante `APP_TIME_ZONE`, por defecto `America/Bogota`. El reloj de un collar JT808 puede tener una zona específica. Los paseos excluyen puntos cuya hora local admite más de un instante o ninguno.
3. **Repetición.** Una membresía se identifica por usuario y grupo. Una confirmación pertenece a una solicitud. Un paseo activo se comprueba por mascota. El comportamiento ante un reintento se define en cada caso. Dos publicaciones manuales idénticas pueden crear dos ubicaciones.
4. **Cuotas.** El plan de quien consulta determina la ventana de historial. Una geocerca desactivada y un grupo cerrado siguen ocupando cupo. Los administradores están exentos de límites comerciales. Las reglas de acceso al recurso se comprueban por separado.

| Límite observado | BASIC | FAMILY | PREMIUM |
| --- | --- | --- | --- |
| Historial consultable | 30 días | 90 días | 365 días |
| Accesos permanentes por mascota | 5 | 10 | Sin tope en el servicio |
| Geocercas por mascota | 3 | 5 | 10 |
| Grupos creados por cuenta | 1 | 3 | 5 |
| Invitación temporal | No | Sí | Sí, con recurrencia |
| Exportación del historial | No | No | CSV y PDF |

**D02 pendiente.** `PlanPolicy` indica 20 personas para PREMIUM y el servicio permite compartir sin tope. El registro acepta el plan solicitado y la distancia semanal está disponible en todos los planes. Producto debe resolver estas diferencias con los [planes comerciales](../planes-y-limites.md).

## 3. Requisitos funcionales por caso de uso

Cada caso identifica el actor y el disparador, las condiciones previas, el recorrido principal, las alternativas y el estado final comprobable. Las referencias T corresponden al [inventario de pruebas](../catalogo-requisitos.md#inventario-de-pruebas-existentes). La cobertura puede ser parcial. Las referencias B y D remiten a [brechas](../catalogo-requisitos.md#brechas-identificadas-en-la-revisión) y [decisiones](../catalogo-requisitos.md#decisiones-de-producto-pendientes).

### CU-01 · Registrar una cuenta e iniciar sesión

**Prioridad crítica · Visitante.** El visitante envía sus datos de registro. Debe disponer de un correo que pueda verificar.

1. El sistema debe normalizar el correo y crear una cuenta `USER` sin verificar. Si se omite el plan, asigna `BASIC`.
2. Debe responder `201` con el resultado del envío y generar un enlace de confirmación de 24 horas.
3. Al consumir un enlace válido debe habilitar el acceso con credenciales correctas y emitir el JWT al iniciar sesión. El panel obtiene identidad, rol y plan desde `/api/me`.

**Alternativas.** El correo repetido, incluso con otras mayúsculas, no crea otra cuenta. Si el envío falla, la cuenta permanece sin verificar y el reenvío sustituye el enlace anterior. Cerrar sesión elimina el token local. El JWT emitido sigue siendo válido hasta su vencimiento.

**Aceptación.** Tras un reenvío, el primer enlace y un segundo uso del nuevo deben fallar. Solo la cuenta verificada debe poder iniciar sesión. Comprobar el cambio de usuario sin conservar la vista anterior. T09 cubre parte del inicio. D02 y RNF-SEG-011 siguen abiertos.

[RF-AUT-001 a RF-AUT-005](../catalogo-requisitos.md#autenticación-y-sesión) · [RF-PLA-001](../catalogo-requisitos.md#planes-y-límites) · [RF-WEB-001 a RF-WEB-002](../catalogo-requisitos.md#administración-y-panel-web)

### CU-02 · Administrar una mascota y localizarla

**Prioridad crítica · Propietario o administrador.** Con sesión válida, registra una mascota o abre una ficha existente. Las personas autorizadas participan en las consultas.

1. El servicio debe guardar la ficha, la imagen opcional y los identificadores de seguimiento. Debe conservar los ceros iniciales de `terminalId` y distinguirlo del IMEI.
2. El usuario puede listar las mascotas accesibles y consultar la posición, las últimas tres horas o un intervalo. Las rutas generales devuelven hasta 720 puntos en orden temporal.
3. El propietario puede registrar una ubicación manual, marcar la mascota como perdida (`LOST`) o encontrada (`ACTIVE`) y solicitar los avisos de CU-12. Recuperarla conserva los grupos abiertos.

**Alternativas.** Una fecha manual futura devuelve `400`. Una imagen excesiva devuelve `413` y conserva la anterior. Si hay grupos o dependencias que impiden el borrado, la operación devuelve `409`. Si falla la geocodificación, la dirección queda sin resolver.

**Aceptación.** Crear por JSON y actualizar por multipart. Comprobar que cambiar la terminal modifica la asociación de las tramas siguientes y que un tercero no puede editar la ficha ni descargar la imagen. Verificar la coherencia entre el listado y el detalle con permisos temporales. B03 y B04 siguen abiertos. T01–T03, T05, T07, T20 y T24 aportan pruebas parciales.

[RF-MAS-001 a RF-MAS-010](../catalogo-requisitos.md#mascotas) · [RF-LOC-001 a RF-LOC-005](../catalogo-requisitos.md#ubicaciones-e-informes) · [RF-LOC-009](../catalogo-requisitos.md#ubicaciones-e-informes) · [RF-PLA-003](../catalogo-requisitos.md#planes-y-límites) · [RF-WEB-003](../catalogo-requisitos.md#administración-y-panel-web)

### CU-03 · Conceder y revocar acceso

**Prioridad crítica · Propietario o administrador.** Elige una mascota y un destinatario distinto del dueño. Para una invitación temporal debe disponer del plan correspondiente.

1. El titular puede compartir de forma permanente con una cuenta existente o definir fechas, permisos y, si procede, una franja recurrente.
2. En el acceso temporal, el sistema debe resolver o crear la cuenta del cuidador y enviar la invitación. La persona invitada acepta con el enlace de un solo uso.
3. El servicio debe comprobar la vigencia al consultar. El titular puede listar los accesos y revocar una autorización concreta.

**Alternativas.** Repetir una autorización permanente conserva una relación. La recurrencia exige días y un intervalo diario con inicio anterior al fin. La concesión temporal puede quedar registrada aunque falle el correo (B13). El panel presenta una restricción adicional para ciertos administradores (B14).

**Aceptación.** Ensayar antes y después de aceptar, fuera de la franja, tras revocar y con dos permisos superpuestos. Debe desaparecer únicamente el acceso retirado. Con permiso exclusivo de alertas, comprobar que no aparecen coordenadas, recorrido ni barrio en ninguna respuesta. T28 cubre parte del caso. B03 y B04 requieren pruebas adicionales.

[RF-ACC-001 a RF-ACC-004](../catalogo-requisitos.md#acceso-permanente-compartido) · [RF-TMP-001 a RF-TMP-009](../catalogo-requisitos.md#acceso-temporal-para-cuidadores) · [RF-PLA-004](../catalogo-requisitos.md#planes-y-límites) · [RF-WEB-004](../catalogo-requisitos.md#administración-y-panel-web)

### CU-04 · Recibir una posición del collar

**Prioridad crítica · Collar GPS.** Una terminal envía una trama TCP. Para guardar una posición debe estar asociada a una mascota.

1. El receptor debe reconstruir la trama, identificar el protocolo, resolver el terminal y convertir la hora. Debe conservar la batería cuando el formato admita telemetría válida.
2. Para cada mascota debe comparar la hora con la última posición del collar. Por defecto admite hasta diez minutos de antigüedad y cinco minutos de adelanto.
3. Debe guardar el punto aceptado y solicitar la evaluación de CU-05. En el puerto compartido debe responder según el protocolo y el resultado de la ingestión.

**Alternativas.** El terminal desconocido no genera posiciones. Una hora anterior o igual a la última del collar se descarta. Un fallo de persistencia o de capacidad de ingestión impide el ACK positivo. Si falla la programación de la geocerca después de guardar, el punto permanece y se intenta reprogramar la evaluación en memoria.

**Aceptación.** Con reloj fijo, enviar puntos válidos para la misma mascota en los segundos 1, 2, 2 y 1 de un minuto reciente. Deben persistir los dos primeros y contarse dos descartes. Repetir con escritura manual intercalada y en ambos modos de ingestión. T11–T17 y T19–T22 aportan evidencia. El orden entre réplicas y la recuperación ante saturación siguen abiertos en B16–B18.

[RF-GPS-001 a RF-GPS-010](../catalogo-requisitos.md#dispositivos-gps-e-ingestión)

### CU-05 · Supervisar zonas seguras y gestionar alertas

**Prioridad crítica · Propietario, administrador o collar.** El titular define una zona o el sistema recibe una ubicación para una mascota con zonas guardadas.

1. El sistema debe admitir círculos y polígonos dentro de la cuota. Cada zona nueva se habilita y provoca una comprobación de la última posición disponible.
2. Para cada evaluación, solo debe crear una alerta `BOUNDARY` si hay al menos una zona habilitada y la posición queda fuera de todas. Se inicia CU-12.
3. Las personas autorizadas consultan las alertas abiertas. Solo el propietario o el administrador pueden cerrarlas, modificar la activación o eliminar zonas.

**Alternativas.** El borde circular se considera interior y el borde del polígono queda fuera. Establecer `enabled` no reevalúa la posición anterior. La repetición de puntos exteriores puede generar nuevas alertas. D06 mantiene pendiente la política de repetición.

**Aceptación.** Con dos zonas activas, registrar un punto dentro de una sola y esperar cero alertas. Desactivar esa zona y guardar un nuevo punto en el mismo lugar. Debe aparecer una alerta. Desactivar la segunda y comprobar que una nueva evaluación no genere otra. T10 y T31 cubren aspectos del caso.

[RF-GEO-001 a RF-GEO-008](../catalogo-requisitos.md#geocercas-y-alertas) · [RF-ALT-001 a RF-ALT-003](../catalogo-requisitos.md#geocercas-y-alertas) · [RF-PLA-006](../catalogo-requisitos.md#planes-y-límites)

### CU-06 · Coordinar la búsqueda y resolver un reingreso

**Prioridad crítica · Dueño, creador, voluntario o administrador.** El propietario o un administrador crea un grupo para una mascota. Los participantes necesitan sesión.

1. El servicio debe aplicar la cuota del creador, abrir el grupo con visibilidad privada por defecto y mantener al creador como miembro activo.
2. En un grupo público activo, la primera unión o reactivación autorizada devuelve `201` y repetirla devuelve `200`. En un grupo privado, un gestor puede incorporar a una persona sin revocación.
3. Si se expulsó a un miembro, un nuevo intento debe generar una solicitud pendiente (`202`) incluso en un grupo público. Solo el creador puede aprobar o rechazar. La aprobación restaura la membresía.

**Alternativas.** Una salida voluntaria permite volver al grupo público activo. En uno privado el antiguo miembro necesita incorporación por un gestor. El creador no puede abandonar el grupo. Solo él puede cerrarlo o reabrirlo. El cierre bloquea altas y mensajes, conserva el historial y mantiene ocupado el cupo.

**Aceptación.** Expulsar, cambiar a privado y repetir la solicitud. Debe existir una sola petición pendiente con el mismo ID. El solicitante puede ver el trámite, sin recuperar el chat, hasta la aprobación. T04, T18, T23 y T26 cubren parte de la secuencia. B01, B02 y B12 recogen casos pendientes.

[RF-GRU-001 a RF-GRU-017](../catalogo-requisitos.md#grupos-de-búsqueda) · [RF-PLA-005](../catalogo-requisitos.md#planes-y-límites) · [RF-WEB-005](../catalogo-requisitos.md#administración-y-panel-web)

### CU-07 · Consultar y publicar en el chat del grupo

**Prioridad crítica · Miembro activo, creador, dueño de la mascota o administrador.** El participante abre un grupo. La visibilidad pública por sí sola no da acceso al chat.

1. El sistema debe obtener la página más reciente con su índice desde cero. El orden es ascendente por fecha y luego por identificador. La página predeterminada contiene hasta 50 mensajes y el máximo es 200.
2. El participante puede leer páginas anteriores. Si el grupo sigue activo, puede enviar un mensaje de hasta 2.000 caracteres después de recortar espacios.
3. Al persistirlo debe quedar asociado al grupo y al remitente. La interfaz debe mostrar el mensaje aunque abra otra página.

**Alternativas.** Un cuerpo vacío se rechaza. Un usuario sin permiso recibe `404`. El cierre conserva la lectura autorizada y un envío posterior devuelve `409`.

**Aceptación.** Con 51 mensajes y tamaño 50, la última página debe ser la 1 y contener solo el mensaje 51. Cambiar de sesión durante una lectura no debe mostrar la respuesta anterior. Al competir cierre y publicación, solo se admite la escritura si se autorizó y confirmó antes del cierre. T18, T25 y T27 cubren parte del flujo. La prueba concurrente sigue pendiente en B02.

[RF-CHA-001 a RF-CHA-002](../catalogo-requisitos.md#chat-de-búsqueda) · [RF-WEB-005](../catalogo-requisitos.md#administración-y-panel-web)

### CU-08 · Registrar un paseo directo

**Prioridad crítica · Dueño o cuidador temporal vigente.** El actor consulta el estado de una mascota o inicia un paseo sin reserva. El control del paseo y la visibilidad de los puntos son permisos distintos.

1. El servicio debe devolver el paseo activo si ya existe, incluso si procede de una reserva. En otro caso, debe crear uno directo con la identidad de quien lo inició.
2. Al consultar la ruta debe devolver puntos del collar de esa mascota dentro del intervalo del paseo. Si falta permiso de ubicación, devuelve `canViewRoute=false` y la lista vacía. Con ubicación y sin historial, el inicio visible queda limitado por la concesión actual.
3. El dueño o el iniciador todavía autorizado pueden finalizar el paseo directo. Debe aparecer en el historial de lectores autorizados si su inicio entra en la ventana del plan, incluso cuando no haya puntos.

**Alternativas.** Una reserva activa devuelve `directWalk=false` y `canFinish=false` en este flujo. Si vence la autorización del cuidador, el propietario conserva la capacidad de finalizar. Repetir el cierre del mismo ID conserva la fecha y deja intacto un nuevo paseo.

**Aceptación.** Ante dos inicios directos simultáneos, ambos deben devolver el mismo ID y persistir una sola sesión. Para una invitación aceptada a las 10:12, vigente desde las 10:00 y con ubicación sin historial, un paseo que comenzó a las 10:05 no debe exponer puntos anteriores a las 10:12. T28 incluye inicios simultáneos. Falta validar la competencia con CU-09 (B07).

[RF-PSE-008 a RF-PSE-012](../catalogo-requisitos.md#paseos-directos-por-mascota)

### CU-09 · Contratar y realizar un paseo

**Prioridad crítica · Solicitante y paseador asignado.** El solicitante elige un perfil activo y aprobado. Si adjunta una mascota debe ser su dueño.

1. El sistema debe crear una solicitud `PENDING`. Las partes pueden conversar y el paseador puede cotizar (`NEGOTIATING`) o rechazar. La duración indicada debe ser positiva. Con mascota se usan 60 minutos si se omite.
2. Solo el titular de la solicitud puede aceptar. El servicio debe registrar `ownerConfirmedAt` y conservarlo ante una repetición. El paseador asignado o un administrador pueden iniciar la reserva aceptada.
3. Con solicitud y paseo `IN_PROGRESS`, el paseador asignado puede consultar la ficha confirmada en su ventana y enviar posiciones del teléfono. La ficha contiene la última posición válida del collar dentro de la ventana o `lastLocation=null`.
4. Completar el paseo actualiza ambos registros a `COMPLETED`. Cancelar durante el recorrido actualiza ambos a `CANCELLED`. Las dos acciones terminan el acceso a la ficha.

**Regla de tiempo.** La ficha se habilita cuando hayan ocurrido la confirmación, el inicio previsto y el inicio real. Vence al sumar la duración al primero de los dos inicios. El instante de vencimiento queda excluido. Sin horario previsto se usa el inicio real. Si los intervalos no se solapan, la ficha nunca se habilita.

**Alternativas.** Iniciar la misma reserva ya en curso devuelve el paseo existente. Una reserva diferente para una mascota con paseo activo devuelve `409`. Una reserva antigua aceptada sin confirmación requiere confirmación expresa antes del inicio para habilitar la ficha. Consultarla fuera de la ventana o por otra cuenta devuelve `403`.

**Aceptación.** En una reserva confirmada antes de las 10:00, programada para esa hora, iniciada a las 10:15 y de 60 minutos, comprobar acceso a las 10:15 y rechazo a las 11:00. En otra ejecución, cancelar a las 10:30 y verificar denegación inmediata en la API. El panel debe borrar la ficha al vencer y descartar respuestas de sesiones anteriores. T29, T30 y T33 cubren el recorrido. B07 recoge carreras pendientes.

[RF-PAS-001 a RF-PAS-003](../catalogo-requisitos.md#catálogo-y-administración-de-paseadores) · [RF-SOL-001 a RF-SOL-007](../catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) · [RF-PSE-001 a RF-PSE-007](../catalogo-requisitos.md#ejecución-de-paseos) · [RF-WEB-006 a RF-WEB-007](../catalogo-requisitos.md#administración-y-panel-web) · [RF-WEB-012](../catalogo-requisitos.md#administración-y-panel-web)

### CU-10 · Consultar distancias y exportar el historial

**Prioridad alta · Lector autorizado.** Selecciona una mascota y una semana o solicita una descarga. Exportar exige permiso de historial y plan PREMIUM o rol ADMIN.

1. Para una consulta semanal el sistema debe calcular kilómetros entre posiciones consecutivas del mismo paseo reservado y devolver siete días. La semana predeterminada comienza el lunes actual.
2. Para una descarga debe validar permisos, antigüedad e intervalo y devolver el historial de ubicaciones en CSV o PDF.
3. El resultado debe poder contrastarse con los puntos de origen y las fechas solicitadas.

**Alternativas.** Un día sin tramos suma cero. Una cuenta sin el plan de exportación recibe `403`. El servicio rechaza formatos diferentes a CSV y PDF. El volumen máximo de exportación y la reproducción de caracteres en PDF siguen pendientes (B10 y B11).

**Aceptación.** Usar dos paseos el mismo día, con dos posiciones cada uno y un punto de collar adicional. El total diario debe sumar dos tramos y excluir tanto el salto entre paseos como el punto del collar. Verificar por separado la exportación con nombres que contengan «ñ» y tildes. D02 y D11 afectan las expectativas de producto.

[RF-LOC-006 a RF-LOC-008](../catalogo-requisitos.md#ubicaciones-e-informes) · [RF-PLA-007](../catalogo-requisitos.md#planes-y-límites) · [RF-WEB-008](../catalogo-requisitos.md#administración-y-panel-web)

### CU-11 · Administrar cuentas, planes y operación

**Prioridad alta · Administrador.** Con sesión `ADMIN`, revisa una solicitud de paseador, una cuenta o indicadores de operación.

1. El sistema debe permitir consultar cuentas y cambiar su plan. La respuesta debe reflejar el plan persistido y la siguiente lectura local debe reconocer el cambio.
2. Debe permitir crear, aprobar, rechazar, modificar o retirar perfiles. La postulación pública crea un perfil pendiente de aprobación. El catálogo público solo debe mostrar perfiles aprobados y activos.
3. Debe ofrecer métricas de HTTP, base de datos, conexiones e ingestión GPS. El panel adapta la navegación al rol, conserva la preferencia visual y actualiza las solicitudes, la conversación, el mapa y las alertas cada 15 segundos mientras haya sesión.

**Alternativas.** Un borrado bloqueado por integridad devuelve `409` sin eliminar la cuenta. Un usuario sin rol administrativo no debe acceder a las rutas de administración. El descenso de plan con exceso de cupos requiere decisión D02.

**Aceptación.** Aprobar un perfil, comprobar su aparición pública, desactivarlo y comprobar que deja de aparecer. Contrastar el cambio de plan con una operación restringida. Confirmar aislamiento de cuentas de demostración y ausencia de avisos externos en la simulación GPS. T08–T10 y T24 ofrecen cobertura parcial.

[RF-ADM-001 a RF-ADM-002](../catalogo-requisitos.md#administración-y-panel-web) · [RF-PLA-002](../catalogo-requisitos.md#planes-y-límites) · [RF-PAS-004 a RF-PAS-007](../catalogo-requisitos.md#catálogo-y-administración-de-paseadores) · [RF-WEB-009 a RF-WEB-011](../catalogo-requisitos.md#administración-y-panel-web) · [RF-DEM-001 a RF-DEM-003](../catalogo-requisitos.md#datos-de-demostración)

### CU-12 · Avisar a las personas afectadas

**Prioridad crítica · Destinatarios y proveedores.** Un alta, una invitación, un cambio de membresía, una pérdida, una recuperación o una salida de zona desencadenan el aviso correspondiente.

1. El servicio debe seleccionar los destinatarios según el evento. Para pérdida o geocerca agrupa a cada voluntario una sola vez por evento aunque participe en varios grupos activos de la mascota. La recuperación avisa al dueño.
2. Los eventos de membresía se atienden tras la confirmación de la transacción. Un reingreso solicitado avisa al creador y la resolución al solicitante.
3. El servicio usa SMTP o Gmail API para correo, Twilio para SMS y opcionalmente WhatsApp. Las alertas en tiempo real se publican por STOMP. La aceptación del proveedor y la recepción final son resultados diferentes.

**Alternativas.** Gmail requiere respuesta satisfactoria con ID de mensaje. Un `401` invalida el token para el siguiente intento. El mensaje fallido no se reenvía por SMTP. Los eventos en memoria pueden perderse con un reinicio. La convocatoria por proximidad está pendiente.

**Aceptación.** Con un voluntario activo en dos grupos y un tercero cerrado, confirmar una sola selección para el evento y excluir al grupo cerrado. Deshacer una transacción de membresía y esperar cero envíos asociados. Comprobar que un tercero no reciba avisos del propietario. La autorización de suscripciones permanece abierta en B09. T06, T07, T26 y T32 no acreditan entrega externa.

[RF-NOT-001 a RF-NOT-007](../catalogo-requisitos.md#notificaciones)

## 4. Requisitos no funcionales y escenarios de calidad

Para cada familia se indica la prioridad de verificación, el criterio y la forma de observarlo. El estado individual de cada RNF se conserva en su enlace. Las cifras del perfil de carga son propuestas de laboratorio sujetas a D09. No constituyen mediciones ni compromisos de servicio.

### 4.1 Seguridad y privacidad

**Prioridad crítica · [RNF-SEG-001 a RNF-SEG-014](../catalogo-requisitos.md#seguridad-y-privacidad).** Una cuenta que pierde una autorización debe dejar de recibir los datos protegidos por ella. Probar CU-02, CU-03, CU-06, CU-08, CU-09 y CU-12 con dos propietarios, un tercero, un cuidador y un administrador. Variar los permisos de ubicación, historial y alertas por separado. Comparar detalle, listas, adjuntos, archivos y eventos con la misma tabla de autorizaciones.

**Criterio.** Cero datos ajenos y cero modificaciones sin permiso en los casos ensayados. Comprobar también tokens consumidos, orígenes, datos de prueba, secretos, imágenes y entradas inválidas. La autorización de suscripciones, la exposición de contactos y las respuestas con ubicaciones derivadas requieren resolución de B03, B04, B09 y D04. Recuperación de sesión, límites de abuso y protección del transporte siguen sujetos a diseño.

### 4.2 Rendimiento y capacidad

**Prioridad alta · [RNF-REN-001 a RNF-REN-009](../catalogo-requisitos.md#rendimiento-y-capacidad).** El [perfil de carga y los criterios de aceptación](rendimiento.md#perfil-de-carga-y-criterios-de-aceptación) definen un ensayo con una instancia, 100 sesiones autenticadas, 20 solicitudes HTTP por segundo y 300 collares que informan cada 15 segundos. Calentar cinco minutos y medir otros 30 en régimen estable. Un percentil 95 de 300 ms significa que al menos el 95 % de las observaciones tarda como máximo ese tiempo.

| Operación | p95 propuesto | p99 propuesto |
| --- | --- | --- |
| Lectura interactiva, por operación | ≤ 300 ms | ≤ 800 ms |
| Escritura de chat | ≤ 500 ms | ≤ 1 s |
| ACK de posición GPS válida | ≤ 1 s | ≤ 2 s |

**Criterio propuesto.** Menos del 0,5 % de fallos HTTP inesperados y cero pérdidas de posiciones válidas únicas tras vaciar las colas en régimen estable. Comparar además consultas SQL por página, tiempo en cola, memoria máxima y conexiones ocupadas. Medir exportaciones y geocodificación por separado. B10 y B16–B18 impiden inferir capacidad a partir del tamaño de los grupos de hilos.

### 4.3 Confiabilidad y continuidad

**Prioridad crítica · [RNF-CON-001 a RNF-CON-006](../catalogo-requisitos.md#confiabilidad-y-continuidad).** Interrumpir en un entorno aislado la escritura de una posición válida y, por separado, el envío de la evaluación de zona después de persistir otra. Simular también una caída del proveedor y una detención ordenada con cola pendiente.

**Criterio.** El primer caso no debe producir un ACK positivo. El segundo debe conservar el punto sin duplicarlo al reintentar la evaluación. Comparar resultados finales y tareas abandonadas con los contadores y la base. Documentar el tiempo de restauración y la antigüedad de la última copia recuperable. D09 debe fijar disponibilidad, tiempo máximo de recuperación (RTO) y pérdida de datos admisible (RPO) antes de evaluar continuidad en producción.

### 4.4 Integridad y ciclo de vida de los datos

**Prioridad crítica · [RNF-DAT-001 a RNF-DAT-007](../catalogo-requisitos.md#integridad-y-ciclo-de-vida-de-datos).** En PostgreSQL/PostGIS, sincronizar dos solicitudes antes de escribir y observar el estado después de confirmar ambas transacciones. Conservar identificadores de fila, estados, respuestas y orden de confirmación.

| Competencia | Resultado exigido |
| --- | --- |
| Dos uniones del mismo usuario al mismo grupo | Una sola membresía y, si está revocada, a lo sumo una petición pendiente. |
| Dos altas con un cupo libre | A lo sumo un alta adicional y ningún exceso de cuota. Probar grupos, personas y zonas por separado. |
| Inicio directo y reserva para la misma mascota | Un solo paseo activo. Si se inició el directo, la reserva obtiene `409`. Si se inició la reserva, el directo devuelve su estado. |
| Cancelación y finalización de la misma reserva | Un único estado final coherente entre solicitud y paseo. Ninguna posición aceptada después del cierre. |

**Control adicional.** Probar límites de día y cambios de zona horaria, actualizar una copia del esquema anterior y comprobar las relaciones tras un borrado bloqueado. La retención y la eliminación definitiva requieren D08 y D12. La migración versionada sigue pendiente. Los escenarios concurrentes de B02 y B07 necesitan ejecución específica.

### 4.5 Observabilidad

**Prioridad alta · [RNF-OBS-001 a RNF-OBS-005](../catalogo-requisitos.md#observabilidad).** Con una instancia aislada, tomar una instantánea de contadores, enviar un lote conocido y esperar a que termine el procesamiento. Separar posiciones persistidas, descartes deliberados y fallos. Los descartes por capacidad pueden estar incluidos en fallos, por lo que no se suman otra vez.

**Criterio.** Conciliar cada entrada con un único resultado final. Verificar que las métricas solo estén disponibles para administradores y que la revisión de registros no encuentre secretos, cuerpos privados ni contactos innecesarios. Distinguir contadores del proceso de estadísticas acumuladas en PostgreSQL. El histórico externo y las alarmas operativas están pendientes.

### 4.6 Despliegue e interoperabilidad

**Prioridad alta · [RNF-OPE-001 a RNF-OPE-006](../catalogo-requisitos.md#despliegue-e-interoperabilidad).** Construir desde la revisión indicada con Java 21 y Gradle Wrapper. Arrancar con una base compatible con PostGIS y configuración externa. Verificar una sesión HTTP y una trama TCP conocidas. Repetir con geocodificación y correo no disponibles.

**Criterio.** Registrar por separado inicio del proceso, disponibilidad de la API, acceso a la base y recepción TCP. Cada fallo debe producir el resultado documentado para esa dependencia. Antes de operar varias réplicas, repetir cambios de rol, revocación, orden de puntos y avisos entre instancias. D10 permanece abierto para coordinación distribuida y comprobaciones de disponibilidad.

### 4.7 Usabilidad y compatibilidad de salida

**Prioridad alta · [RNF-USA-001 a RNF-USA-005](../catalogo-requisitos.md#usabilidad-y-compatibilidad-de-salida).** Como ensayo inicial propuesto, ejecutar registro, invitación, chat y consulta de una ficha a 360 y 1.280 píxeles de ancho. Repetir con teclado y comprobar foco, etiquetas y recuperación de errores. Incluir una posición antigua y un informe con «Muñeca» y «Bogotá».

**Criterio propuesto.** Completar las cuatro tareas en ambos tamaños sin perder acciones. Identificar la hora y procedencia de cada posición mostrada. Conservar los dos textos en CSV y PDF. El PDF actual sustituye caracteres no ASCII. B11 y D11 requieren seguimiento. La evaluación de accesibilidad y los navegadores admitidos necesitan acuerdo y evidencia específica.

### 4.8 Mantenibilidad y verificación

**Prioridad alta · [RNF-MAN-001 a RNF-MAN-005](../catalogo-requisitos.md#mantenibilidad-y-verificación).** Ante un cambio de contrato, contrastar controlador, objeto de respuesta, regla del servicio, consulta, matriz de API, requisito y prueba. Aplicar la misma revisión cuando dos formatos de entrada, como JSON y multipart, compartan método HTTP y ruta.

**Criterio.** Cada operación modificada debe tener requisito identificable y prueba positiva y negativa o una brecha explícita con responsable. Conservar los identificadores, justificar los cambios incompatibles y registrar el resultado de revisar dependencias. La política de compatibilidad y la frecuencia de revisión requieren aprobación.

## 5. Verificación y aceptación de la versión

### 5.1 Evidencia mínima por escenario

Cada registro de ejecución debe indicar la revisión de código, entorno, datos sintéticos, rol y relaciones de la cuenta, precondiciones, pasos, resultado esperado, resultado observado y enlace a evidencia depurada. En concurrencia debe incluir el estado confirmado en la base. En rendimiento debe incluir la distribución de latencias, volumen y errores. Se registra cada resultado como **cumple**, **incumple**, **bloqueado** o **sin ejecutar**.

En una prueba de CU-09, una persona con rol `WALKER` solicita una ficha a la hora exacta de vencimiento. [RF-PSE-007](../catalogo-requisitos.md#ejecución-de-paseos) y RNF-SEG-002 determinan el acceso. La [operación de consulta](../matriz-trazabilidad-api.md#walkpetaccesscontroller) debe devolver `403` sin datos de la mascota. T30 aporta casos del servicio y T33 comprueba la limpieza en el panel. Se deben registrar por separado el resultado de la API y el del navegador.

### 5.2 Decisiones para la revisión

| Responsable propuesto | Decisiones | Evidencia para resolverlas |
| --- | --- | --- |
| Producto y seguridad | D01, D03, D04 y D06. Membresías, datos visibles, contactos y política de alertas. | Matriz de permisos aplicada a listas, detalle, chat, suscripciones y avisos. |
| Producto y operaciones comerciales | D02 y D05. Origen del plan, cupos, cambios de plan, cancelación y perfiles inactivos. | Ejemplos de cada transición con su efecto sobre los recursos existentes. |
| Ingeniería y operación | D07, D09 y D10. Validez de tramas, objetivos de servicio y número de instancias. | Resultados de carga, saturación, apagado y restauración con sus límites. |
| Producto y gestión de datos | D08, D11 y D12. Conservación, cobertura geográfica, idioma y eliminación. | Política acordada, informes de muestra y pruebas de borrado con relaciones activas. |

### 5.3 Cierre propuesto

Producto valida los resultados esperados y las excepciones. Ingeniería y pruebas contrastan la ejecución con el [registro de revisiones](../../REVISION_FUNCIONALIDADES.md) y el [plan de regresión](../plan-revision-codigo.md). Operación documenta los límites medidos y la recuperación. Toda excepción de prioridad crítica debe identificar el riesgo, la persona responsable de aceptarlo y la fecha de revisión. Ningún criterio sin ejecutar se contabiliza como superado.

La revisión de esta edición es documental. Los cambios de código posteriores a `62bb198`, las pruebas en dispositivos reales, el rendimiento productivo y la entrega efectiva de cada proveedor requieren evidencia de su propia versión.
