# Arquitectura de software de FiruApp

**FIR-ARQ · 1.0-rc.1 · 25 de diciembre de 2026 · Para revisión**

FiruApp opera como una aplicación Spring Boot que reúne la API, el panel estático y la recepción TCP de posiciones. Los servicios comparten PostgreSQL con PostGIS. Las colas de trabajo, los bloqueos de ingesta, las cachés y el distribuidor de alertas en tiempo real viven en cada proceso. Esta distinción determina qué se conserva tras un reinicio y qué hace falta resolver antes de aumentar el número de réplicas.

La descripción corresponde a la [revisión publicada 62bb198](https://github.com/danielcontrerasm/firuappbe/tree/62bb198). Los enlaces al código son relativos al repositorio. Para repetir la revisión se debe abrir esa versión. Las propuestas, los riesgos y las pruebas pendientes se identifican por separado. Los valores de configuración son los predeterminados del código. El entorno desplegado puede sustituirlos.

| Lector | Pregunta | Vista |
| --- | --- | --- |
| Producto y diseño | ¿Qué recorridos ofrece el sistema y qué depende de terceros? | [Contexto](#1-contexto-y-límites) y [requisitos](requisitos.md) |
| Desarrollo e integración | ¿Dónde se aplica cada regla y qué cambio es atómico? | [Componentes](#2-componentes-y-responsabilidades), [transacciones](#3-ejecución-y-transacciones) y [diagramas de comportamiento](diagramas.md) |
| Datos y calidad | ¿Qué información se persiste y qué invariantes puede exigir la base? | [Modelo de datos](#4-modelo-de-datos) y [modelo del dominio](#5-modelo-del-dominio) |
| Seguridad y operaciones | ¿Qué se expone, qué puede fallar y cómo detectarlo? | [Despliegue](#6-despliegue-y-operación), [seguridad](#7-seguridad-y-privacidad) y [decisiones](#8-decisiones-y-alternativas) |

La separación entre interesados, preguntas, vistas y decisiones toma como guía la descripción pública de [ISO/IEC/IEEE 42010:2022](https://www.iso.org/standard/74393.html). La notación de componentes, clases y despliegue sigue la referencia de [OMG UML 2.5.1](https://www.omg.org/spec/UML/2.5.1/). La vista de contexto resume interacciones. Las tres vistas entidad–relación usan pata de cuervo. Las fuentes editables están en [uml](uml/).

## 1. Contexto y límites

![Contexto de FiruApp con personas, clientes, rastreador y proveedores](figuras/01-contexto.svg)

El panel incluido sirve a dueños, cuidadores, voluntarios, paseadores y administradores. Son funciones en un recorrido. Una misma cuenta puede participar en varios. Los roles persistidos son `USER`, `WALKER` y `ADMIN`. La propiedad de una mascota, una invitación vigente y la pertenencia a un grupo se resuelven a partir de relaciones adicionales.

| Interfaz | Contrato observable | Límite de responsabilidad |
| --- | --- | --- |
| Aplicaciones cliente | REST bajo `/api`, JSON, formularios multipart y descargas CSV/PDF | El [panel estático](../../src/main/resources/static/app.js) sondea datos de sesión cada 15 segundos. Un cliente externo puede consumir las operaciones que el panel aún no expone. |
| Dispositivos | TCP con detección de JT/T 808, V41, tramas ASCII y Topin | El [servidor GPS](../../src/main/java/com/example/pettracker/gps/GpsTcpServer.java) administra las conexiones. La posición queda sujeta a identificación, validación temporal y orden. |
| Alertas | STOMP con SockJS en `/ws`, destino `/topic/alerts/{ownerId}` | El distribuidor es local. La consulta de alertas abiertas por HTTP usa los registros persistidos. Véase el riesgo B09. |
| Mensajería | SMTP o API de Gmail para correo, Twilio para SMS y WhatsApp opcional | Una respuesta satisfactoria del proveedor acredita la recepción de la solicitud. La entrega al destinatario requiere comprobación adicional. |
| Geocodificación | Consulta configurable a Nominatim | Se intercambian coordenadas para resolver ubicación descriptiva. Una consulta lenta puede afectar al tiempo de respuesta. |

La frontera incluye el backend y los recursos estáticos que empaqueta. El cliente React, el firmware del collar, la infraestructura de los proveedores y TransitGPS tienen ciclos de vida independientes. El esquema conserva definiciones heredadas `transit_*`. El backend no ofrece controladores de transporte. Pagos, liquidaciones a paseadores y garantías comerciales quedan fuera.

## 2. Componentes y responsabilidades

![Dependencias principales entre entradas HTTP y TCP, servicios, persistencia y mensajería](figuras/02-componentes.svg)

Las flechas discontinuas indican dependencias de uso entre responsabilidades lógicas. Todos los componentes internos se empaquetan juntos. El diagrama omite dependencias transversales repetidas, como reloj, autorización, métricas y caché. Las rutas se agrupan por controlador en la [matriz de 87 operaciones HTTP](../matriz-trazabilidad-api.md).

| Casos | Responsable principal | Decisión que centraliza |
| --- | --- | --- |
| CU-01, CU-11 | [Autenticación](../../src/main/java/com/example/pettracker/controller/AuthController.java), [planes](../../src/main/java/com/example/pettracker/service/PlanPolicy.java) y [métricas](../../src/main/java/com/example/pettracker/service/AdminMetricsService.java) | Verificación de correo, sesión JWT, límites por plan y acceso operativo. |
| CU-02, CU-10 | [PetService](../../src/main/java/com/example/pettracker/service/PetService.java) y [LocationService](../../src/main/java/com/example/pettracker/service/LocationService.java) | Propiedad, edición, historial, interpretación de fechas y exportación. El cálculo de distancia semanal tiene una fuente propia. |
| CU-03 | [PetAccessService](../../src/main/java/com/example/pettracker/service/PetAccessService.java) y [TemporaryPetAccessService](../../src/main/java/com/example/pettracker/service/TemporaryPetAccessService.java) | Acceso permanente, aceptación, horario, vigencia y permisos independientes de ubicación, alertas e historial. |
| CU-04, CU-05 | [GpsIngestionService](../../src/main/java/com/example/pettracker/service/GpsIngestionService.java) y [GeofencingService](../../src/main/java/com/example/pettracker/service/GeofencingService.java) | Orden de llegada, validación, origen, persistencia, geometría y condición de salida. |
| CU-06, CU-07 | [VolunteerService](../../src/main/java/com/example/pettracker/service/VolunteerService.java) y [SearchGroupChatService](../../src/main/java/com/example/pettracker/service/SearchGroupChatService.java) | Cambios de grupo y membresía, reingreso, lectores autorizados, paginación y cierre de escritura. |
| CU-08 | [PetWalkService](../../src/main/java/com/example/pettracker/service/PetWalkService.java) | Estado de la mascota, inicio y cierre directos, ruta del collar e historial por permisos. |
| CU-09 | [WalkerMarketplaceService](../../src/main/java/com/example/pettracker/service/WalkerMarketplaceService.java) y [WalkPetAccessService](../../src/main/java/com/example/pettracker/service/WalkPetAccessService.java) | Oferta, reserva, confirmación, ejecución y acceso limitado a la ficha. |
| CU-12 | [NotificationService](../../src/main/java/com/example/pettracker/service/NotificationService.java) y [VolunteerNotificationService](../../src/main/java/com/example/pettracker/service/VolunteerNotificationService.java) | Selección de canales, envío al dueño y agrupación de destinatarios por usuario para un evento de mascota. |

Los controladores reciben parámetros y devuelven DTO o archivos. Los servicios aplican las decisiones de acceso y coordinan los [repositorios JPA](../../src/main/java/com/example/pettracker/repository/). Hibernate opera con `open-in-view=false`. Los datos necesarios deben estar disponibles al construir la respuesta. Las lecturas operativas de PostgreSQL usan también `JdbcTemplate`.

## 3. Ejecución y transacciones

### 3.1 Recepción de posiciones

1. Netty detecta el protocolo y decodifica la trama. Cuando la admisión necesita resolver un terminal ausente de la caché, la consulta se delega al ejecutor de búsqueda. Se evita esperar por JDBC en el hilo que atiende el canal.
2. El servicio coloca las posiciones en orden de llegada por terminal. Varios terminales pueden progresar a la vez. Un bloqueo local por mascota protege la comparación y la escritura cuando dos terminales llegan a apuntar a la misma mascota.
3. La zona del dispositivo se convierte mediante el reloj de la aplicación. La validación predeterminada admite hasta diez minutos de antigüedad y cinco de adelanto. Se descartan posiciones inválidas y marcas de tiempo iguales o anteriores a la última posición del collar.
4. En el puerto compartido, los protocolos con acuse de posición permiten un ACK positivo tras persistir o descartar deliberadamente una posición inválida. Un fallo de infraestructura o la saturación de ingesta impiden el ACK positivo. Un terminal desconocido sigue su regla de admisión. El servidor de diagnóstico Topin tiene comportamiento propio.
5. Tras guardar una posición del collar, el servicio solicita la evaluación de zonas. Si el ejecutor rechaza el trabajo, una cola en memoria admite hasta 1.000 reintentos pendientes y se revisa cada segundo en lotes de hasta 100. El rechazo de esa evaluación no revierte la posición. Un reinicio o un desbordamiento puede dejarla sin evaluar.

**Ubicación manual.** El controlador HTTP valida el acceso y persiste en una llamada transaccional síncrona. Una fecha futura produce 400. La evaluación se solicita dentro de esa llamada. El reintento de entrega al ejecutor descrito para el collar pertenece a la ruta de dispositivos. Las filas manuales quedan fuera del control de orden y de la ruta de paseo directo.

**Geocercas.** Al crear una zona se consulta la posición más reciente. Cambiar `enabled` afecta a la siguiente evaluación. Hay salida si existe al menos una zona habilitada y ninguna contiene el punto. El círculo incluye su borde. El polígono usa `contains` de JTS, que excluye el borde. Dos posiciones sucesivas fuera de zona pueden producir dos alertas. La agrupación de destinatarios por evento no suprime esos eventos sucesivos.

### 3.2 Operaciones concurrentes y repeticiones

| Operación | Mecanismo | Resultado esperado y verificación |
| --- | --- | --- |
| Crear grupo | La transacción bloquea la fila del creador antes de contar grupos. | Una creación que exceda la cuota devuelve 403. Probar el último cupo con dos sesiones. RNF-DAT-002. |
| Unirse o solicitar reingreso | Bloqueo del grupo y unicidad de la pareja usuario–grupo. Solo cabe una solicitud pendiente por membresía. | Una activación crea o reactiva la membresía. Un reintento activo devuelve 200. Una expulsión deriva a 202 y conserva el mismo ID pendiente. B02. |
| Publicar mientras se cierra un grupo | El envío toma el bloqueo del grupo antes de comprobar permiso y estado. La lectura de la última página usa `REPEATABLE_READ` para contar y recuperar con la misma instantánea. | Si el cierre se confirma primero, el envío autorizado recibe 409. El historial sigue disponible para los lectores válidos. T25. |
| Iniciar dos paseos para una mascota | La reserva bloquea la solicitud y luego la mascota. El inicio directo bloquea la mascota. | Si ya hay paseo, el inicio directo lo devuelve. Otra reserva recibe 409. Repetir la misma reserva en curso devuelve su paseo. T28 cubre dos inicios directos. La combinación mixta queda en B07. |
| Cancelar, terminar o añadir una posición del paseador | Cada escritura bloquea la solicitud de la reserva. Cierre y cancelación sincronizan los dos registros en una transacción. | Una posición posterior al estado terminal se rechaza. Repetir una finalización completada conserva la fecha. Verificar las carreras de B07. |
| Avisar de un cambio de membresía | Los cinco receptores de eventos de grupo se ejecutan después de confirmar la transacción, en una nueva transacción de lectura. | Un cambio revertido no debe generar aviso. Una caída posterior a la confirmación puede perder el envío. B05 y RNF-CON-003. |

El bloqueo de cuota de grupos no se extiende automáticamente a geocercas o accesos permanentes. Esos servicios cuentan registros antes de insertar. Para confirmar atomicidad hay que ejecutar altas simultáneas con una plaza disponible y comprobar la cantidad final, además del estado HTTP.

### 3.3 Recursos compartidos

Valores de [application.yml](../../src/main/resources/application.yml) y [AlertConfig](../../src/main/java/com/example/pettracker/config/AlertConfig.java) por instancia.

| Recurso | Configuración inicial | Implicación |
| --- | --- | --- |
| Tomcat y HikariCP | Hasta 200 hilos HTTP y 20 conexiones de base de datos | El acceso SQL compite con la ingesta, las alertas y los procesos programados. |
| Búsquedas de terminal | 2 a 4 hilos, cola de 1.000 tareas | Una búsqueda lenta consume capacidad separada de la recepción TCP. |
| Ingesta directa | 2 a 4 hilos, cola del ejecutor de 500 tareas | Con estos valores, el control de admisión cuenta hasta 504 posiciones entre pendientes y en curso. |
| Cola opcional de ingesta | Desactivada, capacidad de 10.000 posiciones, un consumidor | Al activarla, el apagado intenta vaciarla hasta 30 segundos. Sus datos residen en memoria. |
| Evaluación de zonas | Desde un hilo por procesador visible hasta dos adicionales, cola de 200 | La cola de reintento del collar es independiente. |
| Notificaciones | 3 a 6 hilos, cola de 50 | Los avisos asíncronos comparten capacidad. La verificación de cuenta y la invitación llaman al proveedor de correo de manera síncrona. |

Las cachés Caffeine son locales. La identidad por correo tiene una vigencia predeterminada de cinco minutos. Las entradas de terminal conocido duran 24 horas y las negativas un minuto. Al repartir tráfico se deben verificar la invalidación de identidad y la reasignación del collar en todas las instancias. El [análisis de rendimiento](rendimiento.md) desarrolla la medición de latencia y el coste de consultas.

## 4. Modelo de datos

El conjunto de vistas cubre las 17 [entidades JPA](../../src/main/java/com/example/pettracker/entity/) activas. Se repiten `users` y `pet` como puntos de unión. Las vistas muestran atributos seleccionados y todas las claves de asociación. El [SQL de arranque](../../src/main/resources/schema.sql) crea parte del esquema y modifica tablas preexistentes. Las relaciones de esas tablas se interpretan según el mapeo JPA. El catálogo físico de cada instalación debe confirmar sus restricciones.

**Lectura de las figuras.** PK indica clave primaria, FK referencia y UQ unicidad individual. El asterisco identifica columnas obligatorias según el contrato mostrado. Un círculo permite cero, una barra indica uno y la pata de cuervo indica varios. Las restricciones compuestas y parciales figuran en el texto. La opcionalidad física puede ser más amplia que la permitida por el servicio.

### 4.1 Identidad, acceso y seguimiento

![Entidades de cuentas, mascotas, permisos, localizaciones, geocercas y alertas](figuras/04a-datos.svg)

- El índice sobre `lower(email)` exige unicidad sin distinguir mayúsculas. `email_verification_token.user_id` y `token_hash` son únicos. Un reenvío sustituye el token anterior.
- El índice de `pet.terminal_id` es único para valores presentes. La entidad declara único el IMEI. El script aporta sobre IMEI un índice de búsqueda ordinario, por lo que conviene confirmar la restricción en bases heredadas.
- `pet_authorized_users` admite una fila por pareja mascota–usuario. Varias invitaciones temporales pueden coexistir. Cada una exige aceptación, vigencia, ausencia de revocación y, si corresponde, una franja recurrente válida.
- `location.tracker_recorded` distingue el collar de las filas manuales e históricas sin origen conocido. Un índice parcial facilita localizar la última marca del collar. Las zonas circulares usan centro y radio en metros. Las poligonales usan `geometry(Polygon,4326)`. La entrada de cada vértice es latitud y longitud, mientras que JTS recibe longitud como X y latitud como Y.
- Las alertas enlazan con la mascota. La tabla no exige una referencia a una zona concreta. Desactivar una zona preserva la geometría y consume cuota.

### 4.2 Búsqueda y colaboración

![Modelo de grupo, voluntariado, solicitudes de reingreso y mensajes](figuras/04b-datos.svg)

El índice `uk_volunteer_user_search_group` conserva una única membresía por pareja. La salida voluntaria y la revocación se distinguen por `revoked`. El índice `uk_volunteer_rejoin_pending` permite múltiples decisiones históricas y una única solicitud pendiente por membresía. La base referencia por separado al grupo y al voluntario. El servicio debe comprobar que ambos corresponden al mismo caso.

Durante la actualización se consolidan duplicados y se restaura la membresía activa del creador. El historial de chat se ordena por fecha e ID para desempatar. Cerrar un grupo conserva sus mensajes y sigue consumiendo cuota de creación.

### 4.3 Reservas y paseos

![Relaciones entre perfil de paseador, solicitud, mensajes, paseo y posiciones](figuras/04c-datos.svg)

Un perfil pertenece a una única cuenta. La solicitud identifica al dueño y al perfil, y puede omitir la mascota. La columna única y anulable `dog_walks.walk_request_id` permite un paseo por reserva y múltiples paseos directos sin reserva. Los directos identifican a quien inició mediante `started_by_id`. El índice `idx_one_active_direct_walk_per_pet` solo cubre filas con iniciador y estado `IN_PROGRESS`. La exclusión entre modalidades depende además del bloqueo de mascota.

La ejecución de una reserva antigua puede tener estado aceptado sin `owner_confirmed_at`. La migración no inventa consentimiento. Para habilitar la consulta de ficha se necesita una confirmación del dueño antes del inicio. El estado de la solicitud por sí solo es insuficiente.

## 5. Modelo del dominio

![Clases de dominio para identidad, concesiones de acceso y modalidades de paseo](figuras/05-dominio.svg)

La figura selecciona las asociaciones que explican la procedencia de las coordenadas. La multiplicidad se lee en el extremo de la clase referenciada. La ruta marcada con `/` es un valor derivado que calcula el servicio. No existe una clave foránea de `location` a `dog_walks`.

| Consulta | Fuente y alcance temporal | Autorización |
| --- | --- | --- |
| Ruta directa en curso | Posiciones del collar desde el inicio hasta ahora. | La ubicación habilita puntos en vivo. Sin historial se recorta el intervalo según la aceptación y el horario vigente de la invitación. Con acceso a la mascota pero sin ubicación se devuelven metadatos y una lista vacía. |
| Ruta directa finalizada | Posiciones del collar entre inicio y finalización, ordenadas por fecha e ID. | Historial permitido y fecha de inicio dentro de la ventana del plan de quien consulta. |
| Ficha para el paseador | Última posición del collar desde el comienzo de la ventana autorizada hasta ahora. Puede ser nula. | Solo el `WALKER` asignado. Solicitud y paseo en curso con mascota, dueño y perfil coincidentes y confirmación registrada. |
| Mapa de reserva y distancia semanal | `dog_walk_positions` almacena los puntos enviados por el paseador. El [cálculo semanal](../../src/main/java/com/example/pettracker/service/PetWalkDistanceService.java) suma tramos del mismo paseo. | La reserva controla la escritura de posiciones. Los permisos de consulta del resumen semanal se deben contrastar con B03. |

La ficha está disponible desde el último de tres instantes, la confirmación del dueño, el inicio previsto y el real. Vence al sumar la duración al primero de los dos inicios. Si no hay inicio previsto se usa el real. Si hay mascota y falta duración se usan 60 minutos. El límite final queda excluido. Una reserva prevista para las 10:00 que empieza a las 10:15 con confirmación previa y duración de 60 minutos habilita la ficha durante 45 minutos, salvo que se cancele o termine antes.

`Location.timestamp` usa hora local sin desplazamiento. `DogWalk.startedAt` y `completedAt` representan instantes. El reloj de aplicación usa `America/Bogota` de forma predeterminada. Cuando una zona configurada presenta una hora local ambigua o inexistente, las consultas de ruta directa y ficha descartan los puntos que no pueden situar de forma inequívoca. Véase RNF-DAT-004.

## 6. Despliegue y operación

![Nodos de navegador, dispositivo GPS, contenedor, base de datos y servicios externos](figuras/03-despliegue.svg)

La figura representa una instancia de referencia. El [Dockerfile](../../Dockerfile) compila con Gradle y JDK 21, empaqueta el JAR ejecutable y lo inicia con JRE 21. [Railway](../../railway.json) usa esa imagen y permite hasta diez reintentos por fallo. El contenedor declara `EXPOSE 8080`. La publicación del puerto TCP de dispositivos se configura por separado y requiere comprobar la conectividad desde un rastreador.

Para desarrollo, [Docker Compose](../../docker-compose.yml) inicia PostgreSQL 15 con PostGIS 3.3 y Redis 7.2. La aplicación se inicia aparte en la configuración activa. Redis y Kafka quedan fuera del recorrido predeterminado de persistencia.

### 6.1 Arranque y actualización

1. Comprobar el destino de la conexión y un respaldo recuperable. El entorno necesita las tablas base de identidad, mascotas, seguimiento, grupos y voluntariado. Habilitar PostGIS en una base vacía resulta insuficiente.
2. Spring aplica `schema.sql` con inicialización `always` y tolerancia a errores habilitada de forma predeterminada. Hibernate usa `validate`. Revisar los errores del script y comprobar explícitamente índices parciales y restricciones, incluso si arranca el proceso.
3. El servicio calienta la caché de terminales. La recepción TCP se enlaza durante `ApplicationReadyEvent`. Verificar por separado una petición autenticada, una consulta de datos y la recepción de una trama de prueba. El éxito de HTTP por sí solo no demuestra disponibilidad del puerto GPS.
4. Controlar `DEMO_WALKERS_ENABLED` y `DEMO_GPS_ENABLED` por entorno. La creación de cuentas de demostración está activa por defecto y la simulación GPS está desactivada. Para publicar un entorno real se recomienda desactivar ambas y revisar las cuentas preexistentes.

**Evolución propuesta.** Mantener una versión inicial reproducible y migraciones ordenadas. Antes de sustituir el arranque actual, probar restauración, actualización desde una copia representativa, integridad de relaciones y compatibilidad con la versión que se usaría para revertir. Un regreso a una versión que exige reserva en cada paseo puede fallar si ya existen paseos directos. RNF-DAT-007 y RNF-CON-005.

### 6.2 Detección de fallos

`GET /api/admin/metrics` ofrece una instantánea. Los contadores HTTP y GPS dependen del proceso. Las transacciones y conexiones de PostgreSQL provienen de `pg_stat_database` y `pg_stat_activity`. Las conexiones prestadas y las esperas del grupo Hikari se miden en la instancia. Comparar deltas del mismo origen y registrar reinicios evita atribuir a una petición cambios acumulados de toda la base.

| Señal | Lectura inicial | Comprobación |
| --- | --- | --- |
| Aumentan los rechazos GPS | Puede haber posiciones inválidas, terminales desconocidos o duplicados. | Contrastar zona horaria, identificador y última marca del collar con una muestra de prueba. |
| Aumentan los fallos o descartes | Puede faltar capacidad de ejecución o acceso a la base. | Correlacionar profundidad de cola, espera de conexiones y errores SQL. Los descartes ya se incluyen entre los fallos. |
| Se guarda una posición y falta una alerta | El acuse de posición y la alerta pertenecen a etapas distintas. | Revisar zonas habilitadas, geometría, saturación del ejecutor y registros de desbordamiento del reintento. |
| La cuenta queda sin verificar | El envío puede fallar aunque se cree la cuenta. | Revisar `emailSent`, URL pública, proveedor elegido y resultado del reenvío. Usar una cuenta de prueba controlada. |

No hay evidencia en esta línea base de una serie histórica de métricas ni de un ensayo de recuperación que acredite objetivos de disponibilidad. La validación operativa debe incluir corte abrupto, apagado ordenado, recuperación desde respaldo y tiempos de reposición.

## 7. Seguridad y privacidad

[Spring Security](../../src/main/java/com/example/pettracker/security/SecurityConfig.java) valida el JWT de las operaciones protegidas y exige `ADMIN` en `/api/admin/**`. Los recursos estáticos declarados, autenticación, aceptación de invitaciones, catálogo público, postulaciones de paseadores, `/ws/**` y `/error` admiten acceso HTTP sin sesión. La aceptación exige el token de invitación. El servicio que realiza cada acción decide si el usuario está autorizado sobre el recurso específico.

Los controles siguientes distinguen funcionamiento observado y comprobaciones necesarias antes de exponer datos reales.

| Superficie | Evidencia y riesgo | Criterio de revisión |
| --- | --- | --- |
| Identidad y secretos | BCrypt protege las contraseñas almacenadas. En Railway, el [validador](../../src/main/java/com/example/pettracker/config/RailwayDeploymentValidator.java) rechaza el secreto JWT de desarrollo. El navegador guarda el JWT en `localStorage`. | Inyectar secretos por entorno, comprobar origen permitido y definir revocación. El cierre local de sesión no invalida un JWT ya emitido. RNF-SEG-003 a 005 y 011. |
| Ubicación y permisos | B03 y B04 documentan diferencias entre ubicación, historial, datos derivados y listados agregados. | Probar cada combinación con dos mascotas, invitación vencida y cuenta ajena. Verificar también barrio, distancia, imágenes y descargas. |
| Suscripciones | [WebSocketConfig](../../src/main/java/com/example/pettracker/config/WebSocketConfig.java) permite cualquier origen en `/ws`. La línea base no acredita autorización por titular al suscribirse. | Tratar B09 como riesgo prioritario. Exigir autorización por destino y demostrar que una cuenta ajena o anónima no recibe alertas. RNF-SEG-006. |
| Enlaces y correo | Los enlaces de verificación e invitación dependen de `APP_VERIFICATION_BASE_URL`. El alta de una invitación no confirma su entrega. | Revisar caducidad, uso único y tratamiento de errores. No registrar tokens, credenciales ni contenido de mensajes. B13. |
| Dispositivos y registros | La asociación con el terminal identifica la mascota. Algunos registros de rechazo contienen identificadores y coordenadas. | Revisar transporte, protección del canal, minimización de datos y acceso a registros. RNF-SEG-013 y RNF-OBS-004. |

Los GET de paseo directo y de ficha de reserva envían `Cache-Control: no-store`. El panel descarta respuestas tardías tras cambiar de sesión o solicitud y limpia la ficha al vencer el acceso. Estas defensas complementan la comprobación del permiso en cada lectura.

## 8. Decisiones y alternativas

El cuadro reconstruye las decisiones visibles en el código. Las condiciones de revisión son propuestas de ingeniería y requieren medición antes de autorizar una migración.

| ID | Elección vigente y beneficio | Alternativa y coste | Cuándo reconsiderar |
| --- | --- | --- | --- |
| ARQ-01 | Aplicación única con API e ingesta. Comparte reglas, despliegue y transacciones locales. | Separar receptores TCP permite escalar por carga, pero introduce transporte, partición por terminal y consistencia entre servicios. | Si las ráfagas GPS degradan la API aun con ejecutores separados. RNF-OPE-004. |
| ARQ-02 | PostgreSQL con PostGIS y evaluación geométrica en Java. La base conserva relaciones y geometrías, y el servicio decide sobre pocas zonas por mascota. | Evaluar en SQL espacial puede reducir transferencia en consultas masivas. Exige medir CPU de base, selectividad y equivalencia en los bordes. | Si crece el número de zonas candidatas o se añaden consultas por proximidad. D06. |
| ARQ-03 | Bloqueos pesimistas sobre grupo, solicitud o mascota. Permiten decidir sobre el estado vigente dentro de una transacción. | Versionado optimista reduce esperas cuando hay poca contención. Requiere tratar conflictos y repetir la decisión sin duplicar eventos. | Si las mediciones muestran esperas largas sobre los mismos recursos. RNF-DAT-001 a 003. |
| ARQ-04 | Eventos y reintentos en memoria. Reducen la dependencia operativa de una cola externa. | Un registro transaccional de eventos pendientes y consumidores idempotentes permite recuperar trabajo tras reinicios. Añade almacenamiento, control de reintentos y limpieza. | Si se exige entrega recuperable de alertas o se observan pérdidas en cortes. RNF-CON-002 y 003. |
| ARQ-05 | Reconstrucción de la ruta directa por mascota y tiempo. Reutiliza las posiciones del collar y evita copiarlas. | Materializar puntos por sesión simplifica lecturas reiteradas. Aumenta escrituras y exige decidir cómo corregir posiciones tardías y permisos. | Si el volumen de una sesión supera el presupuesto acordado de memoria o latencia. B10. |

Para evaluar una segunda réplica se debe comprobar orden por terminal, exclusión por mascota, invalidación de cachés, ejecución de tareas programadas y distribución de alertas entre nodos. Un JWT que puede validarse sin sesión HTTP no resuelve estos aspectos de estado compartido.

## 9. Evidencia y mantenimiento

El [catálogo](../catalogo-requisitos.md) conserva las definiciones de RF y RNF, las decisiones D, las brechas B y el [inventario de pruebas T](../catalogo-requisitos.md#inventario-de-pruebas-existentes). Los casos de uso y los criterios de aceptación se mantienen en [requisitos](requisitos.md). Para contrastar el modelo con el código, la revisión puede empezar por estas pruebas.

| Vistas | Pruebas de referencia | Alcance pendiente |
| --- | --- | --- |
| GPS y zonas | T11–T17, T19–T22 y T31 | Hardware físico, carga sostenida, varias réplicas y desbordamientos. |
| Grupos y chat | T04, T18, T23–T27 | Carreras de reingreso, cierre y publicación en PostgreSQL. |
| Paseos y acceso | T28–T30 y T33 | Competencia entre modalidades, expiración durante el recorrido y migración desde reservas antiguas. |
| Avisos | T06, T07, T26 y T32 | Entrega efectiva a proveedores, recuperación y autorización del canal STOMP. |

La existencia de una prueba no acredita su ejecución en un despliegue concreto. Consultar el [registro de verificaciones](../../REVISION_FUNCIONALIDADES.md) para distinguir resultados de trabajo pendiente. Ante un cambio de contrato, modelo o despliegue, revisar la matriz de API, la sección afectada y la fuente del diagrama correspondiente antes de publicar una nueva versión.
