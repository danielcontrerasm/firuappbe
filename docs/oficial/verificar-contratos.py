#!/usr/bin/env python3
"""Comprueba FIR-API y FIR-DB desde el repositorio, sin arrancar Spring.

Python 3.9+. Dependencias de la comprobación
    python3 -m pip install openapi-spec-validator==0.7.2 openapi-schema-validator==0.6.3
La extracción estática cubre las convenciones de los controladores y entidades
actuales. Una anotación nueva puede requerir ampliar el lector.
"""
import json
import re
import sys
from collections import Counter, defaultdict, namedtuple
from pathlib import Path

from openapi_schema_validator import OAS30ReadValidator, OAS30WriteValidator
from openapi_spec_validator import validate
from openapi_spec_validator.validation.exceptions import OpenAPIValidationError

BASE = Path(__file__).resolve().parent
JAVA = BASE.parents[1] / "src/main/java/com/example/pettracker"
JSON = "application/json"
FORM = "multipart/form-data"
METHOD = re.compile(
    r"@(Get|Post|Put|Delete|Patch)Mapping\b(?:\(([^)]*)\))?\s*"
    r"(?:@[^\n]+\s*)*public\s+([\w.<> ,?\[\]]+?)\s+(\w+)\((.*?)\)\s*(?:throws [^{]*)?\{",
    re.S,
)
PARAM = re.compile(
    r"@(PathVariable|RequestParam|RequestPart|RequestBody|RequestHeader)\b(?:\(([^)]*)\))?\s+([\w.]+)\s+(\w+)"
)
TYPES = {"Long": ("integer", "int64"), "long": ("integer", "int64"),
         "int": ("integer", "int32"), "Integer": ("integer", "int32"),
         "Double": ("number", "double"), "double": ("number", "double"),
         "String": ("string", None), "boolean": ("boolean", None),
         "LocalDate": ("string", "date"), "Instant": ("string", "date-time")}
Handler = namedtuple("Handler", "controller name result mapping arguments")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def compare(label, expected, actual):
    missing, extra = set(expected) - set(actual), set(actual) - set(expected)
    require(not missing and not extra, f"{label}. Faltan {sorted(missing)}. Sobran {sorted(extra)}.")


def page_defaults(source):
    """Resuelve enteros locales y alias de constantes importadas, sin ejecutar Java."""
    constants = dict(re.findall(r"static final int (\w+)\s*=\s*(\d+)", source))
    for alias, owner, field in re.findall(
            r'static final String (\w+)\s*=\s*""\s*\+\s*(\w+)\.(\w+)\s*;', source):
        package = re.search(rf"import com\.example\.pettracker\.([\w.]+)\.{owner};", source)
        require(package, f"No se encontró la importación de {owner}.")
        path = JAVA.joinpath(*package[1].split("."), owner + ".java")
        value = re.search(rf"static final int {field}\s*=\s*(\d+)\s*;", path.read_text(encoding="utf-8"))
        require(value, f"No se pudo resolver {owner}.{field}.")
        constants[alias] = value[1]
    return constants


def routes():
    found = defaultdict(list)
    for file in sorted((JAVA / "controller").glob("*Controller.java")):
        source = file.read_text(encoding="utf-8")
        prefix = re.search(r'@RequestMapping\("([^"]*)"', source)
        constants = page_defaults(source)
        matches = METHOD.findall(source)
        require(len(matches) == len(re.findall(r"@(?:Get|Post|Put|Delete|Patch)Mapping\b", source)),
                f"{file.name} contiene una firma HTTP sin interpretar.")
        for verb, mapping, result, name, args in matches:
            path = re.match(r'\s*(?:(?:path|value)\s*=\s*)?"([^"]*)"', mapping)
            url = (prefix[1] if prefix else "") + (path[1] if path else "")
            for key, value in constants.items():
                args = re.sub(r'defaultValue\s*=\s*(?:""\s*\+\s*)?' + key + r'(?=\s*[,)])',
                              f'defaultValue = "{value}"', args)
            params = PARAM.findall(args)
            require(len(params) == len(re.findall(r"@(?:PathVariable|Request\w+)\b", args)),
                    f"Parámetro sin interpretar en {file.stem}.{name}.")
            found[verb.upper(), url].append(Handler(file.stem, name, result, mapping, params))
    return found


