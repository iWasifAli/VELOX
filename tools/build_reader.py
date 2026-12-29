#!/usr/bin/env python3
"""Build the offline VELOX reading edition with Pandoc and Python lxml."""
import re
import subprocess
from pathlib import Path
from html import escape as esc
from urllib.parse import unquote, urlsplit
from lxml import html, etree

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build' / 'VELOX-Specifications.html'
docs, missing = {}, []


def load(rel, key, group, label, number=''):
    path = ROOT / rel
    if not path.is_file():
        missing.append(str(rel))
        return
    md = path.read_text(encoding='utf-8')
    data = subprocess.check_output([
        'pandoc', '-f', 'gfm-raw_html', '-t', 'html5', '--wrap=none',
        '--lua-filter', ROOT / 'tools/reader_filter.lua',
    ], input=md, encoding='utf-8')
    tree = html.fragment_fromstring(data, create_parent='div')
    header = tree.find('h1')
    title = header.text_content().strip() if header is not None else label
    title = re.sub(r'^Feature Specification\s*[—:-]\s*', '', title)
    if group == 'Review':
        title = 'Specification review · ' + label
    doc = dict(tree=tree, key=key, label=label or title, title=title, number=number,
               group=group, path=path, ids={}, md=md)
    docs[path] = doc
    def assign(el, raw):
        slug = key + '-' + raw
        doc['ids'][raw.lower()] = slug
        el.set('id', slug)
    for el in tree.xpath('//*[@id]'):
        if el is header:
            doc['ids'][el.get('id').lower()] = key
        else:
            assign(el, el.get('id'))
    if header is not None:
        tree.remove(header)
    for el in tree.xpath('.//li/strong[1] | .//li/p/strong[1] | .//td[1]'):
        identifier = el.text_content().strip().rstrip(':')
        if re.fullmatch(r'(?:(?:FR|SC|NFR|ADR)-\d+|[QD]\d+)', identifier) and identifier.lower() not in doc['ids']:
            assign(el, identifier.lower())
            el.set('class', 'identifier')
    for idx, el in enumerate(tree.xpath('.//p|.//li|.//tr')):
        if not el.get('id'):
            el.set('id', f'{key}-text-{idx}')
    for tbl in tree.iter('table'):
        area = etree.Element('div', {'class':'table-wrap','tabindex':'0','role':'region','aria-label':'Scrollable table'})
        if len(tbl.xpath('.//thead/tr/th'))>3:
            area.set('class','table-wrap wide')
        tbl.getparent().replace(tbl, area)
        area.append(tbl)
    for pre in tree.iter('pre'):
        pre.set('tabindex','0')
        if 'mermaid' in pre.classes:
            pre.set('aria-label', 'Mermaid diagram source')
    return doc


# A curated order for the main chapters, with new pages automatically added
# to their section. Preserve the public anchors of the original reader.
chapters = {
    'product': ['vision', 'constitution', 'requirements', 'user-journeys', 'decisions'],
    'design': ['design-system', 'themes', 'motion', '3d-guidelines', 'accessibility', 'frontend', 'website'],
    'architecture': ['overview', 'android', 'cloud', 'data', 'contracts', 'navigation', 'voice', 'decisions', 'delivery'],
    'quality': ['non-functional-requirements', 'compatibility', 'performance', 'release-criteria'],
    'security': ['privacy-and-security'],
    'operations': ['service-operations', 'testing-and-delivery'],
}
labels = {
    'vision': 'Vision', 'requirements': 'Requirements', 'decisions': 'Decision register',
    'user-journeys': 'User journeys', '3d-guidelines': '3D guidelines', 'motion': 'Motion',
    'themes': 'Themes', 'design-system': 'Design system', 'accessibility': 'Accessibility',
    'frontend': 'Frontend toolkit', 'website': 'Public website', 'compatibility': 'Compatibility',
    'performance': 'Performance', 'release-criteria': 'Release criteria',
}

