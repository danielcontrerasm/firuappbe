# Mapa mental de funcionalidades de FiruApp

Este mapa resume los módulos y funcionalidades identificados en el backend y el panel web de este repositorio. Describe el alcance actual observado en el código y la documentación; no implica que cada flujo haya sido validado en producción.

> **Alcance:** Transit vive en el proyecto Spring Boot hermano [Transit](../../transit/README.md) y no forma parte de este mapa de FiruApp.

## Mapa general

```mermaid
mindmap
  root((Firu App))
    Cuenta y seguridad
      Registro de usuarios
      Confirmación y reenvío de correo
      Inicio de sesión y JWT
      Roles USER WALKER ADMIN
      Perfil de sesión
    Planes y límites
      Plan BASIC FAMILY PREMIUM
      Límites de historial y funciones
    Mascotas
      Crear consultar editar y eliminar
      Perfil e imagen
      Asociar IMEI y terminal GPS
      Marcar perdida o encontrada
    Compartir y cuidado temporal
      Acceso permanente
      Permisos por mascota
      Invitación temporal por enlace
      Horarios y vencimiento
      Aceptar revocar y consultar accesos
    Paseos directos por mascota
      Inicio por el dueño o cuidador temporal
      Paseo actual y finalización
      Ruta del collar e historial según permisos
    GPS y geolocalización
      Ingesta TCP de dispositivos
        Decodificadores V41 JT808 ASCII Topin
        Validación de coordenadas y fechas
        Guardar ubicación y batería
      Ubicaciones e informes
        Registrar ubicación manual
        Última ubicación e historial
        Rutas recientes y por rango
        Barrio y dirección
        Distancia semanal de paseos
        Descargas de historial
          Exportar CSV y PDF
    Geocercas y alertas
      Zonas circulares y polígonos
      Activar o desactivar cada zona
      Evaluar si está fuera de todas las zonas activas
      Crear y consultar alertas
      Cerrar alertas
    Grupos de búsqueda
      Crear grupo público o privado
      Creador como miembro activo
      Descubrir y consultar grupos
      Unirse e invitar
      Salir del grupo
      Expulsión y solicitud de reingreso
      Consultar opciones propias de reingreso
      Aprobación o rechazo por creador
      Cerrar y reabrir grupos propios
      Administrar voluntarios según permisos
      Imagen y enlace de WhatsApp
    Chat de búsqueda
      Leer mensajes según permisos
      Abrir en la última página
      Enviar mensajes al grupo
    Paseadores
      Catálogo público
      Solicitud de perfil
      Administración y aprobación
      Solicitudes cotizaciones y decisiones
      Conversación sobre solicitud
      Confirmación del dueño
      Inicio, finalización o cancelación del paseo
      Ficha y ubicación del collar por tiempo limitado
      Mapa y posiciones del paseador
    Notificaciones
      Correo por SMTP o API de Gmail
      SMS y WhatsApp
      Alertas en tiempo real
      Avisos de pérdida y recuperación
      Avisos de grupos y geocercas
    Administración y panel
      Usuarios y planes
      Paseadores
      Métricas de HTTP base de datos y GPS
      Panel web por rol
    Datos de demostración
      Cuentas y paseadores de demo
      Mascotas y rutas sintéticas
      Simulación GPS opcional
    Futuro o fuera del alcance
      Pagos y suscripciones automáticas
      Reseñas y disponibilidad de paseadores
      App móvil o PWA
      Seguimiento general por streaming
      Voluntarios cercanos por radio
```

## Detalle por módulo

### 1. Cuenta y seguridad

- Registro de cuenta de usuario con correo, contraseña, nombre y teléfono. La contraseña se guarda con hash.
- Envío de enlace de confirmación por correo; se puede solicitar que se reenvíe. El acceso al sistema requiere verificar el correo.
- Inicio de sesión y emisión de JWT. El navegador conserva el token para llamar rutas protegidas.
- Roles principales: `USER` (dueño/usuario), `WALKER` (paseador) y `ADMIN` (administración).
- Consulta de la identidad actual, el rol, el plan y, si existe, el perfil de paseador.
- El cierre de sesión del panel elimina el token local; no revoca el JWT del lado servidor antes de su vencimiento.

