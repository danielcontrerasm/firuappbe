# Modelos de comportamiento de FiruApp

**FIR-MOD · 1.0-rc.1 · 25 de diciembre de 2026 · Para revisión**

Los diagramas muestran cómo se ejecutan los [casos de uso](requisitos.md#3-requisitos-funcionales-por-caso-de-uso) de la revisión `62bb198`. Las vistas estáticas y los modelos de datos están en [arquitectura](arquitectura.md). Los mensajes de las secuencias se abrevian para que pueda seguirse la interacción. La [matriz de API](../matriz-trazabilidad-api.md) conserva los métodos y las rutas completas.

## Guía de lectura

La referencia de notación es [OMG UML 2.5.1](https://www.omg.org/spec/UML/2.5.1/). En una vista de casos de uso, el actor representa un papel externo y la elipse representa su objetivo. Las asociaciones indican participación. El orden de ejecución se lee en las secuencias, de arriba abajo. Las llamadas asíncronas permiten que el emisor continúe. Las respuestas se dibujan con línea discontinua. Se omiten retornos intermedios sin datos relevantes.

| Vista | Pregunta que responde | Convención revisada |
| --- | --- | --- |
| [01 · Contexto](arquitectura.md#1-contexto-y-límites) | ¿Con quién intercambia información la aplicación? | Vista informal de actores, servicios e interfaces. |
| [02 · Componentes](arquitectura.md#2-componentes-y-responsabilidades) | ¿Qué unidades dependen de otras? | Dependencia UML desde quien usa hacia el proveedor. No indica el orden de las llamadas. |
| [03 · Despliegue](arquitectura.md#6-despliegue-y-operación) | ¿Qué se instala y dónde se ejecuta? | Nodos, entornos, artefactos y canales de comunicación. |
| [04a–04c · Datos](arquitectura.md#4-modelo-de-datos) | ¿Qué se persiste y qué relaciones son opcionales? | Modelo entidad–relación, pata de cuervo. La clave foránea se interpreta junto con su nulabilidad y unicidad. |
| [05 · Clases](arquitectura.md#5-modelo-del-dominio) | ¿Cómo se relacionan los objetos de un paseo? | Clases, atributos, operación, asociaciones y multiplicidades UML. |
| 06a–06c · Casos de uso | ¿Quién persigue cada objetivo? | Actores externos al límite de FiruApp. Una cuenta puede ejercer varios papeles. |
| 07–12 · Secuencias | ¿Dónde se toma la decisión y qué recibe el cliente? | Participantes, mensajes y fragmentos alternativos u opcionales. |
| 13–14 · Actividades | ¿Qué condición habilita cada resultado? | Inicio, acciones, decisiones, guardas, reunión de caminos y final. |
| 15 · Flujo operativo | ¿Cómo se investiga una posición ausente? | Procedimiento de diagnóstico propuesto, representado con símbolos de actividad. |
| 16–17 · Estados | ¿Qué transición admite cada objeto? | Origen, evento, guarda entre corchetes cuando procede y destino. |

Las figuras 01, 04 y 15 son vistas complementarias. La revisión de notación y coherencia con los servicios no constituye certificación UML. Los colores ayudan a distinguir elementos, sin aportar reglas adicionales.

## Casos de uso

### 06a · Cuidado y seguimiento

![Actores que intervienen en las cuentas, mascotas, ubicaciones, zonas y paseos directos](figuras/06a-cuidado.svg)

El cuidador acepta la invitación del dueño. Puede iniciar un paseo directo durante la vigencia del permiso, incluso cuando no puede ver la ruta. La consulta de puntos en vivo depende del permiso de ubicación. La ruta terminada exige historial y está sujeta al plan del lector. Un usuario con acceso permanente también puede consultar datos según el recurso. Compartir una mascota de forma permanente no confiere los controles de un paseo directo.

### 06b · Búsqueda y contratación

![Objetivos del dueño, del voluntario, del creador y del paseador](figuras/06b-comunidad.svg)

Los objetivos de una misma familia de requisitos conservan su código CU. Crear un grupo y decidir un reingreso pertenecen a CU-06. Una persona puede ser dueña de la mascota sin haber creado el grupo. En CU-09, confirmar corresponde al propietario de la solicitud y consultar la ficha durante el paseo corresponde al paseador asignado.

### 06c · Administración y comunicaciones

![Administración de planes, perfiles y métricas, con canales y destinatarios de avisos](figuras/06c-operacion.svg)

Las operaciones administrativas requieren el rol ADMIN. El canal depende del evento, los datos del destinatario y la configuración. El proveedor de correo ejecuta el transporte seleccionado. No se presupone la entrega al buzón ni el envío por todos los canales para cada evento.

## Secuencias de interacción

### 07 · Verificar una cuenta

![Registro, reenvío opcional, consumo del enlace y autenticación](figuras/07-cuenta.svg)

**CU-01 y CU-12.** El alta y el envío tienen resultados distintos. Ante un 201 con `emailSent=false`, el usuario solicita otro enlace. Repetir el alta con el mismo correo intenta crear un duplicado. El reenvío sustituye el token anterior. El enlace de aceptación de un cuidador pertenece a CU-03 y no se intercambia con el de verificación.

### 08 · Guardar una posición del collar

![Confirmación de dispositivo según validación, persistencia y capacidad](figuras/08-ingesta.svg)

**CU-04 y CU-05.** Se muestra una posición de un terminal conocido en el puerto compartido. Un ACK positivo puede indicar un descarte deliberado. La regla evita pedir al collar que repita indefinidamente una posición fuera de orden. Una avería de persistencia impide confirmar el éxito. Si se agota la cola de reintentos de geocerca, la ubicación ya guardada permanece. La política de respuesta exacta depende del protocolo.

### 09 · Solicitar y resolver un reingreso

![Solicitud de reingreso repetida, aprobación o rechazo y avisos tras confirmar](figuras/09-reingreso.svg)

**CU-06 y CU-12.** Una membresía revocada en un grupo activo genera una única solicitud pendiente. El bloqueo del grupo serializa los intentos. El índice parcial refuerza la unicidad. Reintentar devuelve el mismo ID sin generar un segundo aviso de alta de solicitud. Solo el creador decide. Intentar resolver otra vez una solicitud resuelta devuelve 409.

### 10 · Registrar un paseo directo

![Inicio idempotente durante un paseo en curso, consulta y finalización](figuras/10-directo.svg)

**CU-03 y CU-08.** El inicio directo devuelve el paseo vigente aunque sea reservado. En ese caso los indicadores `directWalk` y `canFinish` son falsos. El cierre se dirige a un ID concreto. Repetirlo no debe cerrar otro paseo iniciado después. La respuesta describe el estado que queda tras la operación.

### 11 · Ejecutar una reserva

![Solicitud, confirmación, control de exclusión, ficha y terminación de una reserva](figuras/11-reserva.svg)

**CU-09.** Para una reserva de 60 minutos programada a las 10:00, confirmada antes y comenzada a las 10:15, la ficha está disponible desde las 10:15 hasta antes de las 11:00. Si comienza a las 09:50, el intervalo va desde las 10:00 hasta antes de las 10:50. El vencimiento no cierra la reserva. El paseador sigue pudiendo completar el paseo.

### 12 · Leer y escribir en el chat

![Lectura coherente de la última página y escritura bajo bloqueo del grupo](figuras/12-chat.svg)

**CU-07.** La lectura ilustrada presupone acceso. El conteo y la lectura se realizan en una misma instantánea. Con 50 mensajes de capacidad por página, 50 mensajes ocupan la página 0 y el mensaje 51 inicia la 1. Enviar un mensaje es una operación distinta que vuelve a validar al actor y el estado del grupo.

## Actividades y flujo operativo

### 13 · Decidir si procede una alerta

![Evaluación de la unión de zonas habilitadas y creación de alerta de salida](figuras/13-geocercas.svg)

**CU-05 y CU-12.** Cuando el punto está dentro de una zona habilitada y fuera de otra, no se genera alerta. Cuando no queda ninguna habilitada, tampoco. Con al menos una zona habilitada, se alerta cuando el punto queda fuera de todas ellas. La permanencia fuera puede producir varias alertas. El resultado no modela una única transición de dentro a fuera.

### 14 · Autorizar la ruta de un paseo directo

![Permisos e intervalos para consultar posiciones en vivo o históricas](figuras/14-permisos.svg)

**CU-03, CU-08 y CU-10.** Se presupone una mascota existente. Una respuesta con lista vacía y `canViewRoute=false` indica restricción de ubicación. Con `canViewRoute=true`, una lista vacía indica que no hay puntos elegibles. En una ruta terminada se compara el inicio del paseo con la ventana del plan vigente del lector.

### 15 · Investigar una posición ausente

![Flujo de diagnóstico para distinguir un fallo de teléfono, collar, ingestión o consulta](figuras/15-diagnostico.svg)

**CU-02, CU-04, CU-09 y CU-11.** Este procedimiento guía al equipo de operación. Los contadores de proceso son agregados y pueden reiniciarse. Una variación orienta la investigación, pero no identifica por sí sola la mascota afectada. Usar un caso autorizado y datos sintéticos para reproducirlo. Registrar intervalo y resultado sin copiar coordenadas, tokens ni contactos al informe.

## Ciclos de vida

### 16 · Solicitud de paseo

![Máquina de estados de WalkRequest](figuras/16-estados-reserva.svg)

**CU-09.** El objeto representado es `WalkRequest`. El registro `DogWalk` se crea al iniciar, con estado `IN_PROGRESS`. Si el dueño cancela durante la ejecución, ambos quedan en `CANCELLED`. Repetir la misma confirmación ya registrada no modifica la hora original. El diagrama omite repeticiones sin cambio de estado.

### 17 · Participación en un grupo

![Estados de la membresía y efecto de las decisiones de reingreso](figuras/17-estados-miembro.svg)

**CU-06 y CU-07.** El modelo combina `Volunteer.active`, `Volunteer.revoked` y la existencia de una solicitud `PENDING`. La salida voluntaria permite volver directamente si el grupo está activo y es público. En un grupo privado, el exvoluntario ordinario necesita que un gestor lo reincorpore. Si fue expulsado debe solicitar reingreso en ambas visibilidades. Un gestor también puede revocar una membresía que ya estaba inactiva. Una solicitud pendiente no autoriza el chat.

## Comprobaciones de consistencia

| Contraste | Resultado esperado | Evidencia a consultar |
| --- | --- | --- |
| 04a, 08 y 13 | Una fila persistida sigue siendo válida aunque la evaluación no se programe. | RF-GPS, RF-GEO-006, `GpsGeofenceRetryTest` y `GeofenceActivationTest`. |
| 04b, 09, 12 y 17 | La solicitud pendiente no crea una segunda membresía ni habilita lectura. | RF-GRU-005, RF-CHA-001, T18, T23 y T25. |
| 04c, 10, 11 y 16 | Como máximo hay un paseo en curso por mascota al iniciar mediante los servicios. El índice parcial solo protege la modalidad directa. | RF-PSE-001, RF-PSE-009, T28 y T29. Falta la prueba entre ambas modalidades. |
| 05, 10, 11 y 14 | Las posiciones del teléfono no aparecen en la ficha del collar ni en la ruta directa. | RF-PSE-004, RF-PSE-007, RF-PSE-012 y T28–T30. |
| 06c, 08 y 15 | Un descarte de validación y un fallo de infraestructura tienen consecuencias distintas sobre el ACK. | RF-ADM-002, RNF-OBS-001 y pruebas de ingestión. |

El [inventario de pruebas](../catalogo-requisitos.md#inventario-de-pruebas-existentes) define las referencias T. Las [fuentes PlantUML](uml/) conservan el número de cada figura.