load('docs/product/vision.md', 'vision', 'Product', 'Vision')
load('.specify/memory/constitution.md', 'constitution', 'Product', 'Constitution')
for path in sorted((ROOT / 'docs').rglob('*.md')):
    if path in docs:
        continue
    rel = path.relative_to(ROOT / 'docs').with_suffix('')
    folder = rel.parts[0]
    group = folder.title() if folder in chapters else 'Reference'
    key = '-'.join(rel.parts)
    if folder in ('product', 'design', 'quality') and len(rel.parts) == 2 and rel.name in labels:
        key = rel.name
    load(path.relative_to(ROOT), key, group, labels.get(key, ''))

# Keep vehicle studies accessible from the catalog when the reader is offline.
for path in sorted((ROOT / 'assets/vehicle-art').glob('*.md')):
    if path.name != 'README.md':
        load(path.relative_to(ROOT), 'vehicle-art-' + path.stem, 'Reference', '')

specs=[]
for f in sorted((ROOT/'specs').glob('*/spec.md')):
    n = f.parent.name.split('-')[0]
    specs.append(load(f.relative_to(ROOT),'feature-'+n,'Features','',n))
for d in specs:
    load((d['path'].parent/'checklists/requirements.md').relative_to(ROOT),'review-'+d['number'],'Review',d['label'],d['number'])

links_skipped=set()
for d in docs.values():
    tree = d['tree']
    for link in tree.iter('a'):
        url=urlsplit(link.get('href',''))
        if url.scheme in ('http','https','mailto'):
            link.set('rel','noopener noreferrer')
            link.set('target','_blank')
            continue
        target = (d['path'].parent/unquote(url.path)).resolve() if url.path else d['path']
        if target.name == 'README.md' and target.parent==ROOT:
            link.set('href','#cover')
        elif target in docs:
            dest=docs[target]
            frag=unquote(url.fragment).lower()
            if frag and frag not in dest['ids']:
                links_skipped.add(f"{d['key']} → {target.name}#{frag}")
            link.set('href','#'+dest['ids'].get(frag,dest['key']))
        elif (target.is_relative_to(ROOT) and target.is_file() and
              (target.suffix.lower() != '.md' or target.relative_to(ROOT).parts[0] in {'android', 'tools', 'web'})):
            # The offline book contains the docs, not the source tree.
            link.tag='span'
            link.attrib.pop('href',None)
            filename = target.relative_to(ROOT).as_posix()
            if filename != link.text_content().strip():
                etree.SubElement(link, 'code', {'class': 'source-path'}).text = filename
        else:
            links_skipped.add(f"{d['key']} → {link.get('href')}")
    for heading in tree.xpath('.//h2|.//h3|.//h4|.//h5|.//h6'):
        if 'id' in heading.attrib:
            anchor=etree.SubElement(heading,'a',{'class':'pin','href':'#'+heading.get('id'),'aria-label':'Link to this section'})
            anchor.text=' #'