Más detalle: [Autenticación y sesión](catalogo-requisitos.md#autenticación-y-sesión).

### 2. Planes y límites

- El backend maneja los planes `BASIC`, `FAMILY` y `PREMIUM`; administración puede asignar o cambiar el plan.
- Los límites actuales incluyen ventana de historial, personas con acceso, geocercas, grupos por cuenta y acceso temporal.
- CSV y PDF están sujetos a plan y permisos. El resumen semanal de distancia está disponible; la comparación mensual descrita en la oferta no está identificada como implementada.
- **No hay cobro ni ciclo automático de suscripción en este backend.** La asignación de un plan durante el registro no demuestra compra o pago.
- Hay decisiones comerciales pendientes sobre límites y efectos de cambio de plan, registradas en el catálogo.

Más detalle: [Planes y límites](catalogo-requisitos.md#planes-y-límites) y [planes comerciales documentados](planes-y-limites.md).

### 3. Gestión de mascotas

- Crear, listar, consultar, actualizar y eliminar perfiles de mascotas.
- Guardar datos del perfil e imagen; cargar la imagen al crear o actualizar.
- Asociar el identificador del dispositivo, distinguiendo `IMEI` de `terminalId`.
- Cambiar el estado de la mascota a perdida (`LOST`) o encontrada/activa (`ACTIVE`).
- El dueño administra su mascota; los permisos de otras personas dependen del tipo de acceso concedido.

Más detalle: [Mascotas](catalogo-requisitos.md#mascotas).

### 4. Compartir mascotas y cuidadores temporales

- **Acceso permanente:** compartir una mascota con una cuenta existente, consultar personas autorizadas y revocar un acceso.
- Las personas autorizadas pueden consultar recursos permitidos, pero no obtienen automáticamente permisos para editar la mascota o gestionar otros accesos.
- **Acceso temporal:** el dueño puede invitar un cuidador con fecha de inicio y fin y permisos seleccionados.
- El enlace de invitación usa la base pública de verificación (`APP_VERIFICATION_BASE_URL`) y un token de aceptación. El acceso solo es efectivo cuando está aceptado, vigente y activo.
- El dueño puede listar o revocar accesos temporales. El vencimiento también se procesa automáticamente.
- Algunas funciones temporales, como horarios recurrentes, dependen del plan. Los permisos de ubicación, historial y alertas son conceptos separados.

Más detalle: [Acceso permanente compartido](catalogo-requisitos.md#acceso-permanente-compartido) y [Acceso temporal para cuidadores](catalogo-requisitos.md#acceso-temporal-para-cuidadores).

### 5. GPS, ubicación y recorridos

#### Dispositivos GPS e ingestión

- Recibir posiciones de collares por el listener TCP de Netty. El detector selecciona los decodificadores compatibles con V41/JT808, un formato ASCII acotado y Topin.
- Comprobar la identidad del terminal y procesar datos de posición y, cuando estén disponibles, porcentaje o voltaje de batería.
- Validar la marca de fix, coordenadas finitas y dentro de rango, antigüedad máxima de 10 minutos, adelanto máximo de 5 minutos y orden respecto al último punto del collar. El procesamiento es FIFO por terminal, con paralelismo entre terminales.
- Enviar acuse positivo de ubicación después de persistirla o rechazarla intencionalmente; un fallo de escritura o saturación de ingesta no recibe acuse positivo. Si falla el envío a geocercas por capacidad después de guardar, el punto conserva el ACK y la evaluación se reintenta.

#### Ubicaciones e informes

- Registrar ubicación manual desde la API. Una fecha futura devuelve HTTP 400 y los registros manuales no afectan el orden del collar.
- Consultar última ubicación, historial según plan, ruta de las últimas tres horas y rutas entre fechas.
- Resolver dirección, barrio o comuna de una posición mediante el servicio de geocodificación configurado.
- Calcular la distancia semanal a partir de las posiciones reportadas en los paseos del marketplace. La ruta del collar de un paseo directo se consulta por separado.
- Exportar historial en CSV o PDF según permisos y plan.
- Los límites de rutas y reportes pueden restringir la consulta; no representan una política de borrado del historial.

Consulta [Dispositivos GPS e ingestión](catalogo-requisitos.md#dispositivos-gps-e-ingestión) y [Ubicaciones e informes](catalogo-requisitos.md#ubicaciones-e-informes).

### 6. Geocercas y alertas

- Crear geocercas circulares con centro y radio, o poligonales a partir de coordenadas.
- Consultar todas las zonas de una mascota accesible. El dueño o un administrador puede eliminarlas o cambiar `enabled` por zona. Una zona desactivada conserva su geometría y sigue contando para el límite del plan.
- Al crear una zona, el sistema la activa y evalúa la última ubicación disponible. Al reactivarla, la incluye a partir de la siguiente evaluación.
- Una posición fuera de todas las zonas activas genera una alerta de geocerca. Sin zonas activas se suspende esa evaluación.
- Consultar alertas abiertas y cerrarlas conservando el registro.
- Avisar al dueño y, según el flujo configurado, a miembros activos de grupos vinculados a la mascota.

Más detalle: [Geocercas y alertas](catalogo-requisitos.md#geocercas-y-alertas).

### 7. Grupos de búsqueda y voluntarios

- Crear grupos asociados a una mascota accesible. Se permite crearlos para mascotas en cualquier estado; un grupo nuevo comienza `ACTIVE` y su creador queda como miembro activo.
- Definir visibilidad `PUBLIC` o `PRIVATE`. Los endpoints requieren autenticación aunque el grupo sea público.
- Descubrir grupos con paginación y consultar el detalle según permisos. El panel utiliza los indicadores de membresía y gestión del usuario autenticado.
- Un usuario puede unirse a un grupo público activo. Los gestores pueden agregar miembros de acuerdo con la regla de permisos del grupo.
- Listar los grupos propios y ver voluntarios activos según permisos.
- Un voluntario puede salir voluntariamente. El creador conserva su membresía activa y la migración repara registros anteriores. Una expulsión deja la membresía revocada.
- El panel **Reingreso a grupos** muestra las opciones del solicitante en grupos activos, con el estado pendiente cuando corresponde. La consulta devuelve el ID, el nombre y el ID de solicitud pendiente. Se notifica al creador, que es quien puede aprobar o rechazar. Un grupo cerrado no acepta nuevas membresías.
- Solo el creador puede cambiar el estado entre `ACTIVE` y `CLOSED`.
- Los gestores pueden actualizar datos, imagen y enlace de WhatsApp del grupo, sujeto a permisos.
- La notificación de geocerca se dirige a miembros activos del grupo correspondiente; la búsqueda geográfica de voluntarios cercanos por radio no está implementada.

Más detalle: [Grupos de búsqueda](catalogo-requisitos.md#grupos-de-búsqueda) y [Notificaciones](catalogo-requisitos.md#notificaciones).

### 8. Chat de grupos de búsqueda

- Los miembros activos y los roles autorizados pueden consultar el historial del chat.
- El historial se pagina por fecha e ID. El panel abre la última página y muestra el mensaje recién enviado incluso si el grupo se redibuja mientras llega la respuesta.
- Los participantes autorizados pueden enviar texto no vacío, hasta el límite definido por el servicio.
- Cerrar el grupo conserva el historial autorizado y bloquea nuevos mensajes. El envío usa el mismo bloqueo del grupo que el cierre y la gestión de membresías.
- La visibilidad pública del grupo no convierte el chat en público: pertenecer o tener permiso explícito sigue siendo necesario.

Más detalle: [Chat de búsqueda](catalogo-requisitos.md#chat-de-búsqueda).

### 9. Paseadores y paseos

#### Paseos directos por mascota

- El dueño o un cuidador temporal con acceso vigente puede consultar el paseo actual e iniciar uno sin reservar paseador. Si ya hay un paseo en curso, se devuelve su estado. El dueño puede finalizar cualquier paseo directo de su mascota. El cuidador solo puede finalizar el que inició y mientras conserve el acceso.
- La ruta se construye con posiciones del collar de esa mascota durante el paseo. Un cuidador con permiso de ubicación y sin historial solo ve puntos desde que su autorización actual se hizo efectiva. Sin permiso de ubicación puede gestionar el paseo sin ver puntos en vivo.
- El historial incluye los paseos directos completados. Tanto el listado como la ruta histórica requieren permiso de historial y aplican la ventana del plan del lector según la fecha de inicio.

Consulta [Paseos directos por mascota](catalogo-requisitos.md#paseos-directos-por-mascota).

#### Marketplace de paseadores

- Los visitantes consultan el catálogo de paseadores activos y aprobados; una persona puede solicitar un perfil de paseador.
- Administración puede listar, crear, aprobar, actualizar, desactivar o eliminar perfiles.
- El dueño solicita un paseo y puede asociar una mascota propia. La duración debe ser positiva y, si hay mascota y se omite, se usan 60 minutos.
- Los participantes conversan y negocian. El paseador puede cotizar o rechazar. Solo el dueño confirma la reserva. El inicio exige `ACCEPTED` y, si hay mascota, que no tenga otro paseo en curso.
- Tras la confirmación del dueño, el paseador asignado puede consultar la ficha y la última posición del collar mientras coincidan el horario reservado y el paseo real. Por ejemplo, si la reserva es de 10:00 a 11:00 y el paseo empieza a las 10:15, el acceso vence a las 11:00. Sin horario previsto, la duración se cuenta desde el inicio real. Cancelar o completar el paseo corta el acceso.
- Durante el paseo, el paseador envía sus posiciones para el mapa de los participantes. Al terminar o cancelar se actualizan tanto la solicitud como el paseo.
- No se procesa el pago del servicio desde este backend.

Más detalle: [Catálogo y administración de paseadores](catalogo-requisitos.md#catálogo-y-administración-de-paseadores), [Solicitudes y negociación de paseos](catalogo-requisitos.md#solicitudes-y-negociación-de-paseos) y [Ejecución de paseos](catalogo-requisitos.md#ejecución-de-paseos).

### 10. Notificaciones

- El correo de confirmación, las invitaciones y los avisos usan SMTP por defecto. Con `NOTIFICATIONS_EMAIL_PROVIDER=gmail-api` se envían por HTTPS mediante Gmail y OAuth 2.0.
- **SMS y WhatsApp:** integración con Twilio, condicionada a la configuración disponible.
- **Tiempo real:** publicación de algunas alertas mediante WebSocket.
- **Mascota perdida/encontrada:** avisos asociados al cambio de estado.
- **Comunidad:** avisos por creación, ingreso, incorporación y solicitudes/decisiones de reingreso.
- **Geocercas y pérdida:** un aviso por voluntario y canal por evento, aunque pertenezca a varios grupos activos de la mascota. Los avisos telefónicos largos se abrevian y los correos conservan los nombres de los grupos.
- La notificación de voluntarios cercanos por distancia no está implementada; los avisos actuales no seleccionan usuarios por radio.

Más detalle: [Notificaciones](catalogo-requisitos.md#notificaciones).

### 11. Administración y clientes web

- Administración consulta usuarios, roles, planes y cantidad de mascotas.
- Administración de paseadores cubre perfiles y su estado de aprobación.
- El panel de métricas reúne contadores de HTTP, base de datos, conexiones Hikari e ingestión GPS; varios contadores son locales al proceso.
- El panel estático incluido en este repositorio brinda flujos de registro/sesión, vistas de dueño/paseador/admin, marketplace, solicitudes, conversación, mapa del paseo, grupos, alertas y métricas.
- La opción **Confirmar paseo** informa al dueño del acceso que concede. **Ver ficha del perro** permite al paseador consultar la ficha y volver a cargar la última posición. El panel borra la ubicación al vencer el acceso y descarta respuestas tardías de otra solicitud o sesión.
- Los controles de paseos directos y de activación de geocercas están disponibles por API. El panel estático todavía no ofrece esas acciones.
- El sondeo de la bandeja conserva los borradores de grupos. El panel descarta respuestas de grupos y chat superadas por solicitudes más recientes o por un cambio de sesión.
- El panel estático no representa todas las operaciones disponibles por API. La documentación menciona también un cliente React de otro repositorio; su alcance no se valida aquí.

Más detalle: [Administración y panel web](catalogo-requisitos.md#administración-y-panel-web).

### 12. Datos de demostración

- Crear perfiles y cuentas demo de paseadores de forma opcional/configurable.
- Preparar mascotas y recorridos sintéticos para la cuenta demo configurada.
- Simular posiciones GPS y alertas para mascotas de demostración sin afectar las mascotas reales.
- Para simular una salida, se usa la primera zona activa. Si todas están desactivadas se omite la salida. Solo se crea un círculo de demostración cuando la mascota carece de zonas.

Más detalle: [Datos de demostración](catalogo-requisitos.md#datos-de-demostración).

## Capacidades futuras o fuera de alcance

El catálogo también registra ideas que **no deben leerse como funcionalidades actuales**: pagos y suscripciones automáticas, reseñas de paseadores, disponibilidad horaria, incidencias y disputas, aplicación móvil o PWA, streaming general de posiciones, separación por organizaciones, inicio de sesión con proveedores externos y convocatoria geográfica de voluntarios cercanos.

Consulta: [Funcionalidades previstas o fuera del alcance actual](catalogo-requisitos.md#funcionalidades-previstas-o-expresamente-fuera-del-alcance-actual).
