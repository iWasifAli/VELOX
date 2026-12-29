export const baseURL = 'http://127.0.0.1:5183'

// Reserved hosts. Browser requests are intercepted before any external connection.
export const fixture = {
  VITE_SUPABASE_URL: 'https://identity.velox.test',
  VITE_SUPABASE_PUBLISHABLE_KEY: 'sb_publishable_browser_fixture',
  VITE_API_ORIGIN: 'https://api.velox.test',
  VITE_RELEASE_ORIGIN: 'https://releases.velox.test',
  VITE_APK_PUBLISHED: 'true',
  VITE_APK_PATH: '/android/velox-1.2.3.apk',
  VITE_APK_VERSION: '1.2.3',
  VITE_APK_SHA256: 'abcdef01'.repeat(8),
}