def list_views(label, handlers):
    """Agrupa los métodos de una ruta según las condiciones params de Spring."""
    if not any(re.search(r"\bparams\s*=", h.mapping) for h in handlers):
        return {}
    views = {}
    for h in handlers:
        clause = re.search(r'\bparams\s*=\s*(\{[^}]*\}|"[^"]+")', h.mapping)
        require(clause or not re.search(r"\bparams\s*=", h.mapping),
                f"{label} condición sin interpretar en {h.name}.")
        conditions = re.findall(r'"([^"]+)"', clause[1]) if clause else []
        if not clause or conditions == ["!view"]:
            key = "full"
        else:
            require("view=compact" in conditions, f"{label} condiciones no reconocidas {conditions}.")
            conditions.remove("view=compact")
            require(not conditions or (len(conditions) == 1 and re.fullmatch(r"context=\w+", conditions[0])),
                    f"{label} contexto no reconocido {conditions}.")
            key = conditions[0].split("=")[1] if conditions else "compact"
        item = re.fullmatch(r"List<(\w+)>", h.result)
        require(item and key not in views, f"{label} variante inválida o duplicada en {h.name}.")
        views[key] = item[1]
    require({"full", "compact"} <= views.keys(), f"{label} requiere listas completa y compacta.")
    return views


def check_record(name, schema):
    """Contrasta los campos del record con los de todas sus representaciones."""
    source = (JAVA / "dto" / f"{name}.java").read_text(encoding="utf-8")
    record = re.search(rf"\brecord\s+{name}\s*\(([^)]*)\)", source)
    require(record, f"{name} debe ser un record.")
    fields = {}
    for part in record[1].split(","):
        java_type, field = part.split()
        fields[field] = java_type
    variants = schema.get("oneOf", [schema])
    compare(f"{name} campos", fields, [key for variant in variants for key in variant["properties"]])
    for variant in variants:
        props = variant["properties"]
        compare(f"{name} campos obligatorios", props, variant.get("required", []))
        for field, prop in props.items():
            kind = fields[field]
            while kind.startswith("List<") and kind.endswith(">"):
                require(prop["type"] == "array", f"{name}.{field} debe ser una lista.")
                kind, prop = kind[5:-1], prop["items"]
            require((prop["type"], prop.get("format")) == TYPES[kind],
                    f"{name}.{field} debe tener tipo y formato {TYPES[kind]}.")


def check_prefer(label, handlers, responses):
    # Tanto JSON como multipart deben aceptar la misma preferencia.
    require(all(any(a == "RequestHeader" and '"Prefer"' in opts for a, opts, _, _ in h.arguments)
                for h in handlers), f"{label} falta Prefer en una variante.")
    created = label == "POST /api/search-groups"
    status = "201" if created else "204"
    require(status in responses, f"{label} falta la respuesta mínima {status}.")
    response = responses[status]
    headers = response.get("headers", {})
    for name in (["Location", "Preference-Applied"] if created else ["Preference-Applied"]):
        require(headers.get(name, {}).get("schema", {}).get("type") == "string",
                f"{label} falta la cabecera {name} en {status}.")
    require(created or "content" not in response, f"{label} la respuesta 204 no admite cuerpo.")
    regular = responses["201" if created else "200"]
    require(regular["content"][JSON]["schema"]["$ref"] == "#/components/schemas/SearchGroupDto",
            f"{label} debe mantener la respuesta con el grupo.")