css = r"""
*{box-sizing:border-box}
:root{--ink:#162831;--muted:#51616a;--link:#006b66;--teal:#5befd9;--line:#dce4e5;--bg:#fff;--soft:#f4f7f7;--focus:#e48118;--tint:#ddf5ef;--top:60px;--side:298px;--mono:'SFMono-Regular',Consolas,'Liberation Mono',monospace}
html[data-theme=night]{color-scheme:dark;--ink:#edf4f5;--muted:#a7b8bd;--bg:#101b21;--soft:#18272f;--line:#31424b;--link:#62e5d1;--tint:#163942}
body{margin:0;font:16px/1.62 system-ui,-apple-system,Segoe UI,sans-serif;background:var(--bg);color:var(--ink);overflow-wrap:anywhere}
a{color:var(--link);text-underline-offset:3px;text-decoration-thickness:1px}
a:hover{text-decoration-thickness:2px}
button,input{font:inherit;color:inherit}
button{border:1px solid var(--line);background:var(--bg);border-radius:8px;font-size:13px;font-weight:600;cursor:pointer;min-height:36px;padding:0 13px}
button:hover{background:var(--tint);color:var(--link)}
:focus-visible{outline:3px solid var(--focus);outline-offset:2px}
::selection{background:#8befdf;color:#052927}
[hidden]{display:none!important}
[id]{scroll-margin-top:calc(var(--top) + 24px)}
header{z-index:3;position:fixed;top:0;inset-inline:0;height:var(--top);display:flex;align-items:center;gap:12px;border-bottom:1px solid var(--line);padding:0 22px;background:var(--bg)}
header .logo{display:flex;align-items:center;gap:10px;letter-spacing:.1em;font-weight:900;font-style:italic;font-size:20px;text-decoration:none;color:var(--ink)}
header .logo svg{width:32px;color:var(--link)}
.crumb{white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:var(--muted);font-size:13px;padding-left:20px;margin-left:10px;border-left:1px solid var(--line)}
.grow{flex:1}
#menu,#shade{display:none}
aside{position:fixed;left:0;bottom:0;top:var(--top);width:var(--side);border-right:1px solid var(--line);background:var(--soft);display:flex;flex-direction:column;z-index:2}
.lookup{padding:19px 18px 10px}
.lookup input{display:block;width:100%;border:1px solid var(--line);background:var(--bg);border-radius:8px;padding:10px 13px;font-size:14px}
.lookup input::placeholder{color:var(--muted)}
nav{overflow:auto;overscroll-behavior:contain;padding:0 12px 90px;scrollbar-width:thin}
nav h2,.tag{font:700 12px/1.4 var(--mono);text-transform:uppercase;letter-spacing:.11em;color:var(--muted)}
nav h2{margin:21px 12px 7px}
nav a{display:flex;gap:9px;align-items:baseline;padding:7px 12px;border-radius:7px;text-decoration:none;font-weight:500;font-size:14px;color:var(--ink);line-height:1.34}
nav a:hover,nav a[aria-current]{background:var(--tint);color:var(--link)}
nav a[aria-current]{font-weight:700}
nav small{flex-shrink:0;font:12px var(--mono);color:var(--muted)}
#empty{padding:0 12px;font-size:14px}
main{margin-left:var(--side);padding:calc(var(--top) + 28px) clamp(24px,4.5vw,90px) 80px;min-width:0}
.inner{max-width:930px;margin:auto}
#cover{position:relative;isolation:isolate;background:#0d222c;color:#f5feff;border-radius:17px;padding:40px 38px 28px;overflow:hidden;scroll-margin-top:96px}
#cover .tag{color:var(--teal)}
#cover h1{font-size:clamp(34px,4.1vw,58px);font-weight:680;line-height:1.06;letter-spacing:-.046em;margin:22px 0 15px}
#cover p{font-size:15px;color:#b9d5dd;margin:0}
#cover .art{width:51%;position:absolute;right:1%;top:6%;height:63%;z-index:-1}
#stats{display:flex;gap:14px 28px;align-items:baseline;flex-wrap:wrap;border-top:1px solid #314a54;padding-top:18px;margin-top:32px;color:#cfdee2;font-size:13px}
#stats strong{font:600 17px var(--mono);margin-right:5px;color:#fff}
article{padding:45px 0 36px;border-bottom:1px solid var(--line);scroll-margin-top:var(--top)}
article .tag{display:flex;gap:14px;align-items:center;justify-content:space-between;letter-spacing:.09em}
article .tag a{font-size:12px;text-decoration:none;letter-spacing:0;text-transform:none}
article h1{font-size:clamp(29px,3vw,44px);max-width:34ch;text-wrap:balance;letter-spacing:-.038em;line-height:1.13;margin:14px 0 26px;font-weight:730}
article h2{margin:40px 0 16px;padding-top:12px;border-top:1px solid var(--line);font-size:25px;letter-spacing:-.025em;line-height:1.2}
article h3{font-size:19px;margin:30px 0 8px;line-height:1.36;letter-spacing:-.012em}
article p,article li,article h3{max-width:78ch}
article p{margin:12px 0}
article ul,article ol{padding-left:1.45em}
article li{padding-left:4px;margin-bottom:8px}
article li::marker{color:var(--link);font-weight:650}
article hr{margin:28px 0;border:0;border-top:1px solid var(--line)}
article blockquote{margin:16px 0;padding:6px 20px;border-left:3px solid var(--link);background:var(--soft)}
article :target{background:var(--tint);border-radius:3px}
article .pin{text-decoration:none;opacity:0;font-size:.84em}
article :is(h2,h3,h4,h5,h6):hover .pin,.pin:focus{opacity:1}
article[data-group=Features] h1+p{background:var(--soft);border-left:3px solid var(--link);padding:13px 20px;line-height:1.65;font-size:15px}
article .identifier,code{font: .9em/1.4 var(--mono);color:var(--link)}
article .identifier{font-weight:650;white-space:nowrap}
code{padding:.12em .32em;border-radius:4px;background:var(--soft)}
.source-path{margin-left:.35em;color:var(--muted)}
pre{overflow:auto;white-space:pre;background:var(--soft);padding:19px;border-radius:10px;line-height:1.3}
pre code{padding:0;color:var(--ink)}
pre.mermaid::before{content:"Mermaid diagram source";display:block;margin-bottom:.8em;color:var(--muted);font:600 13px system-ui}
.table-wrap{margin:18px 0 24px;border:1px solid var(--line);border-radius:10px;overflow-x:auto}
table{border-collapse:collapse;width:100%;font-size:14.5px;line-height:1.46;overflow-wrap:break-word}
th,td{text-align:left;vertical-align:top;padding:12px 15px}
th{background:var(--soft);font-weight:700}
td{border-top:1px solid var(--line)}
tbody tr:hover td{background:var(--soft)}
td:first-child{font-weight:600}
#decisions table{min-width:640px}
#decisions td:nth-child(2){width:17%}
#decisions td:last-child{width:19%}
#decisions td:last-child a{font:14px var(--mono)}
footer{display:flex;justify-content:space-between;gap:15px;color:var(--muted);font-size:14px;padding-top:28px}
@media(max-width:1160px){:root{--side:265px}#cover{padding:32px 27px 24px}#cover .art{top:7%;width:49%;height:60%}#cover p{width:50%}#stats{gap:12px 20px}}
@media(max-width:940px){
 :root{--top:56px;--side:min(360px,88vw)}
 header{padding:0 14px;gap:8px}header .logo{font-size:18px;gap:6px}header .logo svg{width:26px}
 aside{display:none}#menu{display:inline-block}body.open aside{display:flex}body.open #shade{display:block;position:fixed;inset:var(--top) 0 0;z-index:1;background:#00162666}
 main{margin:0;padding:calc(var(--top) + 19px) 5vw 55px}#cover h1{font-size:clamp(34px,6vw,50px)}
 button{padding:0 9px}.lookup input{font-size:16px}nav a{padding:10px 12px}
}
@media(max-width:660px){
 body{font-size:15.5px}.crumb{display:none}
 article{padding:34px 0 22px}article h2{font-size:22px}article h3{font-size:18px}
 #cover{padding:24px 20px 20px}#cover h1{margin:14px 0 10px;font-size:clamp(32px,9.5vw,38px)}
 #cover .art{position:static;width:100%;height:135px;display:block;margin:3px auto}
 #cover p{width:auto;font-size:14px}#stats{display:grid;grid-template-columns:1fr 1fr;gap:7px 5px;padding-top:14px;margin-top:9px;font-size:12px}#stats strong{font-size:15px}
 table{min-width:420px;font-size:14px}.wide table{min-width:610px}th,td{padding:9px 10px}
 .pin{opacity:.56!important}
}
@media(max-width:405px){header .logo svg{display:none}header .logo{font-size:16px}#print{display:none}}
@page{margin:16mm 15mm 19mm}
@media print{
 :root,html[data-theme=night]{color-scheme:light;--ink:#11242d;--bg:white;--muted:#384b51;--link:#144c49;--soft:#f3f5f6;--line:#bfc9cb;--tint:#fff}
 body{font-size:10pt;line-height:1.38}
 header,aside,#shade,#menu,footer,.pin,.tag a,#cover .art{display:none!important}
 main{margin:0;padding:0}
 #cover{background:white;color:var(--ink);padding:0 0 14pt;border-radius:0;border-bottom:2pt solid var(--ink)}
 #cover .tag,#cover p,#stats,#stats strong{color:var(--ink)}
 #cover h1{font-size:26pt;margin:8pt 0}#cover br{display:none}#stats{padding-top:8pt;margin-top:14pt;font-size:9pt}
 article{padding:12pt 0;border:none}article+article{break-before:page}
 article h1{font-size:21pt}article h2{font-size:15pt;margin-top:15pt}article h3{font-size:12pt;margin-top:12pt}
 article :is(h1,h2,h3,h4,.tag){break-after:avoid}article p{margin:6pt 0;orphans:3;widows:3}
 li,tr{break-inside:avoid}
 .table-wrap{overflow:visible;border:none;border-radius:0}
 table,.wide table,#decisions table{min-width:0;width:100%;font-size:8.5pt;overflow-wrap:anywhere}
 thead{display:table-header-group}th,td{padding:5pt}
 pre{white-space:pre-wrap;overflow-wrap:anywhere;overflow:visible;font-size:8pt}
}
"""

