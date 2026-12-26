"""Exporta FIR-DB y FIR-API con el estilo común y el contrato como fuente de las fichas."""
import json
import sys
from html import escape

from bs4 import BeautifulSoup

import publicar

DB_REV = 'ae182f1'
CSS = """
nav a {font-size:9.6pt;padding:.85mm 0}
nav h2 {margin:3mm 0 1mm}
pre {font-size:8.7pt;break-inside:avoid;overflow-wrap:anywhere}
code {overflow-wrap:anywhere}
#diccionario table.c4 {font-size:8.6pt}
#diccionario table.c4 td:first-child {width:26%}
#diccionario table.c4 td:nth-child(2) {width:20%}
#diccionario table.c4 td:nth-child(3) {width:21%}
#diccionario table.c4 td {padding:1.5mm 1.7mm}
#diccionario h2 {font-family:Menlo,monospace;font-size:14pt}
#diccionario h2+p {break-after:avoid}
#diccionario article {break-inside:avoid}
#fuentes section {columns:2;column-gap:7mm}
#fuentes article {break-inside:avoid;margin:0 0 2.7mm}
#fuentes h3 {font-size:9.7pt;margin:0 0 1.2mm}
#fuentes div {padding:.48mm 0;border-bottom:1px solid #deebf0;font:8.4pt Menlo}
.index {columns:2;column-gap:7mm;margin-top:5mm}
.index a {display:block;padding:.8mm 0;border-bottom:1px solid #deebf0;font:8.7pt Menlo}
#base-datos table td {padding:1.7mm 1.8mm}
#base-datos table.c4 td:first-child {width:21%}
#base-datos table.c4 {font-size:8.5pt}
#base-datos table.c3 td:first-child {width:26%}
#api img {max-height:141mm}
figure {break-after:auto}
figure+p {break-before:avoid}
.entry {border-top:.45mm solid #9ebdcb;padding:2.7mm 0 1.5mm;break-inside:avoid;font-size:9.6pt;line-height:1.35}
.entry h3 {font-size:11.4pt;color:#123d61;margin:.8mm 0}
.entry p {margin:1mm 0}
.entry .verb {font-weight:bold;display:inline-block;background:#0b716d;color:white;padding:.5mm 1.6mm;margin-right:2mm;font: bold 9pt Arial}
.entry .uri {font:bold 9.1pt Menlo;color:#174463;overflow-wrap:anywhere}
.entry b {color:#0d605d}
.entry footer {margin:1.8mm 0 1mm;color:#456276;font-size:8.25pt}
.entry a,.shape a {color:#086395;font-family:Menlo;font-size:.92em}
.shape {font-size:9.4pt;line-height:1.32}
.shape.short {break-inside:avoid}
.shape h3 {border-top:.45mm solid #92b9cc;padding-top:2.5mm;margin:3mm 0 1mm;font-family:Menlo;font-size:12pt}
.shape p {margin:1mm 0 2mm;break-after:avoid}
.shape table {margin:0 0 4mm;font-size:8.6pt;line-height:1.25}
.shape td,.shape th {padding:1.1mm 1.7mm}
.shape td:first-child {width:31%;font:8.4pt Menlo;color:#0b456f}
.shape td:nth-child(2) {width:23%}
.shape sup {color:#08796f;font: bold 7pt Arial}
.shape code {font-size:8pt}
"""


def html(text):
    return BeautifulSoup(text, 'html.parser')


def printable(value):
    return escape(json.dumps(value, ensure_ascii=False)) if not isinstance(value, str) else escape(value)


def typename(s):
    if s.get('enum') == [None]:
        return 'null'
    if '$ref' in s:
        name = s['$ref'].split('/')[-1]
        return f'<a href="#dto-{name}">{name}</a>'
    if 'allOf' in s:
        return typename(s['allOf'][0])
    for operator in ('anyOf', 'oneOf'):
        if operator in s:
            return ' o '.join(typename(x) for x in s[operator])
    if s['type'] == 'array':
        return typename(s['items']) + '[]'
    if isinstance(s.get('additionalProperties'), dict):
        return 'mapa de ' + typename(s['additionalProperties'])
    return s.get('format') or {'string': 'texto', 'number': 'número', 'integer': 'entero',
                                'boolean': 'booleano', 'object': 'objeto'}[s['type']]


