export class ResponseTooLargeError extends Error {
  constructor(message = 'Response exceeded the maximum allowed size.') {
    super(message)
    this.name = 'ResponseTooLargeError'
  }
}

export async function readBoundedJson(response: Response, maxBytes: number): Promise<unknown> {
  const lengthHeader = response.headers.get('content-length')
  if (lengthHeader !== null) {
    const trimmed = lengthHeader.trim()
    if (!/^\d+$/.test(trimmed) || Number(trimmed) > maxBytes) {
      await response.body?.cancel().catch(() => {})
      throw new ResponseTooLargeError()
    }
  }

  let bytes: Uint8Array
  if (response.body) {
    const reader = response.body.getReader()
    const chunks: Uint8Array[] = []
    let total = 0
    let finished = false
    try {
      for (;;) {
        const { done, value } = await reader.read()
        if (done) {
          finished = true
          break
        }
        total += value.byteLength
        if (total > maxBytes) throw new ResponseTooLargeError()
        chunks.push(value)
      }
    } finally {
      if (!finished) await reader.cancel().catch(() => {})
      reader.releaseLock()
    }
    bytes = new Uint8Array(total)
    let offset = 0
    for (const chunk of chunks) {
      bytes.set(chunk, offset)
      offset += chunk.byteLength
    }
  } else {
    bytes = new Uint8Array(await response.arrayBuffer())
    if (bytes.byteLength > maxBytes) throw new ResponseTooLargeError()
  }

  const text = new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  return JSON.parse(text)
}