car = """<svg class="art" viewBox="0 0 500 240" aria-hidden="true">
<defs>
 <pattern id="mesh" width="16" height="16" patternUnits="userSpaceOnUse"><path d="M16 0H0V16" fill="none" stroke="#26505b" stroke-width=".65"/></pattern>
 <linearGradient id="metal" x1="0" x2=".4" y1="0" y2="1"><stop stop-color="#569da3"/><stop offset=".52" stop-color="#204e5b"/><stop offset=".54" stop-color="#153342"/><stop offset="1" stop-color="#0d222c"/></linearGradient>
 <g id="wheel" stroke="#73dacd" fill="#0d222c"><circle r="37"/><circle r="30"/><circle r="25" fill="#102f3b"/><circle r="7"/>
 <g fill="none" stroke="#4d9898"><path id="spoke" d="M-4-6L-8-24L-1-25L4-6"/>
 <use href="#spoke" transform="rotate(60)"/><use href="#spoke" transform="rotate(120)"/><use href="#spoke" transform="rotate(180)"/><use href="#spoke" transform="rotate(240)"/><use href="#spoke" transform="rotate(300)"/></g>
 <circle r="2" fill="#6de8d6"/></g>
</defs>
<rect width="500" height="240" fill="url(#mesh)"/>
<g stroke="#449093" fill="none" stroke-width=".85">
 <path d="M16 49h467M8 154h478M16 192h467M35 33v174M466 33v174M115 20v201M383 20v201" stroke-dasharray="4 5"/>
 <path d="M35 27H466M30 32l10-10M461 32l10-10M115 214H383M110 219l10-10M378 219l10-10"/>
 <path d="M15 49v143M10 54l10-10M10 197l10-10M483 49v143M478 54l10-10M478 197l10-10"/>
</g>
<g stroke-linejoin="round" stroke-linecap="round">
 <path d="M38 159L35 145L41 129Q47 117 80 107Q114 98 155 94L225 61Q246 51 268 50Q310 46 345 57L417 87L455 91L447 99L461 114L465 138L455 160L426 163C432 97 333 93 340 165H158C163 93 65 99 72 165L34 165Z" fill="url(#metal)" stroke="#81dbc9" stroke-width="1.4"/>
 <path d="M166 97L239 63Q256 54 306 56C335 57 363 70 390 86L339 92Z" fill="#0b202b" stroke="#a0f9dd"/>
 <path d="M308 56L313 92L325 92L315 57Z" fill="#538c90"/>
 <path d="M248 61L206 95L184 96L238 64Z" fill="#215361"/>
 <path d="M173 100L160 111L167 153L317 153L331 94M194 96L188 104L206 104L210 99Z" stroke="#75b5af" fill="none"/>
 <path d="M45 124L150 106L307 100L416 87M42 147L71 143M153 135L164 136L337 112L392 94L452 99M168 159H331L346 131M285 104L305 103M409 138L458 123M428 154L455 146" stroke="#74c9bc" fill="none"/>
 <path d="M332 124L290 144L321 144Z" fill="#0b202b" stroke="#467478"/>
 <path d="M45 123L90 114L63 126Z" fill="#a2ffe9" stroke="#bbffea"/>
 <path d="M446 100L420 101L453 108Z" fill="#ffbe77"/>
 <path d="M52 131L70 130L61 141H48Z" fill="#0b202b" stroke="#467478"/>
 <use href="#wheel" x="115" y="154"/><use href="#wheel" x="383" y="154"/>
 <path d="M96 154h38M115 135v38M364 154h38M383 135v38" stroke="#9df7e9" stroke-width=".6"/>
</g></svg>"""
js = r"""
const $=s=>document.querySelector(s), all=s=>Array.from(document.querySelectorAll(s));
const lookup=$('#lookup'), menu=$('#menu'), mode=$('#mode'), articles=all('article'), links=all('nav a');
const byKey=new Map(links.map(a=>[a.hash.slice(1),a]));
const clean=x=>x.toLowerCase().replace(/\s+/g,' ').trim();
const searchable=articles.map(el=>({el,full:clean(el.textContent+' '+byKey.get(el.id).textContent)}));
function toggleMenu(open){
  document.body.classList.toggle('open',open);
  menu.setAttribute('aria-expanded',String(open));
  if(open){lookup.focus();lookup.select()}
}
menu.onclick=()=>toggleMenu(!document.body.classList.contains('open'));
$('#shade').onclick=()=>toggleMenu(false);
mode.onclick=()=>{
  const night=document.documentElement.dataset.theme!=='night';
  document.documentElement.dataset.theme=night?'night':'day';
  mode.textContent=night?'Light':'Dark';
  mode.setAttribute('aria-pressed',String(night));
}
$('#print').onclick=()=>window.print();
function filter(){
  const q=clean(lookup.value);
  let count=0;
  for(const {el,full} of searchable){
    const a=byKey.get(el.id);
    a.hidden=!full.includes(q);
    if(!a.hidden){
      count++;
      const match=q&&Array.from(el.querySelectorAll('h1,h2,h3,h4,h5,h6,li,p,tr')).find(e=>clean(e.textContent).includes(q));
      a.href='#'+(match?.id||el.id);
    } else a.href='#'+el.id;
  }
  all('nav section').forEach(s=>s.hidden=!s.querySelector('a:not([hidden])'));
  $('#empty').hidden=count!==0;
}
lookup.oninput=filter;
lookup.onkeydown=e=>{if(e.key==='Enter')$('nav a:not([hidden])')?.click()};
document.addEventListener('keydown',e=>{
  if(e.key==='Escape'){lookup.value='';filter();lookup.blur();toggleMenu(false)}
  if(e.key==='/'&&e.target!==lookup&&!e.ctrlKey&&!e.metaKey&&!e.altKey){
    e.preventDefault();
    if(matchMedia('(max-width:940px)').matches)toggleMenu(true);else {lookup.focus();lookup.select()}
  }
});
document.addEventListener('click',e=>{
 const a=e.target.closest('a[href^="#"]');
 if(a){
   const href=a.hash;
   toggleMenu(false);
   if(a.closest('nav')&&lookup.value){
      lookup.value='';
      setTimeout(()=>{filter();const t=document.getElementById(href.slice(1));if(t)t.scrollIntoView()},0);
   }
 }
});
let current=null,busy=false;
function sync(){
  busy=false;
  const el=articles.filter(e=>e.getBoundingClientRect().top<120).pop();
  if(el===current)return;
  current=el;
  links.forEach(a=>a.removeAttribute('aria-current'));
  if(!el){$('#crumb').textContent='Product specifications';return}
  const a=byKey.get(el.id);
  a.setAttribute('aria-current','location');
  $('#crumb').textContent=el.dataset.group+' / '+el.querySelector('h1').textContent;
  if(!lookup.value&&!document.body.classList.contains('open')){
     const rect=a.getBoundingClientRect(),n=$('nav');
     if(rect.top<n.getBoundingClientRect().top||rect.bottom>innerHeight)n.scrollTop+=rect.top-innerHeight/2;
  }
}
addEventListener('scroll',()=>{if(!busy){busy=true;requestAnimationFrame(sync)}},{passive:true});
addEventListener('load',sync);
"""
def count(pattern):
    return sum(len(re.findall(pattern,d['md'],re.M|re.I)) for d in specs)
