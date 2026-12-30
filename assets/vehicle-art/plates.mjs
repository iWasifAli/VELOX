// Original decorative backgrounds. The user's registration is never part of the file.
// Run from the project root with Node, Inkscape and DejaVu Sans installed.
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'

const styles = JSON.parse(readFileSync('assets/vehicles/plate-styles.json'))
const colors = {
  islamabad: '#23688c', punjab: '#086330', sindh: '#18345d', kp: '#116843',
  balochistan: '#23442a', gb: '#114776', 'punjab-white': '#101420', 'sindh-yellow': '#201804', ajk: '#14673f', plain: '#22313a',
}
function peaks(color) {
  return `<g fill="${color}">
    <path opacity=".32" d="M6 31L51 15L69 19L90 14L121 25L160 11L180 23L202 19L244 28L292 13L341 25L395 10L417 23L455 15L510 29V35H6Z"/>
    <path opacity=".78" d="M6 20L63 29L108 12L133 27L161 22L221 33L264 23L292 31L374 13L401 24L446 18L507 25V36H6Z"/>
    <path d="M6 28L73 32L109 22L166 33L209 29L259 35L284 28L319 30L376 26L396 32L444 22L508 30V36H6Z"/>
    <path fill="#fff" d="M91 19L108 12L120 21L108 17L104 20L104 16ZM354 18L374 13L395 21L374 16L369 19L368 16Z"/>
    </g>`
}
const mosque = `<g fill="#fff" stroke="#1d5f80" stroke-width="1.1" stroke-linejoin="round">
  <path d="M220 35V21L256 11L292 21V35ZM220 21L237 35L256 11L275 35L292 21M256 11V7"/>
  ${[218,233,279,294].map(x => `<path d="M${x-1.6} 35v-22l1.6-6 1.6 6v22Z"/>`).join('')}
  </g>`
const ajrak = `<defs><pattern id="ajrak" width="32" height="32" patternUnits="userSpaceOnUse">
  <rect width="32" height="32" fill="#852632"/><path stroke="#fcf6dd" stroke-width="1.6" fill="#1c294a" d="M0 0H32V32H0ZM1 16L16 1L31 16L16 31Z"/>
  <path fill="#a82e39" stroke="#fcf5df" stroke-width="1" d="M16 5L19 12L27 16L19 20L16 27L13 20L5 16L13 12Z"/>
  <circle cx="16" cy="16" r="2.7" fill="white"/>
  ${[[4,4],[28,4],[4,28],[28,28]].map(([x,y])=>`<circle cx="${x}" cy="${y}" r="1.65" fill="#faf1cf"/>`).join('')}
  </pattern></defs>
  <path fill="url(#ajrak)" d="M5 3H507V37H5Z"/>
  <path fill="#8b2c36" d="M6 36H506V38H6Z"/>`
const punjab = `<rect x="5" y="5" width="68" height="160" fill="#009750"/>
  <g transform="translate(39,79)">
    <path stroke="#f6da4a" stroke-width="3.2" fill="none" d="M0 13V-30M0 8Q-22-4-21-23M0 1Q22-8 20-27"/>
    <g fill="#f2d33f">
      ${[-1,1].map(x=>`<g transform="scale(${x} 1)">
        <path d="M3 11Q26 4 25-11Q9-11 3 11M5-11Q20-14 12-23Q6-23 5-11"/>
      </g>`).join('')}
    </g>
    ${[[0,-30],[-20,-20],[20,-22]].map(([x,y])=>`<g fill="#faf9df" transform="translate(${x},${y})">
      <circle cx="-3" r="4"/><circle cx="3" r="4"/><circle cy="-5" r="4"/></g>`).join('')}
    <text y="35" text-anchor="middle" font-family="DejaVu Sans" font-size="14" font-weight="bold" fill="#061f1b">PUNJAB</text>
  </g>`
