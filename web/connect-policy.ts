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