def operation(path, method, op):
    verb = method.upper()
    url = escape(path)
    q, headers = [], []
    for param in op.get('parameters', []):
        if param['in'] == 'query':
            default = param['schema'].get('default')
            label = param['name'] + ('*' if param['required'] else '')
            if default is not None:
                label += '=' + printable(default)
            q.append(label)
        elif param['in'] == 'header':
            headers.append(escape(param['name']) + ('*' if param['required'] else ''))
    params = ' · '.join(q)
    payloads = op.get('requestBody', {}).get('content', {})
    body = typename(payloads['application/json']['schema']) if payloads else 'sin cuerpo'
    if 'multipart/form-data' in payloads:
        part = payloads['multipart/form-data']['schema']['required'][0]
        body += f' en JSON o multipart con <code>{part}</code> e <code>image</code> opcional'
    inputs = (f'<b>Consulta</b> &nbsp; <code>{params}</code> &nbsp; · &nbsp; ' if q else '')
    if headers:
        inputs += f'<b>Cabecera</b> &nbsp; <code>{", ".join(headers)}</code> &nbsp; · &nbsp; '
    ok = {k:v for k,v in op['responses'].items() if k.startswith('2')}
    outputs = {}
    for status, response in ok.items():
        content = response.get('content', {})
        output = (typename(content['application/json']['schema']) if 'application/json' in content
                  else ', '.join(content) if content else 'sin cuerpo')
        if 'Preference-Applied' in response.get('headers', {}) and content:
            output += ' o sin cuerpo'
        outputs.setdefault(output, []).append(status)
    output = ' · '.join('/'.join(codes) + ' ' + text for text, codes in outputs.items())
    errors = ', '.join(k for k in op['responses'] if k not in ok)
    observed = ', '.join(sorted(op['x-prueba-local']))
    if 'x-revision-prueba-local' in op:
        observed += ' (' + escape(op['x-revision-prueba-local']) + ')'
    detail = escape(op['description'].removeprefix('Acceso requerido — '))
    controller = op['x-controlador']
    source = publicar.GITHUB + f'blob/{publicar.REV}/src/main/java/com/example/pettracker/controller/{controller}.java'
    refs = ' · '.join(op['x-requisitos'])
    return html(f"""<article id="{op['operationId']}" class="entry">
        <div class="uri"><span class="verb">{verb}</span>{url}</div>
        <h3>{escape(op['summary'])}</h3>
        <p><b>Acceso</b> &nbsp; {detail}</p><p>{inputs}<b>Entrada</b> &nbsp; {body}</p>
        <p><b>Salida</b> &nbsp; {output}</p>
        <p><b>Errores</b> &nbsp; {errors} &nbsp; · &nbsp; <b>Estados observados</b> &nbsp; {observed}</p>
        <footer><a href="{source}">{controller}</a> &nbsp; · &nbsp; {refs}</footer>
        </article>""")


def operations(spec):
    doc = html("""<main id="operaciones"><h1>Referencia de operaciones HTTP</h1>
      <p>Los campos de ruta son enteros de 64 bits obligatorios. En la consulta, un asterisco indica un parámetro obligatorio y «=» indica el valor predeterminado. Los corchetes designan listas. Los nombres de tipos enlazan con su definición y los controladores con su ubicación en el repositorio.</p>
      <p>Los estados observados corresponden a la muestra histórica de ae182f1 salvo cuando la ficha indica otra revisión. El catálogo de errores explica el alcance de los códigos. Los RF remiten al catálogo de requisitos.</p></main>""").main
    for tag in spec['tags']:
        doc.append(html(f'<h2 id="grupo-{publicar.slug(tag["name"])}">{tag["name"]}</h2>'))
        for path, methods in spec['paths'].items():
            for method, op in methods.items():
                if tag['name'] in op['tags']:
                    doc.append(operation(path, method, op))
    return doc


def field_rules(field):
    notes = [label for key,label in [('nullable','Admite null'), ('readOnly','Solo salida'),
                                     ('writeOnly','Solo entrada'), ('uniqueItems','Sin repeticiones')]
             if field.get(key)]
    if field.get('enum'):
        notes.append(' / '.join(printable(v) for v in field['enum'] if v is not None))
    for key, rule in [('minLength','Longitud mínima'), ('maxLength','Longitud máxima'),
                      ('minimum','Mayor que' if field.get('exclusiveMinimum') else 'Mínimo'),
                      ('minItems','Elementos mínimos'), ('maxItems','Elementos máximos'),
                      ('default','Predeterminado')]:
        if key in field:
            notes.append(rule+' '+printable(field[key]))
    if 'description' in field:
        notes.append(escape(field['description']))
    return ' · '.join(notes) or '—'


