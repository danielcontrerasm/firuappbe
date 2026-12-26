"""Genera las dos publicaciones a partir de documentos, catálogo y figuras locales."""
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.parse import urlsplit, unquote, quote
import base64
import os
import re
import shutil
import subprocess

from bs4 import BeautifulSoup
import markdown

BASE = Path(__file__).resolve().parent
ROOT = BASE.parents[1]
REV = '62bb198'
GITHUB = 'https://github.com/danielcontrerasm/firuappbe/'
CHROME = (os.environ.get('CHROME') or shutil.which('chromium') or shutil.which('google-chrome')
          or '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome')
CSS = (BASE / 'imprimir.css').read_text(encoding='utf-8')


def slug(title):
    return re.sub(r'[^\w -]', '', title.lower()).replace(' ', '-')


def section(path):
    path = (BASE / path).resolve()
    html = markdown.markdown(path.read_text(encoding='utf-8'), extensions=['tables', 'fenced_code', 'sane_lists'])
    soup = BeautifulSoup('<main>' + html + '</main>', 'html.parser')
    doc = soup.main
    doc['id'] = path.stem
    for h in doc.select('h1,h2,h3'):
        h['id'] = path.stem + '-' + slug(h.text)
    for a in doc.select('a[href]'):
        link = urlsplit(a['href'])
        if link.scheme:
            continue
        dest = (path.parent / unquote(link.path)).resolve() if link.path else path
        if not dest.is_relative_to(ROOT):
            a.unwrap()
            continue
        a['data-link'] = dest.stem + ('-' + unquote(link.fragment) if link.fragment else '')
        if dest.is_relative_to(BASE):
            a['href'] = ''  # Resolución dentro del volumen después de reunir los anexos.
        else:
            kind = 'tree' if dest.is_dir() else 'blob'
            a['href'] = f'{GITHUB}{kind}/{REV}/{dest.relative_to(ROOT)}' + ('#' + link.fragment if link.fragment else '')
    for table in doc.select('table'):
        table['class'] = 'c' + str(len(table.select('th')))
    for img in doc.select('img'):
        svg = (path.parent / img['src']).read_bytes()
        img['src'] = 'data:image/svg+xml;base64,' + base64.b64encode(svg).decode()
        img.parent.name = 'figure'
    return doc


def group(doc, pattern, style):
    for h in doc.select('h3'):
        if not re.match(pattern, h.text):
            continue
        wrapper = BeautifulSoup('<article></article>', 'html.parser').article
        wrapper['class'] = style
        h.insert_before(wrapper)
        wrapper.append(h.extract())
        while wrapper.find_next_sibling() and wrapper.find_next_sibling().name not in ('h2', 'h3'):
            wrapper.append(wrapper.find_next_sibling().extract())



def catalog():
    doc = section('../catalogo-requisitos.md')
    doc.h1.string = 'Anexo · Catálogo y verificación'
    # Los antecedentes y la oferta comercial siguen disponibles en el catálogo fuente.
    for heading in list(doc.select('h2,h3')):
        if heading.text in ['Actores y permisos', 'Transporte', 'Compromisos comerciales y operativos',
                            'Funcionalidades previstas o expresamente fuera del alcance actual',
                            'Uso y mantenimiento del catálogo', 'Fuentes']:
            for node in list(heading.find_next_siblings()):
                if node.name in ['h2','h3']:
                    break
                node.decompose()
            heading.decompose()
    for p in list(doc.h1.find_next_siblings()):
        if p.name == 'h2':
            break
        p.decompose()
    doc.h1.insert_after(BeautifulSoup('<p>Detalle de los 134 requisitos funcionales del ámbito de FiruApp y los 57 requisitos de calidad. Los antecedentes de TransitGPS, las propuestas futuras y los compromisos comerciales se consultan en el catálogo del repositorio.</p>', 'html.parser'))
    for table in doc.select('table'):
        if not table.tbody or not re.match(r'R(N)?F-',table.tbody.td.text):
            continue
        for row in table.tbody.select('tr'):
            key,title,rule,check,state,source = [td.decode_contents() for td in row.select('td')]
            card = f"""<article class="item" id="{key}"><h4><span>{state}</span><b>{key}</b> · {title}</h4>
              <p>{rule}</p><p><b>Aceptación. </b>{check}</p><footer>{source}</footer></article>"""
            table.insert_before(BeautifulSoup(card,'html.parser'))
        table.decompose()
    assert len(doc.select('.item')) == 191
    return doc


