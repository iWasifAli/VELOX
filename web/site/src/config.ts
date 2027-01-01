export function secureOrigin(value?: string) {
  if (!value) return null
  try {
    const url = new URL(value)
    return url.protocol === 'https:' && value === url.origin ? url.origin : null
  } catch {
    return null
  }
}

export const api = secureOrigin(import.meta.env.VITE_API_ORIGIN)
export const supabaseUrl = secureOrigin(import.meta.env.VITE_SUPABASE_URL)
export const publicKey = import.meta.env.VITE_SUPABASE_PUBLISHABLE_KEY as string | undefined
export const hasAuth = !!(supabaseUrl && /^sb_publishable_[A-Za-z0-9_-]{10,200}$/.test(publicKey ?? ''))