def parameters(label, handlers, operation):
    expected = {}
    parts = {}
    content = operation.get("requestBody", {}).get("content", {})
    media = set()
    views = list_views(label, handlers)
    for handler in handlers:
        for annotation, options, java_type, field in handler.arguments:
            alias = re.search(r'^(?:(?:value|name)\s*=\s*)?"([^"]+)"', options.strip())
            name = alias[1] if alias else field
            default = re.search(r'defaultValue\s*=\s*"([^"]*)"', options)
            required = not default and not re.search(r'required\s*=\s*false', options)
            if annotation == "RequestBody":
                media.add(JSON)
                if len(handlers) > 1:
                    require("APPLICATION_JSON_VALUE" in handler.mapping,
                            f"{label} {handler.name} debe aceptar JSON.")
                require(operation.get("requestBody", {}).get("required", False) == required,
                        f"{label} requiere revisar la obligatoriedad del cuerpo.")
            elif annotation == "RequestPart":
                require("MULTIPART_FORM_DATA_VALUE" in handler.mapping,
                        f"{label} {handler.name} debe aceptar multipart.")
                media.add(FORM)
                parts[name] = (java_type, required)
            else:
                location = {"PathVariable": "path", "RequestParam": "query", "RequestHeader": "header"}[annotation]
                value = default[1] if default else None
                require(default or "defaultValue" not in options,
                        f"{label} valor predeterminado sin interpretar en {name}.")
                if default and java_type in ("int", "Integer"):
                    value = int(value)
                definition = (required, *TYPES[java_type], value)
                require(expected.setdefault((location, name), definition) == definition,
                        f"{label} difiere entre variantes en el parámetro {name}.")

    compare(f"{label} tipos de contenido", media, content)
    if parts:
        multipart = content[FORM]["schema"]
        fields = multipart["properties"]
        compare(f"{label} partes", parts, fields)
        compare(f"{label} partes obligatorias", [n for n, (_, req) in parts.items() if req],
                multipart.get("required", []))
        for name, (java_type, _) in parts.items():
            if java_type == "MultipartFile":
                require(fields[name].get("format") == "binary", f"{label} {name} debe ser binario.")
            else:
                require(fields[name].get("$ref") == f"#/components/schemas/{java_type}" and
                        fields[name] == content[JSON]["schema"] and
                        content[FORM]["encoding"][name]["contentType"] == JSON,
                        f"{label} la parte {name} debe compartir el esquema JSON.")

    params = {(p["in"], p["name"]): p for p in operation.get("parameters", [])}
    if ("header", "Prefer") in expected:
        check_prefer(label, handlers, operation["responses"])
    if views:
        expected["query", "view"] = (False, "string", None, None)
        require(params.get(("query", "view"), {}).get("schema", {}).get("enum") == ["compact"],
                f"{label} falta view o su valor es incorrecto.")
        contexts = views.keys() - {"full", "compact"}
        if contexts:
            expected["query", "context"] = (False, "string", None, None)
            context = params.get(("query", "context"), {})
            compare(f"{label} contextos", contexts, context.get("schema", {}).get("enum", []))
        variants = operation["responses"]["200"]["content"][JSON]["schema"].get("anyOf", [])
        require(len(variants) == len(views) and all(v.get("type") == "array" for v in variants),
                f"{label} se espera una lista por cada vista.")
        compare(f"{label} variantes de salida", views.values(),
                [v["items"]["$ref"].removeprefix("#/components/schemas/") for v in variants])
    compare(f"{label} parámetros", expected, params)
    for key, param in params.items():
        schema = param["schema"]
        actual = (param.get("required", False), schema["type"], schema.get("format"), schema.get("default"))
        require(expected[key] == actual, f"{label} {key}. Java {expected[key]}, OpenAPI {actual}.")
    return views


def examples(spec, operations, views):
    # evolve conserva el documento raíz para resolver las referencias locales.
    read = OAS30ReadValidator(spec, format_checker=OAS30ReadValidator.FORMAT_CHECKER)
    write = OAS30WriteValidator(spec, format_checker=OAS30WriteValidator.FORMAT_CHECKER)
    counts = Counter()
    for route, op in operations.items():
        bodies = [("solicitud", op.get("requestBody", {})), *op["responses"].items()]
        for code, body in bodies:
            validator = write if code == "solicitud" else read
            for mime, obj in body.get("content", {}).items():
                samples = {name: entry["value"] for name, entry in obj.get("examples", {}).items()}
                if "example" in obj:
                    samples["example"] = obj["example"]
                for name, sample in samples.items():
                    schema = obj["schema"]
                    if code == "200" and name in views[route]:
                        schema = next(v for v in schema["anyOf"]
                                      if v["items"]["$ref"].endswith("/" + views[route][name]))
                    error = next(validator.evolve(schema=schema).iter_errors(sample), None)
                    if error:
                        raise ValueError(f"{route} {code} {mime} {name} {error.json_path} {error.message}")
                    counts["solicitudes" if validator is write else "respuestas"] += 1
    require(len(counts) == 2, "Faltan ejemplos de solicitud o respuesta.")
    return counts


