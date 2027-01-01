import type { IncomingMessage, ServerResponse } from 'node:http'
import { currentPreview } from './stable.js'
import { parkedPreview } from '../src/parkedPreview.js'

// Discovery only. Panels authenticate the signed notice independently of the website.
export default async function handler(req: IncomingMessage, res: ServerResponse) {
  res.setHeader('Cache-Control', 'no-store')
  res.setHeader('Content-Type', 'text/plain; charset=utf-8')
  if (req.method !== 'GET' || req.url?.includes('?')) {
    res.statusCode = 405
    res.setHeader('Allow', 'GET')
    return res.end()
  }
  try {
    const offer = parkedPreview((await currentPreview(process.env)).preview)
    if (offer && offer.name !== '0.1.0-alpha.1') {
      res.setHeader('Vercel-CDN-Cache-Control', 'public, s-maxage=120, must-revalidate')
      return res.end('v' + offer.name)
    }
    res.statusCode = 404
  } catch {
    res.statusCode = 503
  }
  res.end()
}
