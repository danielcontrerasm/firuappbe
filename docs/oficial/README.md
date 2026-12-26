# FiruApp · Documentación de producto e ingeniería

**FIR-API 1.0-rc.4 · 26 de diciembre de 2026 · Para revisión**

La [guía de integración](api.md) y [OpenAPI](openapi.json) documentan el backend [`d042b30`](https://github.com/danielcontrerasm/firuappbe/tree/d042b30). Esta edición reúne las zonas activas del panel, las vistas de mascotas y grupos, las pausas y paradas de paseos y la autenticación de alertas en tiempo real. Las demás publicaciones conservan su edición 1.0-rc.1 del 25 de diciembre. FIR-DB corresponde a [`ae182f1`](https://github.com/danielcontrerasm/firuappbe/tree/ae182f1). FIR-SRS y FIR-ARQ se basan en [`62bb198`](https://github.com/danielcontrerasm/firuappbe/tree/62bb198).

| Publicación | Para qué sirve | Fuentes editables |
| --- | --- | --- |
| [FIR-DB · Diseño de la base de datos](FiruApp-Base-de-datos.pdf) | Revisar 17 tablas, 157 columnas, 30 claves foráneas, índices, transacciones y recuperación. Incluye siete diagramas y diferencias entre el SQL y el catálogo local. | [Diseño](base-datos.md) y [diccionario](diccionario.md) |
| [FIR-API · Especificación de la API](FiruApp-API.pdf) | Integrar las 92 operaciones HTTP, consultar 72 esquemas y seguir los flujos de autorización, alertas y paseos en 11 diagramas. Incluye 24 respuestas de paseos en MockMvc y 37 comprobaciones HTTP de `47da9b7`. Conserva las muestras históricas de 142 respuestas de `ae182f1` y 23 de `18b742e`. | [Guía](api.md) y [OpenAPI 3.0.3](openapi.json) |
| [FIR-SRS · Requisitos](FiruApp-Requisitos.pdf) | Acordar alcance, permisos, casos de uso y pruebas. Incluye el detalle de 134 requisitos funcionales de FiruApp y 57 no funcionales. | [Especificación](requisitos.md) y [catálogo de detalle](../catalogo-requisitos.md) |
| [FIR-ARQ · Arquitectura de software](FiruApp-Arquitectura.pdf) | Revisar componentes, despliegue, datos, comportamiento, decisiones y optimización. Incluye los 21 diagramas y la matriz de las 87 operaciones HTTP de la línea base. | [Arquitectura](arquitectura.md), [modelos](diagramas.md), [rendimiento](rendimiento.md) y [matriz de API](../matriz-trazabilidad-api.md) |

El catálogo fuente conserva otros 26 requisitos identificados como antecedentes de TransitGPS, funciones futuras o compromisos comerciales. Los PDF se pueden consultar de forma independiente. Sus índices son navegables y las referencias al código apuntan a la revisión documentada.

## Cómo seguir una decisión de producto hasta el código

| Pregunta | Caso y requisitos | Modelo y comprobación |
| --- | --- | --- |
| ¿Qué puede hacer un cuidador con permiso de alertas únicamente? | CU-03 y CU-08, RF-TMP-009 y RF-PSE-008 a 012 | [Autorización de rutas](figuras/14-permisos.svg). Probar inicio y fin sin puntos visibles, revocación y acceso posterior del dueño. |
| ¿Una zona desactivada consume cupo? | CU-05, RF-GEO-003, 006 y 008 | [Evaluación](figuras/13-geocercas.svg). Desactivar todas las zonas, intentar superar la cuota y habilitar una sin reproducir el último punto. |
| ¿Una segunda solicitud de reingreso duplica los avisos? | CU-06 y CU-07, RF-GRU-005 y RF-CHA-001 | [Secuencia de reingreso](figuras/09-reingreso.svg). Contrastar el ID pendiente, el número de eventos y la denegación de acceso al chat. |
| ¿Cuándo deja de verse la ficha del perro? | CU-09, RF-PSE-007 y RF-WEB-012 | [Reserva](figuras/11-reserva.svg). Probar inicio anticipado, retraso, cancelación y vencimiento durante una consulta. |
| ¿Cuál es el coste de responder el mapa? | CU-02 y CU-11, RNF-REN-001 a 009 | [Análisis de PostgreSQL](rendimiento.md#análisis-de-postgresql). Comparar datos visibles, planes, consultas y tiempo del cliente con el mismo conjunto de datos. |

## Inventario gráfico

Cada [fuente PlantUML](uml/) y su [SVG](figuras/) comparten nombre y número. La [guía de lectura](diagramas.md#guía-de-lectura) distingue las vistas UML de las complementarias.

| Número | Vista | Publicación |
| --- | --- | --- |
| 01–03 | [Contexto](figuras/01-contexto.svg), [componentes](figuras/02-componentes.svg) y [despliegue](figuras/03-despliegue.svg) | FIR-ARQ |
| 04a–04c | Entidad–relación de [seguimiento](figuras/04a-datos.svg), [comunidad](figuras/04b-datos.svg) y [paseos](figuras/04c-datos.svg) | FIR-ARQ y FIR-DB |
| 05 | [Clases y relaciones del dominio](figuras/05-dominio.svg) | FIR-ARQ y FIR-DB |
| 06a–06c | Casos de uso de [cuidado](figuras/06a-cuidado.svg), [comunidad](figuras/06b-comunidad.svg) y [operación](figuras/06c-operacion.svg) | FIR-SRS y FIR-ARQ |
| 07–12 | Secuencias de [cuentas](figuras/07-cuenta.svg), [GPS](figuras/08-ingesta.svg), [reingreso](figuras/09-reingreso.svg), [paseo directo](figuras/10-directo.svg), [reserva](figuras/11-reserva.svg) y [chat](figuras/12-chat.svg) | FIR-ARQ |
| 13–15 | Actividades de [geocercas](figuras/13-geocercas.svg) y [permisos](figuras/14-permisos.svg), y [flujo de diagnóstico](figuras/15-diagnostico.svg) | FIR-ARQ |
| 16–17 | Máquinas de estados de [reserva](figuras/16-estados-reserva.svg) y [participación en grupos](figuras/17-estados-miembro.svg) | FIR-ARQ |
| 18–20 | [Competencia entre dos inicios de paseo](figuras/18-escritura.svg), [consultas de listados](figuras/19-listados.svg) y [ensayo de arranque](figuras/20-arranque.svg) | FIR-DB |
| 21–24 | [Autorización HTTP](figuras/21-acceso-api.svg), [vistas y distancias](figuras/22-vistas-api.svg), [entrega de avisos](figuras/23-entrega.svg) y [vigencia de invitaciones](figuras/24-temporal.svg) | FIR-API |

FIR-API reutiliza además las figuras 07, 09, 10, 11, 12, 14 y 16. Los diagramas compartidos conservan la numeración de FIR-ARQ. Las tres vistas entidad–relación cubren las 30 asociaciones de clave foránea. El diagrama de clases ilustra una selección del dominio.

## Control de revisión

Se usaron como referencias la [especificación UML 2.5.1 de OMG](https://www.omg.org/spec/UML/2.5.1/) y las descripciones públicas de [ingeniería de requisitos](https://www.iso.org/standard/72089.html), [calidad del producto](https://www.iso.org/standard/25010) y [descripción de arquitectura](https://www.iso.org/standard/74393.html). No se ha realizado una auditoría formal de conformidad.

| Revisión pendiente | Evidencia para aceptar la edición |
| --- | --- |
| Producto | Acordar alcance, prioridades, límites comerciales y decisiones de permisos. Mantener identificados los puntos no resueltos. |
| Ingeniería y seguridad | Revisar brechas de acceso a ubicación y suscripciones, integridad de los datos, retención y concurrencia. Registrar resultados y riesgos aceptados. |
| Calidad y operaciones | Ejecutar pruebas contra PostgreSQL/PostGIS, verificar dispositivos y proveedores, aprobar y medir los perfiles P1 y P2. |
| Publicación | Registrar versión, revisión de código, fecha, responsables y decisiones de aprobación. Mantener la evidencia en el [registro de revisión](../../REVISION_FUNCIONALIDADES.md). |

Los umbrales de rendimiento son metas de laboratorio. La [variante de listados](rendimiento.md#cambio-candidato-en-los-listados) de FIR-ARQ ya forma parte de la revisión descrita en FIR-DB y FIR-API. Las opciones `view=compact` añaden representaciones. `GET /api/pets/walk-distance/week` elevó el total de 87 a 88 operaciones. `GET /api/geofences/dashboard` elevó el total a 89. La pausa, la reanudación y las paradas de paseos lo elevan a 92. La [evidencia de integración](api.md#9-evidencia-y-mantenimiento) y el [ensayo de esquema](base-datos.md#84-resultado-del-ensayo-local) corresponden a un entorno aislado.

## Regeneración de los documentos

Desde `docs/oficial`, utilizar Python 3.9 o superior y Chrome o Chromium. Configurar `CHROME` con la ruta al ejecutable si no se detecta. Para modificar diagramas se necesita además Java y el [JAR de PlantUML 1.2025.4](https://repo.maven.apache.org/maven2/net/sourceforge/plantuml/plantuml/1.2025.4/plantuml-1.2025.4.jar). Indicar su ruta absoluta en `PLANTUML_JAR`. El estilo utiliza el motor Smetana integrado.

```bash
java -Djava.awt.headless=true -jar "$PLANTUML_JAR" -config "$PWD/estilo.iuml" \
  -charset UTF-8 -nometadata -tsvg -o "$PWD/figuras" 'uml/*.puml'
```

Con los SVG ya disponibles, generar los PDF desde el Markdown en un entorno temporal.

```bash
entorno=$(mktemp -d)
python3 -m venv "$entorno/venv"
"$entorno/venv/bin/python" -m pip install Markdown==3.7 beautifulsoup4==4.13.4 \
  openapi-spec-validator==0.7.2 openapi-schema-validator==0.6.3
"$entorno/venv/bin/python" verificar-contratos.py
"$entorno/venv/bin/python" -m unittest test_contratos
"$entorno/venv/bin/python" publicar-contratos.py
```

[verificar-contratos.py](verificar-contratos.py) compara las rutas, los parámetros y las representaciones con Spring, valida el contrato y los ejemplos, comprueba los identificadores RF y contrasta los nombres de tablas y columnas con JPA. Comprueba los campos y tipos de las vistas compactas, las combinaciones de `view` y `context`, la paginación opcional y las cabeceras de respuesta a `Prefer`. [Las pruebas de regresión](test_contratos.py) modifican copias en memoria para comprobar que se detecten discrepancias. Los recorridos HTTP, el catálogo físico y las mediciones de carga requieren ensayos separados.

[publicar-contratos.py](publicar-contratos.py) admite `db` o `api` para exportar solo un volumen. Los anexos de operaciones y esquemas proceden de `openapi.json`. Las extensiones `x-controlador`, `x-metodos`, `x-permiso`, `x-requisitos` y `x-prueba-local` conservan la trazabilidad a código y ensayos. Actualizar los recuentos solo después de repetir las pruebas.

Para reexportar FIR-SRS y FIR-ARQ desde sus fuentes, ejecutar además el generador de la edición anterior.

```bash
"$entorno/venv/bin/python" publicar.py
```

Al cambiar de línea base, revisar los identificadores y conteos del catálogo, las rutas, la fecha, la versión y la referencia del código en las fuentes y en [publicar.py](publicar.py). Comprobar las transiciones, la cardinalidad de las relaciones, la correspondencia entre figuras y fuentes, los enlaces y los saltos de página antes de distribuir.
