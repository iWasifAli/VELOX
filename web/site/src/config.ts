export function secureOrigin(value?: string) {
  if (!value) return null
  try {
    const url = new URL(value)
    return url.protocol === 'https:' && value === url.origin ? url.origin : null
  } catch {
    return null
  }
}

export function parseRelease(env: Record<string, string | undefined>) {
  const host = secureOrigin(env.VITE_RELEASE_ORIGIN)
  const { VITE_APK_VERSION: version, VITE_APK_SHA256: sha, VITE_APK_PATH: path } = env
  if (!host || env.VITE_APK_PUBLISHED !== 'true' || !version || !sha || !path) return null
  if (
    !/^[0-9]+(?:\.[0-9]+){1,3}(?:-[a-zA-Z0-9.-]+)?$/.test(version) ||
    !/^[0-9a-f]{64}$/i.test(sha) ||
    !/^\/(?:[a-zA-Z0-9_-][a-zA-Z0-9._-]*\/)*[a-zA-Z0-9_-][a-zA-Z0-9._-]*\.apk$/.test(path)
  )
    return null
  if (
    host === 'https://github.com' &&
    path !== '/iWasifAli/VELOX/releases/download/v' + version + '/velox.apk'
  )
    return null
  return { version, sha, url: host + path }
}
export const release = parseRelease(import.meta.env)
export const api = secureOrigin(import.meta.env.VITE_API_ORIGIN)
export const supabaseUrl = secureOrigin(import.meta.env.VITE_SUPABASE_URL)
export const publicKey = import.meta.env.VITE_SUPABASE_PUBLISHABLE_KEY as string | undefined
export const hasAuth = !!(supabaseUrl && publicKey?.startsWith('sb_publishable_'))
