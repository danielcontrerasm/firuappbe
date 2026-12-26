# Planes y límites de FiruApp

La tabla recoge la oferta comercial documentada. El [catálogo de requisitos](catalogo-requisitos.md#planes-y-límites) distingue los límites que aplica el backend de las decisiones pendientes sobre resúmenes por plan y activación al registrarse. Los compromisos de soporte, precio y garantía figuran en [RF-COM-001 a RF-COM-003](catalogo-requisitos.md#compromisos-comerciales-y-operativos). La aplicación no automatiza los cobros ni las suscripciones.

| Beneficio | Basic · Inicio | Family · Familia | Premium · Plus |
|---|---:|---:|---:|
| Precio inicial: collar + servicio | $319.000 COP | $379.000 COP | $469.000 COP |
| Tiempo total incluido | 3 meses gratis | 3 gratis + 3 pagos | 3 gratis + 9 pagos |
| Ubicación en vivo, alertas y batería | Incluidos | Incluidos | Incluidos |
| Modo perdido y comunidad de búsqueda | Incluidos | Incluidos | Incluidos |
| Personas autorizadas por mascota | 5 | 10 | 20 o más |
| Historial de ubicaciones | Últimos 30 días | Últimos 90 días | Hasta 365 días |
| Zonas seguras | 3 | 5 | 10 |
| Grupos de búsqueda creados | 1 | 3 | 5 |
| Acceso temporal para cuidador o paseador | — | Incluido | Incluido, con horarios recurrentes |
| Resumen de recorridos | Consulta del día | Resumen semanal | Semanal + comparación mensual |
| Descarga de recorridos e informes | — | — | PDF y archivo de rutas |
| Soporte por WhatsApp | Incluido | Incluido | Incluido |
| Sesión personal de configuración | — | — | Una sesión de 15 minutos |
| Garantía del equipo | 1 año | 1 año | 1 año |

## Cómo aplica los límites el backend

[PlanPolicy](../src/main/java/com/example/pettracker/service/PlanPolicy.java) define los valores de `BASIC`, `FAMILY` y `PREMIUM`. Los administradores están exentos de los topes de plan. Los permisos sobre cada recurso se comprueban por separado.

- **Zonas seguras.** El límite de 3, 5 o 10 por mascota incluye círculos y polígonos, incluso los desactivados. Para liberar un cupo hay que eliminar una zona. Si no queda ninguna habilitada, se suspenden las alertas de salida. [Geocercas y alertas](catalogo-requisitos.md#geocercas-y-alertas)
- **Grupos.** El límite de 1, 3 o 5 se cuenta por creador e incluye los grupos cerrados.
- **Personas autorizadas.** El límite de acceso permanente es de 5 o 10 por mascota en BASIC y FAMILY. Aunque `PlanPolicy` indica 20 para PREMIUM, [PetAccessService](../src/main/java/com/example/pettracker/service/PetAccessService.java) permite compartir sin tope en PREMIUM y ADMIN.
- **Invitaciones temporales.** El dueño necesita FAMILY o PREMIUM para invitar a un cuidador. Solo PREMIUM permite horarios recurrentes. La invitación debe aceptarse y estar vigente. [Acceso temporal](catalogo-requisitos.md#acceso-temporal-para-cuidadores)
- **Historial y descargas.** Los 30, 90 o 365 días también se aplican al inicio de cada paseo directo finalizado. Se usa el plan de quien consulta y se exige permiso de historial. La exportación del historial de ubicaciones en CSV o PDF requiere PREMIUM o ADMIN y permiso de historial.

## Acceso durante un paseo

El dueño puede iniciar un [paseo directo](catalogo-requisitos.md#paseos-directos-por-mascota) en cualquier plan. Un cuidador con invitación vigente también puede iniciarlo. Poder iniciar o finalizar el paseo no concede por sí solo permiso para ver los puntos del collar.

En un [paseo reservado](catalogo-requisitos.md#ejecución-de-paseos), la confirmación del dueño permite al paseador asignado consultar la ficha durante el intervalo autorizado. Esta consulta es independiente del plan y de las invitaciones temporales. Solo muestra la última posición del collar dentro de ese intervalo, sin acceso al historial por la reserva.