nfr_count = sum(len(re.findall(r'^\| NFR-\d+ \|', d['md'], re.M)) for d in docs.values())
counts = [(len(specs),'features'), (count('^### User Story'),'stories'),
          (count(r'\*\*FR-\d+\*\*'),'functional requirements'), (nfr_count,'quality requirements'),
          (count(r'\*\*Given\*\*'),'scenarios'), (count(r'\*\*SC-\d+\*\*'),'outcomes')]
stats = ''.join(f'<span><strong>{num}</strong>{label}</span>' for num,label in counts)
nav = ''
body = ''
for group in ['Product','Design','Features','Architecture','Quality','Security','Operations','Reference','Review']:
    group_docs = [d for d in docs.values() if d['group']==group]
    if not group_docs:
        continue
    if group.lower() in chapters:
        order = {name: i for i, name in enumerate(chapters[group.lower()])}
        group_docs.sort(key=lambda d: order.get(d['path'].stem, len(order)))
    nav += f'<section><h2>{group}</h2>'
    for d in group_docs:
        key,num,label = d['key'],d['number'],esc(d['label'])
        prefix = f'<small>{esc(num)}</small>' if num else ''
        nav += f'<a href="#{esc(key)}">{prefix}<span>{label}</span></a>'
        bar = f'{esc(group)} {esc(num)}'
        buddy = ('review-' if group=='Features' else 'feature-')+num
        if num and any(e['key']==buddy for e in docs.values()):
            bar += f'<a href="#{esc(buddy)}">' + ('Quality checklist' if group=='Features' else 'Feature specification') + ' ↗</a>'
        content = html.tostring(d['tree'],encoding='unicode')
        body += f'<article id="{esc(key)}" data-group="{esc(group)}"><div class="tag">{bar}</div><h1>{esc(d["title"])}</h1>{content}</article>\n'
    nav+='</section>'

