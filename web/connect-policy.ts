const publishableKeyPattern = /^sb_publishable_[A-Za-z0-9_-]{10,200}$/

export function publishableKey(value?: string) {
  if (!value) return
  if (!publishableKeyPattern.test(value))
    throw new Error('VITE_SUPABASE_PUBLISHABLE_KEY must be empty or a valid sb_publishable_ key.')
}

// Vercel's static headers cannot expand deployment-specific service origins.
// Install the exact connection policy before a production bundle can run.
export function connections(...origins: (string | undefined)[]) {
  const allowed = new Set(["'self'"])
  for (const value of origins) {
    if (!value) continue
    if (!/^https:\/\/[a-z0-9.-]+(?::[0-9]+)?$/.test(value) || new URL(value).origin !== value)
      throw new Error('Configure an exact public HTTPS service origin without paths or wildcards.')
    allowed.add(value)
  }
  return {
    name: 'velox-connections',
    apply: 'build' as const,
    transformIndexHtml() {
      return [{
        tag: 'meta',
        attrs: {
          'http-equiv': 'Content-Security-Policy',
          content: 'connect-src ' + [...allowed].join(' '),
        },
        injectTo: 'head-prepend' as const,
      }]
    },
  }
}