def publish(kind, code, title, subtitle, chapters, *, edition='1.0-rc.1', date='25 de diciembre de 2026'):
    ids = {node['id'] for doc in chapters for node in [doc, *doc.select('[id]')]}
    links = ''
    for doc in chapters:
        for a in doc.select('a[data-link]'):
            key = a.attrs.pop('data-link')
            if key in ids:
                a['href'] = '#' + quote(key)
            elif not a.get('href'):
                a.unwrap()
        links += f'<h2><a href="#{doc["id"]}">{doc.h1.text}</a></h2><div class="links">'
        headings = 'h2, .case h3' if doc['id'] == 'requisitos' else 'h2'
        for h in doc.select(headings):
            links += f'<a href="#{quote(h["id"])}">{h.text}</a>'
        links += '</div>'
    cover = f"""<header><strong>FiruApp</strong><small>{code} &nbsp; / &nbsp; INGENIERÍA DE SOFTWARE</small>
      <h1>{title}</h1><p>{subtitle}</p><aside>Versión {edition} · Para revisión<br>{date}<br>Revisión de código {REV}</aside>
      <svg viewBox="0 0 360 360" fill="none" stroke="#216089" stroke-width="1.3">
      <circle cx="179" cy="180" r="169"/><circle cx="179" cy="180" r="129"/><circle cx="179" cy="180" r="89"/>
      <path d="M10 181H350 M179 10V350"/><path stroke="#4CDDC6" stroke-width="5" stroke-linecap="round"
      d="M34 256L99 208L135 220L181 179L232 155L277 92"/>
      <circle cx="181" cy="179" r="11" fill="#4CDDC6"/><circle cx="34" cy="256" r="7" fill="white"/>
      <circle cx="277" cy="92" r="8" fill="white"/></svg></header>"""
    style = CSS.replace('var(--documento)',f'"{code}    /    FiruApp     ·     {REV}"')
    style = style.replace('var(--edicion)', f'"{edition}     ·     Para revisión"')
    output = BASE / f'FiruApp-{kind}.pdf'
    with TemporaryDirectory() as tmp:
        page = Path(tmp) / 'index.html'
        page.write_text(f'<!doctype html><html lang="es"><meta charset="utf-8"><title>FiruApp · {title}</title>'
                        f'<style>{style}</style><body>{cover}<nav><h1>Contenido</h1>{links}</nav>'
                        + ''.join(map(str,chapters)) + '</body></html>',encoding='utf-8')
        pdf = Path(tmp) / output.name
        process = subprocess.run([CHROME,'--headless','--disable-gpu','--no-first-run','--disable-background-networking',
                        '--no-default-browser-check',f'--user-data-dir={tmp}/profile','--no-pdf-header-footer',
                        f'--print-to-pdf={pdf}',page.as_uri()],timeout=120)
        if process.returncode:
            # Chrome can fail on profile shutdown after finalizing the document.
            if not pdf.exists() or not pdf.read_bytes().rstrip().endswith(b'%%EOF'):
                process.check_returncode()
            print('Chrome terminó con código', process.returncode, 'después de la exportación. Revisar', output.name)
        if pdf.stat().st_size < 100000:
            raise ValueError('PDF incompleto')
        shutil.copyfile(pdf,output)
        print(output.name,output.stat().st_size)


if __name__ == '__main__':
    req = section('requisitos.md')
    group(req, r'CU-', 'case')
    diagrams = section('diagramas.md')
    group(diagrams, r'\d\d', 'model')
    usecases = BeautifulSoup('<main id="casos"><h1>Actores y objetivos</h1></main>','html.parser').main
    for model in diagrams.select('.model')[:3]:
        usecases.append(BeautifulSoup(str(model),'html.parser'))
    publish('Requisitos','FIR-SRS','Especificación de requisitos',
            'Casos de uso, requisitos funcionales, atributos de calidad y criterios de aceptación.',
            [req,usecases,catalog()])
    api = section('../matriz-trazabilidad-api.md')
    api['class'] = 'api'
    publish('Arquitectura','FIR-ARQ','Arquitectura de software',
            'Componentes, datos, comportamiento, decisiones técnicas y evaluación del rendimiento.',
            [section('arquitectura.md'), diagrams, section('rendimiento.md'), api])