def schemas(spec):
    doc = html("""<main id="esquemas"><h1>Diccionario de mensajes</h1>
       <p>El asterisco indica presencia obligatoria en el esquema. «Admite null» permite el valor JSON nulo, incluso para una clave obligatoria. Los miembros de salida exclusivos no se envían al crear o editar. Las reglas entre campos se explican en la ficha del mensaje.</p>
       <p>Un guion indica que no hay otra condición documentada para el campo. Los límites de almacenamiento identificados como tales pueden aplicarse al persistir. Las listas llevan [] y las fechas con hora local se explican en las reglas de tiempo.</p></main>""").main
    definitions = spec['components']['schemas']
    links = ''.join(f'<a href="#dto-{k}">{k}</a>' for k in sorted(definitions))
    doc.append(html(f'<div class="index">{links}</div>'))
    for name, schema in sorted(definitions.items()):
        variants = schema.get('oneOf', [schema])
        card = html('<article class="shape"></article>').article
        if sum(len(v.get('properties', {})) for v in variants) <= 10:
            card['class'].append('short')
        card.append(html(f'<h3 id="dto-{name}">{name}</h3><p>{escape(schema["description"])}</p>'))
        if schema.get('nullable'):
            card.append(html('<p>El objeto completo admite null.</p>'))
        if schema.get('additionalProperties') is False:
            card.append(html('<p>Solo se admiten los campos de la tabla.</p>'))
        elif isinstance(schema.get('additionalProperties'), dict):
            card.append(html('<p>Valor por clave &nbsp; '+typename(schema['additionalProperties'])+'</p>'))
        for variant in variants:
            fields = variant.get('properties', {})
            if not fields:
                continue
            if 'title' in variant:
                card.append(html(f'<p><b>{escape(variant["title"])}</b></p>'))
            rows = ''
            for key, field in fields.items():
                marker = '<sup> *</sup>' if key in variant.get('required', []) else ''
                rows += f'<tr><td>{key}{marker}</td><td>{typename(field)}</td><td>{field_rules(field)}</td></tr>'
            card.append(html('<table><thead><tr><th>Campo</th><th>Tipo</th><th>Condiciones y significado</th>'
                             f'</tr></thead><tbody>{rows}</tbody></table>'))
        doc.append(card)
    return doc


def dictionary():
    doc = publicar.section('diccionario.md')
    for heading in doc.select('h2'):
        block = html('<article></article>').article
        heading.insert_before(block)
        block.append(heading.extract())
        while block.find_next_sibling() and block.find_next_sibling().name != 'h2':
            block.append(block.find_next_sibling().extract())
    return doc


def with_sources(chapters):
    """Resuelve las referencias del repositorio dentro del PDF para su lectura sin red."""
    files = {}
    for chapter in chapters:
        for a in chapter.select('a[href]'):
            target = a['href']
            for kind in ('tree', 'blob'):
                prefix = publicar.GITHUB + kind + '/' + publicar.REV + '/'
                if target.startswith(prefix):
                    path = target[len(prefix):].split('#')[0]
                    if not (publicar.ROOT / path).exists():
                        raise FileNotFoundError(path)
                    anchor = files.setdefault(path, f'archivo-{len(files)}')
                    a.attrs.pop('data-link', None)
                    a['href'] = '#' + anchor
    doc = html(f"""<main id="fuentes"><h1>Archivos de referencia</h1>
       <p>Ubicaciones en el repositorio firuappbe, revisión {publicar.REV}. Cada título indica un directorio
       relativo a la raíz. Para inspeccionar un archivo de esa revisión con Git, sustituir la ruta
       del ejemplo por la del archivo elegido.</p>
       <pre>git show {publicar.REV}:src/main/resources/application.yml</pre><section></section></main>""").main
    groups = {}
    for path, key in sorted(files.items()):
        folder, _, name = path.rpartition('/')
        groups.setdefault(folder or 'Raíz del repositorio', []).append(
            f'<div id="{key}">{escape(name)}</div>')
    for folder, rows in groups.items():
        doc.section.append(html(f'<article><h3>{escape(folder)}</h3>{"".join(rows)}</article>'))
    return [*chapters, doc]


if __name__ == '__main__':
    publicar.CSS += CSS
    chosen = sys.argv[1:] or ['db','api']
    if set(chosen) - {'db','api'}:
        raise SystemExit('Uso: publicar-contratos.py [db] [api]')
    if 'db' in chosen:
        publicar.REV = DB_REV
        publicar.publish('Base-de-datos','FIR-DB','Diseño de la base de datos',
            'Relaciones, diccionario de datos, transacciones, rendimiento y recuperación en PostgreSQL y PostGIS.',
            with_sources([publicar.section('base-datos.md'), dictionary()]))
    if 'api' in chosen:
        spec = json.loads((publicar.BASE / 'openapi.json').read_text(encoding='utf-8'))
        publicar.REV = spec['info']['x-revision']
        if publicar.REV not in (publicar.BASE / 'api.md').read_text(encoding='utf-8'):
            raise ValueError('La guía no identifica la revisión del contrato')
        publicar.publish('API','FIR-API','Especificación de la API',
            'Guía de integración, permisos, secuencias y referencia de operaciones y mensajes del backend.',
            with_sources([publicar.section('api.md'), operations(spec), schemas(spec)]),
            edition='1.0-rc.3', date='26 de diciembre de 2026')