out = f'''<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>VELOX · Product specifications</title>
<style>{css}</style></head>
<body>
<header>
<button id="menu" aria-expanded="false" aria-controls="index">Index</button>
<a href="#cover" class="logo"><svg viewBox="0 0 40 26" aria-hidden="true"><path fill="currentColor" d="M0 1h10l6 12L29 1h11L15 25Z"/></svg>VELOX</a>
<div id="crumb" class="crumb">Product specifications</div><div class="grow"></div>
<button id="mode" aria-pressed="false">Dark</button><button id="print">Print</button>
</header>
<div id="shade"></div>
<aside id="index"><div class="lookup"><input id="lookup" aria-label="Search all documents" type="search" placeholder="Search documents   /" autocomplete="off"></div>
<nav aria-label="Document index">{nav}<p id="empty" hidden>No matching documents.</p></nav></aside>
<main><div class="inner">
<section id="cover">
<div class="tag">VELOX &nbsp; / &nbsp; Draft</div>
<h1>Product <br>specifications</h1>
<p>Android cockpit, website and cloud services</p>
{car}<div id="stats">{stats}</div>
</section>
{body}
<footer><span>VELOX · {len(docs)} documents</span><a href="#cover">Return to top ↑</a></footer>
</div></main><script>{js}</script></body></html>'''
parsed = html.fromstring(out)
ids = parsed.xpath('//*[@id]/@id')
if len(ids) != len(set(ids)):
    raise SystemExit('Duplicate document anchors')
targets = [ref[1:] for ref in parsed.xpath('//a/@href') if ref.startswith('#')]
if set(targets) - set(ids):
    raise SystemExit(f'Unknown anchors {sorted(set(targets) - set(ids))}')
if missing or links_skipped:
    raise SystemExit(f'Missing pages {missing}, unresolved links {sorted(links_skipped)}')
OUT.parent.mkdir(exist_ok=True)
OUT.write_text(out, encoding='utf-8')
print(OUT,len(docs),'documents',len(targets),'verified internal links',counts)