const pine = '<path d="M0 0l-7 10h4l-7 10h8v5h4v-5h8l-7-10h4Z"/>'
function regional(id, color) {
  switch (id) {
    case 'islamabad': return `<rect x="6" y="6" width="69" height="160" fill="#7ac7df"/>
      <path fill="#4693b2" d="M6 62L30 46L57 63L75 50V166H6Z"/>
      <path fill="#2b7e9e" d="M6 105L45 64L75 75V166H6Z"/>
      <path fill="#23658a" d="M6 122L28 107L45 114L75 100V166H6Z"/>
      <g transform="translate(-164 69) scale(.8 1.8)">${mosque}</g>`
    case 'gb': return peaks('#244f7c') + '<path fill="#0c4870" d="M5 129H507V166H5Z"/>'
    case 'kp': return peaks(color) + `<g fill="#11412a" transform="translate(110,11)">${pine}<g transform="translate(288)">${pine}</g></g>`
    case 'ajk': return peaks(color) + '<path fill="#086736" d="M0 132H512V168H0Z"/><path stroke="#ffcf46" stroke-width="3" d="M0 129H512"/>'
    case 'punjab': return punjab
    case 'punjab-white': return '<g fill="#3d4643"><path d="M30 37Q44 8 58 37Z"/><path fill="#fff" d="M35 34Q44 13 53 34Z"/><rect x="28" y="39" width="32" height="2"/></g>'
    case 'sindh': return ajrak
    case 'balochistan': return '<path fill="#27833c" d="M6 6H506V19H6ZM6 127H506V165H6Z"/>'
    default: return ''
  }
}
for (const { id, label, center } of styles) {
  const accent = colors[id]
  const paper = id === 'sindh-yellow' ? '#fbb823' : id === 'balochistan' ? '#f5e9c3' : '#f3f5f2'
  const lettering = ['gb','balochistan','ajk'].includes(id) ? '#ffffff' : id === 'punjab' ? '#101813' : accent
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="768" height="255" viewBox="0 0 512 170">
    <defs>
      <linearGradient id="edge" x2="0" y2="1"><stop stop-color="#eaf0f3"/><stop offset=".08" stop-color="#929997"/><stop offset=".43" stop-color="#e0e2dd"/><stop offset=".9" stop-color="#b0b4ae"/><stop offset="1" stop-color="#50575c"/></linearGradient>
      <linearGradient id="shine" x2=".3" y2="1"><stop stop-color="#192c3c" stop-opacity=".22"/><stop offset=".22" stop-color="#fff" stop-opacity=".18"/><stop offset=".76" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#36434e" stop-opacity=".16"/></linearGradient>
      <radialGradient id="metal" cx=".4" cy=".24" r=".72"><stop stop-color="#fff"/><stop offset=".42" stop-color="#c1c5c4"/><stop offset=".97" stop-color="#5f656c"/></radialGradient>
      <clipPath id="field"><rect x="6" y="6" width="500" height="158" rx="9"/></clipPath>
      <pattern id="grain" width="4" height="4" patternUnits="userSpaceOnUse"><circle cx="1.2" cy="1.2" r=".6" fill="#394650" opacity=".17"/></pattern>
    </defs>
    <rect x="1" y="1" width="510" height="168" rx="13" fill="url(#edge)" stroke="#373e41" stroke-width="2"/>
    <g clip-path="url(#field)">
      <rect width="512" height="170" fill="${paper}"/>
      ${regional(id,accent)}
      <text x="${center}" y="${id === 'punjab-white' ? 41 : 155}" text-anchor="middle" fill="${lettering}" font-family="DejaVu Sans" font-weight="bold" font-size="${label.length>11?23:27}" letter-spacing="3">${id === 'punjab' ? '' : label}</text>
      <rect width="512" height="170" fill="url(#grain)"/><rect width="512" height="170" fill="url(#shine)"/>
    </g>
    <rect x="6" y="6" width="500" height="158" rx="9" fill="none" stroke="#222c29" stroke-width="2"/>
    <rect x="8" y="8" width="496" height="154" rx="8" stroke="white" opacity=".64" fill="none"/>
    ${[['punjab','islamabad'].includes(id)?89:22,490].map(x=>`<circle cx="${x}" cy="87" r="8.2" fill="#19232d" opacity=".3"/><circle cx="${x}" cy="85" r="7" fill="url(#metal)" stroke="#717474"/><path transform="translate(${x},85) rotate(28)" d="M-4 0H4M0 -4V4" stroke="#394048" stroke-width="1.6"/>`).join('')}
  </svg>`
  execFileSync('inkscape',['--pipe','--export-type=png','--export-filename=assets/vehicles/plates/'+id+'.png'], {input:svg})
}
