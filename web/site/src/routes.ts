export const pages: Record<string, string> = {
  '/': 'Android car launcher',
  '/login': 'Log in',
  '/signup': 'Sign up',
  '/garage': 'Vehicle garage',
  '/download': 'Download',
  '/scan': 'Scan QR code',
  '/account': 'Account',
}

// A static host serves each route from a directory, adding its trailing slash.
export function routePath(pathname: string) {
  return pathname.replace(/\/+$/, '') || '/'
}