def verify_api():
    spec = json.loads((BASE / "openapi.json").read_text(encoding="utf-8"))
    require(spec["openapi"] == "3.0.3", "La edición FIR-API usa OpenAPI 3.0.3.")
    validate(spec)
    operations = {(verb.upper(), path): op for path, item in spec["paths"].items()
                  for verb, op in item.items() if verb in ("get", "post", "put", "delete", "patch", "head", "options", "trace")}
    catalogue = (BASE.parent / "catalogo-requisitos.md").read_text(encoding="utf-8")
    codes = set(re.findall(r"^\|\s*(RF-[A-Z]+-\d+)\s*\|", catalogue, re.M))
    java = routes()
    compare("Operaciones HTTP", java, operations)
    used, views, observations = set(), {}, Counter()
    for key, handlers in java.items():
        label, op = " ".join(key), operations[key]
        compare(f"{label} controlador", [h.controller for h in handlers], [op["x-controlador"]])
        compare(f"{label} métodos", [h.name for h in handlers], op["x-metodos"])
        rf = set(op["x-requisitos"])
        require(rf and rf <= codes, f"{label} sin RF o con referencias ausentes {sorted(rf - codes)}.")
        used.update(rf)
        views[key] = parameters(label, handlers, op)
        for view, name in views[key].items():
            if view != "full":
                check_record(name, spec["components"]["schemas"][name])
        if key == ("GET", "/api/geofences/dashboard"):
            require(handlers[0].result == "List<DashboardGeofence>", f"{label} cambió el retorno Java.")
            output = op["responses"]["200"]["content"][JSON]["schema"]
            require(output["type"] == "array" and
                    output["items"]["$ref"] == "#/components/schemas/DashboardGeofence",
                    f"{label} debe devolver una lista de DashboardGeofence.")
            check_record("DashboardGeofence", spec["components"]["schemas"]["DashboardGeofence"])
        observed = op.get("x-prueba-local", {})
        require(set(observed) <= set(op["responses"]), f"{label} contiene estados sin documentar.")
        require(all(type(n) is int and n > 0 for n in observed.values()),
                f"{label} contiene recuentos de prueba inválidos.")
        require(any(status.startswith("2") for status in observed),
                f"{label} sin una respuesta exitosa en la muestra de la edición.")
        revision = op.get("x-revision-prueba-local", spec["info"]["x-revision-prueba-local"])
        observations[revision] += sum(observed.values())
    totals = examples(spec, operations, views)
    print(f"FIR-API · {len(java)} operaciones, {sum(map(len, java.values()))} métodos Java, "
          f"{len(spec['components']['schemas'])} esquemas, "
          f"{len(used)} RF, ejemplos de {totals['solicitudes']} solicitudes y {totals['respuestas']} respuestas. "
          "Intercambios por revisión " + ", ".join(f"{rev} ({n})" for rev, n in observations.items()) + ".")


def snake(name):
    return re.sub(r"(?<!^)([A-Z])", r"_\1", name).lower()


def verify_database():
    dictionary = (BASE / "diccionario.md").read_text(encoding="utf-8")
    sections = re.split(r"^## (\w+)$", dictionary, flags=re.M)
    documented = dict(zip(sections[1::2], sections[2::2]))
    require(len(documented) == len(sections[1::2]), "Tabla duplicada en el diccionario.")
    entities = {}
    for file in sorted((JAVA / "entity").glob("*.java")):
        source = file.read_text(encoding="utf-8")
        if "@Entity" not in source:
            continue
        explicit = re.search(r'@Table\(\s*name\s*=\s*"(\w+)"', source)
        table = explicit[1] if explicit else snake(file.stem)
        fields, start = [], 0
        for m in re.finditer(r"private\s+[\w.\[\]]+\s+(\w+)\s*[=;]", source):
            annotations, start = source[start:m.start()], m.end()
            column = re.search(r'@(?:Join)?Column\([^)]*?name\s*=\s*"(\w+)"', annotations)
            suffix = "_id" if re.search(r"@(?:ManyToOne|OneToOne)\b", annotations) else ""
            fields.append(column[1] if column else snake(m[1]) + suffix)
        entities[table] = fields
    compare("Tablas del diccionario", entities, documented)
    for table, fields in entities.items():
        rows = re.findall(r"^\| `(\w+)` \|", documented[table], re.M)
        compare(f"Columnas de {table}", fields, rows)
        require(len(rows) == len(set(rows)), f"Columna duplicada en {table}.")
    print(f"FIR-DB · {len(entities)} tablas y {sum(map(len, entities.values()))} columnas JPA.")


if __name__ == "__main__":
    try:
        verify_api()
        verify_database()
    except (OpenAPIValidationError, ValueError, KeyError, OSError, StopIteration) as error:
        sys.exit(f"Falló la comprobación de contratos. {error}")
